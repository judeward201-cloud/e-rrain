package com.earthterrain.flood.watch;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * All catchments that are watched, once an hour of the game. It only says which rivers flood and how much water comes; {@code flood.run.RiverWatch}
 * makes floods of it. One thread at a time.
 */
public final class FloodWatch {
    /** Seconds of an hour of the game. */
    public static final double HOUR = 50;
    /** Rivers left behind are remembered for this many hours (2 days), so that a short trip doesn't forget a flood; after that they are normal again. */
    static final double REMEMBERED = 48;
    private static final int MAGIC = 0x45524657, VERSION = 1, MOST = 10_000; // "ERFW"

    private record Left(Catchment.Saved what, double hours) {}

    private final Map<Long, Catchment> watched = new LinkedHashMap<>();
    private final Map<Long, Left> left = new HashMap<>();
    public FloodRate rate = FloodRate.NORMAL;

    /** Watches these gauges from now on. Ones watched before go on where they were. */
    public void watch(Collection<Gauge> gauges) {
        watch(gauges, g -> null);
    }

    /** @param kin for a gauge not watched before: one that measured about the same water until now, whose state it takes over; or null */
    public void watch(Collection<Gauge> gauges, Function<Gauge, Gauge> kin) {
        for (Catchment c : watched.values()) left.put(c.gauge.key(), new Left(c.saved(), 0));
        watched.clear();
        for (Gauge g : gauges) {
            Left was = left.get(g.key());
            if (was == null) {
                Gauge k = kin.apply(g);
                if (k != null) was = left.get(k.key());
            }
            watched.put(g.key(), was == null ? new Catchment(g) : was.what.at(g));
        }
        left.keySet().removeAll(watched.keySet());
    }

    /** Goes on by {@code hours} hours of the game under the weather of now. */
    public void advance(Sky sky, double hours) {
        if (!(hours > 0)) return;
        for (Catchment c : watched.values()) c.advance(sky, hours, rate);
        left.replaceAll((k, l) -> new Left(l.what, l.hours + hours));
        left.values().removeIf(l -> l.hours > REMEMBERED);
    }

    /** Test tool: pours so many mm of water into every catchment at once. */
    public void rain(double mm) {
        for (Catchment c : watched.values()) c.pour(mm, rate);
    }

    /** The catchment of a gauge that is watched, or null. */
    public Catchment at(long key) {
        return watched.get(key);
    }

    public Collection<Catchment> catchments() {
        return watched.values();
    }

    /** The rivers in flood now. */
    public List<Catchment> floods() {
        List<Catchment> out = new ArrayList<>();
        for (Catchment c : watched.values()) if (c.flooding()) out.add(c);
        return out;
    }

    public void write(DataOutput out) throws IOException {
        out.writeInt(MAGIC);
        out.writeInt(VERSION);
        out.writeInt(watched.size() + left.size());
        for (Catchment c : watched.values()) {
            out.writeDouble(0);
            c.write(out);
        }
        for (Left l : left.values()) {
            out.writeDouble(l.hours);
            Catchment.write(l.what, out);
        }
    }

    /** What {@link #write} wrote. It watches nothing until {@link #watch} gives it the gauges again. */
    public static FloodWatch read(DataInput in) throws IOException {
        if (in.readInt() != MAGIC) throw new IOException("not a flood watch");
        int version = in.readInt(), n = version == VERSION ? in.readInt() : -1;
        if (n < 0 || n > MOST) throw new IOException("a flood watch of version " + version + " with " + n + " rivers");
        FloodWatch w = new FloodWatch();
        for (int i = 0; i < n; i++) {
            double hours = in.readDouble();
            Catchment.Saved s = Catchment.Saved.read(in);
            w.left.put(Gauge.key(s.gi(), s.gj()), new Left(s, hours));
        }
        return w;
    }
}
