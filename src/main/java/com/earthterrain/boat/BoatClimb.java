package com.earthterrain.boat;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Boats climb a 1-block step in the water, slowly (G1.9.15.2.3), so rivers can be followed up from the sea. A vanilla boat
 * slides in under the upper water and sinks. Water only: never onto land, and not up a waterfall (a rise over one
 * block, or falling water).
 */
public final class BoatClimb {
    /** How high the water surface stands above the bottom of a boat at rest: its weight against its buoyancy ({@code Boat.floatBoat}). */
    static final double DRAUGHT = 0.366;
    /** Highest rise a boat climbs: one block, and a bit as it bobs. */
    static final double MAX_RISE = 1.25;
    /** How far below the surface the boat is taken to be while it climbs: sets its speed, about 0.07 blocks per tick. */
    static final double LIFT = 0.2;
    /** Share of its speed a climbing boat keeps per tick, on top of the water's own friction. */
    public static final double SLOW = 0.75;
    /** Water this far ahead of the hull counts: where the river above is one block deep, its bed stops the boat before it is under water. */
    private static final double AHEAD = 0.15;

    private BoatClimb() {}

    /** A column of water: fluid height in a block (0: none), and whether it is falling water. */
    interface Column {
        double height(int y);
        boolean falling(int y);
    }

    /** Surface of the water in a column, looking up from block {@code from}, or NaN: no water, falling water, or too high to climb. */
    static double surface(Column c, int from) {
        double top = Double.NaN;
        for (int y = from; y <= from + 3; y++) {
            double h = c.height(y);
            if (h <= 0) {
                if (y > from) return top; // the block the hull's bottom is in may be the river's bed
                continue;
            }
            if (c.falling(y)) return Double.NaN;
            top = y + h;
        }
        return Double.NaN;
    }

    /** Whether a boat with its bottom at {@code y} climbs to this surface; {@code under}: its top is under water. */
    static boolean climbs(double surface, double y, boolean under) {
        double rise = surface - y - DRAUGHT;
        return rise > (under ? 0.05 : 0.3) && rise <= MAX_RISE; // NaN: false
    }

    /** The water level that lifts a boat with its bottom at {@code y} slowly toward the surface. */
    public static double level(double surface, double y) {
        return Math.min(surface, y + DRAUGHT + LIFT);
    }

    /** The water surface the boat is climbing to, or NaN if there is no step ahead of it. */
    public static double target(Boat boat, boolean under) {
        Vec3 way = boat.getDeltaMovement();
        if (boat.getPaddleState(0) && boat.getPaddleState(1)) way = way.add(Vec3.directionFromRotation(0, boat.getYRot()).scale(0.04));
        if (way.horizontalDistanceSqr() < 1e-6 && !under) return Double.NaN;
        AABB box = boat.getBoundingBox();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        double best = Double.NaN;
        for (int x = Mth.floor(box.minX - AHEAD); x <= Mth.floor(box.maxX + AHEAD); x++) {
            for (int z = Mth.floor(box.minZ - AHEAD); z <= Mth.floor(box.maxZ + AHEAD); z++) {
                // Only water it is heading for: a boat that just came down the step isn't lifted back up.
                if (!under && (x + 0.5 - boat.getX()) * way.x + (z + 0.5 - boat.getZ()) * way.z <= 0) continue;
                int cx = x, cz = z;
                double s = surface(new Column() {
                    @Override public double height(int y) {
                        FluidState f = boat.level().getFluidState(pos.set(cx, y, cz));
                        return boat.canBoatInFluid(f) ? f.getHeight(boat.level(), pos) : 0;
                    }

                    @Override public boolean falling(int y) {
                        FluidState f = boat.level().getFluidState(pos.set(cx, y, cz));
                        return f.hasProperty(FlowingFluid.FALLING) && f.getValue(FlowingFluid.FALLING);
                    }
                }, Mth.floor(box.minY));
                if (climbs(s, boat.getY(), under) && !(best >= s)) best = s;
            }
        }
        return best;
    }
}
