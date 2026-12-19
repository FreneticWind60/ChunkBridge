package com.frenetic.litechunk.sdk;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Mainland-China Bedrock archive protection ({@code 0x80} XOR).
 *
 * <p>This is a clean-room Java port of the key and XOR rules documented by HTMonkeyG's
 * <a href="https://github.com/HTMonkeyG/XOR-MC-Archive-Decrypt">XOR-MC-Archive-Decrypt</a> (MIT).
 * The protected format is the four-byte big-endian magic {@code 80 1D 30 01}, followed by the whole
 * plaintext XORed with an eight-byte repeated key, starting at index zero. The key is either the
 * default ASCII {@code 88329851} or derived from encrypted {@code db/CURRENT} and its MANIFEST name.
 *
 * <p>Only direct entries of a {@code db} folder are touched: {@code CURRENT}, {@code MANIFEST-} plus
 * at least six digits, and {@code} digits followed by {@code .ldb}. This is the same filter as the
 * upstream tool; logs and leveldb locks are deliberately left alone.
 *
 * <p>A {@code 0x90} header uses a different resource-centre cipher for which no offline key or
 * algorithm is published. It is detected and rejected, never XORed as if it were an ordinary save.
 */
public final class ChineseArchive {
    private static final int MAGIC_80 = 0x801D3001;
    private static final int MAGIC_90 = 0x901D3001;
    private static final byte[] MAGIC_80_BYTES = { (byte) 0x80, 0x1D, 0x30, 0x01 };
    private static final byte[] DEFAULT_KEY = "88329851".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] LDB_TAIL = {
            0x57, (byte) 0xFB, (byte) 0x80, (byte) 0x8B, 0x24, 0x75, 0x47, (byte) 0xDB
    };
    private static final Pattern MANIFEST = Pattern.compile("MANIFEST-[0-9]{6,}");
    private static final Pattern LDB = Pattern.compile("[0-9]{6,}\\.ldb");
    private static final int BUFFER = 64 * 1024;

    private ChineseArchive() {
    }

    /** The protection state that matters to a picker or an action sheet. */
    public enum Kind {
        /** An unencrypted archive or extracted world. */
        INTERNATIONAL,
        /** Ordinary mainland-China XOR protection ({@code 0x80}). */
        CHINESE_XOR,
        /** The resource-centre protection ({@code 0x90}); not automatically converted. */
        SECONDARY_UNSUPPORTED,
        /** Plain and protected candidates, or both ciphers, coexist; refuse to guess. */
        MIXED,
        /** A zip or database is malformed or missing its required descriptors. */
        DAMAGED,
        /** Not a zip archive, or no Bedrock database could be found. */
        NOT_BEDROCK_ARCHIVE
    }

    /**
     * Parses a manual key exactly like the upstream hex2buf path: optional {@code 0x}, an odd nibble
     * is padded on the left, and the resulting bytes go through {@link #normalizeKey(byte[])}.
     *
     * @throws IllegalArgumentException when a non-empty key is not hexadecimal
     */
    public static byte[] parseHexKey(String hex) {
        if (hex == null) {
            throw new IllegalArgumentException("需要填写密钥");
        }
        String value = hex.trim();
        if (value.startsWith("0x") || value.startsWith("0X")) {
            value = value.substring(2);
        }
        if (value.isEmpty()) {
            throw new IllegalArgumentException("需要填写密钥");
        }
        if ((value.length() & 1) != 0) {
            value = "0" + value;
        }
        byte[] bytes = new byte[value.length() / 2];
        for (int i = 0; i < bytes.length; i++) {
            int high = Character.digit(value.charAt(i * 2), 16);
            int low = Character.digit(value.charAt(i * 2 + 1), 16);
            if (high < 0 || low < 0) {
                throw new IllegalArgumentException("密钥只能包含十六进制字符");
            }
            bytes[i] = (byte) ((high << 4) | low);
        }
        return normalizeKey(bytes);
    }

    /** Keeps the last eight bytes, right-padding shorter keys with zero, as upstream does. */
    public static byte[] normalizeKey(byte[] key) {
        if (key == null || key.length == 0) {
            throw new IllegalArgumentException("需要填写密钥");
        }
        byte[] result = new byte[8];
        int take = Math.min(8, key.length);
        System.arraycopy(key, key.length - take, result, 0, take);
        return result;
    }

    /** The key used by passive (automatic) encryption. */
    public static byte[] defaultKey() {
        return DEFAULT_KEY.clone();
    }

    /** Inspects the archive headers without unpacking or changing the archive. */
    public static Kind inspect(File archive) {
        if (archive == null || !archive.isFile()) {
            return Kind.NOT_BEDROCK_ARCHIVE;
        }
        ZipFile zip;
        try {
            zip = new ZipFile(archive);
        } catch (ZipException failure) {
            byte[] signature = zipSignature(archive);
            return signature != null && signature.length > 0 ? Kind.DAMAGED : Kind.NOT_BEDROCK_ARCHIVE;
        } catch (IOException failure) {
            return Kind.DAMAGED;
        }
        try {
            Counts counts = new Counts();
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory() || dbPath(entry.getName()) == null) {
                    continue;
                }
                try (InputStream in = zip.getInputStream(entry)) {
                    if (!counts.add(readPrefix(in))) {
                        return Kind.DAMAGED;
                    }
                }
            }
            return counts.kind();
        } catch (IOException failure) {
            return Kind.DAMAGED;
        } finally {
            closeQuietly(zip);
        }
    }

    /** Human-readable stable label for logs and simple clients. */
    public static String label(Kind kind) {
        switch (kind) {
            case CHINESE_XOR:
                return "chinese-xor";
            case SECONDARY_UNSUPPORTED:
                return "secondary-unsupported";
            case MIXED:
                return "mixed";
            case DAMAGED:
                return "damaged";
            case INTERNATIONAL:
                return "international";
            default:
                return "not-bedrock";
        }
    }

    /**
     * Writes a new zip with ordinary mainland-China XOR protection. The source is never modified and an
     * existing target is never overwritten. A non-null {@code hexKey} selects a manual key; {@code null}
     * selects the passive default key.
     */
    public static void encrypt(File source, File target, String hexKey) throws IOException {
        requireDifferent(source, target);
        byte[] key = hexKey == null ? DEFAULT_KEY : parseHexKey(hexKey);
        Kind kind = inspect(source);
        if (kind == Kind.SECONDARY_UNSUPPORTED) {
            throw new UnsupportedEncryptionException("存档使用资源中心二次加密，当前没有可用的离线算法");
        }
        if (kind == Kind.CHINESE_XOR) {
            throw new UnsafeArchiveException("存档已经是中国版普通加密，不能再次加密");
        }
        if (kind == Kind.MIXED) {
            throw new MixedEncryptionException("存档包含部分明文、部分密文，已拒绝自动加密");
        }
        if (kind != Kind.INTERNATIONAL) {
            throw new UnsafeArchiveException("没有找到可加密的 Bedrock 数据库");
        }
        // Do not bless a damaged world by wrapping it in a valid-looking header.
        validatePlainZip(source);
        transformZip(source, target, key, true);
    }

    /**
     * Writes a new zip with ordinary XOR removed. {@code null} or blank {@code hexKey} first tries the passive
     * default key, then derives the key from CURRENT and the MANIFEST file name; a non-empty value uses the
     * supplied manual key. The source is
     * never modified, an existing target is never overwritten, and a target with failed validation is
     * discarded before it becomes visible.
     */
    public static void decrypt(File source, File target, String hexKey) throws IOException {
        requireDifferent(source, target);
        Kind kind = inspect(source);
        if (kind == Kind.SECONDARY_UNSUPPORTED) {
            throw new UnsupportedEncryptionException("存档使用资源中心二次加密，当前没有可用的离线算法");
        }
        if (kind == Kind.MIXED) {
            throw new MixedEncryptionException("存档包含部分明文、部分密文，已拒绝自动解密");
        }
        if (kind == Kind.INTERNATIONAL) {
            throw new UnsafeArchiveException("存档没有普通中国版加密头");
        }
        if (kind != Kind.CHINESE_XOR) {
            throw new UnsafeArchiveException("没有找到可解密的 Bedrock 数据库");
        }
        boolean manual = hexKey != null && !hexKey.trim().isEmpty();
        byte[] key = manual ? parseHexKey(hexKey) : automaticKeyForZip(source);
        transformZip(source, target, key, false);
    }

    /** Passive decryption: use the default key when its .ldb footer check passes, otherwise derive the key. */
    private static byte[] automaticKeyForZip(File archive) throws IOException {
        IOException fallbackFailure = null;
        try {
            if (validateZipLdbWithKey(archive, "db/", DEFAULT_KEY)) {
                return DEFAULT_KEY.clone();
            }
        } catch (IOException failure) {
            fallbackFailure = failure;
        }
        // Real archives can use a nested db/0x... group. Let deriveKeyForZip discover the one group.
        Map<String, DbView> groups = new LinkedHashMap<>();
        try (ZipFile zip = new ZipFile(archive)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (!entry.isDirectory() && dbPath(entry.getName()) != null) {
                    groups.put(dbPath(entry.getName()), null);
                }
            }
        }
        if (groups.size() == 1 && !groups.containsKey("db/")) {
            try {
                if (validateZipLdbWithKey(archive, groups.keySet().iterator().next(), DEFAULT_KEY)) {
                    return DEFAULT_KEY.clone();
                }
            } catch (IOException failure) {
                fallbackFailure = failure;
            }
        }
        try {
            return deriveKeyForZip(archive);
        } catch (IOException failure) {
            if (fallbackFailure != null) {
                failure.addSuppressed(fallbackFailure);
            }
            throw failure;
        }
    }

    /**
     * Decrypts an already-extracted world in place. Plaintext is a no-op. A secondary, mixed or damaged
     * database is rejected. This is used on the SDK's private conversion workspace.
     */
    public static void decryptWorldInPlace(File worldRoot) throws IOException {
        List<DirPlan> plans = new ArrayList<>();
        for (File db : databaseFolders(worldRoot)) {
            Kind kind = inspectDirectory(db);
            if (kind == Kind.SECONDARY_UNSUPPORTED) {
                throw new UnsupportedEncryptionException("存档使用资源中心二次加密，当前没有可用的离线算法");
            }
            if (kind == Kind.MIXED || kind == Kind.DAMAGED) {
                throw new MixedEncryptionException("存档包含部分明文、部分密文，或数据库已损坏");
            }
            if (kind != Kind.CHINESE_XOR) {
                continue;
            }
            byte[] key = deriveKeyForDirectory(db);
            Map<File, byte[]> plain = new LinkedHashMap<>();
            for (File file : candidateFiles(db)) {
                byte[] data = readFile(file);
                if (isMagic(data, MAGIC_90)) {
                    throw new UnsupportedEncryptionException("存档使用资源中心二次加密，当前没有可用的离线算法");
                }
                if (!isMagic(data, MAGIC_80)) {
                    throw new MixedEncryptionException("存档包含未加密的数据库条目，已拒绝自动解密");
                }
                plain.put(file, decryptPayload(data, key));
            }
            validatePlainFiles(plain);
            plans.add(new DirPlan(plain));
        }
        for (DirPlan plan : plans) {
            for (Map.Entry<File, byte[]> item : plan.files.entrySet()) {
                writeAtomic(item.getKey(), item.getValue());
            }
        }
    }

    /**
     * Encrypts an already-extracted, plaintext Bedrock world in place with the passive key. Called after
     * the conversion engine finishes and before the output zip is written. Refuses a mixed/already
     * encrypted database; validates every planned folder before changing any file.
     */
    public static void encryptWorldInPlace(File worldRoot) throws IOException {
        List<File> folders = databaseFolders(worldRoot);
        if (folders.isEmpty()) {
            throw new IOException("转换结果没有可加密的 Bedrock 数据库");
        }
        List<DirPlan> plans = new ArrayList<>();
        for (File db : folders) {
            Kind kind = inspectDirectory(db);
            if (kind == Kind.SECONDARY_UNSUPPORTED) {
                throw new UnsupportedEncryptionException("存档使用资源中心二次加密，当前没有可用的离线算法");
            }
            if (kind == Kind.CHINESE_XOR) {
                throw new MixedEncryptionException("转换结果已经加密，不能再次加密");
            }
            if (kind == Kind.MIXED || kind == Kind.DAMAGED) {
                throw new MixedEncryptionException("转换结果包含部分明文、部分密文，或数据库已损坏");
            }
            if (kind != Kind.INTERNATIONAL) {
                throw new IOException("转换结果没有可加密的 Bedrock 数据库");
            }
            validatePlainDirectory(db);
            Map<File, byte[]> encrypted = new LinkedHashMap<>();
            for (File file : candidateFiles(db)) {
                encrypted.put(file, encryptPayload(readFile(file), DEFAULT_KEY));
            }
            plans.add(new DirPlan(encrypted));
        }
        for (DirPlan plan : plans) {
            for (Map.Entry<File, byte[]> item : plan.files.entrySet()) {
                writeAtomic(item.getKey(), item.getValue());
            }
        }
    }

    /**
     * Derives the automatic key from an encrypted CURRENT body and a MANIFEST file name, applying the
     * upstream periodicity check. Secondary encryption is rejected before derivation.
     */
    public static byte[] deriveKey(byte[] current, String manifestFileName) throws IOException {
        if (current == null || current.length < 12) {
            throw new IOException("db/CURRENT 缺失或过短");
        }
        if (isMagic(current, MAGIC_90)) {
            throw new UnsupportedEncryptionException("存档使用资源中心二次加密，当前没有可用的离线算法");
        }
        if (!isMagic(current, MAGIC_80)) {
            throw new IOException("db/CURRENT 不是普通中国版加密文件");
        }
        byte[] plain = (manifestFileName + "\n").getBytes(StandardCharsets.US_ASCII);
        if (current.length - 4 != plain.length) {
            throw new IOException("db/CURRENT 与 MANIFEST 文件名长度不匹配，无法推导密钥");
        }
        byte[] raw = new byte[plain.length];
        for (int i = 0; i < raw.length; i++) {
            raw[i] = (byte) (current[i + 4] ^ plain[i]);
        }
        if (raw.length < 8) {
            throw new IOException("db/CURRENT 过短，无法推导八字节密钥");
        }
        for (int i = 8; i < raw.length; i++) {
            if (raw[i] != raw[i & 7]) {
                throw new IOException("推导结果不是八字节循环密钥，可能不是普通中国版存档");
            }
        }
        return Arrays.copyOf(raw, 8);
    }

    /** The upstream validation rule for plaintext LEVELDB .ldb files. */
    public static boolean isValidLdbFile(byte[] data) {
        if (data == null || data.length < LDB_TAIL.length) {
            return false;
        }
        for (int i = 0; i < LDB_TAIL.length; i++) {
            if (data[data.length - LDB_TAIL.length + i] != LDB_TAIL[i]) {
                return false;
            }
        }
        return true;
    }

    /** A secondary (0x90) archive; distinct from an ordinary readable XOR save. */
    public static final class UnsupportedEncryptionException extends IOException {
        public UnsupportedEncryptionException(String message) {
            super(message);
        }
    }

    /** Plaintext and ciphertext coexist, or an already transformed database would be transformed again. */
    public static final class MixedEncryptionException extends IOException {
        public MixedEncryptionException(String message) {
            super(message);
        }
    }

    /** An action is not safe for this archive, for example encrypting ciphertext or wrapping bad chunks. */
    public static final class UnsafeArchiveException extends IOException {
        public UnsafeArchiveException(String message) {
            super(message);
        }
    }

    // ------------------------------------------------------------------------------------------------
    // Zip transformation
    // ------------------------------------------------------------------------------------------------

    private static void transformZip(File source, File target, byte[] key, boolean encrypt) throws IOException {
        File parent = target.getAbsoluteFile().getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("无法创建输出目录");
        }
        File part = new File(parent, target.getName() + ".part-" + System.nanoTime());
        boolean moved = false;
        try {
            try (ZipFile zip = new ZipFile(source);
                 ZipOutputStream out = new ZipOutputStream(new FileOutputStream(part))) {
                Enumeration<? extends ZipEntry> entries = zip.entries();
                byte[] buffer = new byte[BUFFER];
                while (entries.hasMoreElements()) {
                    ZipEntry original = entries.nextElement();
                    boolean changed = !original.isDirectory() && dbPath(original.getName()) != null;
                    byte[] replacement = null;
                    ZipEntry copy = new ZipEntry(original.getName());
                    copy.setTime(original.getTime());
                    if (original.getComment() != null) {
                        copy.setComment(original.getComment());
                    }
                    if (!changed) {
                        if (original.getExtra() != null) {
                            copy.setExtra(original.getExtra());
                        }
                        if (copy.getMethod() == ZipEntry.STORED && original.getSize() >= 0) {
                            copy.setSize(original.getSize());
                            copy.setCompressedSize(original.getCompressedSize());
                            copy.setCrc(original.getCrc());
                        }
                    } else {
                        byte[] data = readAll(zip.getInputStream(original));
                        if (encrypt) {
                            if (isMagic(data, MAGIC_80) || isMagic(data, MAGIC_90)) {
                                throw new UnsafeArchiveException("存档已经加密，不能再次加密");
                            }
                            data = encryptPayload(data, key);
                        } else {
                            if (isMagic(data, MAGIC_90)) {
                                throw new UnsupportedEncryptionException("存档使用资源中心二次加密，当前没有可用的离线算法");
                            }
                            if (!isMagic(data, MAGIC_80)) {
                                throw new MixedEncryptionException("存档包含未加密的数据库条目，已拒绝自动解密");
                            }
                            data = decryptPayload(data, key);
                        }
                        // Keep LevelDB tables stored, matching WorldPacker: Bedrock reads them with mmap
                        // and rewrites a deflated table after opening it.
                        if (dataName(original.getName()).endsWith(".ldb")) {
                            CRC32 crc = new CRC32();
                            crc.update(data);
                            copy.setMethod(ZipEntry.STORED);
                            copy.setSize(data.length);
                            copy.setCompressedSize(data.length);
                            copy.setCrc(crc.getValue());
                        } else {
                            copy.setMethod(ZipEntry.DEFLATED);
                        }
                        replacement = data;
                    }
                    out.putNextEntry(copy);
                    if (original.isDirectory()) {
                        // Empty directory entry.
                    } else if (changed) {
                        out.write(replacement);
                    } else {
                        try (InputStream in = zip.getInputStream(original)) {
                            int read;
                            while ((read = in.read(buffer)) > 0) {
                                out.write(buffer, 0, read);
                            }
                        }
                    }
                    out.closeEntry();
                }
            }
            if (encrypt) {
                if (inspect(part) != Kind.CHINESE_XOR) {
                    throw new UnsafeArchiveException("加密结果未通过格式校验");
                }
            } else {
                if (inspect(part) != Kind.INTERNATIONAL) {
                    throw new UnsafeArchiveException("解密结果未通过格式校验");
                }
                validatePlainZip(part);
            }
            try {
                Files.move(part.toPath(), target.toPath());
            } catch (FileAlreadyExistsException failure) {
                throw new UnsafeArchiveException("目标文件已经存在，未覆盖：" + target.getName());
            }
            moved = true;
        } finally {
            if (!moved && part.exists()) {
                //noinspection ResultOfMethodCallIgnored
                part.delete();
            }
        }
    }

    private static void validatePlainZip(File archive) throws IOException {
        Map<String, DbView> views = new LinkedHashMap<>();
        try (ZipFile zip = new ZipFile(archive)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String group = entry.isDirectory() ? null : dbPath(entry.getName());
                if (group == null) {
                    continue;
                }
                byte[] data = readAll(zip.getInputStream(entry));
                if (isMagic(data, MAGIC_80) || isMagic(data, MAGIC_90)) {
                    throw new IOException("数据库条目仍是密文，无法校验");
                }
                DbView view = views.get(group);
                if (view == null) {
                    view = new DbView();
                    views.put(group, view);
                }
                view.add(dataName(entry.getName()), data);
            }
        }
        if (views.isEmpty()) {
            throw new IOException("没有找到 Bedrock 数据库");
        }
        for (DbView view : views.values()) {
            view.validate();
        }
    }

    // ------------------------------------------------------------------------------------------------
    // Directory inspection, key derivation and validation
    // ------------------------------------------------------------------------------------------------

    private static Kind inspectDirectory(File db) {
        Counts counts = new Counts();
        for (File file : candidateFiles(db)) {
            try (InputStream in = new FileInputStream(file)) {
                if (!counts.add(readPrefix(in))) {
                    return Kind.DAMAGED;
                }
            } catch (IOException failure) {
                return Kind.DAMAGED;
            }
        }
        return counts.kind();
    }

    private static byte[] deriveKeyForDirectory(File db) throws IOException {
        byte[] current = readFile(new File(db, "CURRENT"));
        List<String> names = manifestNames(db);
        Set<ByteArray> keys = new LinkedHashSet<>();
        byte[] firstValid = null;
        for (String name : names) {
            try {
                byte[] candidate = deriveKey(current, name);
                if (!keys.add(new ByteArray(candidate))) {
                    continue;
                }
                firstValid = candidate;
                validateLdbWithKey(db, candidate);
                return candidate;
            } catch (IOException ignored) {
                // Try the next MANIFEST; a different current descriptor may use another name.
            }
        }
        if (firstValid == null) {
            throw new IOException("无法从 CURRENT 和 MANIFEST 推导普通中国版密钥");
        }
        throw new IOException("多个 MANIFEST 推导出不同密钥，无法自动判断");
    }

    private static void validateLdbWithKey(File db, byte[] key) throws IOException {
        for (File file : candidateFiles(db)) {
            if (!LDB.matcher(file.getName()).matches()) {
                continue;
            }
            byte[] data = readFile(file);
            if (isMagic(data, MAGIC_90)) {
                throw new UnsupportedEncryptionException("存档使用资源中心二次加密，当前没有可用的离线算法");
            }
            if (!isMagic(data, MAGIC_80)) {
                throw new MixedEncryptionException("存档包含未加密的数据库条目，已拒绝自动解密");
            }
            if (!isValidLdbFile(decryptPayload(data, key))) {
                throw new IOException("推导出的密钥未通过 .ldb 尾部校验");
            }
        }
    }

    private static void validatePlainDirectory(File db) throws IOException {
        Map<String, byte[]> files = new LinkedHashMap<>();
        for (File file : candidateFiles(db)) {
            files.put(file.getName(), readFile(file));
        }
        new DbView(files).validate();
    }

    private static void validatePlainFiles(Map<File, byte[]> files) throws IOException {
        Map<String, byte[]> named = new LinkedHashMap<>();
        for (Map.Entry<File, byte[]> item : files.entrySet()) {
            named.put(item.getKey().getName(), item.getValue());
        }
        new DbView(named).validate();
    }

    private static byte[] deriveKeyForZip(File archive) throws IOException {
        Map<String, DbView> views = new LinkedHashMap<>();
        try (ZipFile zip = new ZipFile(archive)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String group = entry.isDirectory() ? null : dbPath(entry.getName());
                if (group == null) {
                    continue;
                }
                String base = dataName(entry.getName());
                if (!"CURRENT".equals(base) && !MANIFEST.matcher(base).matches()) {
                    continue;
                }
                DbView view = views.get(group);
                if (view == null) {
                    view = new DbView();
                    views.put(group, view);
                }
                view.add(base, readAll(zip.getInputStream(entry)));
            }
        }
        if (views.size() != 1) {
            throw new MixedEncryptionException(views.isEmpty()
                    ? "没有找到 db/CURRENT，无法推导密钥" : "存档包含多个数据库，无法确定唯一的自动密钥");
        }
        DbView view = views.values().iterator().next();
        String groupKey = views.keySet().iterator().next();
        byte[] current = view.files.get("CURRENT");
        if (current == null) {
            throw new IOException("存档没有 db/CURRENT，无法推导密钥");
        }
        for (String name : view.manifestNames) {
            try {
                byte[] candidate = deriveKey(current, name);
                validateZipLdbWithKey(archive, groupKey, candidate);
                return candidate;
            } catch (IOException ignored) {
                // A manifest may belong to a different rotated generation; try the rest.
            }
        }
        throw new IOException("无法从 CURRENT 和 MANIFEST 推导普通中国版密钥");
    }

    private static boolean validateZipLdbWithKey(File archive, String group, byte[] key) throws IOException {
        boolean checked = false;
        try (ZipFile zip = new ZipFile(archive)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory() || !group.equals(dbPath(entry.getName()))
                        || !LDB.matcher(dataName(entry.getName())).matches()) {
                    continue;
                }
                byte[] data = readAll(zip.getInputStream(entry));
                if (!isValidLdbFile(decryptPayload(data, key))) {
                    throw new IOException("推导出的密钥未通过 .ldb 尾部校验");
                }
                checked = true;
            }
        }
        return checked;
    }

    private static final class DbView {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        final List<String> manifestNames = new ArrayList<>();

        DbView() {
        }

        DbView(Map<String, byte[]> values) {
            files.putAll(values);
        }

        void add(String name, byte[] data) {
            files.put(name, data);
            if (MANIFEST.matcher(name).matches()) {
                manifestNames.add(name);
            }
        }

        void validate() throws IOException {
            byte[] current = files.get("CURRENT");
            if (current == null) {
                throw new IOException("数据库缺少 CURRENT");
            }
            String target;
            try {
                target = new String(current, StandardCharsets.US_ASCII).trim();
            } catch (RuntimeException failure) {
                throw new IOException("CURRENT 不是有效的文本", failure);
            }
            if (!MANIFEST.matcher(target).matches()) {
                throw new IOException("CURRENT 没有指向有效的 MANIFEST 文件");
            }
            if (!files.containsKey(target)) {
                throw new IOException("CURRENT 指向的 " + target + " 不存在");
            }
            for (Map.Entry<String, byte[]> entry : files.entrySet()) {
                if (LDB.matcher(entry.getKey()).matches() && !isValidLdbFile(entry.getValue())) {
                    throw new IOException(entry.getKey() + " 未通过 .ldb 尾部校验");
                }
            }
        }
    }

    private static final class Counts {
        int plain;
        int xor80;
        int xor90;
        int unreadable;

        boolean add(byte[] prefix) {
            if (prefix == null || prefix.length < 4) {
                unreadable++;
                return true;
            }
            int magic = readInt(prefix, 0);
            if (magic == MAGIC_80) {
                xor80++;
            } else if (magic == MAGIC_90) {
                xor90++;
            } else {
                plain++;
            }
            return true;
        }

        Kind kind() {
            if (unreadable > 0) {
                return Kind.DAMAGED;
            }
            if (plain > 0 && (xor80 > 0 || xor90 > 0)) {
                return Kind.MIXED;
            }
            if (xor80 > 0 && xor90 > 0) {
                return Kind.MIXED;
            }
            if (xor90 > 0) {
                return Kind.SECONDARY_UNSUPPORTED;
            }
            if (xor80 > 0) {
                return Kind.CHINESE_XOR;
            }
            return plain > 0 ? Kind.INTERNATIONAL : Kind.NOT_BEDROCK_ARCHIVE;
        }
    }

    // ------------------------------------------------------------------------------------------------
    // Names, files and byte helpers
    // ------------------------------------------------------------------------------------------------

    /** Returns the normalized database group for a direct candidate, or null for every other entry. */
    private static String dbPath(String rawName) {
        if (rawName == null) {
            return null;
        }
        String name = rawName.replace('\\', '/');
        if (name.endsWith("/")) {
            return null;
        }
        String lower = name.toLowerCase(java.util.Locale.ROOT);
        int start;
        if (lower.startsWith("db/")) {
            start = 3;
        } else {
            int marker = lower.lastIndexOf("/db/");
            if (marker < 0) {
                return null;
            }
            start = marker + 4;
        }
        String rest = name.substring(start);
        if (rest.indexOf('/') >= 0 || !isCandidate(rest)) {
            return null;
        }
        return name.substring(0, start);
    }

    private static String dataName(String rawName) {
        String name = rawName.replace('\\', '/');
        return name.substring(name.lastIndexOf('/') + 1);
    }

    private static boolean isCandidate(String name) {
        return "CURRENT".equals(name) || MANIFEST.matcher(name).matches() || LDB.matcher(name).matches();
    }

    private static List<File> candidateFiles(File db) {
        List<File> result = new ArrayList<>();
        File[] files = db.listFiles();
        if (files != null) {
            Arrays.sort(files, (left, right) -> left.getName().compareTo(right.getName()));
            for (File file : files) {
                if (file.isFile() && isCandidate(file.getName())) {
                    result.add(file);
                }
            }
        }
        return result;
    }

    private static List<String> manifestNames(File db) {
        List<String> names = new ArrayList<>();
        for (File file : candidateFiles(db)) {
            if (MANIFEST.matcher(file.getName()).matches()) {
                names.add(file.getName());
            }
        }
        return names;
    }

    private static List<File> databaseFolders(File root) {
        List<File> result = new ArrayList<>();
        collectDatabaseFolders(root, result, 0);
        return result;
    }

    private static void collectDatabaseFolders(File folder, List<File> result, int depth) {
        if (depth > 6 || folder == null || !folder.isDirectory()) {
            return;
        }
        if ("db".equalsIgnoreCase(folder.getName()) && new File(folder, "CURRENT").isFile()) {
            result.add(folder);
            return;
        }
        File[] children = folder.listFiles();
        if (children != null) {
            Arrays.sort(children, (left, right) -> left.getName().compareTo(right.getName()));
            for (File child : children) {
                if (child.isDirectory()) {
                    collectDatabaseFolders(child, result, depth + 1);
                }
            }
        }
    }

    private static byte[] readPrefix(InputStream in) throws IOException {
        byte[] prefix = new byte[4];
        int read = 0;
        while (read < prefix.length) {
            int got = in.read(prefix, read, prefix.length - read);
            if (got < 0) {
                break;
            }
            read += got;
        }
        return Arrays.copyOf(prefix, read);
    }

    private static byte[] readAll(InputStream stream) throws IOException {
        try (InputStream in = stream; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[BUFFER];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        }
    }

    private static byte[] readFile(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            return readAll(in);
        }
    }

    private static byte[] zipSignature(File file) {
        try (InputStream in = new FileInputStream(file)) {
            byte[] prefix = readPrefix(in);
            return prefix.length == 0 ? null : prefix;
        } catch (FileNotFoundException failure) {
            return null;
        } catch (IOException failure) {
            return null;
        }
    }

    private static byte[] encryptPayload(byte[] plain, byte[] key) {
        byte[] result = new byte[plain.length + 4];
        System.arraycopy(MAGIC_80_BYTES, 0, result, 0, 4);
        for (int i = 0; i < plain.length; i++) {
            result[i + 4] = (byte) (plain[i] ^ key[i & 7]);
        }
        return result;
    }

    private static byte[] decryptPayload(byte[] data, byte[] key) {
        byte[] result = new byte[data.length - 4];
        for (int i = 0; i < result.length; i++) {
            result[i] = (byte) (data[i + 4] ^ key[i & 7]);
        }
        return result;
    }

    private static boolean isMagic(byte[] data, int magic) {
        return data != null && data.length >= 4 && readInt(data, 0) == magic;
    }

    private static int readInt(byte[] data, int offset) {
        return ((data[offset] & 0xFF) << 24) | ((data[offset + 1] & 0xFF) << 16)
                | ((data[offset + 2] & 0xFF) << 8) | (data[offset + 3] & 0xFF);
    }

    private static void writeAtomic(File target, byte[] data) throws IOException {
        File parent = target.getAbsoluteFile().getParentFile();
        File part = new File(parent, target.getName() + ".part-" + System.nanoTime());
        try {
            try (FileOutputStream out = new FileOutputStream(part)) {
                out.write(data);
            }
            Files.move(part.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } finally {
            if (part.exists()) {
                //noinspection ResultOfMethodCallIgnored
                part.delete();
            }
        }
    }

    private static void requireDifferent(File source, File target) throws IOException {
        if (source == null || !source.isFile()) {
            throw new IOException("源存档不存在");
        }
        if (target.exists()) {
            throw new IOException("目标文件已经存在，未覆盖：" + target.getName());
        }
        if (source.getCanonicalFile().equals(target.getCanonicalFile())) {
            throw new IOException("源文件和目标文件不能相同");
        }
    }

    private static void closeQuietly(Closeable closeable) {
        try {
            closeable.close();
        } catch (IOException ignored) {
            // Best-effort close.
        }
    }

    private static final class DirPlan {
        final Map<File, byte[]> files;

        DirPlan(Map<File, byte[]> files) {
            this.files = files;
        }
    }

    private static final class ByteArray {
        final byte[] value;

        ByteArray(byte[] value) {
            this.value = value.clone();
        }

        @Override
        public int hashCode() {
            return Arrays.hashCode(value);
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof ByteArray && Arrays.equals(value, ((ByteArray) other).value);
        }
    }
}
