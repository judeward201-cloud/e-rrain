package com.earthterrain.flood.watch;

import com.earthterrain.gen.chunk.RiverScan;
import com.earthterrain.gen.core.GenSettings;
import com.earthterrain.weather.core.AtmosphereGrid;
import com.earthterrain.weather.core.JetStream;
import com.earthterrain.weather.core.RegionClimateSource;
import com.earthterrain.weather.core.Season;
import com.earthterrain.weather.core.WeatherSettings;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/**
 * Lists the floods of some years of the mod's own weather over its own rivers, without the game.
 * gradlew runBiomeAudit -PauditMain=com.earthterrain.flood.watch.FloodYears --args="years list|table seed,x,z ..."
 * The background weather of 32 km round each place is run once (2 s steps, about a minute a year) and kept hour by hour in build/flood-weather, so other
 * settings of the flood watch take a few minutes. {@code list} prints every flood at the setting NORMAL, {@code table} only the tables. Delete the files after a change of the weather.
 */
public final class FloodYears {
    /** The first half year only brings snow and soil into balance. */
    private static final double START = 48, YEAR = WeatherSettings.BACKGROUND.yearDays();
    /** Squares of 4 km, as round a player; so many to each side of the place. */
    private static final int RADIUS = 2000, SQUARES = 2;
    /** A flood this many times the normal flow is a big one; floods less than a day apart count as one. */
    private static final double BIG = 6, APART = 24;

    record Flood(Gauge g, double day, double hours, double peak, double poured, double snow) {}

    record River(String place, Gauge g, double snow) {}

    public static void main(String[] a) throws Exception {
        Locale.setDefault(Locale.ROOT);
        int years = Integer.parseInt(a[0]);
        FloodRate[] rates = {FloodRate.RARE, FloodRate.NORMAL, FloodRate.OFTEN, FloodRate.VERY_OFTEN};
        List<River> rivers = new ArrayList<>();
        List<List<List<Flood>>> floods = new ArrayList<>(); // by setting, by river
        List<double[]> flows = new ArrayList<>();
        for (int r = 0; r < rates.length; r++) floods.add(new ArrayList<>());
        for (int p = 2; p < a.length; p++) {
            String[] at = a[p].split(",");
            long seed = Long.parseLong(at[0]);
            int x = Integer.parseInt(at[1]), z = Integer.parseInt(at[2]);
            RiverScan.Source src = new RiverScan.Source(seed, Path.of("build/scan-regions-" + seed));
            GenSettings s = src.settings();
            File kept = new File("build/flood-weather/" + seed + "_" + x + "_" + z + "_" + years + ".bin");
            if (!kept.exists()) record(src, seed, x, z, years, kept);
            // Only regions the weather has asked for, as in the game.
            int size = s.cellSize() * s.cellsPerRegion(), reach = 16 * 1024;
            Gauges find = new Gauges((rx, rz) -> rx < Math.floorDiv(x - reach, size) || rx > Math.floorDiv(x + reach - 1, size)
                    || rz < Math.floorDiv(z - reach, size) || rz > Math.floorDiv(z + reach - 1, size) ? null : src.region(rx, rz), s.cellsPerRegion(), s.cellSize(), Gauges.Channels.BY_FLOW);
            List<Gauge> gauges = new ArrayList<>();
            long t0 = System.nanoTime();
            for (int j = -SQUARES; j <= SQUARES; j++) for (int i = -SQUARES; i <= SQUARES; i++) gauges.addAll(find.find(x + 2 * RADIUS * i, z + 2 * RADIUS * j, RADIUS));
            System.out.printf("%s: %d gauges in %d squares, %.0f ms a square%n", a[p], gauges.size(), (2 * SQUARES + 1) * (2 * SQUARES + 1),
                    (System.nanoTime() - t0) / 1e6 / (2 * SQUARES + 1) / (2 * SQUARES + 1));
            spread("cells", gauges.stream().mapToDouble(Gauge::cells));
            spread("hours", gauges.stream().mapToDouble(Gauge::hours));
            spread("rain", gauges.stream().mapToDouble(Gauge::rain));
            spread("channel, blocks3/s", gauges.stream().mapToDouble(Gauge::channel));
            for (int r = 0; r < rates.length; r++) {
                List<double[]> mean = rates[r] == FloodRate.NORMAL ? flows : new ArrayList<>();
                List<List<Flood>> got = run(kept, gauges, rates[r], years, mean);
                floods.get(r).addAll(got);
            }
            int from = rivers.size();
            for (int k = 0; k < gauges.size(); k++) rivers.add(new River(a[p], gauges.get(k), flows.get(from + k)[1]));
            if (a[1].equals("list")) for (int k = 0; k < gauges.size(); k++) for (Flood f : floods.get(1).get(from + k))
                System.out.printf("  %6d,%6d  %5d cells, %4.1f h | day %5.1f (%s, year %d) %4.0f h, %4.1f x normal, up to %4.0f blocks3/s, %3.0f%% snow%n", f.g.x(), f.g.z(), f.g.cells(), f.g.hours(),
                        f.day % YEAR, Season.name(f.day, YEAR), (int) (f.day / YEAR), f.hours, f.peak, f.poured, 100 * f.snow);
        }
        System.out.println("\nkinds of rivers at NORMAL (floods a year along one river)");
        System.out.println("kind                      rivers  mean flow  highest | small  big  | none in " + years + " years | hours  snow");
        row("all", rivers, floods.get(1), flows, years, r -> true);
        row("small, steep (to 4 h)", rivers, floods.get(1), flows, years, r -> r.g.hours() <= 4);
        row("medium (4 to 12 h)", rivers, floods.get(1), flows, years, r -> r.g.hours() > 4 && r.g.hours() <= 12);
        row("large, flat (over 12 h)", rivers, floods.get(1), flows, years, r -> r.g.hours() > 12);
        row("dry (rain under 0.25)", rivers, floods.get(1), flows, years, r -> r.g.rain() < 0.25);
        row("wet (rain over 0.6)", rivers, floods.get(1), flows, years, r -> r.g.rain() > 0.6);
        row("snowy (a third melt)", rivers, floods.get(1), flows, years, r -> r.snow > 1 / 3.0);
        for (int p = 2; p < a.length; p++) {
            String at = a[p];
            row(at, rivers, floods.get(1), flows, years, r -> r.place.equals(at));
        }
        System.out.println("\nwhat each setting does, all rivers");
        for (int r = 0; r < rates.length; r++) row(rates[r].name(), rivers, floods.get(r), flows, years, k -> true);
    }

