package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.BiomeId;
import com.earthterrain.gen.core.Simplex;
import com.earthterrain.weather.core.GroundSnow;

import java.util.ArrayList;
import java.util.List;

/**
 * One column of far terrain for level-of-detail renderers (Distant Horizons, G5.6.1): the same surface height, water
 * and top blocks the chunk fill makes ({@link ColumnSampler}, blocks from {@link Surface} through a {@link Palette}),
 * as a few runs of one block each, from the top down. Below the surface band it is plain stone/deepslate; trees are
 * solid leaf columns from the ground up over part of it (their colour from afar), not real trees. Plain Java (the palette brings
 * the blocks), so it is unit-tested. Not thread-safe: one per thread.
 */
public final class FarColumn<T> {
    /** Blocks {@code bottom} (inclusive) to {@code top} (exclusive). */
    public record Run<T>(int bottom, int top, T state) {}

    /** Kind of tree crown a biome's far forest shows. */
    public enum Tree { OAK, SPRUCE, BIRCH, DARK_OAK, JUNGLE, ACACIA, MANGROVE }

    /** The blocks. {@code begin} then {@code at} work like {@link Surface#begin} / {@link Surface#at}. */
    public interface Palette<T> {
        T water();
        T air();
        T stone();
        T deepslate();
        T leaves(Tree tree);
        T ice();
        T snow(int layers);
        /** The ground block as it looks with snow on it (snowy grass). */
        T underSnow(T top);
        /** Whether water freezes and snow lies in the biome when chunks are made (the freeze feature's rule). */
        boolean cold(BiomeId biome);
        void begin(int x, int z, ColumnSampler.Column c);
        /** Block at {@code y} at or below the surface, or null for stone. */
        T at(int y);
    }

    /** Surface layers (runs of one block) taken from the palette before plain stone. */
    static final int SURFACE_RUNS = 8, SURFACE_DEPTH = 24;

    private final ColumnSampler sampler;
    private final Palette<T> palette;
    private final int minY, maxY;
    public final ColumnSampler.Column col = new ColumnSampler.Column();

    public FarColumn(ColumnSampler sampler, Palette<T> palette, int minY, int maxY) {
        this.sampler = sampler;
        this.palette = palette;
        this.minY = minY;
        this.maxY = maxY;
    }

    /** River segments for the block rectangle; call before {@link #build} for columns inside it. */
    public void prepare(int minX, int minZ, int maxX, int maxZ) {
        sampler.prepareRivers(minX, minZ, maxX, maxZ);
    }

