package com.earthterrain.weather.core;

import com.earthterrain.gen.chunk.RiverScan;
import com.earthterrain.gen.core.GenSettings;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Does the rain of whole years follow the climate map, or does it fall on the same cells again and again (G2.1.30)? Not a test:
 * {@code gradlew runBiomeAudit -PauditMain=com.earthterrain.weather.core.YearRain --args="<years> <name> seed,x,z[,weather seed[,shift]] ..."}.
 * Runs both grids in 2 s steps (1-2 minutes a year) and prints a report per grid; tables per cell and maps (climate, a year's rain on the same
 * scale, the two divided) go to build/year-rain/&lt;name&gt;. {@code shift} moves the land under the grid by so many blocks: does a pattern belong to the
 * land or to the cells? The climate is kept in build/year-rain, delete it after a change of the terrain.
 */
public final class YearRain {
    static final double YEAR = WeatherSettings.DEFAULT.yearDays(), SPIN_UP = 16;
    /** Precipitation counts as rain above this, as everywhere. */
    static final double WET = 0.02;

    /** What one grid's cells got. */
    static final class Sums {
        final AtmosphereGrid g;
        final int edge, c;
        final double[][] rain;
        final double[] wet, orog, conv, inst, sys, front, wOrog, wConv, wInst, wSys, wFront, trough, wTrough, temp, wind, humid, cloudy;
        final double[] snowy, hail, thunder;
        final int[] spell, longestWet, dry, longestDry, spells;
        /** Days with some rain per cell, and whether it rained on the day so far. */
        final int[] wetDays;
        final boolean[] today;
        double top, looks;

        Sums(AtmosphereGrid g, int edge, int years) {
            this.g = g; this.edge = edge; c = g.n * g.n;
            rain = new double[years][c];
            wet = new double[c]; orog = new double[c]; conv = new double[c]; inst = new double[c]; sys = new double[c]; front = new double[c];
            wOrog = new double[c]; wConv = new double[c]; wInst = new double[c]; wSys = new double[c]; wFront = new double[c]; trough = new double[c]; wTrough = new double[c];
            temp = new double[c]; wind = new double[c]; humid = new double[c]; cloudy = new double[c];
            snowy = new double[c]; hail = new double[c]; thunder = new double[c];
            spell = new int[c]; longestWet = new int[c]; wetDays = new int[c]; today = new boolean[c]; dry = new int[c]; longestDry = new int[c]; spells = new int[c];
        }

        void step(int year, double share) {
            for (int k = 0; k < c; k++) rain[year][k] += g.precip[k] * share;
        }

        void hour() {
            looks++;
            double diur = Season.diurnal(g.day - Math.floor(g.day));
            int n = g.n;
            for (int k = 0; k < c; k++) {
                int i = k % n, j = k / n;
                double x = g.originX + (i + 0.5) * g.cs, z = g.originZ + (j + 0.5) * g.cs, near = 0, s = 0;
                for (AtmosphereGrid.Low l : g.activeLows()) {
                    double d2 = (x - l.x) * (x - l.x) + (z - l.z) * (z - l.z), r2 = l.radius * l.radius;
                    near += l.depth * Math.exp(-d2 / r2); s += l.depth * Math.exp(-d2 / (0.36 * r2));
                }
                double restless = Math.max(g.trough[k], Math.min(1, near / 5));
                int il = Math.max(0, i - 1), ir = Math.min(n - 1, i + 1), jl = Math.max(0, j - 1), jr = Math.min(n - 1, j + 1);
                double div = ((g.u[j * n + ir] - g.u[j * n + il]) / (ir - il) + (g.v[jr * n + i] - g.v[jl * n + i]) / (jr - jl)) * AtmosphereGrid.REF_CELL_BLOCKS / g.cs;
                double o = restless * Math.min(5, 50 * Math.max(0, g.u[k] * g.gradX[k] + g.v[k] * g.gradZ[k] - g.usualSlope[k])), cv = restless * Math.min(4, 8 * Math.max(0, -div - g.usualConv[k]));
                double in = restless * 0.6 * g.instab[k] * (g.cWater[k] ? 1.5 : 0.5 + 0.8 * Math.max(0, diur)), p = g.precip[k];
                s *= AtmosphereGrid.LOW_LIFT;
                double tr = AtmosphereGrid.TROUGH_LIFT * g.trough[k];
                trough[k] += tr; wTrough[k] += p * tr;
                orog[k] += o; conv[k] += cv; inst[k] += in; sys[k] += s; front[k] += g.fLift[k];
                wOrog[k] += p * o; wConv[k] += p * cv; wInst[k] += p * in; wSys[k] += p * s; wFront[k] += p * g.fLift[k];
                double w = Math.hypot(g.u[k], g.v[k]) * 10;
                temp[k] += g.t[k]; wind[k] += w; humid[k] += g.humidityRatio(k);
                top = Math.max(top, w);
                if (g.cover[k] > 0.5) cloudy[k]++;
                if (looks % 24 == 1) today[k] = false;
                if (p > WET) {
                    if (!today[k]) { today[k] = true; wetDays[k]++; }
                    wet[k]++;
                    if (g.ptype[k] == AtmosphereGrid.SNOW) snowy[k]++;
                    if (g.ptype[k] == AtmosphereGrid.HAIL) hail[k]++;
                    if (SurfaceWeather.thunders(g.instab[k], g.precip[k])) thunder[k]++;
                    if (spell[k]++ == 0) spells[k]++;
                    dry[k] = 0;
                } else { spell[k] = 0; dry[k]++; }
                longestWet[k] = Math.max(longestWet[k], spell[k]);
                longestDry[k] = Math.max(longestDry[k], dry[k]);
            }
        }

