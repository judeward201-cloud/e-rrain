package com.earthterrain.gen.core;

/** Prints region cells round a spot: ground before erosion, height, lake surface, delta mark, flow. Args: seed x z cells [nodeltas]. */
public final class CellPeek {
    public static void main(String[] a) {
        Deltas.ENABLED = a.length < 5;
        GenSettings s = GenSettings.DEFAULT;
        WorldNoise wn = new WorldNoise(Long.parseLong(a[0]), s);
        int x = Integer.parseInt(a[1]), z = Integer.parseInt(a[2]), r = Integer.parseInt(a[3]), size = s.regionSize();
        RegionMaps m = RegionPipeline.generate(wn, s, Math.floorDiv(x, size), Math.floorDiv(z, size));
        int ci = (int) ((x - m.originX) / m.cellSize), cj = (int) ((z - m.originZ) / m.cellSize);
        for (Deltas.Delta d : wn.deltas.near(x, z, x + 1, z + 1)) {
            System.out.printf("delta %.0f,%.0f, its own grid%n", d.x, d.z);
            for (Deltas.Branch b : d.branches) System.out.printf("  channel (%.0f,%.0f) -> (%.0f,%.0f)%n", b.path()[0], b.path()[1], b.path()[b.path().length - 2], b.path()[b.path().length - 1]);
            int di = (int) Math.round((x - d.ox) / Deltas.CELL), dj = (int) Math.round((z - d.oz) / Deltas.CELL);
            for (int j = Math.max(0, dj - r); j <= Math.min(Deltas.N - 1, dj + r); j++) {
                StringBuilder b = new StringBuilder(String.format("%7.0f", d.oz + j * Deltas.CELL));
                for (int i = Math.max(0, di - r); i <= Math.min(Deltas.N - 1, di + r); i++) b.append(String.format("%6.1f", d.height[j * Deltas.N + i]));
                System.out.println(b);
            }
        }
        for (int layer = 0; layer < 5; layer++) {
            System.out.println(new String[]{"ground before erosion", "height", "lake surface", "delta mark", "flow (r: river)"}[layer]);
            for (int j = cj - r / 2; j <= cj + r / 2; j++) {
                StringBuilder b = new StringBuilder(String.format("%7.0f", m.originZ + (j + 0.5) * m.cellSize));
                for (int i = ci - r; i <= ci + r; i++) {
                    int c = j * m.n + i;
                    b.append(switch (layer) {
                        case 0 -> String.format("%6.1f", Terrain.heightAt(wn, s, m.originX + (i + 0.5) * m.cellSize, m.originZ + (j + 0.5) * m.cellSize, 0));
                        case 1 -> String.format("%6.1f", m.height[c]);
                        case 2 -> m.isLake(c) ? String.format("%6.1f", m.lakeSurface[c]) : "     .";
                        case 3 -> m.delta == null ? "?" : String.format("%3d", m.delta[c]);
                        default -> String.format("%6.0f%s", m.flow[c], m.river[c] != 0 ? "r" : " ");
                    });
                }
                System.out.println(b);
            }
        }
    }
}
