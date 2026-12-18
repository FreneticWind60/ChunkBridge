package com.frenetic.litechunk.engine;

import com.hivemc.chunker.conversion.encoding.bedrock.util.LevelDBChunkType;
import com.hivemc.chunker.conversion.encoding.bedrock.util.LevelDBKey;
import com.hivemc.chunker.nbt.io.Reader;
import com.hivemc.chunker.nbt.tags.Tag;
import com.hivemc.chunker.nbt.tags.TagWithName;
import com.hivemc.chunker.nbt.tags.collection.CompoundTag;
import org.iq80.leveldb.DB;
import org.iq80.leveldb.DBIterator;
import org.iq80.leveldb.Options;
import org.iq80.leveldb.impl.Iq80DBFactory;
import org.iq80.leveldb.table.BloomFilterPolicy;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.File;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Checks the LevelDB bookkeeping a modern Bedrock client expects from a converted world.
 * <p>
 * Since 1.26.50 the game keeps a chunk metadata dictionary in the level and a {@code MetaDataHash} entry next to
 * every column; a client which finds neither treats the converted chunks as stale and regenerates them, which looks
 * exactly like "the conversion worked but the world is empty". Since 1.26.60 the hash of the dictionary itself is
 * part of the contract, so a dictionary written with the wrong contents fails the same way.
 * <p>
 * Usage: BedrockMetadataCheck &lt;bedrockWorldDir&gt; [expectedMetadataVersion [expectedBlendingVersion]]
 * <p>
 * The optional versions make the check also pin the numeric values which changed in Chunker 1.22.1
 * (1.26.60 metadata 6 / blending 11, 1.26.70 metadata 8 / blending 12).
 */
public final class BedrockMetadataCheck {