        int[] inner() {
            return java.util.stream.IntStream.range(0, c).filter(k -> Math.min(Math.min(k % g.n, k / g.n), Math.min(g.n - 1 - k % g.n, g.n - 1 - k / g.n)) >= edge).toArray();
        }

        /** Rain of a cell, mean precipitation over all years. */
        double rain(int k) {
            double s = 0;
            for (double[] r : rain) s += r[k];
            return s / rain.length;
        }

        /** Rain of every cell over what the climate gives it when the same total is shared out by the climate. */
        double[] ratio(int[] in, java.util.function.IntToDoubleFunction of) {
            double r = 0, cl = 0;
            for (int k : in) { r += of.applyAsDouble(k); cl += g.cRain[k]; }
            double per = r / cl;
            return Arrays.stream(in).mapToDouble(k -> of.applyAsDouble(k) / Math.max(1e-9, per * Math.max(0.02, g.cRain[k]))).toArray();
        }

        void report(String name) {
            int[] in = inner();
            double[] ratio = ratio(in, this::rain), sorted = ratio.clone();
            Arrays.sort(sorted);
            int m = in.length;
            double sum = 0, clim = 0;
            for (int k : in) { sum += rain(k); clim += g.cRain[k]; }
            System.out.printf("YEAR RAIN %s: mean precipitation %.4f, climate %.2f, wet %.1f%% of the time%n", name, sum / m, clim / m, 100 * mean(in, wet));
            System.out.printf("  rain over the climate's: a tenth under %.2f, quarter %.2f, half %.2f, three quarters %.2f, nine tenths %.2f, most %.1f; under a third %.0f%%, over three times %.0f%% of cells; misplaced %.0f%% of the rain%n",
                    sorted[m / 10], sorted[m / 4], sorted[m / 2], sorted[m * 3 / 4], sorted[m * 9 / 10], sorted[m - 1],
                    100.0 * Arrays.stream(ratio).filter(r -> r < 1 / 3.0).count() / m, 100.0 * Arrays.stream(ratio).filter(r -> r > 3).count() / m, 100 * misplaced(in));
            int[] land = Arrays.stream(in).filter(k -> !g.cWater[k]).toArray(), sea = Arrays.stream(in).filter(k -> g.cWater[k]).toArray();
            System.out.printf("  days with some rain %.0f%%, on land %.0f%% (rain %.4f), on water %.0f%% (rain %.4f)%n", days(in), days(land), Arrays.stream(land).mapToDouble(this::rain).average().orElse(0),
                    days(sea), Arrays.stream(sea).mapToDouble(this::rain).average().orElse(0));
            System.out.printf("  wettest tenth of cells gets %.0f%% of the rain, the climate gives its wettest %.0f%%; with the climate r %.2f (logarithms)%n",
                    100 * topShare(Arrays.stream(in).mapToDouble(this::rain).toArray()), 100 * topShare(Arrays.stream(in).mapToDouble(k -> g.cRain[k]).toArray()),
                    r(Arrays.stream(in).mapToDouble(k -> Math.log(rain(k) + 1e-4)).toArray(), Arrays.stream(in).mapToDouble(k -> Math.log(g.cRain[k] + 0.02)).toArray()));
            if (rain.length > 1) System.out.printf("  same pattern in year 1 and 2: r %.2f (logarithm of rain over climate)%n",
                    r(log(ratio(in, k -> rain[0][k])), log(ratio(in, k -> rain[1][k]))));
            int[] wetHours = Arrays.stream(in).map(k -> longestWet[k]).sorted().toArray(), dryHours = Arrays.stream(in).map(k -> longestDry[k]).sorted().toArray();
            double n = 0, w = 0;
            for (int k : in) { n += spells[k]; w += wet[k]; }
            System.out.printf("  a shower lasts %.1f h; longest wet spell half %d h, nine tenths %d h, most %d h; longest dry spell half %.0f days, nine tenths %.0f; never wet %.0f%% of cells, wet over 40%% of the time %.1f%%%n",
                    w / Math.max(1, n), wetHours[m / 2], wetHours[m * 9 / 10], wetHours[m - 1], dryHours[m / 2] / 24.0, dryHours[m * 9 / 10] / 24.0,
                    100.0 * Arrays.stream(in).filter(k -> wet[k] == 0).count() / m, 100.0 * Arrays.stream(in).filter(k -> wet[k] > 0.4 * looks).count() / m);
            StringBuilder b = new StringBuilder("  wet share of time by climate rain");
            for (int q = 0; q < 5; q++) {
                int f = q;
                int[] of = Arrays.stream(in).filter(k -> Math.min(4, (int) (g.cRain[k] / 0.2)) == f).toArray();
                if (of.length > 0) b.append(String.format("  %.1f+: %.1f%% (rain %.4f, %d cells)", q * 0.2, 100 * mean(of, wet), Arrays.stream(of).mapToDouble(this::rain).average().orElse(0), of.length));
            }
            System.out.println(b);
            // What lifts the air while it rains, in the wettest and the driest tenth against the climate.
            Integer[] order = java.util.stream.IntStream.range(0, m).boxed().sorted((p, q) -> Double.compare(ratio[p], ratio[q])).toArray(Integer[]::new);
            lift("  lift while raining, all cells        ", in);
            lift("  ... tenth too wet for the climate    ", Arrays.stream(order).skip(m * 9L / 10).mapToInt(o -> in[o]).toArray());
            lift("  ... tenth too dry for the climate    ", Arrays.stream(order).limit(m / 10).mapToInt(o -> in[o]).toArray());
            System.out.printf("  temperature %.2f, wind %.2f m/s (most %.1f), humidity %.3f x climate, cloudy %.1f%%, of wet time snow %.1f%% hail %.2f%% thunder %.1f%%%n", mean(in, temp), mean(in, wind), top,
                    mean(in, humid), 100 * mean(in, cloudy), 100 * mean(in, snowy) / mean(in, wet), 100 * mean(in, hail) / mean(in, wet), 100 * mean(in, thunder) / mean(in, wet));
        }

