package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.Simplex;
import com.earthterrain.gen.core.Volcanoes.Volcano;
import com.earthterrain.volcano.core.MudFlow;
import com.earthterrain.volcano.core.PyroFlow;
import com.earthterrain.volcano.run.Beds;
import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * The mudflow that rain makes of the ash of a pyroclastic flow, over real heights (volcanoes, P4): how much, how far, how fast, what it costs; and for
 * {@link SlopeView} "mud" the ground before and after it.
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.gen.chunk.MudView --args="seed x,z flow-seed [mm of rain]"
 */
public final class MudView {
    final PyroFlow flow;
    final MudFlow.Ash ash;
    final MudFlow mud;
    long lands;

    MudView(ColumnSampler cs, double x, double z, long seed, double mm) {
        Volcano v = cs.rm.noise().volcanoes.in(x - 1500, z - 1500, x + 1500, z + 1500).stream().filter(PyroFlow::can)
                .min(java.util.Comparator.comparingDouble(o -> Math.hypot(o.x() - x, o.z() - z))).orElseThrow();
        Long2FloatOpenHashMap y = new Long2FloatOpenHashMap();
        y.defaultReturnValue(Float.NaN);
        LongOpenHashSet wet = new LongOpenHashSet();
        ColumnSampler.Column c = new ColumnSampler.Column();
        MudFlow.Land land = new MudFlow.Land() {
            @Override
            public float height(int i, int j) {
                long k = PyroFlow.key(i, j);
                float h = y.get(k);
                if (!Float.isNaN(h)) return h;
                long t = System.nanoTime();
                cs.sample(i * 4 + 2, j * 4 + 2, c);
                lands += System.nanoTime() - t;
                if (c.waterTop > c.surfaceY) wet.add(k);
                y.put(k, h = Math.max(c.surfaceY, c.waterTop));
                return h;
            }

            @Override
            public boolean wet(int i, int j) {
                return wet.contains(PyroFlow.key(i, j));
            }
        };
        flow = new PyroFlow(v, seed, land);
        while (flow.step(1 << 20)) { }
        lands = 0;
        long t = System.nanoTime();
        ash = MudFlow.ash(flow);
        double needs = MudFlow.needs(ash, 1);
        mud = MudFlow.of(ash, MudFlow.volume(ash, 0, mm, needs), land);
        double ms = (System.nanoTime() - t) / 1e6;
        int cells = 0, fast = 0;
        double left = 0, far = 0;
        int[] leaves = new int[3];
        for (long k : mud.chunks().keySet()) for (int n = 0; n < 16; n++) {
            MudFlow.Chunk h = mud.chunks().get(k);
            if (h.from[n] < 0) continue;
            cells++;
            leaves[h.leaves[n]]++;
            left += 16 * h.leaves[n];
            fast = Math.max(fast, h.speed[n]);
            far = Math.max(far, Math.hypot(((int) k << 4) - v.x(), ((int) (k >> 32) << 4) - v.z()));
        }
        double pyro = 0;
        for (long k : flow.chunks().keySet()) pyro = Math.max(pyro, Math.hypot(((int) k << 4) - v.x(), ((int) (k >> 32) << 4) - v.z()));
        System.out.printf(Locale.ROOT, "volcano %.0f %.0f: %,.0f blocks of ash on %d steep cells (mean slope %.2f), %d sources, needs %.1f mm; mudflow of %,.0f blocks, longest way %.0f, %d cells (%s), leaves %,.0f, %d s, fastest %d; ends %.0f from the crater, the hot flow %.0f; %.0f ms, land %.0f%n",
                v.x(), v.z(), ash.ash(), ash.cells(), ash.steep(), ash.sources().size(), needs, mud.volume(), mud.length(), cells, java.util.Arrays.toString(leaves), left, mud.over() / 4, fast, far, pyro, ms, lands / 1e6);
    }

    /** Ash on the ground; {@code when} 1: and the mud where it stands highest, 2: and what it leaves, streams filled as in the game. Colours as {@link SlopeView} draws them. */
    void paint(ColumnSampler cs, ColumnSampler.Column[] col, int[][] face, int n, int x0, int z0, int when) {
        Beds beds = new Beds(cs, k -> true);
        for (int z = 0; z < n; z++) for (int x = 0; x < n; x++) {
            ColumnSampler.Column c = col[z * n + x];
            int[] f = face[z * n + x];
            int bx = x0 + x, bz = z0 + z, cell = (bz >> 2 & 3) * 4 + (bx >> 2 & 3);
            long k = PyroFlow.key(bx >> 4, bz >> 4);
            PyroFlow.Chunk p = flow.chunks().get(k);
            boolean water = c.waterTop > c.surfaceY;
            if (p != null && p.from[cell] >= 0 && !water) f[0] = new int[]{0x8d8b88, 0x7c7a78, 0x6f6d6b, 0x646260}[p.ash(cell) - 1];
            MudFlow.Chunk m = mud.chunks().get(k);
            if (when == 0 || m == null || m.from[cell] < 0) continue;
            int ground = Math.max(c.surfaceY, c.waterTop);
            if (ground >= m.top[cell]) continue;
            boolean filled = water && beds.plan(bx >> 4, bz >> 4).flowFills((bz & 15) << 4 | bx & 15, 60);
            if (when == 2 && water && !filled) continue;
            int up = (when == 1 ? m.top[cell] : Math.min(m.top[cell], ground + m.leaves[cell])) - c.surfaceY;
            c.waterTop = Integer.MIN_VALUE;
            if (up > 0) {
                System.arraycopy(f, 0, f, Math.min(up, f.length), Math.max(0, f.length - up));
                c.surfaceY += up;
            }
            for (int d = 0; d < Math.min(f.length, Math.max(1, up)); d++) {
                double r = Simplex.hash01(0x4D5544L + c.surfaceY - d, bx, bz);
                f[d] = r < 0.55 ? 0x4a4340 : r < 0.7 ? 0x7d5f48 : r < 0.87 ? 0x6e5236 : 0x807b78;
            }
        }
    }

    public static void main(String[] a) {
        long seed = Long.parseLong(a[0]);
        ColumnSampler cs = new ColumnSampler(new RiverScan.Source(seed, Path.of("build/scan-regions-" + seed)));
        String[] p = a[1].split(",");
        MudView v = new MudView(cs, Double.parseDouble(p[0]), Double.parseDouble(p[1]), Long.parseLong(a[2]), a.length > 3 ? Double.parseDouble(a[3]) : 12);
        List<MudFlow.Place> all = v.mud.places();
        for (int k = 0; k < all.size(); k += Math.max(1, all.size() / 25)) System.out.println(all.get(k));
    }
}
