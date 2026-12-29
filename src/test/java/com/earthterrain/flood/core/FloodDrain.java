package com.earthterrain.flood.core;

import com.earthterrain.flood.run.FloodLand;
import com.earthterrain.flood.run.Floods;
import com.earthterrain.gen.chunk.RiverScan;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import javax.imageio.ImageIO;

/**
 * How a river flood goes down after its source ends, where its water stays meanwhile, and what a step costs: a line a minute, and pictures
 * at the end of the source and 5, 10 and 20 minutes later. The ground is kept in build/flood-ground-(seed), so a second run starts at once.
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.flood.core.FloodDrain --args="seed x z strength minutes-of-source minutes-after out.png"
 */
public final class FloodDrain {
    /** Ground from the mod, kept on disk. */
    static final class Kept implements FloodGround {
        final Path dir;
        final FloodLand land;
        final Map<Long, float[][]> tiles = new TreeMap<>();

        Kept(long seed) {
            dir = Path.of("build/flood-ground-" + seed);
            land = FloodLand.of(new RiverScan.Source(seed, Path.of("build/scan-regions-" + seed)), (a, b, c, d) -> CompletableFuture.completedFuture(null));
        }

        /** Height, held level, river depth. */
        float[][] tile(int tx, int tz) {
            return tiles.computeIfAbsent(FloodSim.key(tx, tz), k -> {
                Path f = dir.resolve(tx + "." + tz);
                float[][] t = new float[3][4096];
                try {
                    if (Files.exists(f)) {
                        var b = ByteBuffer.wrap(Files.readAllBytes(f)).asFloatBuffer();
                        for (float[] v : t) b.get(v);
                        return t;
                    }
                    while (!land.fill(tx, tz, t[0])) Thread.sleep(1);
                    float[] held = land.held(tx, tz), river = land.river(tx, tz);
                    if (held != null) t[1] = held; else java.util.Arrays.fill(t[1], Float.NaN);
                    if (river != null) t[2] = river;
                    ByteBuffer b = ByteBuffer.allocate(3 * 4 * 4096);
                    for (float[] v : t) for (float x : v) b.putFloat(x);
                    Files.createDirectories(dir);
                    Files.write(f, b.array());
                    return t;
                } catch (IOException | InterruptedException e) {
                    throw new IllegalStateException(e);
                }
            });
        }

        @Override
        public boolean fill(int tx, int tz, float[] out) {
            System.arraycopy(tile(tx, tz)[0], 0, out, 0, 4096);
            return true;
        }

        @Override
        public float[] held(int tx, int tz) {
            float[] h = tile(tx, tz)[1];
            for (float v : h) if (!Float.isNaN(v)) return h;
            return null;
        }

        @Override
        public float[] river(int tx, int tz) {
            if (System.getProperty("norivers") != null) return null;
            float[] r = tile(tx, tz)[2];
            for (float v : r) if (v > 0) return r;
            return null;
        }

        /** The source at the nearest river, kept as well. */
        FloodSource source(int x, int z, double strength) throws IOException {
            Path f = dir.resolve("river " + x + " " + z);
            if (!Files.exists(f)) {
                FloodLand.River r = land.nearestRiver(x, z).join();
                Files.createDirectories(dir);
                try (DataOutputStream out = new DataOutputStream(Files.newOutputStream(f))) {
                    out.writeDouble(r.carries());
                    r.source(1, 1e5).write(out);
                }
            }
            try (DataInputStream in = new DataInputStream(Files.newInputStream(f))) {
                double carries = in.readDouble();
                in.readDouble(); // most
                in.readDouble(); // age
                int[] cx = new int[in.readInt()], cz = new int[cx.length];
                for (int i = 0; i < cx.length; i++) { cx[i] = in.readInt(); cz[i] = in.readInt(); }
                System.out.printf("river at cell %d %d carries %.0f%n", cx[cx.length / 2], cz[cx.length / 2], carries);
                return new FloodSource(cx, cz, Math.min(Floods.MOST, strength * carries));
            }
        }
    }

