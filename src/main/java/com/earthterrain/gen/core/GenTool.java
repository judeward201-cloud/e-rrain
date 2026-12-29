package com.earthterrain.gen.core;

import java.io.File;
import java.util.EnumSet;

/**
 * Headless generator: gradlew runGenTool --args="--seed 42 --out maps/ [--rx 0 --rz 0 --cell 32]".
 * To keep images small for checkers: --layers height,flow (only those layers), --crop x0,z0,x1,z1 (world blocks),
 * --maxPx 512 (scale the longer side down to this).
 */
public final class GenTool {
    public static void main(String[] args) throws Exception {
        String seedArg = "8675309", out = "maps";
        int rx = 0, rz = 0;
        boolean seam = false;
        int worldBlocks = 0;
        String layersArg = null, cropArg = null;
        int maxPx = 0;
        GenSettings s = GenSettings.DEFAULT;
        java.util.Map<String, Double> over = new java.util.HashMap<>();
        for (int a = 0; a + 1 < args.length; a += 2) {
            switch (args[a]) {
                case "--seed" -> seedArg = args[a + 1];
                case "--out" -> out = args[a + 1];
                case "--rx" -> rx = Integer.parseInt(args[a + 1]);
                case "--rz" -> rz = Integer.parseInt(args[a + 1]);
                case "--seam" -> seam = !args[a + 1].equals("0");
                case "--world" -> worldBlocks = Integer.parseInt(args[a + 1]);
                case "--basin" -> Terrain.BASIN_STRENGTH = Double.parseDouble(args[a + 1]);
                case "--basinFreq" -> Terrain.BASIN_FREQ = Double.parseDouble(args[a + 1]);
                case "--contDetail" -> Terrain.CONTINENT_DETAIL = Double.parseDouble(args[a + 1]);
                case "--seaBias" -> Terrain.SEA_BIAS = Double.parseDouble(args[a + 1]);
                case "--hillMax" -> { Terrain.HILL_MAX = Double.parseDouble(args[a + 1]); if (Terrain.HILL_MAX == 0) Terrain.HILL_MIN = 0; }
                case "--stepMax" -> { Terrain.STEP_MAX = Double.parseDouble(args[a + 1]); if (Terrain.STEP_MAX == 0) Terrain.STEP_MIN = 0; }
                case "--layers" -> layersArg = args[a + 1];
                case "--crop" -> cropArg = args[a + 1];
                case "--rocks" -> RockField.ENABLED = !args[a + 1].equals("0");
                case "--canyons" -> RockField.CANYONS = !args[a + 1].equals("0");
                case "--volcanoes" -> Volcanoes.ENABLED = !args[a + 1].equals("0");
                case "--deltas" -> Deltas.ENABLED = !args[a + 1].equals("0");
                case "--fjords" -> Fjords.ENABLED = !args[a + 1].equals("0");
                case "--coasts" -> Coast.STRENGTH = Double.parseDouble(args[a + 1]);
                case "--carvePower" -> Erosion.CARVE_POWER = Double.parseDouble(args[a + 1]);
                case "--maxPx" -> maxPx = Integer.parseInt(args[a + 1]);
                case "--plan" -> RegionPipeline.planEnabled = !args[a + 1].equals("0");
                default -> over.put(args[a].substring(2), Double.parseDouble(args[a + 1]));
            }
        }
        if (!over.isEmpty()) s = GenSettings.fromMap(over);
        long seed = parseSeed(seedArg);
        WorldNoise wn = new WorldNoise(seed, s);

        // Raw mountain maximum over a wide sample, for MOUNTAIN_NORM.
        double rawMax = 0;
        for (int z = -40; z <= 40; z++) for (int x = -40; x <= 40; x++) rawMax = Math.max(rawMax, Terrain.rawMountain(wn, s, x * 512.0, z * 512.0));

        if (worldBlocks > 0) {
            // Large-scale preview of the base terrain (no erosion): land/sea layout and ocean depth.
            int px = 768, step = Math.max(1, worldBlocks / px);
            java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(px, px, java.awt.image.BufferedImage.TYPE_INT_RGB);
            int sea = 0;
            double[] hs = new double[px * px];
            for (int j = 0; j < px; j++) for (int i = 0; i < px; i++)
                hs[j * px + i] = Terrain.heightAt(wn, s, (i - px / 2) * (double) step, (j - px / 2) * (double) step, 0);
            for (int j = 0; j < px; j++) for (int i = 0; i < px; i++) {
                double h = hs[j * px + i];
                // Hillshade from the north-west so range shapes read on the preview.
                double dz = hs[Math.max(0, j - 1) * px + Math.max(0, i - 1)] - h;
                double shade = Grid.clamp(1 + dz * 6.0 / step, 0.45, 1.35);
                int rgb;
                if (h <= 0) { sea++; double d = Grid.clamp(-h / 300, 0, 1); rgb = ((int) (90 - 80 * d) << 16) | ((int) (170 - 130 * d) << 8) | (int) (230 - 120 * d); }
                else { double t = Grid.clamp(h / 1200, 0, 1); rgb = ((int) (90 + 150 * t) << 16) | ((int) (150 + 90 * t) << 8) | (int) (70 + 170 * t); }
                if (h > 0) {
                    int r = (int) Grid.clamp(((rgb >> 16) & 255) * shade, 0, 255), g = (int) Grid.clamp(((rgb >> 8) & 255) * shade, 0, 255), bl = (int) Grid.clamp((rgb & 255) * shade, 0, 255);
                    rgb = (r << 16) | (g << 8) | bl;
                }
                img.setRGB(i, j, rgb);
            }
            // Mountain term alone (grey, white = MOUNTAIN_NORM), to judge range layout without the shading.
            java.awt.image.BufferedImage mt = new java.awt.image.BufferedImage(px, px, java.awt.image.BufferedImage.TYPE_INT_RGB);
            for (int j = 0; j < px; j++) for (int i = 0; i < px; i++) {
                int g = (int) Grid.clamp(255 * Terrain.rawMountain(wn, s, (i - px / 2) * (double) step, (j - px / 2) * (double) step) / Terrain.MOUNTAIN_NORM, 0, 255);
                mt.setRGB(i, j, g * 0x010101);
            }
            new File(out).mkdirs();
            javax.imageio.ImageIO.write(mt, "png", new File(out, "world_" + worldBlocks + "_mountain.png"));
            javax.imageio.ImageIO.write(plateMap(wn, hs, px, step), "png", new File(out, "world_" + worldBlocks + "_plates.png"));
            long core = 0, foot = 0, t0 = System.nanoTime();
            for (int j = 0; j < px; j++) for (int i = 0; i < px; i++) {
                double[] p = RangeField.beltCoords(wn, (i - px / 2) * (double) step, (j - px / 2) * (double) step);
                RangeField.Belt b = RangeField.at(wn, p[0], p[1]);
                if (b.core() > 0.5) core++;
                if (b.foothill() > 0.2) foot++;
            }
            System.out.printf("range core %.1f%%, foothill %.1f%% of the map; %.2f us a point%n", 100.0 * core / (px * px), 100.0 * foot / (px * px), (System.nanoTime() - t0) / 1e3 / px / px);
            System.out.printf("raw mountain max %.3f (MOUNTAIN_NORM %.2f)%n", rawMax, Terrain.MOUNTAIN_NORM);
            new File(out).mkdirs();
            javax.imageio.ImageIO.write(img, "png", new File(out, "world_" + worldBlocks + ".png"));
            System.out.printf("world preview %d blocks: sea %.0f%%%n", worldBlocks, 100.0 * sea / (px * px));
            return;
        }
        long t = System.nanoTime();
        RegionMaps m = RegionPipeline.generate(wn, s, rx, rz);
        long ms = (System.nanoTime() - t) / 1_000_000;

        int cells = m.n * m.n;
        boolean[] land = new boolean[cells];
        int landCount = 0;
        EnumSet<BiomeId> biomes = EnumSet.noneOf(BiomeId.class);
        float maxH = -1e9f, minH = 1e9f;
        float[] tempC = new float[cells];
        for (int c = 0; c < cells; c++) {
            land[c] = m.height[c] > 0;
            if (land[c]) landCount++;
            biomes.add(BiomeId.byId(m.biome[c]));
            maxH = Math.max(maxH, m.height[c]);
            minH = Math.min(minH, m.height[c]);
            tempC[c] = m.temp[c] * 50 - 15;
        }
        System.out.printf("seed %d region (%d,%d) %dx%d cells @%d blocks: %d ms %s%n", seed, rx, rz, m.n, m.n, m.cellSize, ms, m.stageMs);
        System.out.printf("land %.0f%%  height %.0f..%.0f  raw mountain max (wide) %.3f%n", 100.0 * landCount / cells, minH, maxH, rawMax);
        System.out.printf("land rain q10 %.2f q50 %.2f q90 %.2f q98 %.2f%n", Grid.quantile(m.rain, land, 0.1), Grid.quantile(m.rain, land, 0.5),
                Grid.quantile(m.rain, land, 0.9), Grid.quantile(m.rain, land, 0.98));
        System.out.printf("land temp C q01 %.1f q50 %.1f q99 %.1f  wind speed q50 %.2f q90 %.2f%n", Grid.quantile(tempC, land, 0.01),
                Grid.quantile(tempC, land, 0.5), Grid.quantile(tempC, land, 0.99), Grid.quantile(m.windSpeed, null, 0.5), Grid.quantile(m.windSpeed, null, 0.9));
        float[] tslC = new float[cells], sunC = new float[cells];
        for (int c = 0; c < cells; c++) { tslC[c] = m.tsl[c] * 50 - 15; sunC[c] = m.sun[c] * 50 - 15; }
        System.out.printf("land height q50 %.0f q90 %.0f  sea-level temp C q50 %.1f  sun-as-C q50 %.1f  frozen(<0C) land %.0f%%%n",
                Grid.quantile(m.height, land, 0.5), Grid.quantile(m.height, land, 0.9), Grid.quantile(tslC, land, 0.5),
                Grid.quantile(sunC, land, 0.5), 100 * fracBelow(tempC, land, 0));
        System.out.printf("sources %d mouths %d smoothed edges %d biomes %d %s%n", m.sources, m.mouths, m.smoothedEdges, biomes.size(), biomes);

        var store = new com.earthterrain.gen.region.RegionStore(new File(out).toPath().resolve("regions"), seed, s);
        long ts = System.nanoTime();
        store.save(m);
        long tl = System.nanoTime();
        RegionMaps back = store.load(rx, rz);
        long te = System.nanoTime();
        boolean same = java.util.Arrays.equals(m.height, back.height) && java.util.Arrays.equals(m.rain, back.rain)
                && java.util.Arrays.equals(m.lakeSurface, back.lakeSurface) && java.util.Arrays.equals(m.receiver, back.receiver)
                && java.util.Arrays.equals(m.biome, back.biome) && java.util.Arrays.equals(m.river, back.river);
        System.out.printf("region file %d KB, save %d ms, load %d ms, round trip %s%n",
                java.nio.file.Files.size(store.file(rx, rz)) / 1024, (tl - ts) / 1_000_000, (te - tl) / 1_000_000, same ? "OK" : "MISMATCH");
        RegionMaps again = RegionPipeline.generate(new WorldNoise(seed, s), s, rx, rz);
        System.out.println("determinism: " + (java.util.Arrays.equals(m.height, again.height) && java.util.Arrays.equals(m.biome, again.biome) ? "OK" : "DIFFERENT"));
        long tp = System.nanoTime();
        ContinentalPlan plan = wn.plan(0, 0);
        System.out.printf("continental plan tile (0,0): %d major segments, %d ms%n", plan.segments.size(), (System.nanoTime() - tp) / 1_000_000);
        if (seam) seamTest(wn, s, m);
        java.util.List<String> layers = layersArg == null ? MapExport.LAYERS : java.util.List.of(layersArg.split(","));
        for (String layer : layers) {
            if (!MapExport.LAYERS.contains(layer)) { System.out.println("unknown layer " + layer + ", known: " + MapExport.LAYERS); continue; }
            File f = new File(out, layer + "_" + rx + "_" + rz + ".png");
            java.awt.image.BufferedImage img = MapExport.render(m, layer);
            if (cropArg != null) img = crop(img, m, cropArg);
            if (maxPx > 0 && Math.max(img.getWidth(), img.getHeight()) > maxPx) img = shrink(img, maxPx);
            f.getParentFile().mkdirs();
            javax.imageio.ImageIO.write(img, "png", f);
            System.out.printf("wrote %s (%dx%d)%n", f.getPath(), img.getWidth(), img.getHeight());
        }
    }

