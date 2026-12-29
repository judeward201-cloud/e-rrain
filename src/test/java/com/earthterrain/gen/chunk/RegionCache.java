package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.GenSettings;
import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.gen.core.RegionPipeline;
import com.earthterrain.gen.region.RegionStore;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.TreeMap;

/**
 * Names the folder a tool's region files go to, so a run never reads regions made by other code or other flags (G5.4.6).
 * The name holds the generator version, a hash of the compiled gen.core and gen.region classes that are running, and a hash
 * of every static setting in gen.core that a flag or test can change. Chunk filling (gen.chunk) is left out: it only reads regions.
 */
final class RegionCache {
    /** Folders kept per seed; older ones go once nothing used them for {@link #KEEP_HOURS}. */
    static final int KEEP = 4, KEEP_HOURS = 6;
    private static String code;

    private RegionCache() {}

    static String tag() {
        return "v" + RegionStore.GENERATOR_VERSION + "-" + code() + "-" + hash(settings().toString().getBytes());
    }

    /** Hash of all code that makes the columns: regions, chunk filling and caves, and the tests' own scanner classes given. */
    static String columnCode(Class<?>... scanners) {
        List<Path> dirs = new ArrayList<>(List.of(classes("core"), classes("region"), classes("chunk"), classes("underground")));
        String all = codeHash(dirs.toArray(Path[]::new));
        for (Class<?> c : scanners) {
            try (var s = c.getResourceAsStream(c.getName().substring(c.getPackageName().length() + 1) + ".class")) {
                all += hash(s.readAllBytes());
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }
        return hash(all.getBytes());
    }

    /** Hash of {@link #switches}. */
    static String switchHash() {
        return hash(switches().getBytes());
    }

    /** Folder for this run under {@code dir}, marked as used; clears out folders of old code. */
    static Path folder(Path dir) {
        Path d = dir.resolve(tag());
        try {
            Files.createDirectories(d);
            Files.setLastModifiedTime(d, FileTime.fromMillis(System.currentTimeMillis()));
            prune(dir);
        } catch (IOException e) {
            // another run is clearing up too
        }
        return d;
    }

    /** Saves through a folder of this process: two runs may make the same region at the same time. */
    static void save(RegionStore store, RegionMaps m, long seed, GenSettings settings) throws IOException {
        Path to = store.file(m.rx, m.rz), own = to.resolveSibling("tmp-" + ProcessHandle.current().pid());
        RegionStore tmp = new RegionStore(own, seed, settings);
        tmp.save(m);
        Files.move(tmp.file(m.rx, m.rz), to, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        own.toFile().delete(); // stays while another thread of this run saves
    }

    private static synchronized String code() {
        if (code == null) code = codeHash(classes("core"), classes("region"));
        return code;
    }

    /** Hash of all class files in the folders, names and bytes. */
    static String codeHash(Path... dirs) {
        TreeMap<String, byte[]> files = new TreeMap<>();
        try {
            for (Path d : dirs) for (Path f : list(d)) if (f.toString().endsWith(".class")) files.put(d.getFileName() + "/" + f.getFileName(), Files.readAllBytes(f));
            if (files.isEmpty()) throw new IllegalStateException("no classes in " + Arrays.toString(dirs));
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            for (var e : files.entrySet()) {
                md.update(e.getKey().getBytes());
                md.update(e.getValue());
            }
            return HexFormat.of().formatHex(md.digest(), 0, 5);
        } catch (IOException | java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Every changeable static number and switch of gen.core, "Class.field" to value. */
    static TreeMap<String, String> settings() {
        return settings("core");
    }

    /** {@link #settings} and those of chunk filling and caves: what a shared source of the tests goes by. */
    static String switches() {
        return settings() + " " + settings("chunk") + " " + settings("underground");
    }

    private static TreeMap<String, String> settings(String pkg) {
        TreeMap<String, String> out = new TreeMap<>();
        String name = RegionPipeline.class.getPackageName().replaceAll("core$", pkg) + ".";
        try {
            for (Path f : list(classes(pkg))) {
                String n = f.getFileName().toString();
                if (!n.endsWith(".class")) continue;
                // Not started: some need the game, and none of those has a switch.
                Class<?> c = Class.forName(name + n.substring(0, n.length() - 6), false, RegionCache.class.getClassLoader());
                for (Field v : c.getDeclaredFields()) {
                    if (!Modifier.isStatic(v.getModifiers()) || Modifier.isFinal(v.getModifiers()) || !v.getType().isPrimitive()) continue;
                    v.setAccessible(true);
                    out.put(n.substring(0, n.length() - 6) + "." + v.getName(), String.valueOf(v.get(null)));
                }
            }
        } catch (ReflectiveOperationException | IOException e) {
            throw new IllegalStateException(e);
        }
        return out;
    }

    private static Path classes(String pkg) {
        try {
            Path core = Path.of(RegionPipeline.class.getResource("RegionPipeline.class").toURI()).getParent();
            return core.resolveSibling(pkg);
        } catch (java.net.URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    static void prune(Path dir) throws IOException {
        List<Path> old = new ArrayList<>();
        for (Path p : list(dir)) if (Files.isDirectory(p) && p.getFileName().toString().matches("v\\d+-.*")) old.add(p);
        old.sort(Comparator.comparing((Path p) -> p.toFile().lastModified()).reversed());
        long limit = System.currentTimeMillis() - KEEP_HOURS * 3_600_000L;
        for (Path p : old.subList(Math.min(KEEP, old.size()), old.size())) {
            if (p.toFile().lastModified() > limit) continue;
            try (var all = Files.walk(p)) {
                for (Path f : all.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(f);
            }
        }
    }

    private static List<Path> list(Path d) throws IOException {
        try (var s = Files.list(d)) {
            return s.toList();
        }
    }

    private static String hash(byte[] b) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(b), 0, 4);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
