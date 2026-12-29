package com.earthterrain.weather.core;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * The weather's file in the world folder (earth_terrain/weather.dat, gzip): a header with the season offset and the centre
 * of the saved area, then both grids. The header can be read alone, before any region is loaded.
 */
public final class WeatherSave {
    private static final int MAGIC = 0x45545756, VERSION = 1, GRIDS_VERSION = 2;

    private WeatherSave() {}

    /** What is needed before the grids can be read. */
    public record Header(int version, double dayOffset, int centreX, int centreZ) {}

    public static void write(Path file, WeatherWorld w, double dayOffset) throws IOException {
        write(file, VERSION, dayOffset, w.background, w::save);
    }

    /** Writes the weather of all players (file version 2: the same header, then each size's count and grids). */
    public static void write(Path file, WeatherGrids w, double dayOffset) throws IOException {
        if (w.backgrounds().isEmpty()) return; // nothing new: keep the file there is
        write(file, GRIDS_VERSION, dayOffset, w.backgrounds().get(0), w::save);
    }

    /**
     * Saves on {@code worker}: first a copy in memory, then the file from the copy. The grids are read only until the returned
     * future is done, so nobody may change them before that; the slow disk part comes after it. {@code grids} may give null (nothing to save).
     */
    public static java.util.concurrent.Future<?> submit(java.util.concurrent.ExecutorService worker, java.util.function.Supplier<WeatherGrids> grids,
                                                        Path file, double dayOffset, java.util.function.Consumer<IOException> problem) {
        byte[][] copy = new byte[1][];
        java.util.concurrent.Future<?> copied = worker.submit(() -> {
            WeatherGrids w = grids.get();
            if (w == null || w.backgrounds().isEmpty()) return;
            java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream(1 << 18);
            try (DataOutputStream out = new DataOutputStream(b)) {
                contents(out, GRIDS_VERSION, dayOffset, w.backgrounds().get(0), w::save);
                copy[0] = b.toByteArray();
            } catch (IOException e) {
                problem.accept(e);
            }
        });
        worker.submit(() -> {
            try {
                writeOffset(file, dayOffset);
                if (copy[0] != null) replace(file, out -> out.write(copy[0]));
            } catch (IOException e) {
                problem.accept(e);
            }
        });
        return copied;
    }

    /** What to start with: whether there are grids to read, the season offset, and what was wrong with the files (or null). */
    public record Start(boolean saved, double dayOffset, String problem) {}

    /**
     * The start of weather.dat. When it is broken or gone, the season offset comes from its own small file beside it
     * (G2.2.4), so the season stays even though the weather starts afresh. Worlds saved before 2026-12-23 have only weather.dat.
     */
    public static Start start(Path file) {
        String problem = null;
        try {
            Header h = header(file);
            if (h != null) return new Start(true, h.dayOffset(), null);
        } catch (IOException e) {
            problem = e.toString();
        }
        try {
            Path own = offsetFile(file);
            if (Files.exists(own)) return new Start(false, readOffset(own), problem);
        } catch (IOException e) {
            problem = (problem == null ? "" : problem + "; ") + e;
        }
        return new Start(false, 0, problem);
    }

    static Path offsetFile(Path file) {
        return file.resolveSibling("season_offset.txt");
    }

    /** Writes the season offset beside {@code file}; it doesn't need any running weather. */
    public static void writeOffset(Path file, double dayOffset) throws IOException {
        Files.createDirectories(file.getParent());
        Path own = offsetFile(file), tmp = own.resolveSibling(own.getFileName() + ".tmp");
        Files.writeString(tmp, "days=" + dayOffset + "\nend\n"); // "end": a file cut short is not taken for another number
        Files.move(tmp, own, StandardCopyOption.REPLACE_EXISTING);
    }

    private static double readOffset(Path own) throws IOException {
        String s = new String(Files.readAllBytes(own), java.nio.charset.StandardCharsets.ISO_8859_1).replace("\r", "").strip();
        try {
            if (!s.startsWith("days=") || !s.endsWith("\nend")) throw new IOException("broken season offset file");
            double off = Double.parseDouble(s.substring(5, s.length() - 4));
            if (!Double.isFinite(off)) throw new IOException("broken season offset file");
            return off;
        } catch (NumberFormatException e) {
            throw new IOException("broken season offset file", e);
        }
    }

    private interface Body {
        void write(DataOutputStream out) throws IOException;
    }

    private static void write(Path file, int version, double dayOffset, AtmosphereGrid b, Body body) throws IOException {
        replace(file, out -> contents(out, version, dayOffset, b, body));
    }

    private static void contents(DataOutputStream out, int version, double dayOffset, AtmosphereGrid b, Body body) throws IOException {
        out.writeInt(MAGIC); out.writeInt(version); out.writeDouble(dayOffset);
        out.writeInt(b.originX + b.n / 2 * b.cs); out.writeInt(b.originZ + b.n / 2 * b.cs);
        body.write(out);
    }

    private static void replace(Path file, Body body) throws IOException {
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(Files.newOutputStream(tmp))))) {
            body.write(out);
        }
        // Replace in one go, so a crash while writing keeps the old file.
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
    }

    /** The header, or null when there is no file. */
    public static Header header(Path file) throws IOException {
        if (!Files.exists(file)) return null;
        try (DataInputStream in = open(file)) {
            return readHeader(in);
        }
    }

    public static WeatherWorld read(Path file, ClimateSource climate, WeatherSettings active, WeatherSettings background,
                                    long seed) throws IOException {
        try (DataInputStream in = open(file)) {
            if (readHeader(in).version() != VERSION) throw new IOException("the file holds the weather of several players");
            return WeatherWorld.load(climate, active, background, seed, in);
        }
    }

    /** Fills {@code into} with the saved grids of either file version; they come back as players turn up on them. */
    public static void read(Path file, WeatherGrids into) throws IOException {
        try (DataInputStream in = open(file)) {
            into.load(in, readHeader(in).version() == GRIDS_VERSION);
        }
    }

    private static DataInputStream open(Path file) throws IOException {
        return new DataInputStream(new BufferedInputStream(new GZIPInputStream(Files.newInputStream(file))));
    }

    private static Header readHeader(DataInputStream in) throws IOException {
        if (in.readInt() != MAGIC) throw new IOException("not a weather file");
        int v = in.readInt();
        if (v != VERSION && v != GRIDS_VERSION) throw new IOException("weather file version " + v + ", want " + GRIDS_VERSION);
        double off = in.readDouble();
        if (!Double.isFinite(off)) throw new IOException("broken season offset");
        return new Header(v, off, in.readInt(), in.readInt());
    }
}