        private void lift(String name, int[] of) {
            double p = Arrays.stream(of).mapToDouble(this::rain).sum() * looks;
            double[][] a = {wOrog, wConv, wInst, wSys, wFront, wTrough}, b = {orog, conv, inst, sys, front, trough};
            StringBuilder s = new StringBuilder(name);
            String[] names = {"slope", "converging", "unstable", "low", "front", "trough"};
            for (int i = 0; i < 6; i++) s.append(String.format(" %s %.1f (always %.1f)", names[i], sum(of, a[i]) / Math.max(1e-9, p), mean(of, b[i])));
            System.out.printf("%s; sea or lake %.0f%%, height %.0f, climate rain %.2f%n", s, 100.0 * Arrays.stream(of).filter(k -> g.cWater[k]).count() / of.length,
                    Arrays.stream(of).mapToDouble(k -> g.cHeight[k]).average().orElse(0), Arrays.stream(of).mapToDouble(k -> g.cRain[k]).average().orElse(0));
        }

        /** Share of the rain that would have to fall elsewhere to follow the climate. */
        double misplaced(int[] in) {
            double r = 0, cl = 0, off = 0;
            for (int k : in) { r += rain(k); cl += g.cRain[k]; }
            for (int k : in) off += Math.abs(rain(k) / r - g.cRain[k] / cl) / 2;
            return off;
        }

        /** Share of days with some rain, %. */
        private double days(int[] of) { return 2400 * Arrays.stream(of).mapToDouble(k -> wetDays[k]).average().orElse(0) / looks; }

        private double sum(int[] of, double[] f) { double s = 0; for (int k : of) s += f[k]; return s; }