    /** Plate map: crust age in browns (light = young), red = ranges on colliding borders, blue = opening, yellow = sliding; sea darker. */
    static java.awt.image.BufferedImage plateMap(WorldNoise wn, double[] hs, int px, int step) {
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(px, px, java.awt.image.BufferedImage.TYPE_INT_RGB);
        for (int j = 0; j < px; j++) for (int i = 0; i < px; i++) {
            double[] q = RangeField.beltCoords(wn, (i - px / 2) * (double) step, (j - px / 2) * (double) step);
            Plates.Sample p = wn.plates.at(q[0], q[1]);
            double[] c = {215 - 110 * p.crust(), 205 - 110 * p.crust(), 185 - 100 * p.crust()};
            mix(c, 240, 150, 110, 0.6 * p.foothill());
            mix(c, 200, 20, 20, p.core());
            mix(c, 30, 90, 230, p.rift());
            mix(c, 250, 220, 30, p.fault());
            if (wn.plates.borderDistance(q[0], q[1]) * 8192 < step) mix(c, 0, 0, 0, 0.7);
            double f = hs[j * px + i] <= 0 ? 0.6 : 1;
            img.setRGB(i, j, ((int) (c[0] * f) << 16) | ((int) (c[1] * f) << 8) | (int) (c[2] * f));
        }
        return img;
    }

