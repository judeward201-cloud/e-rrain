package com.earthterrain.flood.watch;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;

/**
 * A place on a river where the flood watch measures, and what it needs to know of the land that drains to it. Never changes.
 *
 * @param gi,gj    global map cell of the gauge; tells gauges apart
 * @param x,z      its middle in blocks
 * @param pourX,pourZ where the water of a flood comes in: at the gauge if the river comes from outside, else further up, where the stream has half its water
 * @param cells    map cells (32 x 32 blocks) that drain to it
 * @param flow     the river's flow as the terrain counts it
 * @param rain     mean rain of the climate over the catchment (0 to 1.2)
 * @param hours    in this many hours of the game most of the water that fell has come past
 * @param channel  what the drawn channel carries on a normal day, blocks³ a second
 * @param sampleX,sampleZ points spread evenly over the catchment, each for the same share of it
 */
public record Gauge(int gi, int gj, int x, int z, int pourX, int pourZ, int cells, double flow, double rain, double hours, double channel,
                    int[] sampleX, int[] sampleZ) {
    /** Shortest and longest time a catchment takes, hours of the game. */
    static final double FASTEST = 1, SLOWEST = 48;
    /** Speed of a river on a normal day, blocks a second: from its depth and slope, within these. */
    static final double SLOW = 0.5, FAST = 1.5, ROUGH = 0.04;

    public long key() {
        return key(gi, gj);
    }

    /** Name of a map cell; {@code (int) (key >> 32)} and {@code (int) key} give it back. */
    public static long key(int gi, int gj) {
        return (long) gi << 32 ^ gj & 0xFFFFFFFFL;
    }

    void write(DataOutput out) throws IOException {
        for (int v : new int[] {gi, gj, x, z, pourX, pourZ, cells}) out.writeInt(v);
        for (double v : new double[] {flow, rain, hours, channel}) out.writeDouble(v);
        out.writeByte(sampleX.length);
        for (int s = 0; s < sampleX.length; s++) {
            out.writeInt(sampleX[s]);
            out.writeInt(sampleZ[s]);
        }
    }

    static Gauge read(DataInput in) throws IOException {
        int[] i = new int[7];
        double[] d = new double[4];
        for (int k = 0; k < 7; k++) i[k] = in.readInt();
        for (int k = 0; k < 4; k++) d[k] = in.readDouble();
        int[] sx = new int[in.readUnsignedByte()], sz = new int[sx.length];
        for (int s = 0; s < sx.length; s++) {
            sx[s] = in.readInt();
            sz[s] = in.readInt();
        }
        if (sx.length == 0 || i[6] < 1 || !(d[1] >= 0 && d[2] >= FASTEST && d[2] <= SLOWEST && d[3] >= 0 && d[3] < 1e6)) throw new IOException("a gauge with " + i[6] + " cells");
        return new Gauge(i[0], i[1], i[2], i[3], i[4], i[5], i[6], d[0], d[1], d[2], d[3], sx, sz);
    }

    /**
     * Time of a catchment by its longest way to the gauge (blocks) and the slope along it: Kirpich's rule for the time water needs from the furthest
     * point, times 25, because the mod's catchments are small beside real ones. That gives an hour or two for its small steep streams and 2 days for its largest flat
     * rivers (30 km²).
     */
    static double hours(double length, double slope) {
        double minutes = 0.0195 * Math.pow(Math.max(1, length), 0.77) * Math.pow(Math.max(0.0005, slope), -0.385);
        return Math.max(FASTEST, Math.min(SLOWEST, 25 * minutes / 60));
    }

    /** What a channel of this width and depth carries on a normal day. */
    static double carries(double width, double depth, double slope) {
        double speed = Math.pow(depth, 2 / 3.0) * Math.sqrt(Math.max(0, slope)) / ROUGH;
        return width * depth * Math.max(SLOW, Math.min(FAST, speed));
    }
}
