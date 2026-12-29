package com.earthterrain.slide.run;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/** The saved file: slopes that are gone, the water in the ground and the slides on their way. Packed; written beside the old one and then put in its place. */
final class SlideFile {
    private SlideFile() {}

    private static final int MAGIC = 0x45524C53;

    /** Reads the slides on their way. */
    interface Jobs {
        void read(DataInputStream in) throws IOException;
    }

    static void write(Path file, int version, SlideWatch watch, byte[] jobs) throws IOException {
        Files.createDirectories(file.getParent());
        Path part = file.resolveSibling(file.getFileName() + ".part");
        Deflater fast = new Deflater(Deflater.BEST_SPEED);
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new DeflaterOutputStream(Files.newOutputStream(part), fast)))) {
            out.writeInt(MAGIC);
            out.writeInt(version);
            long[] gone = watch.slides.gone();
            out.writeInt(gone.length);
            for (long c : gone) out.writeLong(c);
            watch.water.write(out);
            out.write(jobs);
        } finally {
            fast.end();
        }
        Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
    }

    static void read(Path file, int version, SlideWatch watch, Jobs jobs) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new InflaterInputStream(Files.newInputStream(file))))) {
            if (in.readInt() != MAGIC) throw new IOException("not a landslide file");
            int v = in.readInt();
            if (v != version) throw new IOException("version " + v);
            int n = in.readInt();
            if (n < 0 || n > 10_000_000) throw new IOException(n + " slopes gone");
            List<Long> gone = new ArrayList<>();
            for (int i = 0; i < n; i++) gone.add(in.readLong());
            watch.slides.restore(gone);
            watch.water.read(in);
            jobs.read(in);
        }
    }
}
