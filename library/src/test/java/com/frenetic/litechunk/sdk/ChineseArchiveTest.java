package com.frenetic.litechunk.sdk;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

public final class ChineseArchiveTest {
    private static final byte[] TAIL = {
            0x57, (byte) 0xFB, (byte) 0x80, (byte) 0x8B, 0x24, 0x75, 0x47, (byte) 0xDB
    };
    private static final String MANIFEST = "MANIFEST-000123";
    private static final byte[] LDB = concat(new byte[]{1, 2, 3, 4, 5, 6, 7}, TAIL);

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void passiveRoundTripUsesMagicAndSuffixXor() throws IOException {
        Map<String, byte[]> plain = plainEntries();
        File source = writeZip("plain.zip", plain);
        assertEquals(ChineseArchive.Kind.INTERNATIONAL, ChineseArchive.inspect(source));

        File encrypted = new File(temp.getRoot(), "encrypted.zip");
        ChineseArchive.encrypt(source, encrypted, null);
        assertEquals(ChineseArchive.Kind.CHINESE_XOR, ChineseArchive.inspect(encrypted));
        Map<String, byte[]> encryptedEntries = entries(encrypted);
        byte[] encryptedCurrent = encryptedEntries.get("db/CURRENT");
        assertEquals(0x801D3001, ((encryptedCurrent[0] & 0xFF) << 24) | ((encryptedCurrent[1] & 0xFF) << 16)
                | ((encryptedCurrent[2] & 0xFF) << 8) | (encryptedCurrent[3] & 0xFF));
        byte[] expectedCurrent = encryptPayload(plain.get("db/CURRENT"), ChineseArchive.defaultKey());
        assertArrayEquals(expectedCurrent, encryptedCurrent);
        assertArrayEquals("non-core database log must not be touched", plain.get("db/000123.log"),
                encryptedEntries.get("db/000123.log"));
        assertArrayEquals("metadata outside db must not be touched", plain.get("level.dat"),
                encryptedEntries.get("level.dat"));

        File decrypted = new File(temp.getRoot(), "decrypted.zip");
        ChineseArchive.decrypt(encrypted, decrypted, null);
        assertEquals(ChineseArchive.Kind.INTERNATIONAL, ChineseArchive.inspect(decrypted));
        for (String name : plain.keySet()) {
            assertArrayEquals(name, plain.get(name), entries(decrypted).get(name));
        }
        assertArrayEquals("source remains unchanged", plain.get("db/CURRENT"), entries(source).get("db/CURRENT"));
    }

    @Test
    public void manualKeyIsLenientAndWrongKeyIsDiscarded() throws IOException {
        File source = writeZip("plain.zip", plainEntries());
        File encrypted = new File(temp.getRoot(), "manual.zip");
        // Odd nibbles, 0x prefix and a short key are all normalised by the upstream rule.
        ChineseArchive.encrypt(source, encrypted, "0x1122334455667788");
        assertArrayEquals(new byte[]{0x11, 0x22, 0x33, 0x44, 0x55, 0x66, 0x77, (byte) 0x88},
                ChineseArchive.parseHexKey("0x1122334455667788"));

        File wrong = new File(temp.getRoot(), "wrong.zip");
        try {
            ChineseArchive.decrypt(encrypted, wrong, "feedface");
            fail("a key that fails validation must not produce a result");
        } catch (IOException expected) {
            assertFalse(expected.getMessage() == null);
        }
        assertFalse("failed output must be removed", wrong.exists());
        for (File part : temp.getRoot().listFiles()) {
            assertFalse(part.getName().startsWith("wrong.zip.part-"));
        }

        File decrypted = new File(temp.getRoot(), "good.zip");
        ChineseArchive.decrypt(encrypted, decrypted, "0x1122334455667788");
        assertArrayEquals(plainEntries().get("db/CURRENT"), entries(decrypted).get("db/CURRENT"));
    }

    @Test
    public void automaticKeyDerivationWorksWithNonPassiveKey() throws IOException {
        File source = writeZip("plain.zip", plainEntries());
        File encrypted = new File(temp.getRoot(), "manual.zip");
        ChineseArchive.encrypt(source, encrypted, "0123456789abcdef");
        File decrypted = new File(temp.getRoot(), "auto.zip");
        ChineseArchive.decrypt(encrypted, decrypted, "  ");
        assertArrayEquals(plainEntries().get("db/000123.ldb"), entries(decrypted).get("db/000123.ldb"));
    }

