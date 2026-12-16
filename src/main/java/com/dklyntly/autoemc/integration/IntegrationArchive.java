package com.dklyntly.autoemc.integration;

import java.io.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;
import org.objectweb.asm.*;

/** Exact, licensed 8.3.1 code, isolated from companion classes and mod discovery. */
public final class IntegrationArchive extends ClassLoader {
    public static final String RESOURCE = "assets/autoemc/integration/projecteintegration-8.3.1.jar";
    public static final String SHA256 = "e3c3bbfb4cf284aa639a87370cd3b02fdfb20729dae9aaacd9a439382cced951";
    private static final String PREFIX = "com.tagnumelite.projecteintegration.";
    public record Mapper(String className, List<String> requiredMods, boolean custom, int priority) {}
    private final Map<String, byte[]> entries = new TreeMap<>();

    public IntegrationArchive() {
        super(IntegrationArchive.class.getClassLoader());
        try (InputStream stream = getParent().getResourceAsStream(RESOURCE)) {
            if (stream == null) throw new IOException("Missing integration archive");
            byte[] bytes = stream.readAllBytes();
            if (!HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)).equals(SHA256))
                throw new IOException("Integration archive checksum mismatch");
            try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
                for (ZipEntry entry; (entry = zip.getNextEntry()) != null;) {
                    if (!entry.isDirectory()) entries.put(entry.getName(), zip.readAllBytes());
                }
            }
        } catch (Exception e) { throw new IllegalStateException("Cannot open ProjectE Integration 8.3.1", e); }
    }

    public Map<String, byte[]> resources() { return Collections.unmodifiableMap(entries); }

    public List<Mapper> mappers() {
        List<Mapper> result = new ArrayList<>();
        entries.forEach((path, bytes) -> {
            if (!path.startsWith("com/tagnumelite/projecteintegration/addons/") || !path.endsWith(".class")) return;
            new ClassReader(bytes).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
                    boolean custom = descriptor.endsWith("/CustomRecipeMapper;");
                    if (!custom && !descriptor.endsWith("/RecipeTypeMapper;")) return null;
                    List<String> mods = new ArrayList<>(); int[] priority = {0};
                    return new AnnotationVisitor(Opcodes.ASM9) {
                        @Override public void visit(String name, Object value) {
                            if (name.equals("value") || name.equals("requiredMods")) mods.add(value.toString());
                            if (name.equals("priority")) priority[0] = (Integer) value;
                        }
                        @Override public AnnotationVisitor visitArray(String name) {
                            return new AnnotationVisitor(Opcodes.ASM9) {
                                @Override public void visit(String ignored, Object value) { if (name.equals("requiredMods")) mods.add(value.toString()); }
                            };
                        }
                        @Override public void visitEnd() {
                            result.add(new Mapper(path.substring(0, path.length() - 6).replace('/', '.'), List.copyOf(mods), custom, priority[0]));
                        }
                    };
                }
            }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        });
        result.sort(Comparator.comparingInt(Mapper::priority).reversed().thenComparing(Mapper::className));
        return result;
    }

    @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        synchronized (getClassLoadingLock(name)) {
            if (!name.startsWith(PREFIX)) return super.loadClass(name, resolve);
            Class<?> loaded = findLoadedClass(name);
            if (loaded == null) {
                byte[] bytes = entries.get(name.replace('.', '/') + ".class");
                if (bytes == null) throw new ClassNotFoundException(name);
                loaded = defineClass(name, bytes, 0, bytes.length);
            }
            if (resolve) resolveClass(loaded);
            return loaded;
        }
    }
}