    private BedrockMetadataCheck() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            System.err.println("usage: BedrockMetadataCheck <bedrockWorldDir> [expectedMetadataVersion [expectedBlendingVersion]]");
            System.exit(2);
        }
        int expectedMetadata = args.length > 1 ? Integer.parseInt(args[1]) : -1;
        int expectedBlending = args.length > 2 ? Integer.parseInt(args[2]) : -1;

        String world = args[0];
        File directory = new File(world, "db");
        if (!directory.isDirectory()) {
            System.err.println("no db directory in " + world);
            System.exit(2);
        }

        Options options = new Options();
        options.compressionType(org.iq80.leveldb.CompressionType.ZLIB_RAW);
        options.blockSize(160 * 1024);
        options.filterPolicy(new BloomFilterPolicy(10));
        options.createIfMissing(false);

        // A column writes both a version key and a legacy version key, so the column has to be identified by the key
        // without its trailing type byte instead of by counting version entries.
        Map<String, Boolean> columns = new LinkedHashMap<>();
        int mismatched = 0;
        int blendingEntries = 0;
        int badBlending = 0;
        long expected = 0L;
        int dictionaryBytes = 0;

        try (DB database = new Iq80DBFactory().open(directory, options)) {
            byte[] dictionary = database.get(LevelDBKey.LEVEL_CHUNK_META_DATA_DICTIONARY);
            require(dictionary != null,
                    "no LevelChunkMetaDataDictionary entry: a 1.26.50+ client will treat every converted chunk "
                            + "as stale and regenerate it");

            dictionaryBytes = dictionary.length;
            try (DataInputStream stream = new DataInputStream(new ByteArrayInputStream(dictionary))) {
                Reader reader = Reader.toBedrockReader(stream);
                int entries = reader.readInt();
                require(entries == 1, "expected exactly one metadata entry but found " + entries);
                expected = reader.readLong();
                TagWithName<CompoundTag> named = Tag.decodeNamed(reader, CompoundTag.class);
                CompoundTag entry = named.tag();
                System.out.println("dictionary entry = " + entry);
                require(entry.contains("NeighborAwareBlockUpgradeVersion"),
                        "dictionary entry is missing NeighborAwareBlockUpgradeVersion");
                int metadataVersion = entry.getInt("NeighborAwareBlockUpgradeVersion");
                if (expectedMetadata >= 0) {
                    require(metadataVersion == expectedMetadata, "expected NeighborAwareBlockUpgradeVersion "
                            + expectedMetadata + " but found " + metadataVersion);
                }
                require(entry.contains("SkullFlatteningPerformed"),
                        "dictionary entry is missing SkullFlatteningPerformed");
            }
            System.out.println("dictionary hash = " + Long.toUnsignedString(expected)
                    + ", encoded size = " + dictionaryBytes + " bytes");

            byte[] expectedBytes = hashBytes(expected);

            try (DBIterator iterator = database.iterator()) {
                while (iterator.hasNext()) {
                    Map.Entry<byte[], byte[]> entry = iterator.next();
                    byte[] key = entry.getKey();
                    if (key.length < 1) {
                        continue;
                    }
                    byte type = key[key.length - 1];
                    // Actor keys are "actorprefix" + an 8 byte id and can end in any byte, including 0x2C/0x3F, so
                    // only a chunk shaped key may be treated as a column.
                    boolean columnShaped = key.length == 9 || key.length == 13;
                    String column = Base64.getEncoder().encodeToString(Arrays.copyOf(key, key.length - 1));
                    if (columnShaped && LevelDBKey.isColumnVersionKey(key)) {
                        columns.putIfAbsent(column, Boolean.FALSE);
                    } else if (columnShaped && type == LevelDBChunkType.METADATA_HASH.getId()) {
                        columns.put(column, Boolean.TRUE);
                        if (!Arrays.equals(expectedBytes, entry.getValue())) {
                            mismatched++;
                        }
                    } else if (columnShaped && type == LevelDBChunkType.BLENDING_DATA.getId()) {
                        blendingEntries++;
                        byte[] value = entry.getValue();
                        if (value == null || value.length != 2 || value[0] != 0
                                || (expectedBlending >= 0 && value[1] != expectedBlending)) {
                            badBlending++;
                        }
                    }
                }
            }
        }

        int hashedColumns = 0;
        int unhashed = 0;
        for (Map.Entry<String, Boolean> column : columns.entrySet()) {
            if (column.getValue()) {
                hashedColumns++;
            } else if (unhashed++ < 5) {
                byte[] key = Base64.getDecoder().decode(column.getKey());
                System.out.println("column without a hash: "
                        + Arrays.toString(key) + " (length " + key.length + ")");
            }
        }

        System.out.println("columns with a version key = " + columns.size());
        System.out.println("columns with a metadata hash = " + hashedColumns);
        require(!columns.isEmpty(), "the database has no columns at all");
        require(hashedColumns > 0, "no column carries a MetaDataHash entry");
        require(hashedColumns == columns.size(),
                "only " + hashedColumns + " of " + columns.size() + " columns carry a metadata hash");
        require(mismatched == 0, mismatched + " column(s) carry a hash which does not match the dictionary");
        System.out.println("columns with blending data = " + blendingEntries);
        require(blendingEntries > 0, "no column carries a BlendingData entry");
        if (expectedBlending >= 0) {
            require(blendingEntries == columns.size(),
                    "only " + blendingEntries + " of " + columns.size() + " columns carry blending data");
            require(badBlending == 0, badBlending + " column(s) do not carry blending version " + expectedBlending);
        }

        System.out.println("RESULT: ALL CHECKS PASSED");
    }

    /**
     * The same little endian encoding the writer uses, kept local so the check does not depend on the writer's
     * private helpers.
     */
    private static byte[] hashBytes(long hash) {
        byte[] bytes = new byte[8];
        for (int i = 0; i < 8; i++) {
            bytes[i] = (byte) ((hash >>> (8 * i)) & 0xFF);
        }
        return bytes;
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException(message);
        }
    }
}
