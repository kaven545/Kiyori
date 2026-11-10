package com.kiyori.buildlogic.reader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.TreeMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;

/** 以独立 Java 包保留上游 Jsoup 解析行为，JsoupXpath 的类型引用随之迁移。 */
public final class RelocateReaderJsoup {
    private static final String ORIGINAL = "org/jsoup/";
    private static final String READER = "io/legado/embedded/jsoup/";
    private static final String JSOUP_SHA256 = "a73a1eb5d02b51490547c46485e30f4f14e68af3624840b57abe8c4580a00b83";
    private static final String XPATH_SHA256 = "9e2b2bcc36363d34440fa260b09ec67b60840306255683e9e3461c471019d9c2";

    private RelocateReaderJsoup() {}

    private static final Remapper REMAPPER = new Remapper(Opcodes.ASM9) {
        @Override
        public String map(String internalName) {
            return internalName.startsWith(ORIGINAL)
                ? READER + internalName.substring(ORIGINAL.length()) : internalName;
        }

        @Override
        public Object mapValue(Object value) {
            if (value instanceof String name && name.matches("org\\.jsoup(?:\\.[A-Za-z_$][\\w$]*)+")) {
                return map(name.replace('.', '/')).replace('/', '.');
            }
            return super.mapValue(value);
        }
    };

    private static void addJar(TreeMap<String, byte[]> output, Path input, String sha256) throws Exception {
        var digest = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(input));
        if (!HexFormat.of().formatHex(digest).equals(sha256)) {
            throw new IOException("Unexpected upstream artifact: " + input.getFileName());
        }
        try (var jar = new JarFile(input.toFile())) {
            for (var entries = jar.entries(); entries.hasMoreElements(); ) {
                var entry = entries.nextElement();
                String name = entry.getName();
                if (entry.isDirectory() || name.equals(JarFile.MANIFEST_NAME) || name.endsWith("module-info.class")) {
                    continue;
                }
                byte[] bytes;
                try (var data = jar.getInputStream(entry)) {
                    bytes = data.readAllBytes();
                }
                if (name.endsWith(".class")) {
                    var writer = new ClassWriter(0);
                    new ClassReader(bytes).accept(new ClassRemapper(writer, REMAPPER), 0);
                    bytes = writer.toByteArray();
                }
                // 保留许可和 Maven 元数据，避免和宿主 JAR 的通用 META-INF/LICENSE 冲突。
                String relocated = name.startsWith("META-INF/")
                    ? "META-INF/legado-md3/" + name.substring("META-INF/".length()) : REMAPPER.map(name);
                if (output.putIfAbsent(relocated, bytes) != null) {
                    throw new IOException("Duplicate relocated artifact entry: " + name);
                }
            }
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 3) {
            throw new IllegalArgumentException("Usage: RelocateReaderJsoup <jsoup.jar> <JsoupXpath.jar> <new.jar>");
        }
        var entries = new TreeMap<String, byte[]>();
        addJar(entries, Path.of(args[0]), JSOUP_SHA256);
        addJar(entries, Path.of(args[1]), XPATH_SHA256);
        try (var output = new JarOutputStream(Files.newOutputStream(Path.of(args[2]), StandardOpenOption.CREATE_NEW))) {
            for (var entry : entries.entrySet()) {
                var member = new JarEntry(entry.getKey());
                member.setTimeLocal(LocalDateTime.of(1980, 1, 1, 0, 0));
                var crc = new CRC32();
                crc.update(entry.getValue());
                member.setMethod(ZipEntry.STORED);
                member.setSize(entry.getValue().length);
                member.setCrc(crc.getValue());
                output.putNextEntry(member);
                output.write(entry.getValue());
                output.closeEntry();
            }
        }
    }
}
