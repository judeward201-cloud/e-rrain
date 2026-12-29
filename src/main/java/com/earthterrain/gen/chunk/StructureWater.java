package com.earthterrain.gen.chunk;

/**
 * Keeps surface structures (villages, outposts) off river and lake water (G1.5.5.15). Vanilla keeps villages out of
 * river biomes, but this mod draws rivers and lakes in the chunk generator over land biomes, so a village could stand
 * its houses and paths on the water.
 */
public final class StructureWater {
    private StructureWater() {}

    /**
     * Whether a structure piece with this bounding box stands on river or lake water: the column at the centre of its
     * footprint holds river or lake water and the piece reaches down to the water surface (pieces deep underground,
     * such as ancient cities, don't count). A piece reaching into a sea cave or the hollow behind a waterfall, or
     * standing on a sea stack, counts too.
     */
    public static boolean onWater(ColumnSampler cs, int minX, int minY, int minZ, int maxX, int maxY, int maxZ, ColumnSampler.Column c) {
        cs.sample((minX + maxX) >> 1, (minZ + maxZ) >> 1, c);
        if ((c.seaCave || c.fallCave) && minY < c.roofLo && maxY > c.groundY()) return true;
        if (c.stack && maxY >= Math.min(c.surfaceY, ColumnSampler.SEA_TOP - 12) - 2) return true; // a shipwreck or ruin would lie inside the rock
        if (c.waterTop == Integer.MIN_VALUE || c.waterTop <= c.surfaceY || !(c.river || c.lake)) return false;
        return minY <= c.waterTop + 2 && maxY >= c.waterTop - 2;
    }
}