    @Test
    public void automaticDecryptUsesDefaultKeyBeforeTryingDerivation() throws IOException {
        Map<String, byte[]> plain = plainEntries();
        plain.remove("db/" + MANIFEST);
        plain.put("db/MANIFEST-0001234", new byte[]{9, 8, 7, 6, 5});
        plain.put("db/CURRENT", "MANIFEST-0001234\n".getBytes(StandardCharsets.US_ASCII));
        File source = writeZip("default-with-unrelated-current.zip", plain);
        File encrypted = new File(temp.getRoot(), "default.zip");
        ChineseArchive.encrypt(source, encrypted, null);

        File decrypted = new File(temp.getRoot(), "auto-default.zip");
        // Derivation from this CURRENT cannot describe the 88329851 key; the default must win by its
        // validated .ldb plaintext instead.
        ChineseArchive.decrypt(encrypted, decrypted, null);
        assertEquals(ChineseArchive.Kind.INTERNATIONAL, ChineseArchive.inspect(decrypted));
        assertArrayEquals(plain.get("db/CURRENT"), entries(decrypted).get("db/CURRENT"));
        assertArrayEquals(plain.get("db/000123.ldb"), entries(decrypted).get("db/000123.ldb"));
    }

    @Test
    public void mixedSecondaryAndAlreadyEncryptedArchivesAreRejected() throws IOException {
        Map<String, byte[]> mixed = plainEntries();
        mixed.put("db/000123.ldb", encryptPayload(LDB, ChineseArchive.defaultKey()));
        File mixedZip = writeZip("mixed.zip", mixed);
        assertEquals(ChineseArchive.Kind.MIXED, ChineseArchive.inspect(mixedZip));
        assertFailsWithoutOutput(mixedZip, new File(temp.getRoot(), "mixed-out.zip"), null, true);

        Map<String, byte[]> secondary = new LinkedHashMap<>();
        for (Map.Entry<String, byte[]> entry : plainEntries().entrySet()) {
            byte[] bytes = entry.getValue();
            if (entry.getKey().startsWith("db/") && !entry.getKey().endsWith(".log")
                    && !entry.getKey().endsWith("LOCK")) {
                bytes = encryptPayload(bytes, ChineseArchive.defaultKey());
                bytes[0] = (byte) 0x90; // payload is irrelevant: the header alone identifies it
            }
            secondary.put(entry.getKey(), bytes);
        }
        File secondaryZip = writeZip("secondary.zip", secondary);
        assertEquals(ChineseArchive.Kind.SECONDARY_UNSUPPORTED, ChineseArchive.inspect(secondaryZip));
        File secondaryOut = new File(temp.getRoot(), "secondary-out.zip");
        try {
            ChineseArchive.decrypt(secondaryZip, secondaryOut, null);
            fail("secondary encryption must not be silently XORed");
        } catch (ChineseArchive.UnsupportedEncryptionException expected) {
            assertFalse(secondaryOut.exists());
        }

        File encrypted = new File(temp.getRoot(), "already.zip");
        ChineseArchive.encrypt(writeZip("again-source.zip", plainEntries()), encrypted, null);
        assertFailsWithoutOutput(encrypted, new File(temp.getRoot(), "again.zip"), null, true);
    }

    @Test
    public void directoryRoundTripEncryptsOnlyCandidates() throws IOException {
        File world = temp.newFolder("world");
        File db = new File(world, "db");
        assertTrue(db.mkdirs());
        File current = new File(db, "CURRENT");
        File manifest = new File(db, MANIFEST);
        File ldb = new File(db, "000123.ldb");
        File log = new File(db, "000123.log");
        write(current, "MANIFEST-000123\n".getBytes(StandardCharsets.US_ASCII));
        write(manifest, new byte[]{9, 8, 7, 6, 5});
        write(ldb, LDB);
        write(log, new byte[]{4, 5, 6});
        File level = new File(world, "level.dat");
        write(level, new byte[]{1, 1, 2});

        ChineseArchive.encryptWorldInPlace(world);
        assertArrayEquals(encryptPayload("MANIFEST-000123\n".getBytes(StandardCharsets.US_ASCII),
                ChineseArchive.defaultKey()), read(current));
        assertArrayEquals(new byte[]{4, 5, 6}, read(log));
        assertArrayEquals(new byte[]{1, 1, 2}, read(level));
        ChineseArchive.decryptWorldInPlace(world);
        assertArrayEquals("MANIFEST-000123\n".getBytes(StandardCharsets.US_ASCII), read(current));
        assertArrayEquals(LDB, read(ldb));
        assertArrayEquals(new byte[]{9, 8, 7, 6, 5}, read(manifest));

        // Plaintext is an explicit no-op on the conversion workspace.
        ChineseArchive.decryptWorldInPlace(world);
        assertArrayEquals(LDB, read(ldb));

        byte[] bad = new byte[LDB.length + 4];
        bad[0] = (byte) 0x90;
        bad[1] = 0x1D;
        bad[2] = 0x30;
        bad[3] = 0x01;
        System.arraycopy(LDB, 0, bad, 4, LDB.length);
        byte[] secondaryCurrent = encryptPayload("MANIFEST-000123\n".getBytes(StandardCharsets.US_ASCII),
                ChineseArchive.defaultKey());
        secondaryCurrent[0] = (byte) 0x90;
        byte[] secondaryManifest = encryptPayload(new byte[]{9, 8, 7, 6, 5}, ChineseArchive.defaultKey());
        secondaryManifest[0] = (byte) 0x90;
        write(current, secondaryCurrent);
        write(manifest, secondaryManifest);
        write(ldb, bad);
        try {
            ChineseArchive.decryptWorldInPlace(world);
            fail("secondary directory must be rejected");
        } catch (ChineseArchive.UnsupportedEncryptionException expected) {
            assertArrayEquals("rejected directory remains intact", bad, read(ldb));
        }
    }