        private double mean(int[] of, double[] f) { return sum(of, f) / of.length / looks; }
    }

    static double topShare(double[] v) {
        Arrays.sort(v);
        double all = Arrays.stream(v).sum(), top = 0;
        for (int i = v.length * 9 / 10; i < v.length; i++) top += v[i];
        return top / all;
    }

    private static double[] log(double[] v) { return Arrays.stream(v).map(x -> Math.log(x + 0.01)).toArray(); }

    static double r(double[] a, double[] b) {
        double ma = Arrays.stream(a).average().orElse(0), mb = Arrays.stream(b).average().orElse(0), ab = 0, aa = 0, bb = 0;
        for (int i = 0; i < a.length; i++) { ab += (a[i] - ma) * (b[i] - mb); aa += (a[i] - ma) * (a[i] - ma); bb += (b[i] - mb) * (b[i] - mb); }
        return ab / Math.sqrt(aa * bb);
    }

    /** The climate of a seed's regions, each point asked once and kept on disk. */
    static final class Kept implements ClimateSource {
        private final Map<Long, float[]> at = new HashMap<>();
        private final File file;
        private final long seed;
        private ClimateSource from;
        private boolean more;

        Kept(long seed) throws Exception {
            this.seed = seed;
            file = new File("build/year-rain/climate-" + seed + ".bin");
            if (!file.exists()) return;
            try (DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(Files.newInputStream(file.toPath())))) {
                for (int n = in.readInt(); n > 0; n--) {
                    long key = in.readLong();
                    float[] v = new float[8];
                    for (int i = 0; i < 8; i++) v[i] = in.readFloat();
                    at.put(key, v);
                }
            }
        }

        @Override public void sample(int x, int z, Sample o) {
            float[] v = at.computeIfAbsent(((long) x << 32) ^ (z & 0xffffffffL), k -> {
                if (from == null) {
                    RiverScan.Source src = new RiverScan.Source(seed, Path.of("build/scan-regions-" + seed));
                    from = new RegionClimateSource(src::region, src.settings().cellSize(), src.settings().cellsPerRegion());
                }
                more = true;
                Sample s = new Sample();
                from.sample(x, z, s);
                return new float[] {s.tempC, s.rain, s.sun, s.height, s.windU, s.windV, s.water ? 1 : 0, s.forest};
            });
            o.tempC = v[0]; o.rain = v[1]; o.sun = v[2]; o.height = v[3]; o.windU = v[4]; o.windV = v[5]; o.water = v[6] > 0; o.forest = v[7];
        }

