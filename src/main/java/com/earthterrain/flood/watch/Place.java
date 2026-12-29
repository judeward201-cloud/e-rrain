package com.earthterrain.flood.watch;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;

/**
 * A gauge and the way its river takes from where the flood's water comes in, past the gauge and on downstream.
 *
 * @param way names of the map cells ({@link Gauge#key}), in order
 */
public record Place(Gauge gauge, long[] way) {
    /** Whether the water of this gauge comes past the other one. */
    public boolean runsTo(Place o) {
        long k = o.gauge.key();
        for (long w : way) if (w == k) return gauge.key() != k;
        return false;
    }

    /** Whether both measure about the same water: one lies below the other on one river, and no large river comes in between. */
    public boolean same(Place o) {
        int a = gauge.cells(), b = o.gauge.cells();
        return gauge.key() == o.gauge.key() || a <= 2 * b && b <= 2 * a && (runsTo(o) || o.runsTo(this));
    }

    public void write(DataOutput out) throws IOException {
        gauge.write(out);
        out.writeShort(way.length);
        for (long w : way) out.writeLong(w);
    }

    public static Place read(DataInput in) throws IOException {
        Gauge g = Gauge.read(in);
        long[] way = new long[in.readUnsignedShort()];
        for (int k = 0; k < way.length; k++) way[k] = in.readLong();
        return new Place(g, way);
    }
}