    private static void mix(double[] c, double r, double g, double b, double t) {
        c[0] += (r - c[0]) * t;
        c[1] += (g - c[1]) * t;
        c[2] += (b - c[2]) * t;
    }

    /** Cuts the block area "x0,z0,x1,z1" (world block coordinates) out of a region image (1 pixel = 1 cell). */
    static java.awt.image.BufferedImage crop(java.awt.image.BufferedImage img, RegionMaps m, String area) {
        String[] p = area.split(",");
        int x0 = Integer.parseInt(p[0].trim()), z0 = Integer.parseInt(p[1].trim()), x1 = Integer.parseInt(p[2].trim()), z1 = Integer.parseInt(p[3].trim());
        int i0 = Math.max(0, Math.floorDiv(Math.min(x0, x1) - m.originX, m.cellSize));
        int j0 = Math.max(0, Math.floorDiv(Math.min(z0, z1) - m.originZ, m.cellSize));
        int i1 = Math.min(img.getWidth(), Math.floorDiv(Math.max(x0, x1) - m.originX, m.cellSize) + 1);
        int j1 = Math.min(img.getHeight(), Math.floorDiv(Math.max(z0, z1) - m.originZ, m.cellSize) + 1);
        if (i1 <= i0 || j1 <= j0) {
            System.out.printf("crop %s is outside region (%d,%d) (blocks %d,%d..%d,%d); writing the whole map%n", area, m.rx, m.rz,
                    m.originX, m.originZ, m.originX + img.getWidth() * m.cellSize, m.originZ + img.getHeight() * m.cellSize);
            return img;
        }
        return img.getSubimage(i0, j0, i1 - i0, j1 - j0);
    }