    private static void spread(String what, java.util.stream.DoubleStream of) {
        double[] v = of.sorted().toArray();
        if (v.length > 0) System.out.printf("  %-20s least %.2f, a tenth under %.2f, half %.2f, nine tenths %.2f, most %.2f%n", what, v[0], v[v.length / 10], v[v.length / 2], v[v.length * 9 / 10], v[v.length - 1]);
    }

    private static void row(String name, List<River> rivers, List<List<Flood>> floods, List<double[]> flows, int years, Predicate<River> which) {
        int n = 0, small = 0, big = 0, none = 0;
        double mean = 0, high = 0, snow = 0;
        List<Double> hours = new ArrayList<>();
        for (int k = 0; k < rivers.size(); k++) {
            if (!which.test(rivers.get(k))) continue;
            n++;
            mean += flows.get(k)[0];
            high += flows.get(k)[2];
            if (floods.get(k).isEmpty()) none++;
            for (Flood f : floods.get(k)) {
                if (f.peak >= BIG) big++; else small++;
                hours.add(f.hours);
                if (f.snow > 0.5) snow++;
            }
        }
        if (n == 0) return;
        hours.sort(null);
        System.out.printf("%-25s %5d  %8.2f  %7.1f | %5.2f  %4.2f | %3.0f%%  | %4.0f  %3.0f%%%n", name, n, mean / n, high / n, (double) small / n / years, (double) big / n / years, 100.0 * none / n,
                hours.isEmpty() ? 0 : hours.get(hours.size() / 2), 100 * snow / Math.max(1, small + big));
    }