    @Test
    public void existingDestinationIsNeverOverwritten() throws IOException {
        File source = writeZip("plain.zip", plainEntries());
        File target = new File(temp.getRoot(), "taken.zip");
        write(target, new byte[]{42});
        try {
            ChineseArchive.encrypt(source, target, null);
            fail("existing destination must be refused");
        } catch (IOException expected) {
            assertArrayEquals(new byte[]{42}, read(target));
        }
    }

    private void assertFailsWithoutOutput(File source, File target, String key, boolean encrypt) throws IOException {
        try {
            if (encrypt) {
                ChineseArchive.encrypt(source, target, key);
            } else {
                ChineseArchive.decrypt(source, target, key);
            }
            fail("unsafe transform must fail");
        } catch (IOException expected) {
            assertFalse(target.exists());
        }
    }

    private File writeZip(String name, Map<String, byte[]> values) throws IOException {
        File result = new File(temp.getRoot(), name);
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(result))) {
            for (Map.Entry<String, byte[]> entry : values.entrySet()) {
                out.putNextEntry(new ZipEntry(entry.getKey()));
                out.write(entry.getValue());
                out.closeEntry();
            }
        }
        return result;
    }

    private static Map<String, byte[]> plainEntries() {
        Map<String, byte[]> values = new LinkedHashMap<>();
        values.put("level.dat", new byte[]{10, 0, 3, 7});
        values.put("db/CURRENT", "MANIFEST-000123\n".getBytes(StandardCharsets.US_ASCII));
        values.put("db/" + MANIFEST, new byte[]{9, 8, 7, 6, 5});
        values.put("db/000123.ldb", LDB);
        values.put("db/000123.log", new byte[]{4, 5, 6, 7});
        values.put("db/LOCK", new byte[]{1});
        return values;
    }

    private static Map<String, byte[]> entries(File zip) throws IOException {
        Map<String, byte[]> values = new LinkedHashMap<>();
        try (ZipFile file = new ZipFile(zip)) {
            java.util.Enumeration<? extends ZipEntry> e = file.entries();
            while (e.hasMoreElements()) {
                ZipEntry entry = e.nextElement();
                if (entry.isDirectory()) {
                    continue;
                }
                try (InputStream in = file.getInputStream(entry)) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    byte[] buffer = new byte[4096];
                    int read;
                    while ((read = in.read(buffer)) > 0) {
                        out.write(buffer, 0, read);
                    }
                    values.put(entry.getName(), out.toByteArray());
                }
            }
        }
        return values;
    }

    private static byte[] read(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        }
    }

    private static void write(File file, byte[] data) throws IOException {
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(data);
        }
    }

    private static byte[] concat(byte[] left, byte[] right) {
        byte[] result = Arrays.copyOf(left, left.length + right.length);
        System.arraycopy(right, 0, result, left.length, right.length);
        return result;
    }

    private static byte[] encryptPayload(byte[] plain, byte[] key) {
        byte[] result = Arrays.copyOf(plain, plain.length + 4);
        for (int i = result.length - 1; i >= 4; i--) {
            result[i] = (byte) (result[i - 4] ^ key[(i - 4) & 7]);
        }
        result[0] = (byte) 0x80;
        result[1] = 0x1D;
        result[2] = 0x30;
        result[3] = 0x01;
        return result;
    }
}
