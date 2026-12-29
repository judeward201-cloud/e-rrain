package com.earthterrain.flood.watch;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.Arrays;

/** The water on its way through one catchment: rain and melting snow go in, a share runs out each hour, and too much of it is a flood. */
public final class Catchment {
    /** A flood begins over START times the normal flow and ends under END times. */
    public static final double START = 3, END = 2.5;
    /** Most water of a flood: this many times the normal flow, and blocks³ a second (what the simulation can carry). */
    static final double MOST_TIMES = 6, MOST_POURED = 4000;
    /** Share of the rain that runs off: on dry soil, and how much more on soaked soil. */
    static final double RUNOFF_DRY = 0.1, RUNOFF_WET = 0.8;
    /** Normal flow, mm an hour, of land with climate rain 1; and the least rain it is taken for, so that deserts don't flood from a shower. */
    static final double NORMAL = 0.9, LEAST_RAIN = 0.2;
    /** Rain and melting seen now stand for at most so many hours, when time jumps. */
    static final double LONGEST = 3;
    /** A river gets used to more water than the climate gives it over so many hours (4 days): without this, a rainy season was one flood of 25 days. */
    static final double USED_TO = 96;

    public final Gauge gauge;
    /** Water of rain and of snow in the catchment, mm. */
    private double fromRain, fromSnow;
    /** Mean flow of the last days, mm an hour. */
    private double lately;
    /** Snow at each sample the hour before, cm; NaN: not seen yet. */
    private final float[] snow;
    private boolean flooding;
    private final Sky.Reading r = new Sky.Reading();

    /** A catchment nothing is known of yet: its river runs as normal. */
    public Catchment(Gauge g) {
        gauge = g;
        snow = new float[g.sampleX().length];
        Arrays.fill(snow, Float.NaN);
        fromRain = normal(FloodRate.NORMAL) * g.hours();
    }

    /** Flow of a normal day, mm an hour over the catchment: by the climate's rain, from which the channel is drawn too, or what the river had lately. */
    double normal(FloodRate rate) {
        return Math.max(lately, NORMAL * Math.max(LEAST_RAIN, gauge.rain())) * rate.used;
    }

    /** Goes on by {@code hours} hours of the game (1 as a rule) under the weather of now. */
    public void advance(Sky sky, double hours, FloodRate rate) {
        double rain = 0, melt = 0;
        int n = snow.length;
        for (int s = 0; s < n; s++) {
            sky.read(gauge.sampleX()[s], gauge.sampleZ()[s], r);
            rain += r.rain * (RUNOFF_DRY + RUNOFF_WET * Math.max(0, Math.min(1, r.soil))) / n;
            // No more than the weather engine can melt: snow also goes when a weather grid is made anew, and that is no water.
            double gone = Float.isNaN(snow[s]) || r.temp <= 0 ? 0 : Math.min(snow[s] - r.snow, (0.3 * r.temp + 2) * hours);
            melt += Math.max(0, gone) / Math.max(1e-9, hours) / n; // 1 cm of snow is 1 mm of water
            snow[s] = (float) r.snow;
        }
        double wet = Math.min(hours, LONGEST), keep = Math.exp(-wet / gauge.hours()), rest = Math.exp(-(hours - wet) / gauge.hours());
        fromRain = (fromRain * keep + rain * gauge.hours() * (1 - keep)) * rest;
        fromSnow = (fromSnow * keep + melt * gauge.hours() * (1 - keep)) * rest;
        lately += (water() / gauge.hours() - lately) * (1 - Math.exp(-hours / USED_TO));
        double times = times(rate);
        flooding = flooding ? times >= END : times > START;
    }

    /** Test tool: so many mm of water at once, all over the catchment. */
    void pour(double mm, FloodRate rate) {
        fromRain += mm;
        if (times(rate) > START) flooding = true;
    }

    /** The river's flow now, as a multiple of its normal flow. */
    public double times(FloodRate rate) {
        return (fromRain + fromSnow) / gauge.hours() / normal(rate);
    }

    public boolean flooding() {
        return flooding;
    }

    /** Blocks³ a second to pour in at the gauge's {@code pour} point: what the river carries more than its banks hold. 0 without a flood. */
    public double extra(FloodRate rate) {
        if (!flooding) return 0;
        return Math.min(MOST_POURED, Math.max(0, Math.min(MOST_TIMES, times(rate) - START)) * gauge.channel());
    }

    /** Water in the catchment, mm, and the share of it that was snow. */
    public double water() {
        return fromRain + fromSnow;
    }

    public double snowShare() {
        return fromSnow / Math.max(1e-9, water());
    }

    void write(DataOutput out) throws IOException {
        write(saved(), out);
    }

    static void write(Saved s, DataOutput out) throws IOException {
        out.writeInt(s.gi);
        out.writeInt(s.gj);
        out.writeInt(s.cells);
        out.writeDouble(s.fromRain);
        out.writeDouble(s.fromSnow);
        out.writeDouble(s.lately);
        out.writeBoolean(s.flooding);
        out.writeByte(s.snow.length);
        for (float v : s.snow) out.writeFloat(v);
    }

    /** What was saved of a catchment; it needs its gauge back to go on. */
    record Saved(int gi, int gj, int cells, double fromRain, double fromSnow, double lately, boolean flooding, float[] snow) {
        static Saved read(DataInput in) throws IOException {
            int gi = in.readInt(), gj = in.readInt(), cells = in.readInt();
            double rain = in.readDouble(), melt = in.readDouble(), lately = in.readDouble();
            boolean flooding = in.readBoolean();
            float[] snow = new float[in.readUnsignedByte()];
            for (int s = 0; s < snow.length; s++) snow[s] = in.readFloat();
            if (!(rain >= 0 && rain < 1e6 && melt >= 0 && melt < 1e6 && lately >= 0 && lately < 1e6)) throw new IOException("a catchment with " + rain + " + " + melt + " mm");
            return new Saved(gi, gj, cells, rain, melt, lately, flooding, snow);
        }

        Catchment at(Gauge g) {
            Catchment c = new Catchment(g);
            c.fromRain = fromRain;
            c.fromSnow = fromSnow;
            c.lately = lately;
            c.flooding = flooding;
            // Another catchment (land that wasn't made before) has other samples: the snow is looked at anew.
            if (cells == g.cells() && snow.length == c.snow.length) System.arraycopy(snow, 0, c.snow, 0, snow.length);
            return c;
        }
    }

    Saved saved() {
        return new Saved(gauge.gi(), gauge.gj(), gauge.cells(), fromRain, fromSnow, lately, flooding, snow.clone());
    }
}