    /** Fills {@link #col} and returns the runs from the top down, touching, ending at {@code minY}. */
    public List<Run<T>> build(int x, int z, boolean trees) {
        sampler.sample(x, z, col);
        col.surfaceY = Math.max(minY + 1, Math.min(maxY - 1, col.surfaceY));
        int s = col.surfaceY;
        List<Run<T>> out = new ArrayList<>(12);
        // Snow and ice as the freeze feature lays them on real chunks (G5.6.6)
        boolean cold = palette.cold(col.biome), dry = col.waterTop <= s;
        if (!dry) {
            int top = Math.min(maxY, col.waterTop + 1);
            if (cold) out.add(new Run<>(--top, top + 1, palette.ice()));
            if (top > s + 1) out.add(new Run<>(s + 1, top, palette.water()));
        }
        // trees: a solid leaf column from the ground to the crown top (bulk of a forest from afar); never leaves floating
        // over air, which cast odd shadows
        boolean crown = false;
        if (trees && dry) {
            Tree tree = tree(col.biome);
            if (tree != null && col.blown == 0 && col.faceSlope < 1.2 && col.crag < 0.5 && Simplex.hash01(sampler.rm.seed() ^ 0x7EE5L, x >> 2, z >> 2) < treeCover(col.biome)) {
                int h = crownHeight(col.biome) + (int) (3 * Simplex.hash01(sampler.rm.seed() ^ 0x7EE6L, x >> 2, z >> 2));
                if (s + h + 1 < maxY) {
                    crown = true;
                    // No snow on the crown: Distant Horizons then draws its sides white down to the ground (G5.6.5). In cold
                    // biomes the snow lies on the ground between the crowns.
                    out.add(new Run<>(s + 1, s + h + 1, palette.leaves(tree)));
                }
            }
        }
        int layers = cold && dry && !crown && s + 1 < maxY ? GroundSnow.farLayers(Math.max(col.slope, col.faceSlope)) : 0;
        if (layers > 0) out.add(new Run<>(s + 1, s + 2, palette.snow(layers)));
        palette.begin(x, z, col);
        int y = s, floor = Math.max(minY + 1, col.arch ? Math.min(s - SURFACE_DEPTH, col.floorY) : s - SURFACE_DEPTH);
        if (col.chalk) floor = Math.min(floor, Math.max(minY + 1, ColumnSampler.SEA_TOP - 4)); // white down to the water
        for (int i = 0; i < SURFACE_RUNS && y >= floor; i++) {
            T st = state(y);
            if (y == s && layers > 0) st = palette.underSnow(st);
            int bottom = y;
            while (bottom - 1 >= floor && st.equals(state(bottom - 1))) bottom--;
            out.add(new Run<>(bottom, y + 1, st));
            y = bottom - 1;
        }
        int stoneBottom = Math.max(0, minY);
        if (y >= stoneBottom) {
            out.add(new Run<>(stoneBottom, y + 1, palette.stone()));
            y = stoneBottom - 1;
        }
        if (y >= minY) out.add(new Run<>(minY, y + 1, palette.deepslate()));
        return out;
    }

    private T state(int y) {
        if (col.arch && col.gap(y)) return col.caveWater(y) ? palette.water() : palette.air(); // one sees through an arch
        if (col.seaCave && col.gap(y)) return palette.stone(); // the cliff stands whole from afar
        T st = palette.at(y);
        return st != null ? st : y < 0 ? palette.deepslate() : palette.stone();
    }

    /**
     * Share of 4x4-block cells with a tree crown, per biome: the share of ground under leaves in real chunks, measured with
     * /tc far (G5.6.5; not measured: dark forest, snowy taiga, windswept and floodplain forest, swamps).
     */
    static double treeCover(BiomeId b) {
        return switch (b) {
            case DARK_FOREST -> 0.9;
            case JUNGLE, CLOUD_FOREST -> 0.82;
            case FLOODPLAIN_FOREST -> 0.7;
            case TEMPERATE_RAINFOREST -> 0.55;
            case FOREST, BIRCH_FOREST, TAIGA, SNOWY_TAIGA -> 0.5;
            case MANGROVE_SWAMP -> 0.45;
            case BOREAL_BOG -> 0.4;
            case WINDSWEPT_FOREST, SWAMP -> 0.3;
            case MEDITERRANEAN_SCRUB -> 0.25;
            case SPARSE_JUNGLE -> 0.2;
            case SAVANNA, GROVE -> 0.15;
            default -> 0;
        };
    }

    /** Lowest crown top above the ground (up to 2 more by cell): the rainforest's spruces are taller. */
    private static int crownHeight(BiomeId b) {
        return b == BiomeId.TEMPERATE_RAINFOREST ? 8 : 6;
    }

    static Tree tree(BiomeId b) {
        return switch (b) {
            case TAIGA, SNOWY_TAIGA, GROVE, WINDSWEPT_FOREST, BOREAL_BOG -> Tree.SPRUCE;
            case BIRCH_FOREST -> Tree.BIRCH;
            case DARK_FOREST -> Tree.DARK_OAK;
            case JUNGLE, SPARSE_JUNGLE, CLOUD_FOREST -> Tree.JUNGLE;
            case SAVANNA -> Tree.ACACIA;
            case MANGROVE_SWAMP -> Tree.MANGROVE;
            case FOREST, FLOODPLAIN_FOREST, TEMPERATE_RAINFOREST, SWAMP, MEDITERRANEAN_SCRUB -> Tree.OAK;
            default -> null;
        };
    }
}