    public static void main(String[] a) throws Exception {
        Kept ground = new Kept(Long.parseLong(a[0]));
        Flood f = new Flood(ground);
        f.add(ground.source(Integer.parseInt(a[1]), Integer.parseInt(a[2]), Double.parseDouble(a[3])));
        int on = (int) (Double.parseDouble(a[4]) * 240), all = on + (int) (Double.parseDouble(a[5]) * 240);
        List<FloodShot> shots = new ArrayList<>();
        List<String> names = new ArrayList<>();
        FloodShot last = null;
        double ms = 0, worst = 0, copy = 0;
        int parts = 0, n = 0;
        System.out.println("min | in | water | gone || on the river | on land <0.1, <0.3, <1, deeper | wet land blocks² | tiles, moving | ms (worst), parts, ms per tile and part, copy | wet cells of moving | moving tiles by parts needed 1,2,3,4,more");
        for (int i = 0; i <= all; i++) {
            if (i == on) f.endSources();
            for (int m : new int[] {0, 5, 10, 20}) if (i == on + m * 240) {
                shots.add(last = f.sim.shot(last));
                names.add(m == 0 ? "source ends" : m + " min later");
            }
            if (i % 240 == 0) {
                double river = 0, wet = 0;
                double[] land = new double[4];
                int awake = 0, wetAwake = 0;
                int[] need = new int[5];
                for (FloodTile t : f.sim.tiles.values()) {
                    float[][] g = ground.tile(t.tx, t.tz);
                    if (t.awake()) {
                        awake++;
                        need[(int) Math.min(4, Math.ceil(0.25 * t.need / 2) - (t.need > 0 ? 1 : 0))]++;
                    }
                    for (int k = 0; k < 4096; k++) {
                        double d = t.water[k] * FloodSim.UNIT;
                        if (d > 0 && t.awake()) wetAwake++;
                        if (d == 0) continue;
                        if (g[2][k] > 0) { river += 4 * d; continue; }
                        land[d < 0.1 ? 0 : d < 0.3 ? 1 : d < 1 ? 2 : 3] += 4 * d;
                        if (d > 0.03) wet += 4;
                    }
                }
                System.out.printf("%5.1f | %.0f | %.0f | %.0f || %.0f | %.0f %.0f %.0f %.0f | %.0f | %d %d | %.1f (%.1f) %.2f %.3f %.2f | %.2f | %s%n", i / 240.0, f.sim.added(), f.sim.volume(), f.sim.removed(),
                        river, land[0], land[1], land[2], land[3], wet, f.sim.tileCount(), awake, ms / Math.max(1, n), worst, (double) parts / Math.max(1, n), ms / Math.max(1, parts) / Math.max(1, awake), copy / Math.max(1, n),
                        wetAwake / 4096.0 / Math.max(1, awake), java.util.Arrays.toString(need));
                ms = worst = copy = 0;
                parts = n = 0;
            }
            for (var t : f.sim.tiles.values()) if (t.now != null) for (int d = 0; d < 9; d++) ground.tile(t.tx + d % 3 - 1, t.tz + d / 3 - 1); // not in the time
            long t0 = System.nanoTime();
            parts += f.advance();
            long t1 = System.nanoTime();
            last = f.sim.shot(last);
            copy += (System.nanoTime() - t1) / 1e6;
            ms += (t1 - t0) / 1e6;
            worst = Math.max(worst, (t1 - t0) / 1e6);
            n++;
        }
        draw(ground, shots, names, new File(a[6]));
        System.exit(0);
    }

    private static final int[] DEPTHS = {0xffe08a, 0xffa94d, 0xf0653a, 0xc22f55, 0x7a1f6b};
    private static final double[] UPTO = {0.5, 1, 2, 4, 1e9};

    /** The same cut from all shots, half a pixel a cell when it is large. */
    private static void draw(Kept ground, List<FloodShot> shots, List<String> names, File out) throws IOException {
        int x0 = 1 << 30, z0 = 1 << 30, x1 = -(1 << 30), z1 = -(1 << 30);
        for (FloodShot s : shots) for (var e : s.tiles.entrySet()) if (e.getValue().wet() != 0) {
            int tx = (int) (e.getKey() >> 32), tz = (int) (long) e.getKey();
            x0 = Math.min(x0, tx); z0 = Math.min(z0, tz); x1 = Math.max(x1, tx + 1); z1 = Math.max(z1, tz + 1);
        }
        int w = (x1 - x0) * 64, h = (z1 - z0) * 64, step = Math.max(1, (Math.max(w, h) + 899) / 900), pw = w / step, ph = h / step;
        System.out.printf("picture: blocks %d %d to %d %d%n", x0 * 128, z0 * 128, x1 * 128, z1 * 128);
        BufferedImage im = new BufferedImage(2 * pw + 4, 2 * ph + 4, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = im.createGraphics();
        for (int s = 0; s < shots.size(); s++) {
            int ox = s % 2 * (pw + 4), oz = s / 2 * (ph + 4);
            for (int j = 0; j < ph; j++) for (int i = 0; i < pw; i++) {
                int cx = x0 * 64 + i * step, cz = z0 * 64 + j * step;
                float[][] t = ground.tile(Math.floorDiv(cx, 64), Math.floorDiv(cz, 64));
                int k = Math.floorMod(cz, 64) * 64 + Math.floorMod(cx, 64), e = k % 64 == 63 ? k - 1 : k;
                boolean river = t[2][k] > 0, sea = !Float.isNaN(t[1][k]);
                double d = shots.get(s).depth(2 * cx, 2 * cz), l = Math.max(0.5, Math.min(1.25, 1 + 0.15 * (t[0][e] - t[0][e + 1])));
                int rgb = river || sea ? 0x4a86c8 : 0xa9b89a;
                if (river || sea) l = 1;
                if (d > 0.05 && !sea) {
                    int b = 0;
                    while (d > UPTO[b]) b++;
                    rgb = DEPTHS[b];
                    l = river ? 0.85 : 1;
                }
                int r = 0;
                for (int sh = 16; sh >= 0; sh -= 8) r = r << 8 | (int) Math.min(255, (rgb >> sh & 255) * l);
                im.setRGB(ox + i, oz + j, r);
            }
            g.setColor(new Color(0, 0, 0, 170));
            g.fillRect(ox, oz, 330, 34);
            g.setColor(Color.WHITE);
            g.drawString(names.get(s) + String.format(", %.0f blocks\u00b3", volume(shots.get(s))), ox + 6, oz + 13);
            String[] key = {"to 0.5", "1", "2", "4", "deeper"};
            for (int b = 0; b < 5; b++) {
                g.setColor(new Color(DEPTHS[b]));
                g.fillRect(ox + 6 + b * 62, oz + 20, 10, 10);
                g.setColor(Color.WHITE);
                g.drawString(key[b], ox + 19 + b * 62, oz + 30);
            }
        }
        out.getAbsoluteFile().getParentFile().mkdirs();
        ImageIO.write(im, "png", out);
    }

    private static double volume(FloodShot s) {
        double v = 0;
        for (var t : s.tiles.values()) for (int w : t.water()) v += 4 * w * FloodSim.UNIT;
        return v;
    }
}