    /** The floods of each gauge; {@code mean} gets the mean flow (times normal), the share of snow in it and the highest flow. */
    private static List<List<Flood>> run(File kept, List<Gauge> gauges, FloodRate rate, int years, List<double[]> mean) throws Exception {
        List<List<Flood>> out = new ArrayList<>();
        FloodWatch w = new FloodWatch();
        w.rate = rate;
        w.watch(gauges);
        for (int k = 0; k < gauges.size(); k++) { out.add(new ArrayList<>()); mean.add(new double[3]); }
        int from = mean.size() - gauges.size();
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new InflaterInputStream(Files.newInputStream(kept.toPath())), 1 << 16))) {
            AtmosphereGrid g = new AtmosphereGrid((x, z, o) -> { }, WeatherSettings.BACKGROUND, 0, 0, 0, 0);
            g.originX = in.readInt();
            g.originZ = in.readInt();
            Sky sky = Sky.of(g);
            int hours = hours(years);
            byte[] row = new byte[g.n * g.n * 9];
            for (int h = 1; h <= hours; h++) {
                in.readFully(row);
                java.nio.ByteBuffer b = java.nio.ByteBuffer.wrap(row);
                for (int k = 0; k < g.n * g.n; k++) {
                    g.precip[k] = b.getShort() / 10000f;
                    g.t[k] = b.getShort() / 100f;
                    g.snow[k] = Short.toUnsignedInt(b.getShort()) / 20f;
                    g.soil[k] = b.getShort() / 30000f;
                    g.ptype[k] = b.get();
                }
                w.advance(sky, 1);
                double day = START + h / 24.0;
                if (day < YEAR) continue;
                int k = 0;
                for (Catchment c : w.catchments()) {
                    double[] m = mean.get(from + k);
                    double times = c.times(rate);
                    m[0] += times / (24 * YEAR * years);
                    m[1] += times * c.snowShare() / (24 * YEAR * years);
                    m[2] = Math.max(m[2], times);
                    List<Flood> f = out.get(k++);
                    if (!c.flooding()) continue;
                    Flood last = f.isEmpty() ? null : f.get(f.size() - 1);
                    if (last != null && (day - last.day) * 24 - last.hours < APART) {
                        boolean more = times > last.peak;
                        f.set(f.size() - 1, new Flood(c.gauge, last.day, (day - last.day) * 24 + 1, more ? times : last.peak, Math.max(last.poured, c.extra(rate)), more ? c.snowShare() : last.snow));
                    } else f.add(new Flood(c.gauge, day, 1, times, c.extra(rate), c.snowShare()));
                }
            }
        }
        for (int k = from; k < mean.size(); k++) mean.get(k)[1] /= Math.max(1e-9, mean.get(k)[0]);
        return out;
    }

    private static int hours(int years) {
        return (int) ((YEAR - START + years * YEAR) * 24);
    }

    private static void record(RiverScan.Source src, long seed, int x, int z, int years, File to) throws Exception {
        GenSettings s = src.settings();
        long t0 = System.nanoTime();
        AtmosphereGrid g = new AtmosphereGrid(new RegionClimateSource(src::region, s.cellSize(), s.cellsPerRegion()), WeatherSettings.BACKGROUND, x, z, seed, START);
        g.jet = JetStream.of(src.noise(), s);
        System.out.printf("%d,%d,%d: land made in %.0f s%n", seed, x, z, (System.nanoTime() - t0) / 1e9);
        to.getParentFile().mkdirs();
        File part = new File(to + ".part");
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new DeflaterOutputStream(Files.newOutputStream(part.toPath()), new Deflater(Deflater.BEST_SPEED)), 1 << 16))) {
            out.writeInt(g.originX);
            out.writeInt(g.originZ);
            for (int h = 1; h <= hours(years); h++) {
                for (int i = 1; i <= 25; i++) g.step(START + (h - 1 + i / 25.0) / 24);
                for (int k = 0; k < g.n * g.n; k++) {
                    out.writeShort((int) (g.precip[k] * 10000));
                    out.writeShort((int) (Math.max(-300, Math.min(300, g.t[k])) * 100));
                    out.writeShort((int) Math.min(65535, g.snow[k] * 20));
                    out.writeShort((int) (g.soil[k] * 30000));
                    out.writeByte(g.ptype[k]);
                }
            }
        }
        Files.move(part.toPath(), to.toPath());
        double[] soil = new double[g.n * g.n];
        for (int k = 0; k < soil.length; k++) soil[k] = g.isWater(k) ? -1 : g.soil[k];
        Arrays.sort(soil);
        int sea = 0;
        while (sea < soil.length && soil[sea] < 0) sea++;
        System.out.printf("weather in %.0f s; %d of %d cells sea or lake; soil at the end %s%n", (System.nanoTime() - t0) / 1e9, sea, soil.length,
                sea == soil.length ? "-" : String.format("%.2f / %.2f / %.2f", soil[sea + (soil.length - sea) / 10], soil[(soil.length + sea) / 2], soil[soil.length - (soil.length - sea) / 10 - 1]));
    }
}