    /** Scales an image down so its longer side is at most maxPx (nearest neighbour, keeps map colours exact). */
    static java.awt.image.BufferedImage shrink(java.awt.image.BufferedImage img, int maxPx) {
        double f = (double) maxPx / Math.max(img.getWidth(), img.getHeight());
        int w = Math.max(1, (int) (img.getWidth() * f)), h = Math.max(1, (int) (img.getHeight() * f));
        java.awt.image.BufferedImage o = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) o.setRGB(x, y, img.getRGB((int) (x / f), (int) (y / f)));
        return o;
    }

    /** Compares region (rx, rz) with its east neighbour along their shared border, inside the overlap. */
    static void seamTest(WorldNoise wn, GenSettings s, RegionMaps a) {
        RegionMaps b = RegionPipeline.generate(wn, s, a.rx + 1, a.rz);
        int gi = (a.rx + 1) * a.inner; // first column of b's own area
        double sum = 0, max = 0;
        java.util.List<Integer> ra = new java.util.ArrayList<>(), rb = new java.util.ArrayList<>();
        for (int k = 0; k < a.inner; k++) {
            int gj = a.rz * a.inner + k;
            double d = Math.abs(a.height[a.index(gi, gj)] - b.height[b.index(gi, gj)]);
            sum += d;
            max = Math.max(max, d);
            if (a.river[a.index(gi, gj)] != 0 && a.flow[a.index(gi, gj)] >= 300) ra.add(gj);
            if (b.river[b.index(gi, gj)] != 0 && b.flow[b.index(gi, gj)] >= 300) rb.add(gj);
        }
        int matched = 0;
        for (int z : ra) for (int z2 : rb) if (Math.abs(z - z2) <= 3) { matched++; break; }
        System.out.printf("seam (%d,%d)|(%d,%d): border height diff mean %.1f max %.0f blocks; big-river crossings A %d B %d, matched within 3 cells %d%n",
                a.rx, a.rz, b.rx, b.rz, sum / a.inner, max, ra.size(), rb.size(), matched);
        java.util.List<Integer> pc = new java.util.ArrayList<>();
        double bx = (double) gi * a.cellSize;
        for (ContinentalPlan.Segment sg : ContinentalPlan.segmentsNear(wn::plan, bx - 1, a.originZ, bx + 1, a.originZ + a.n * a.cellSize)) {
            if ((sg.ax() - bx) * (sg.bx() - bx) <= 0 && sg.ax() != sg.bx()) {
                double t = (bx - sg.ax()) / (sg.bx() - sg.ax());
                pc.add((int) Math.floor((sg.az() + t * (sg.bz() - sg.az())) / a.cellSize));
            }
        }
        System.out.println("  plan crossings " + pc);
        System.out.println("  A crossings " + ra);
        System.out.println("  B crossings " + rb);
    }

    static double fracBelow(float[] a, boolean[] mask, double v) {
        int n = 0, k = 0;
        for (int c = 0; c < a.length; c++) if (mask[c]) { n++; if (a[c] < v) k++; }
        return n == 0 ? 0 : (double) k / n;
    }

    /** Same rule as Minecraft: a number is used as is, other text is hashed. */
    public static long parseSeed(String s) {
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return s.hashCode();
        }
    }
}
