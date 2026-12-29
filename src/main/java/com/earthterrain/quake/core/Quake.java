package com.earthterrain.quake.core;

/**
 * One earthquake. The rock breaks along a straight line {@code length} blocks long in the direction (alongX, alongZ), its middle under (x, z);
 * {@code depth} blocks down is where it starts, {@code top} the highest it breaks.
 *
 * @param id    the same number whenever and wherever the quake is worked out, no other quake of the world has it
 * @param day   game day it starts, with its fraction
 * @param main  0, or the id of the quake it is an aftershock of
 */
public record Quake(long id, double day, double x, double z, double depth, double top, double magnitude, Cause cause,
                    double alongX, double alongZ, double length, long main) {
    public enum Cause { DIVE, FOLD, SLIDE, RIFT, VOLCANO, INSIDE }

    public boolean aftershock() {
        return main != 0;
    }

    /** Blocks from a place on the surface to the nearest point where the rock breaks. */
    public double distance(double px, double pz) {
        double hx = alongX * length / 2, hz = alongZ * length / 2;
        return Math.hypot(Faults.toSegment(px, pz, x - hx, z - hz, x + hx, z + hz), top);
    }

    /** Blocks from a place on the surface to where it starts: from there the waves run out. */
    public double fromStart(double px, double pz) {
        return Math.hypot(Math.hypot(px - x, pz - z), depth);
    }
}