        void keep() throws Exception {
            from = null;
            if (!more) return;
            file.getParentFile().mkdirs();
            Path part = Path.of(file + "." + ProcessHandle.current().pid());
            try (DataOutputStream out = new DataOutputStream(new java.io.BufferedOutputStream(Files.newOutputStream(part)))) {
                out.writeInt(at.size());
                for (var e : at.entrySet()) { out.writeLong(e.getKey()); for (float f : e.getValue()) out.writeFloat(f); }
            }
            Files.move(part, file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
    }

    public static void main(String[] a) throws Exception {
        Locale.setDefault(Locale.ROOT);
        int years = Integer.parseInt(a[0]);
        File dir = new File("build/year-rain/" + a[1]);
        dir.mkdirs();
        for (int p = 2; p < a.length; p++) {
            String[] at = a[p].split(",");
            long seed = Long.parseLong(at[0]), sky = at.length > 3 ? Long.parseLong(at[3]) : seed;
            int x = Integer.parseInt(at[1]), z = Integer.parseInt(at[2]), shift = at.length > 4 ? Integer.parseInt(at[4]) : 0;
            Kept src = new Kept(seed);
            WeatherWorld w = new WeatherWorld((bx, bz, o) -> src.sample(bx + shift, bz + shift, o), x, z, sky, YEAR - SPIN_UP);
            src.keep();
            w.setJet(JetStream.of(new com.earthterrain.gen.core.WorldNoise(seed, GenSettings.DEFAULT), GenSettings.DEFAULT));
            Sums[] sums = {new Sums(w.background, 3, years), new Sums(w.active, 3, years)};
            double st = 2 / Season.DAY_SECONDS;
            for (int i = 0; i < SPIN_UP * 600; i++) w.step(w.active.day + st);
            long t0 = System.nanoTime();
            int steps = (int) (YEAR * 600);
            for (int y = 0; y < years; y++) for (int i = 0; i < steps; i++) {
                w.step(w.active.day + st);
                for (Sums s : sums) { s.step(y, 1.0 / steps); if (i % 25 == 24) s.hour(); }
            }
            System.out.printf("%n%s: %.0f s for %d years, %.2f ms a step%n", a[p], (System.nanoTime() - t0) / 1e9, years, (System.nanoTime() - t0) / 1e6 / steps / years);
            for (Sums s : sums) {
                String name = a[p].replace(',', '_') + (s == sums[0] ? "_background" : "_active");
                s.report(name);
                table(s, new File(dir, name + ".csv"));
                map(s, new File(dir, name + ".png"));
            }
        }
    }

    private static void table(Sums s, File to) throws Exception {
        AtmosphereGrid g = s.g;
        try (PrintWriter w = new PrintWriter(to)) {
            w.println("i,j,x,z,climate,water,height,tempC,gradX,gradZ,windU,windV,forest,cont,rain,year1,year2,wet,longestWet,longestDry,spells,orog,conv,inst,sys,front,wOrog,wConv,wInst,wSys,wFront,temp,wind,humid");
            for (int k = 0; k < s.c; k++) {
                w.printf("%d,%d,%d,%d,%.4f,%d,%.0f,%.1f,%.5f,%.5f,%.3f,%.3f,%.1f,%.3f,%.6f,%.6f,%.6f,%.5f,%d,%d,%d", k % g.n, k / g.n, g.originX + (k % g.n) * g.cs + g.cs / 2, g.originZ + (k / g.n) * g.cs + g.cs / 2,
                        g.cRain[k], g.cWater[k] ? 1 : 0, g.cHeight[k], g.cTemp[k], g.gradX[k], g.gradZ[k], g.cWindU[k], g.cWindV[k], g.cForest[k], g.cCont[k], s.rain(k), s.rain[0][k], s.rain[s.rain.length - 1][k],
                        s.wet[k] / s.looks, s.longestWet[k], s.longestDry[k], s.spells[k]);
                for (double[] f : new double[][] {s.orog, s.conv, s.inst, s.sys, s.front, s.wOrog, s.wConv, s.wInst, s.wSys, s.wFront, s.temp, s.wind, s.humid}) w.printf(",%.4f", f[k] / s.looks);
                w.println();
            }
        }
    }

    /** Three maps side by side: the climate's rain, the years' rain with the same total, and the one over the other (brown too dry, blue too wet). */
    private static void map(Sums s, File to) throws Exception {
        int n = s.g.n, px = 10, gap = 10;
        BufferedImage im = new BufferedImage(3 * n * px + 2 * gap, n * px, BufferedImage.TYPE_INT_RGB);
        Graphics2D d = im.createGraphics();
        d.setColor(Color.WHITE);
        d.fillRect(0, 0, im.getWidth(), im.getHeight());
        double r = 0, cl = 0;
        for (int k : s.inner()) { r += s.rain(k); cl += s.g.cRain[k]; }
        for (int k = 0; k < s.c; k++) {
            double c = s.g.cRain[k], own = s.rain(k) * cl / r;
            Color[] col = {wet(c), wet(own), off(Math.log((own + 0.01) / (c + 0.01)) / Math.log(8))};
            for (int m = 0; m < 3; m++) {
                d.setColor(col[m]);
                d.fillRect(m * (n * px + gap) + k % n * px, k / n * px, px, px);
                boolean w = s.g.cWater[k];
                d.setColor(Color.BLACK);
                if (k % n + 1 < n && s.g.cWater[k + 1] != w) d.fillRect(m * (n * px + gap) + (k % n + 1) * px - 1, k / n * px, 1, px);
                if (k + n < s.c && s.g.cWater[k + n] != w) d.fillRect(m * (n * px + gap) + k % n * px, (k / n + 1) * px - 1, px, 1);
            }
        }
        d.dispose();
        javax.imageio.ImageIO.write(im, "png", to);
    }

    private static Color wet(double v) {
        double f = Math.min(1, v / 1.5);
        return new Color((float) (0.95 - 0.9 * f), (float) (0.92 - 0.65 * f), (float) (0.75 - 0.1 * f));
    }

    private static Color off(double f) {
        f = Math.max(-1, Math.min(1, f));
        return f < 0 ? new Color((float) (1 + 0.4 * f), (float) (1 + 0.65 * f), (float) (1 + 0.9 * f)) : new Color((float) (1 - 0.9 * f), (float) (1 - 0.65 * f), (float) (1 - 0.25 * f));
    }

    private YearRain() {}
}
