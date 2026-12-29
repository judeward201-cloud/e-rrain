package com.earthterrain.gen.core;

/** Diagnostic: the height of map cells after each stage of {@link RegionPipeline}. Args: seed x,z ... (blocks). */
public final class CellStages {
    public static void main(String[] a) {
        GenSettings s = GenSettings.DEFAULT;
        WorldNoise wn = new WorldNoise(Long.parseLong(a[0]), s);
        for (int q = 1; q < a.length; q++) {
            String[] p = a[q].split(",");
            int x = Integer.parseInt(p[0]), z = Integer.parseInt(p[1]), size = s.cellsPerRegion() * s.cellSize();
            RegionMaps m = new RegionMaps(Math.floorDiv(x, size), Math.floorDiv(z, size), s.cellsPerRegion(), s.marginCells(), s.cellSize());
            int c = m.index(Math.floorDiv(x, s.cellSize()), Math.floorDiv(z, s.cellSize()));
            System.out.printf("seed %s (%d,%d) heightAt %.2f%n", a[0], x, z, Terrain.heightAt(wn, s, (Math.floorDiv(x, s.cellSize()) + 0.5) * s.cellSize(), (Math.floorDiv(z, s.cellSize()) + 0.5) * s.cellSize(), 0));
            Terrain.base(m, s, wn);
            show(m, c, "base");
            RockField rf = new RockField(wn);
            double[] rocks = RockField.columns(m, rf);
            RockField.wear(m, rf, rocks);
            show(m, c, "rock wear");
            double ext = (double) m.n * m.cellSize;
            ContinentalPlan.carve(ContinentalPlan.segmentsNear(wn::plan, m.originX, m.originZ, m.originX + ext, m.originZ + ext), m.height, m.n, m.originX, m.originZ, m.cellSize, rf, rocks);
            show(m, c, "carve");
            Trunk t = Trunk.of(m, wn, rf, rocks);
            System.out.printf("  trunk %b level %.1f%n", t.is(c), t.level[c]);
            float[] h = m.height.clone();
            t.hold(h);
            System.out.printf("  held %.2f%n", h[c]);
            Volcanoes.Wear wear = wn.volcanoes.wear(m);
            for (int k = 0; k < s.erosionPasses(); k++) {
                Erosion.pass(m, s, wn, t, rf, rocks, wear);
                show(m, c, "pass " + k);
            }
        }
    }

    /** The cell and the eight round it, row by row. */
    private static void show(RegionMaps m, int c, String stage) {
        StringBuilder b = new StringBuilder(String.format("  %-10s", stage));
        for (int j = -1; j <= 1; j++) for (int i = -1; i <= 1; i++) b.append(String.format(i == -1 ? " | %6.2f" : " %6.2f", m.height[c + j * m.n + i]));
        System.out.println(b);
    }
}
