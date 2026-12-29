package com.earthterrain.weather.core;

import com.earthterrain.gen.core.Simplex;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The live, coarse atmosphere around the players (spec: "Weather simulation"). Two layers per cell (surface and
 * upper air), anchored to the deterministic climate. Pure Java; not thread-safe: one thread steps it, others read
 * {@link #snapshot}s.
 *
 * <p>Units: temperatures °C, humidity and cloud water g/kg, pressure hPa, wind speed 1 ≈ 10 m/s (blocks/s), snow cm,
 * soil moisture 0-1, precipitation intensity 0-2 (1 = heavy rain).
 */
public final class AtmosphereGrid {
    public static final byte NONE = 0, RAIN = 1, SNOW = 2, SLEET = 3, FREEZING_RAIN = 4, HAIL = 5;
    public static final String[] PRECIP_NAMES = {"none", "rain", "snow", "sleet", "freezing rain", "hail"};

    public final WeatherSettings settings;
    public final int n, cs;
    /** Block coordinates of the grid's north-west corner (multiple of the cell size). */
    public int originX, originZ;

    // Climate anchor (refilled for cells that scroll in).
    final float[] cTemp, cRain, cSun, cHeight, cWindU, cWindV, cForest, cCont, gradX, gradZ, valley;
    final boolean[] cWater;

    // Live state.
    public final float[] t, tUp, q, u, v, uUp, vUp, p, cloud, cover, cloudBase, cloudTop, precip, instab, shear,
            snow, soil, sst, fog;
    /** Pressure 3 in-game hours ago (refreshed every 3 hours; NaN until a cell's first snapshot) and the change since then, hPa. */
    public final float[] pSnap, pTrend;
    private long trendSlot = Long.MIN_VALUE;
    public final byte[] ptype;

    public final List<Low> lows = new ArrayList<>();
    private final ClimateSource climate;
    private final Random random;
    private final ClimateSource.Sample sample = new ClimateSource.Sample();
    private final float[] scratch, scratch2;
    /** Cell size the per-cell constants were tuned at; gradients are scaled to it so every grid size has the same physics. */
    static final double REF_CELL_BLOCKS = 256;
    /** REF_CELL_BLOCKS / cs: turns a difference between neighbouring cells into a per-256-block gradient. */
    private final double gradScale;
    /** World time of the last step, in days. */
    public double day;
    /** The seed's jet stream (spec "Jet stream"), or null when none is set. */
    public volatile JetStream jet;
    /** Jet wind per cell (weather units), refreshed every JET_REFRESH days or when the grid moves. */
    private float[] jetU, jetV, jetS;
    private double jetDay = Double.NaN;
    private int jetOX, jetOZ;
    private JetStream jetFor;
    /** How often the per-cell jet is resampled, days; how much more often lows form under a core-speed jet. */
    public static double JET_REFRESH = 0.05, JET_SPAWN = 1.5;
    /**
     * During a long jump (/tc season set, sleeping) the jet is resampled only every JET_REFRESH_JUMP days until the last
     * quarter day: resampling every 0.05 day tripled the cost of a 48-day jump.
     */
    public static double JET_REFRESH_JUMP = 1.0;
    /** World day the current step() ends at. */
    private double stepEnd;
    /** What the last long jump did to the snow on the ground, or null (active grids only). */
    SkippedDays skipped;
    /** Snowpack (cm per in-game hour) at precipitation 1. */
    static final double SNOW_CM_PER_HOUR = 2;

    /** A moving low-pressure system. */
    public static final class Low {
        public double x, z, depth, radius;
        /** Days since it formed: it deepens for about a day, then fills. */
        public double age;
        /** Current motion (grid wind units): turns toward the steering wind over hours, so a low crosses places where
         *  the wind converges instead of rocking on the spot. */
        public double hu, hv;
        public boolean tropical;

        public Low(double x, double z, double depth, double radius, boolean tropical) {
            this.x = x; this.z = z; this.depth = depth; this.radius = radius; this.tropical = tropical;
        }
    }

    public AtmosphereGrid(ClimateSource climate, WeatherSettings s, int centreX, int centreZ, long seed, double day) {
        this.settings = s;
        this.climate = climate;
        this.random = new Random(seed);
        this.n = s.cells();
        this.cs = s.cellBlocks();
        this.gradScale = REF_CELL_BLOCKS / cs;
        this.day = day;
        int c = n * n;
        cTemp = new float[c]; cRain = new float[c]; cSun = new float[c]; cHeight = new float[c];
        cWindU = new float[c]; cWindV = new float[c]; cForest = new float[c]; cCont = new float[c];
        gradX = new float[c]; gradZ = new float[c]; valley = new float[c]; cWater = new boolean[c];
        t = new float[c]; tUp = new float[c]; q = new float[c]; u = new float[c]; v = new float[c];
        uUp = new float[c]; vUp = new float[c]; p = new float[c]; cloud = new float[c]; cover = new float[c];
        cloudBase = new float[c]; cloudTop = new float[c]; precip = new float[c]; instab = new float[c];
        shear = new float[c]; snow = new float[c]; soil = new float[c]; sst = new float[c]; fog = new float[c];
        ptype = new byte[c];
        pSnap = new float[c]; pTrend = new float[c];
        scratch = new float[c]; scratch2 = new float[c];
        fLift = new float[c]; fTemp = new float[c]; fInstab = new float[c]; fSquall = new float[c];
        usualSlope = new float[c]; usualConv = new float[c]; usualDrop = new float[c]; trough = new float[c];
        originX = Math.floorDiv(centreX, cs) * cs - n / 2 * cs;
        originZ = Math.floorDiv(centreZ, cs) * cs - n / 2 * cs;
        for (int k = 0; k < c; k++) loadClimate(k);
        for (int k = 0; k < c; k++) { deriveTerrain(k); initState(k); }
    }

    /**
     * A copy to run ahead on another thread ({@link Forecast}): the climate is copied too, so no region is asked for, and
     * new lows come from {@code seed}. It takes the simulation's own wind, and the lows of neighbouring backgrounds.
     */
    AtmosphereGrid(AtmosphereGrid o, long seed) {
        ahead = true;
        settings = o.settings; climate = o.climate; random = new Random(seed);
        n = o.n; cs = o.cs; gradScale = o.gradScale; day = o.day; originX = o.originX; originZ = o.originZ;
        cTemp = o.cTemp.clone(); cRain = o.cRain.clone(); cSun = o.cSun.clone(); cHeight = o.cHeight.clone();
        cWindU = o.cWindU.clone(); cWindV = o.cWindV.clone(); cForest = o.cForest.clone(); cCont = o.cCont.clone();
        gradX = o.gradX.clone(); gradZ = o.gradZ.clone(); valley = o.valley.clone(); cWater = o.cWater.clone();
        float[][] wind = o.ownWind != null ? o.ownWind : new float[][] {o.u, o.v, o.uUp, o.vUp};
        t = o.t.clone(); tUp = o.tUp.clone(); q = o.q.clone(); u = wind[0].clone(); v = wind[1].clone();
        uUp = wind[2].clone(); vUp = wind[3].clone(); p = o.p.clone(); cloud = o.cloud.clone(); cover = o.cover.clone();
        cloudBase = o.cloudBase.clone(); cloudTop = o.cloudTop.clone(); precip = o.precip.clone(); instab = o.instab.clone();
        shear = o.shear.clone(); snow = o.snow.clone(); soil = o.soil.clone(); sst = o.sst.clone(); fog = o.fog.clone();
        ptype = o.ptype.clone(); pSnap = o.pSnap.clone(); pTrend = o.pTrend.clone(); trendSlot = o.trendSlot;
        int c = n * n;
        scratch = new float[c]; scratch2 = new float[c];
        fLift = new float[c]; fTemp = new float[c]; fInstab = new float[c]; fSquall = new float[c];
        usualSlope = new float[c]; usualConv = new float[c]; usualDrop = new float[c]; trough = new float[c];
        jet = o.jet; jetU = o.jetU; jetV = o.jetV; jetS = o.jetS; // never changed in place
        jetDay = o.jetDay; jetOX = o.jetOX; jetOZ = o.jetOZ; jetFor = o.jetFor;
        if (o.parent == null) lows.addAll(copies(o.activeLows()));
    }

    private static List<Low> copies(List<Low> from) {
        List<Low> l = new ArrayList<>();
        for (Low o : from) {
            Low c = new Low(o.x, o.z, o.depth, o.radius, o.tropical);
            c.age = o.age; c.hu = o.hu; c.hv = o.hv;
            l.add(c);
        }
        return l;
    }

    // ---- climate anchor ----

    private void loadClimate(int k) {
        int i = k % n, j = k / n;
        climate.sample(originX + i * cs + cs / 2, originZ + j * cs + cs / 2, sample);
        cTemp[k] = sample.tempC; cRain[k] = sample.rain; cSun[k] = sample.sun; cHeight[k] = sample.height;
        cWindU[k] = sample.windU; cWindV[k] = sample.windV; cWater[k] = sample.water; cForest[k] = sample.forest;
    }

    /** Ground height of cell (i, j), sampled from the climate when it lies outside the grid. */
    private double heightAt(int i, int j) {
        if (i >= 0 && j >= 0 && i < n && j < n) return cHeight[j * n + i];
        climate.sample(originX + i * cs + cs / 2, originZ + j * cs + cs / 2, outside);
        return outside.height;
    }

    private final ClimateSource.Sample outside = new ClimateSource.Sample();

    /** Gradient, valley depth and continentality from the neighbours (needs their climate loaded). */
    private void deriveTerrain(int k) {
        int i = k % n, j = k / n;
        // Centred differences everywhere: edge cells read the ground just outside the grid. A one-sided slope at the
        // edge saw only the uphill side of a ridge or valley and lifted edge cells into rain ~7x as often (G2.1.17).
        gradX[k] = (float) ((heightAt(i + 1, j) - heightAt(i - 1, j)) / (2.0 * cs));
        gradZ[k] = (float) ((heightAt(i, j + 1) - heightAt(i, j - 1)) / (2.0 * cs));
        float sum = 0; int cnt = 0, land = 0, all = 0;
        for (int dj = -1; dj <= 1; dj++) for (int di = -1; di <= 1; di++) {
            if (di != 0 || dj != 0) { sum += (float) heightAt(i + di, j + dj); cnt++; }
        }
        valley[k] = cHeight[k] - sum / cnt;
        for (int dj = -4; dj <= 4; dj++) for (int di = -4; di <= 4; di++) {
            int a = Math.min(n - 1, Math.max(0, i + di)), b = Math.min(n - 1, Math.max(0, j + dj));
            all++;
            if (!cWater[b * n + a]) land++;
        }
        cCont[k] = cWater[k] ? 0.2f * land / all : (float) land / all;
    }

    /** Depth of the summer low (and winter high) over the middle of a landmass, hPa. */
    static final double MONSOON_HPA = 4;

    private double seasonalAmp(int k) {
        return cWater[k] ? 3 : 3 + 8 * cCont[k];
    }

    /** Day/night offset from the climate mean the surface drives at cell k (sea 1 °C, dry clear land up to 10 °C). */
    private double diurnalSwing(int k, double diur) {
        if (cWater[k]) return diur;
        double amp = (4 + 6 * (1 - clamp(cRain[k] / 1.2, 0, 1))) * (1 - 0.6 * cover[k]) * (snow[k] > 1 ? 0.5 : 1);
        return amp * diur * (0.5 + 0.5 * cSun[k]);
    }

    private double climateTemp(int k, double d) {
        double s = cWater[k] ? Season.lagged(d, settings.yearDays(), 0.125) : Season.factor(d, settings.yearDays());
        return cTemp[k] + seasonalAmp(k) * s;
    }

    /** Föhn dries the air down to this share of its normal humidity, no further: without a floor, hilly regions dried out for good. */
    static final double FOEHN_DRY = 0.85;

    private double climateHumidity(int k, double d) {
        double rh = clamp(0.45 + 0.4 * cRain[k], 0.3, 0.95);
        return qs(climateTemp(k, d)) * rh;
    }

    private void initState(int k) {
        double tc = climateTemp(k, day);
        t[k] = (float) tc;
        tUp[k] = (float) (tc - 22);
        q[k] = (float) climateHumidity(k, day);
        u[k] = cWindU[k]; v[k] = cWindV[k];
        uUp[k] = 1.8f * cWindU[k]; vUp[k] = 1.8f * cWindV[k];
        p[k] = 1013;
        pSnap[k] = Float.NaN; // no snapshot yet: the first 3-hour boundary only takes one
        pTrend[k] = 0;
        cloud[k] = 0; cover[k] = 0; precip[k] = 0; ptype[k] = NONE;
        snow[k] = 0; // no starting snowpack: every snow cover in the world comes from snow that fell (G2.2.2.4)
        soil[k] = (float) clamp(cRain[k], 0, 1);
        sst[k] = (float) tc;
        cloudBase[k] = cHeight[k] + 1000; cloudTop[k] = cloudBase[k];
    }

    // ---- moving the grid ----

    /** Scrolls the grid so (x, z) is near its centre; cells that scroll in start from the climate. */
    public void recentre(int x, int z) {
        if (!needsRecentre(x, z)) return;
        shift(Math.floorDiv(x - originX, cs) - n / 2, Math.floorDiv(z - originZ, cs) - n / 2);
    }

    /** True when {@link #recentre} would move the grid for (x, z). */
    public boolean needsRecentre(int x, int z) {
        int di = Math.floorDiv(x - originX, cs) - n / 2, dj = Math.floorDiv(z - originZ, cs) - n / 2;
        return Math.abs(di) >= n / 4 || Math.abs(dj) >= n / 4;
    }

    /** Moves the grid by (di, dj) cells. */
    public void shift(int di, int dj) {
        shiftFresh(di, dj);
    }

    /** {@link #shift}; returns which cells are new ground, or null when nothing moved. */
    private boolean[] shiftFresh(int di, int dj) {
        if (di == 0 && dj == 0) return null;
        originX += di * cs;
        originZ += dj * cs;
        float[][] fields = {cTemp, cRain, cSun, cHeight, cWindU, cWindV, cForest, t, tUp, q, u, v, uUp, vUp, p, cloud,
                cover, cloudBase, cloudTop, precip, instab, shear, snow, soil, sst, fog, pSnap, pTrend};
        boolean[] fresh = new boolean[n * n];
        for (int k = 0; k < n * n; k++) {
            int si = k % n + di, sj = k / n + dj;
            fresh[k] = si < 0 || sj < 0 || si >= n || sj >= n;
        }
        for (float[] f : fields) shiftArray(f, di, dj);
        boolean[] w = cWater.clone();
        byte[] pt = ptype.clone();
        for (int k = 0; k < n * n; k++) {
            int si = k % n + di, sj = k / n + dj;
            if (!fresh[k]) { cWater[k] = w[sj * n + si]; ptype[k] = pt[sj * n + si]; }
        }
        for (int k = 0; k < n * n; k++) if (fresh[k]) loadClimate(k);
        for (int k = 0; k < n * n; k++) deriveTerrain(k);
        for (int k = 0; k < n * n; k++) if (fresh[k]) initState(k);
        if (skipped != null) skipped.shift(di, dj, snow);
        return fresh;
    }

    private void shiftArray(float[] f, int di, int dj) {
        System.arraycopy(f, 0, scratch, 0, f.length);
        for (int k = 0; k < n * n; k++) {
            int si = k % n + di, sj = k / n + dj;
            if (si >= 0 && sj >= 0 && si < n && sj < n) f[k] = scratch[sj * n + si];
        }
    }

    // ---- the step ----

    /** Advances the sim to world time {@code newDay} (in days; fractional part 0 = sunrise). */
    public void step(double newDay) {
        step(newDay, newDay);
    }

    /** One piece of a longer jump that ends at {@code jumpEnd}. */
    void step(double newDay, double jumpEnd) {
        double dt = (newDay - day) * Season.DAY_SECONDS;
        if (parent != null && jumpEnd - day > SkippedDays.SHORTEST && (skipped == null || skipped.id != SkippedDays.idOf(jumpEnd))) {
            skipped = new SkippedDays(jumpEnd, n, snow);
        }
        day = newDay;
        stepEnd = jumpEnd;
        if (dt <= 0) return;
        // Large jumps (time-lapse, /time set) are taken in pieces so nothing explodes.
        anomStale = true;
        int sub = (int) Math.ceil(dt / (ahead ? AHEAD_STEP : 30) - 1e-9);
        double h = dt / sub;
        for (int s = 0; s < sub; s++) substep(h, newDay - (sub - 1 - s) * h / Season.DAY_SECONDS);
        long slot = (long) Math.floor(newDay * 8); // every 3 in-game hours
        if (slot != trendSlot) {
            // A jump of more than one 3-hour slot (/time set, sleeping, /tc season set) has no meaningful trend: restart it.
            boolean first = trendSlot == Long.MIN_VALUE || slot - trendSlot != 1;
            trendSlot = slot;
            for (int k = 0; k < n * n; k++) {
                pTrend[k] = first || Float.isNaN(pSnap[k]) ? 0 : p[k] - pSnap[k];
                pSnap[k] = p[k];
            }
        }
    }

    /** True for a copy that runs ahead for a {@link Forecast}. */
    private boolean ahead;
    /**
     * Longest step of such a copy, seconds, and the game's own. At 30 s the wind overshot where air streams meet, which made too
     * much rain on coasts: 70% of days foreseen, 60% came (G2.4.2.2).
     */
    static final double AHEAD_STEP = 15, GAME_STEP = 2;

    /** How much of the way a value goes in {@code dt} seconds that follows another with this lag; when running ahead, as far as the game's short steps take it. */
    private double caughtUp(double dt, double lag) {
        return ahead ? 1 - Math.pow(1 - GAME_STEP / lag, dt / GAME_STEP) : Math.min(1, dt / lag);
    }

    private void substep(double dt, double d) {
        int c = n * n;
        double frac = d - Math.floor(d);
        double sunNow = Season.sunHeight(frac), diur = Season.diurnal(frac);
        boolean night = sunNow == 0;
        double yearDays = settings.yearDays();
        double wt = caughtUp(dt, WIND_LAG), fc = caughtUp(dt, 120);

        computeFronts();
        refreshUsual(d);

        // 1-2. Sunlight, relaxation toward the seasonal climate, föhn and katabatic effects.
        double meanT = 0;
        for (int k = 0; k < c; k++) {
            double tClim = climateTemp(k, d);
            double speed = Math.hypot(u[k], v[k]);
            double dot = u[k] * gradX[k] + v[k] * gradZ[k];
            double drop = -dot - usualDrop[k]; // how fast the air comes down a slope beyond what is usual here
            double target = tClim;
            target += diurnalSwing(k, diur) + fTemp[k];
            if (!cWater[k]) {
                if (drop > 0.02) target += Math.min(6, drop * 60);                       // föhn: descending air warms
                if (night && valley[k] < -20 && speed < 0.4) target -= Math.min(6, -valley[k] / 40); // katabatic pooling
            }
            double tau = (cWater[k] ? 0.15 : 0.1) * Season.DAY_SECONDS;
            t[k] += (float) ((target - t[k]) * Math.min(1, dt / tau));
            double upTarget = tClim - 22 + 0.3 * (t[k] - tClim);
            tUp[k] += (float) ((upTarget - tUp[k]) * Math.min(1, dt / Season.DAY_SECONDS));
            double qTau = 3 * Season.DAY_SECONDS;
            q[k] += (float) ((climateHumidity(k, d) - q[k]) * Math.min(1, dt / qTau));
            if (!cWater[k] && drop > 0.02 && q[k] > FOEHN_DRY * climateHumidity(k, d)) q[k] *= (float) Math.max(0.9, 1 - dt / 600 * 0.2);        // föhn dries
            // 9. Sea-surface temperature lags the air by weeks.
            if (cWater[k]) {
                // The 20-day relaxation itself lags ~1/7 year behind this target: warmest just after summer.
                double sstTarget = cTemp[k] + 1.2 * seasonalAmp(k) * Season.factor(d, yearDays);
                sst[k] += (float) ((sstTarget - sst[k]) * Math.min(1, dt / (20 * Season.DAY_SECONDS)));
            }
            meanT += t[k];
        }
        meanT /= c;

        // 3. Pressure: warm → low, land stronger than sea, plus moving lows. Over whole landmasses the season adds a broad
        // thermal low in summer and high in winter: the monsoon's onshore and offshore winds.
        double monsoon = MONSOON_HPA * Season.factor(d, yearDays);
        for (int k = 0; k < c; k++) {
            double pk = 1013 - 0.8 * (t[k] - meanT) * (cWater[k] ? 0.5 : 1) - monsoon * cCont[k];
            int i = k % n, j = k / n;
            double x = originX + (i + 0.5) * cs, z = originZ + (j + 0.5) * cs;
            for (Low l : activeLows()) pk -= l.depth * gauss(x - l.x, z - l.z, l.radius);
            p[k] = (float) pk;
        }
        double ang = Math.toRadians(settings.coriolisDeg()) * settings.spin();
        double ca = Math.cos(ang), sa = Math.sin(ang);
        refreshJet(d);
        refreshTroughs(d);
        for (int k = 0; k < c; k++) {
            int i = k % n, j = k / n;
            int il = Math.max(0, i - 1), ir = Math.min(n - 1, i + 1), jl = Math.max(0, j - 1), jr = Math.min(n - 1, j + 1);
            double gx = -(p[j * n + ir] - p[j * n + il]) / (ir - il) * gradScale, gz = -(p[jr * n + i] - p[jl * n + i]) / (jr - jl) * gradScale;
            // Pressure-gradient flow turned by the Coriolis angle (spin sets the side).
            double wu = gx * ca - gz * sa, wv = gx * sa + gz * ca;
            double ground = overGround(k, wu, wv);
            double tu = (0.6 * cWindU[k] + 0.5 * wu) * ground, tv = (0.6 * cWindV[k] + 0.5 * wv) * ground;
            double ts = Math.hypot(tu, tv);
            // Squall gusts along cold fronts.
            if (fSquall[k] > 0) { tu *= 1 + 0.5 * fSquall[k]; tv *= 1 + 0.5 * fSquall[k]; ts *= 1 + 0.5 * fSquall[k]; }
            if (ts > MAX_WIND) { tu *= MAX_WIND / ts; tv *= MAX_WIND / ts; }
            // Surface wind catches up with the pressure in ~40 s: at 120 s a passing storm's gale came minutes late (G2.1.26).
            u[k] += (float) ((tu - u[k]) * wt);
            v[k] += (float) ((tv - v[k]) * wt);
            double uu = 1.8 * cWindU[k] + 0.8 * wu, vu = 1.8 * cWindV[k] + 0.8 * wv;
            // The jet stream adds to the upper wind (storm track, shear at its edge).
            if (jetU != null) { uu += jetU[k]; vu += jetV[k]; }
            uUp[k] += (float) ((uu - uUp[k]) * wt);
            vUp[k] += (float) ((vu - vUp[k]) * wt);
            shear[k] = (float) Math.hypot(uUp[k] - u[k], vUp[k] - v[k]);
        }

        // 4. Advection (semi-Lagrangian), surface wind for heat and moisture, mean wind for clouds.
        // Heat moves as the anomaly from each cell's climate: the climate map already holds the mean transport, so moving
        // absolute temperature counted it twice (mountain or cool-sea air dragged a 31 °C tropical coast down to 16 °C).
        // Warm and cold spells still travel with the wind.
        float[] clim = scratch2;
        // The local day/night swing stays put too: it is the ground's doing (midday land heat smeared 4 °C over the sea).
        for (int k = 0; k < c; k++) { clim[k] = (float) (climateTemp(k, d) + diurnalSwing(k, diur)); t[k] -= clim[k]; }
        advect(t, u, v, null, null, dt);
        for (int k = 0; k < c; k++) t[k] += clim[k];
        // Moisture likewise, as its ratio to the climate's: carried as plain g/kg, cold highland air (which holds little
        // water) dried the warm land below it to a third of its normal humidity, and it almost never rained (G2.1.24).
        for (int k = 0; k < c; k++) { clim[k] = (float) Math.max(0.01, climateHumidity(k, d)); q[k] /= clim[k]; }
        advect(q, u, v, null, null, dt);
        for (int k = 0; k < c; k++) q[k] *= clim[k];
        advect(cloud, u, v, uUp, vUp, dt);
        if (parent != null) nudgeToParent(dt);

        // 5-8. Evaporation, lift, clouds, precipitation, ground.
        for (int k = 0; k < c; k++) {
            int i = k % n, j = k / n;
            double speed = Math.hypot(u[k], v[k]);
            double sat0 = qs(t[k]);
            double evap;
            if (cWater[k]) evap = Math.max(0, 0.85 * qs(sst[k]) - q[k]) * (0.3 + speed) * 0.15;
            // Frozen ground gives no evaporation, so high cold ranges dried to ~25% humidity and hardly ever snowed
            // (G2.1.28): the climate's humidity there, set at its mean temperature, is ~25% of what the air holds. Up high,
            // moist air crossing aloft and snow turning to vapour keep it near HIGH_COLD_RH, less where the climate is dry (rain shadow, G2.1.31).
            else if (t[k] < -2) evap = Math.max(0, Math.min(HIGH_COLD_RH, 0.4 + 0.7 * cRain[k]) * sat0 - q[k]) * HIGH_COLD_MOISTEN * highFactor(k);
            else evap = Math.max(0, sat0 - q[k]) * (0.6 * soil[k] + 0.4 * cForest[k]) * 0.3 * (1 - 0.8 * (1 - clamp(cRain[k] / 0.4, 0, 1)));
            q[k] += (float) (evap * dt / Season.DAY_SECONDS);

            double rh = q[k] / sat0;
            instab[k] = (float) Math.max(0, (t[k] - tUp[k] - 18) * clamp(rh, 0, 1) + Math.max(0, q[k] - 14) * 0.3 + fInstab[k] + TROUGH_INSTAB * trough[k] * clamp(rh, 0, 1));
            double orog = Math.max(0, u[k] * gradX[k] + v[k] * gradZ[k] - usualSlope[k]);
            int il = Math.max(0, i - 1), ir = Math.min(n - 1, i + 1), jl = Math.max(0, j - 1), jr = Math.min(n - 1, j + 1);
            double div = ((u[j * n + ir] - u[j * n + il]) / (ir - il) + (v[jr * n + i] - v[jl * n + i]) / (jr - jl)) * gradScale;
            double x = originX + (i + 0.5) * cs, z = originZ + (j + 0.5) * cs;
            double system = 0, near = 0, trop = 0;
            // Lift (and rain) only near a low's core: the wide pressure tails of several lows lifted whole regions for days.
            for (Low l : activeLows()) {
                system += l.depth * gauss(x - l.x, z - l.z, 0.6 * l.radius);
                near += l.depth * gauss(x - l.x, z - l.z, l.radius);
                // Tropical lows have no fronts; their towers stand round the core (eyewall and rain bands) (G2.1.27).
                if (l.tropical) trop += l.depth * gauss(x - l.x, z - l.z, 0.7 * l.radius);
            }
            double tropInstab = Math.min(TROPICAL_INSTAB_MAX, TROPICAL_INSTAB * trop);
            // Between lows and troughs the air sinks slowly, so a slope, a convergence line or a hot afternoon alone makes no rain there.
            double restless = Math.max(trough[k], Math.min(1, near / 5));
            // Convection fires with daytime heating over land; the sea is wet and warm from below day and night, so under a trough
            // or low it makes showers at any hour (at 0.6 cold seas got half their rain, G2.1.31).
            double convective = cWater[k] ? 1.5 : 0.5 + 0.8 * Math.max(0, diur);
            double liftCool = clamp(restless * (Math.min(5, orog * 50) + Math.min(4, Math.max(0, -div - usualConv[k]) * 8) + 0.6 * instab[k] * convective) + TROUGH_LIFT * trough[k] + LOW_LIFT * system + fLift[k], 0, 25);
            // Added after the lift: the core already rains hard, this only builds the towers and the thunder.
            instab[k] += (float) tropInstab;
            double sat = qs(t[k] - liftCool);
            if (q[k] > sat) {
                double cond = (q[k] - sat) * fc;
                cloud[k] += (float) cond; q[k] -= (float) cond;
            } else if (cloud[k] > 0) {
                double ev = Math.min(cloud[k], (sat - q[k]) * fc * 0.5);
                cloud[k] -= (float) ev; q[k] += (float) ev;
            }
            // Cold air holds so little water that its clouds never reached the warm-air threshold: it hardly ever snowed.
            double thr = 0.4 * clamp(sat0 / 8, COLD_THRESHOLD_FLOOR, 1);
            // High frozen ground: ice clouds snow out readily (the ice crystals grow on the cloud water), so the little
            // water cold air holds still falls as frequent light snow (G2.1.28). Lowland snow is left as it was.
            double hf = t[k] < -2 && !cWater[k] ? highFactor(k) : 0;
            thr *= 1 - 0.5 * hf;
            double pr = Math.max(0, cloud[k] - thr) * 1.5 * (1 + hf) + (instab[k] > 6 ? Math.max(0, cloud[k] - 0.2) * 0.5 : 0);
            // Of the water in warm clouds a smaller share reaches the ground: they mix with dry air and carry ice away aloft. Without this
            // rain followed the water the air holds, and hot land got twice its share, cold sea half (G2.1.31).
            double fall = Math.max(0, pr * RAIN_YIELD * Math.pow(Math.max(4, sat0), -WARM_LOSS) - DRIZZLE_LOST * Math.min(1, sat0 / 6));
            precip[k] = (float) Math.min(2, fall);
            // Rain-out uses the uncapped rate: capping it let cloud water pile up without limit under steady lift
            // (50+ g/kg, a cell stuck at maximum rain for days).
            cloud[k] = (float) Math.max(0, cloud[k] - pr * dt / 600);
            double rhLift = q[k] / sat;
            cover[k] = (float) clamp((rhLift - 0.68) / 0.32 + cloud[k] / 0.5, 0, 1);
            double dew = dewPoint(q[k]);
            cloudBase[k] = (float) (Math.max(0, cHeight[k]) + Math.max(100, 125 * (t[k] - dew)));
            cloudTop[k] = (float) (cloudBase[k] + cover[k] * (500 + 2500 * Math.min(1, instab[k] / 10)));

            // Precipitation type from the temperature profile.
            byte type = NONE;
            if (precip[k] > 0.02) {
                double mid = tUp[k] + 14; // ~1.2 km up
                if (instab[k] - tropInstab > 8 && shear[k] > 0.6 && precip[k] > 0.6 && t[k] > 5) type = HAIL;
                else if (t[k] <= 0 && mid > 0.5) type = FREEZING_RAIN;
                else if (t[k] <= 0.5) type = SNOW;
                else if (t[k] <= 2.5) type = SLEET;
                else type = RAIN;
            }
            ptype[k] = type;

            // Fog: saturated calm air (valleys at night), warm air over cold water.
            double rhs = q[k] / sat0;
            // Radiation fog: near-saturated, light wind, clear night or early morning; valleys pool the cold moist air.
            double rhFog = rhs + (!cWater[k] && valley[k] < -20 ? 0.1 : 0) + (night || frac < 0.12 ? 0.08 : 0);
            double f = clamp((rhFog - 0.8) / 0.1, 0, 1) * clamp(1.3 - speed / 0.6, 0, 1) * (1 - 0.4 * cover[k]);
            if (cWater[k] && t[k] > sst[k] + 2) f = Math.max(f, clamp((t[k] - sst[k] - 2) / 4, 0, 1) * clamp(rhs / 0.9, 0, 1));
            fog[k] = (float) f;

            // Ground: snowpack and soil moisture.
            double hours = dt / 50.0; // one in-game hour = 50 s
            if (!cWater[k]) {
                if (type == SNOW) snow[k] += (float) (precip[k] * SNOW_CM_PER_HOUR * hours);
                if (t[k] > 0) snow[k] = (float) Math.max(0, snow[k] - (0.3 * t[k] + 2 * sunNow * cSun[k]) * hours);
                if (skipped != null) skipped.add(k, t[k], precip[k], snow[k], dt);
                if (type == RAIN || type == SLEET || type == FREEZING_RAIN || type == HAIL) soil[k] += (float) (precip[k] * 0.03 * hours);
                soil[k] = (float) clamp(soil[k] - evap * 0.002 * hours, 0, 1);
            }
        }

        if (parent == null) updateLows(dt, yearDays, d);
    }

    // ---- the usual wind ----

    /** What forest, slopes, lee sides and valleys leave of a wind at the ground (friction and gaps), for the pressure part (wu, wv) of the wind. */
    private double overGround(int k, double wu, double wv) {
        double friction = 1 - 0.4 * cForest[k] - 0.3 * Math.min(1, Math.hypot(gradX[k], gradZ[k]) * 5);
        // Lee calm: air under a ridge it has just crossed slows down; gaps (valleys) speed up.
        double dot = ((0.6 * cWindU[k] + 0.5 * wu) * gradX[k] + (0.6 * cWindV[k] + 0.5 * wv) * gradZ[k]) * friction;
        if (dot < 0) friction *= 1 - Math.min(0.5, -dot * 8);
        return valley[k] < -30 ? friction * 1.2 : friction;
    }

    /** How fast the wind usual for the season climbs or comes down the slope of each cell, and how much of it meets there. */
    final float[] usualSlope, usualConv, usualDrop;
    private double usualDay = Double.NaN;
    private int usualOX, usualOZ;

    /**
     * The wind this place has in this season without any weather. The rain it brings to its slopes and where it meets is in the climate map
     * already (wetter air there): lifting the air for it once more made it rain on the same cells for months (G2.1.30).
     * Its föhn is in the climate too: warming lee slopes all year kept ranges 3-4 °C above their climate, and too moist (G2.1.31).
     */
    private void refreshUsual(double d) {
        d = Math.floor(d * 4) / 4; // by the clock, so a copy or a loaded grid gets the same at the same moment
        if (d == usualDay && usualOX == originX && usualOZ == originZ) return;
        usualDay = d; usualOX = originX; usualOZ = originZ;
        int c = n * n;
        float[] ps = new float[c], us = new float[c], vs = new float[c];
        double mean = 0, monsoon = MONSOON_HPA * Season.factor(d, settings.yearDays());
        for (int k = 0; k < c; k++) mean += climateTemp(k, d) / c;
        for (int k = 0; k < c; k++) ps[k] = (float) (-0.8 * (climateTemp(k, d) - mean) * (cWater[k] ? 0.5 : 1) - monsoon * cCont[k]);
        double ang = Math.toRadians(settings.coriolisDeg()) * settings.spin(), ca = Math.cos(ang), sa = Math.sin(ang);
        for (int k = 0; k < c; k++) {
            double gx = -across(ps, k), gz = -down(ps, k), wu = gx * ca - gz * sa, wv = gx * sa + gz * ca, ground = overGround(k, wu, wv);
            double tu = (0.6 * cWindU[k] + 0.5 * wu) * ground, tv = (0.6 * cWindV[k] + 0.5 * wv) * ground, s = Math.hypot(tu, tv);
            if (s > MAX_WIND) { tu *= MAX_WIND / s; tv *= MAX_WIND / s; }
            us[k] = (float) tu; vs[k] = (float) tv;
        }
        for (int k = 0; k < c; k++) {
            usualSlope[k] = (float) Math.max(0, us[k] * gradX[k] + vs[k] * gradZ[k]);
            usualDrop[k] = (float) Math.max(0, -us[k] * gradX[k] - vs[k] * gradZ[k]);
            usualConv[k] = (float) Math.max(0, -across(us, k) - down(vs, k));
        }
    }

    /** Change of a field per 256 blocks to the east and to the south, from the cells on both sides. */
    private double across(float[] f, int k) {
        int i = k % n, l = Math.max(0, i - 1), r = Math.min(n - 1, i + 1);
        return (f[k - i + r] - f[k - i + l]) / (r - l) * gradScale;
    }

    private double down(float[] f, int k) {
        int j = k / n, l = Math.max(0, j - 1), r = Math.min(n - 1, j + 1);
        return (f[k + (r - j) * n] - f[k + (l - j) * n]) / (r - l) * gradScale;
    }

    // ---- troughs ----

    /** Extra cooling by lift (°C) and extra instability (cold air aloft) in the middle of a trough. */
    static final double TROUGH_LIFT = 6.5, TROUGH_INSTAB = 5;
    /** Width of the pattern (blocks), its speed (blocks/s; 12 = 14 km a day), and from where in the noise (-1 to 1) a trough begins and is full. */
    static final double TROUGH_SIZE = 9000, TROUGH_SPEED = 12, TROUGH_FROM = 0.58, TROUGH_FULL = 0.75;

    /** 0 (settled air, sinking slowly) to 1 (middle of a trough) per cell. */
    final float[] trough;
    private double troughDay = Double.NaN;
    private int troughOX, troughOZ;
    private Simplex troughs;
    private JetStream troughsFor;
    private double troughX, troughZ;

    /**
     * Troughs aloft: areas of a few km where the air is unsettled for some hours, which wander over the land and bring showers between the
     * lows. They come from the seed, the place and the day alone, so all grids, forecasts and saved worlds agree on them.
     */
    private void refreshTroughs(double d) {
        d = Math.floor(d * 150) / 150; // every 8 s, by the clock as well
        if (d == troughDay && troughOX == originX && troughOZ == originZ && troughsFor == jet) return;
        troughDay = d; troughOX = originX; troughOZ = originZ;
        if (troughs == null || troughsFor != jet) {
            troughsFor = jet;
            long seed = jet == null ? 0 : jet.seed;
            troughs = new Simplex(seed ^ 0x7120_06L);
            double a = 2 * Math.PI * Simplex.hash01(seed ^ 0x7120_07L, 0, 0);
            troughX = Math.cos(a); troughZ = Math.sin(a);
        }
        double way = d * Season.DAY_SECONDS * TROUGH_SPEED;
        for (int k = 0; k < n * n; k++) {
            double x = originX + (k % n + 0.5) * cs, z = originZ + (k / n + 0.5) * cs;
            // Two sets of waves that cross: troughs move, grow and fade.
            double v = (troughs.noise((x - troughX * way) / TROUGH_SIZE, (z - troughZ * way) / TROUGH_SIZE)
                    + troughs.noise((x + troughZ * way) / TROUGH_SIZE + 500, (z - troughX * way) / TROUGH_SIZE - 500)) * 0.7, f = clamp((v - TROUGH_FROM) / (TROUGH_FULL - TROUGH_FROM), 0, 1);
            trough[k] = (float) (f * f * (3 - 2 * f));
        }
    }

    // ---- fronts ----

    /** Per-cell frontal effects for this sub-step (see {@link Fronts}). */
    public final float[] fLift, fTemp, fInstab, fSquall;

    void computeFronts() {
        java.util.Arrays.fill(fLift, 0); java.util.Arrays.fill(fTemp, 0);
        java.util.Arrays.fill(fInstab, 0); java.util.Arrays.fill(fSquall, 0);
        List<Low> ls = activeLows();
        if (ls.isEmpty()) return;
        List<Fronts.Shape> fronts = new ArrayList<>();
        for (Low l : ls) {
            Fronts.Shape f = Fronts.Shape.of(l, settings.spin());
            if (f != null) fronts.add(f);
        }
        if (fronts.isEmpty()) return;
        Fronts.Effect e = new Fronts.Effect();
        for (int k = 0; k < n * n; k++) {
            double x = originX + (k % n + 0.5) * cs, z = originZ + (k / n + 0.5) * cs;
            e.clear();
            for (Fronts.Shape f : fronts) f.add(x, z, e);
            fLift[k] = (float) e.lift; fTemp[k] = (float) e.temp; fInstab[k] = (float) e.instab; fSquall[k] = (float) e.squall;
        }
    }

    // ---- coupling to the background grid ----

    /** Coarse grid around this one; it owns the weather systems and feeds the edges. Null for a stand-alone grid. */
    private AtmosphereGrid parent;
    /** Per-cell anomaly scratch, filled when a child grid reads this grid. */
    private float[] anomT, anomQ;
    private boolean anomStale = true;
    /** Most lows alive on one grid. */
    static final int MAX_LOWS = 10;
    /** Strongest surface wind (grid units, x10 = m/s): uneven gradients at grid edges reached 30-40 m/s. */
    static final double MAX_WIND = 2.4;
    /** Instability per hPa of tropical-low depth near its core, and its cap: thunder and towers, no hail (G2.1.27). */
    static final double TROPICAL_INSTAB = 0.2, TROPICAL_INSTAB_MAX = 7;
    /** Frozen high ground: how fast (per day) its air regains the climate's humidity, and from what height (blocks). */
    static final double HIGH_COLD_MOISTEN = 20, HIGH_FROM = 150, HIGH_COLD_RH = 0.74;
    /** Rain per g/kg of falling cloud water, how much less of it warm air gives, and the drizzle that dries up on its way down (less in cold air, which takes up little). */
    static final double RAIN_YIELD = 5, WARM_LOSS = 0.6, DRIZZLE_LOST = 0.06;
    /** Lowest rain threshold, as a share of the warm-air one (cold air holds little water). */
    static final double COLD_THRESHOLD_FLOOR = 0.1;
    /** Seconds the wind takes to follow the pressure field. */
    static final double WIND_LAG = 40;
    /** Cells from the edge over which the state is pulled strongly toward the parent. */
    public static final int EDGE_CELLS = 3;

    /** Couples this grid to a coarser background grid that covers it. */
    public void setParent(AtmosphereGrid parent) {
        this.parent = parent;
        lows.clear();
    }

    /** Resamples the jet at the cell centres when the day moved on, the grid moved or the jet changed. */
    private void refreshJet(double d) {
        JetStream j = jet;
        if (j == null) { jetU = jetV = jetS = null; jetFor = null; return; }
        double every = stepEnd - d > 0.25 ? JET_REFRESH_JUMP : JET_REFRESH;
        if (j == jetFor && jetU != null && originX == jetOX && originZ == jetOZ && Math.abs(d - jetDay) < every) return;
        int c = n * n;
        float[] ju = new float[c], jv = new float[c], js = new float[c];
        JetStream.Sample s = new JetStream.Sample();
        for (int k = 0; k < c; k++) {
            j.sample(originX + (k % n + 0.5) * cs, originZ + (k / n + 0.5) * cs, d, settings.yearDays(), s);
            ju[k] = (float) s.u; jv[k] = (float) s.v; js[k] = (float) s.speed;
        }
        jetU = ju; jetV = jv; jetS = js;
        jetFor = j; jetDay = d; jetOX = originX; jetOZ = originZ;
    }

    /** Wind blends from the surface wind to the upper wind (with the jet) between these heights (Y). */
    public static double UPPER_WIND_FROM_Y = 900, UPPER_WIND_AT_Y = 1500;

    /** How much of the upper wind a point at height y feels: 0 below Y 900, 1 above Y 1,500, smooth between. */
    public static double upperShare(double y) {
        double f = Math.max(0, Math.min(1, (y - UPPER_WIND_FROM_Y) / (UPPER_WIND_AT_Y - UPPER_WIND_FROM_Y)));
        return f * f * (3 - 2 * f);
    }

    /** Wind at block (x, y, z), weather units: the surface wind, blending into the upper wind and jet up high. */
    public float[] windAt(double x, double y, double z) {
        double f = upperShare(y);
        float su = sampleAt(u, x, z), sv = sampleAt(v, x, z);
        if (f == 0) return new float[] {su, sv};
        return new float[] {(float) (su + (sampleAt(uUp, x, z) - su) * f), (float) (sv + (sampleAt(vUp, x, z) - sv) * f)};
    }

    /** Jet speed added at cell k (weather units), 0 without a jet. */
    public float jetSpeedAt(int k) {
        float[] s = jetS;
        return s == null ? 0 : s[k];
    }

    /** The jet at (x, z) today, or null without a jet. */
    public JetStream.Sample jetAt(double x, double z) {
        JetStream j = jet;
        return j == null ? null : j.sample(x, z, day, settings.yearDays());
    }

    public AtmosphereGrid parent() {
        return parent;
    }

    /** Lows acting on this grid: the parent's when coupled (systems form out of sight and drift in). */
    public List<Low> activeLows() {
        if (parent != null) return parent.activeLows();
        return seenLows != null ? seenLows : lows;
    }

    /**
     * Inflow from the background: near the edges temperature, humidity and cloud relax quickly toward the parent's
     * (as anomalies from each grid's own climate, so the finer terrain is kept); inside, slowly.
     */
    private void nudgeToParent(double dt) {
        AtmosphereGrid pg = parent;
        // The parent's anomalies per parent cell, then sampled: sampling the field and subtracting one cell's climate
        // would invent anomalies of up to half the climate step between neighbouring 1,024-block cells (coasts, ranges).
        if (pg.anomT == null) { pg.anomT = new float[pg.n * pg.n]; pg.anomQ = new float[pg.n * pg.n]; }
        float[] pt = pg.anomT, pq = pg.anomQ;
        // The parent is stepped before this grid and holds still during our sub-steps: build its fields once per step.
        double pdiur = Season.diurnal(pg.day - Math.floor(pg.day));
        double diur = Season.diurnal(day - Math.floor(day));
        if (anomStale) for (int k = 0; k < pg.n * pg.n; k++) {
            // Weather only: each grid adds its own day/night swing (a coarse coast cell mixes land's swing into the sea).
            pt[k] = (float) (pg.t[k] - pg.climateTemp(k, pg.day) - pg.diurnalSwing(k, pdiur));
            pq[k] = (float) (pg.q[k] / Math.max(0.01, pg.climateHumidity(k, pg.day)));
        }
        anomStale = false;
        for (int k = 0; k < n * n; k++) {
            int i = k % n, j = k / n;
            int edge = Math.min(Math.min(i, j), Math.min(n - 1 - i, n - 1 - j));
            double tau = edge < EDGE_CELLS ? 300 * (1 + edge) : Season.DAY_SECONDS;
            double w = Math.min(1, dt / tau);
            double x = originX + (i + 0.5) * cs, z = originZ + (j + 0.5) * cs;
            int pk = pg.cellAt(x, z);
            if (pk < 0) continue;
            double tAnom = pg.sampleAt(pt, x, z);
            t[k] += (float) ((climateTemp(k, day) + diurnalSwing(k, diur) + tAnom - t[k]) * w);
            double qRatio = pg.sampleAt(pq, x, z);
            q[k] += (float) ((climateHumidity(k, day) * qRatio - q[k]) * w);
            cloud[k] += (float) ((pg.sampleAt(pg.cloud, x, z) - cloud[k]) * w);
            tUp[k] += (float) ((pg.sampleAt(pg.tUp, x, z) - tUp[k]) * w);
        }
    }

    /** The simulation's own wind while a fixed one is shown, or null. */
    private float[][] ownWind;

    /** Test tool: every reading gives this wind (weather units) at all heights, until {@link #freeWind}. Not for a running step. */
    void fixWind(float wu, float wv) {
        if (ownWind == null) ownWind = new float[][] {u.clone(), v.clone(), uUp.clone(), vUp.clone()};
        java.util.Arrays.fill(u, wu); java.util.Arrays.fill(uUp, wu);
        java.util.Arrays.fill(v, wv); java.util.Arrays.fill(vUp, wv);
    }

    /** Puts the simulation's own wind back. */
    void freeWind() {
        if (ownWind == null) return;
        float[][] to = {u, v, uUp, vUp};
        for (int i = 0; i < to.length; i++) System.arraycopy(ownWind[i], 0, to[i], 0, to[i].length);
        ownWind = null;
    }

    /** Within {@code reach} blocks of (x, z): fills the air with moisture and cloud, or dries it and takes the cloud away. */
    void moisten(double x, double z, double reach, boolean wet) {
        for (int k = 0; k < n * n; k++) {
            double dx = originX + (k % n + 0.5) * cs - x, dz = originZ + (k / n + 0.5) * cs - z;
            if (Math.hypot(dx, dz) > reach + cs) continue;
            double sat = qs(t[k]);
            if (wet) {
                q[k] = (float) Math.max(q[k], sat);
                cloud[k] = Math.max(cloud[k], ORDERED_CLOUD);
            } else {
                q[k] = (float) Math.min(q[k], 0.4 * sat);
                cloud[k] = cover[k] = precip[k] = fog[k] = 0;
                ptype[k] = NONE;
            }
        }
    }

    /**
     * Within {@code reach} blocks of (x, z): brings cold air in aloft until the saturated air below is unstable enough to
     * thunder under the test storm ({@link #STORM_INSTAB}). Cold weather is stable by itself; this is how real thundersnow
     * starts. Air that is unstable enough already stays as it is, and the upper air recovers within about a day.
     */
    void unsettle(double x, double z, double reach) {
        for (int k = 0; k < n * n; k++) {
            double dx = originX + (k % n + 0.5) * cs - x, dz = originZ + (k / n + 0.5) * cs - z;
            if (Math.hypot(dx, dz) <= reach + cs) tUp[k] = (float) Math.min(tUp[k], t[k] - 18 - STORM_INSTAB);
        }
    }

    /**
     * Keeps ordered weather going around (x, z) after a step ({@link WeatherGrids.Hold}): full strength in the inner two
     * thirds of {@code reach}, fading out to its edge so no wall of weather stands there. {@code strength} 1 = held, down
     * to 0 = natural. Limits instead of set values: weather that already is as asked stays as it is.
     */
    void hold(double x, double z, double reach, WeatherGrids.Order order, double strength) {
        for (int k = 0; k < n * n; k++) {
            double dx = originX + (k % n + 0.5) * cs - x, dz = originZ + (k / n + 0.5) * cs - z;
            double w = strength * clamp((reach + cs - Math.hypot(dx, dz)) / (0.35 * reach), 0, 1), free = 1 - w;
            if (w <= 0) continue;
            double sat = qs(t[k]);
            if (order == WeatherGrids.Order.CLEAR) {
                q[k] = (float) Math.min(q[k], sat * (1 - 0.6 * w));
                cloud[k] = (float) Math.min(cloud[k], 2 * free);
                cover[k] = (float) Math.min(cover[k], free);
                fog[k] = (float) Math.min(fog[k], free);
                precip[k] = (float) Math.min(precip[k], 2 * free);
                if (precip[k] <= 0.02) ptype[k] = NONE;
                continue;
            }
            boolean thunder = order == WeatherGrids.Order.THUNDER;
            q[k] = (float) Math.max(q[k], sat * w);
            cloud[k] = (float) Math.max(cloud[k], (thunder ? ORDERED_CLOUD : HELD_RAIN_CLOUD) * w);
            if (thunder) {
                // The air's own instability stays below hail's; what makes it thunder is added after the step.
                double own = STORM_INSTAB - 0.3 * Math.max(0, q[k] - 14);
                tUp[k] = (float) Math.min(tUp[k], t[k] - 18 - own + 30 * free);
                instab[k] = (float) Math.max(instab[k], HELD_THUNDER_INSTAB * w);
            } else {
                tUp[k] = (float) Math.max(tUp[k], t[k] - 20 - 30 * free);
                instab[k] = (float) Math.min(instab[k], STORM_INSTAB + 30 * free); // rain, not a thunderstorm
            }
        }
    }

    /** Cloud water (g/kg) that keeps ordered rain falling, and the instability of ordered thunder. */
    private static final float HELD_RAIN_CLOUD = 0.8f, HELD_THUNDER_INSTAB = 11;

    /** The live state, to put back after new ground was settled. */
    record Kept(float[][] fields, byte[] ptype, List<Low> lows, long trendSlot) {}

    Kept keep() {
        float[][] f = savedFields();
        for (int i = 0; i < f.length; i++) f[i] = f[i].clone();
        return new Kept(f, ptype.clone(), copies(lows), trendSlot);
    }

    /** Puts everything back as it was, except the cells of {@code fresh} (null = none). */
    void putBack(Kept was, boolean[] fresh) {
        float[][] f = savedFields();
        for (int k = 0; k < n * n; k++) {
            if (fresh != null && fresh[k]) continue;
            for (int i = 0; i < f.length; i++) f[i][k] = was.fields[i][k];
            ptype[k] = was.ptype[k];
        }
        lows.clear();
        lows.addAll(was.lows);
        trendSlot = was.trendSlot;
    }

    /** Instability /weather thunder gives the air before the storm adds its own; below 8, where hail starts. */
    static final double STORM_INSTAB = 7;

    /** Cloud water /weather rain starts with, g/kg: heavy rain at once. */
    private static final float ORDERED_CLOUD = 1.2f;

    // ---- several grids of one size (WeatherGrids) ----

    /** Lows of this grid and of the backgrounds near it; null when there are none near, then {@link #lows} is used. */
    List<Low> seenLows;
    /** Other grids of the same size that overlap this one. */
    List<AtmosphereGrid> peers = List.of();
    /** Blended copies of the state, kept between steps. */
    private float[][] mix;
    private byte[] mixType;

    /** Cells between block (x, z) and the nearest edge of the grid; negative outside. */
    double inside(double x, double z) {
        double i = (x - originX) / cs, j = (z - originZ) / cs;
        return Math.min(Math.min(i, j), Math.min(n - i, n - j));
    }

    int centreX() { return originX + n / 2 * cs; }

    int centreZ() { return originZ + n / 2 * cs; }

    /** Centres the grid on (x, z) at once; returns which cells are new ground, or null when nothing moved. */
    boolean[] moveTo(int x, int z) {
        return shiftFresh(Math.floorDiv(x - originX, cs) - n / 2, Math.floorDiv(z - originZ, cs) - n / 2);
    }

    /** Only the grid that has a place nearest its middle starts lows there, so an overlap does not get twice as many. */
    private boolean owns(double x, double z) {
        if (peers.isEmpty()) return true;
        double own = inside(x, z);
        for (AtmosphereGrid g : peers) if (g.inside(x, z) > own) return false;
        return true;
    }

    /** Takes over the live state of the cells another grid of the same size also covers ({@code only} null = all of them). */
    void copyFrom(AtmosphereGrid o, boolean[] only) {
        float[][] to = savedFields(), from = o.savedFields();
        int di = (originX - o.originX) / cs, dj = (originZ - o.originZ) / cs;
        for (int k = 0; k < n * n; k++) {
            int i = k % n + di, j = k / n + dj;
            if (only != null && !only[k] || i < 0 || j < 0 || i >= n || j >= n) continue;
            int ok = j * n + i;
            for (int f = 0; f < to.length; f++) to[f][k] = from[f][ok];
            ptype[k] = o.ptype[ok];
        }
        trendSlot = o.trendSlot;
    }

    /** Starts from the background's weather (and its snow and soil) instead of the plain climate. */
    void startFromParent() {
        anomStale = true;
        nudgeToParent(1e9);
        AtmosphereGrid pg = parent;
        for (int k = 0; k < n * n; k++) {
            double x = originX + (k % n + 0.5) * cs, z = originZ + (k / n + 0.5) * cs;
            if (pg.cellAt(x, z) < 0) continue;
            u[k] = pg.sampleAt(pg.u, x, z); v[k] = pg.sampleAt(pg.v, x, z);
            uUp[k] = pg.sampleAt(pg.uUp, x, z); vUp[k] = pg.sampleAt(pg.vUp, x, z);
            p[k] = pg.sampleAt(pg.p, x, z);
            if (!cWater[k]) { snow[k] = pg.sampleAt(pg.snow, x, z); soil[k] = pg.sampleAt(pg.soil, x, z); }
        }
    }

    /**
     * Makes overlapping grids of one size agree: every shared cell becomes the mean of the grids that cover it, weighted by
     * the distance to each grid's edge. So a grid's edge follows its neighbour's middle, and nothing jumps at a border.
     */
    static void blend(List<AtmosphereGrid> grids) {
        for (AtmosphereGrid g : grids) if (!g.peers.isEmpty()) g.mixPeers();
        for (AtmosphereGrid g : grids) {
            if (g.peers.isEmpty()) continue;
            float[][] f = g.savedFields();
            for (int i = 0; i < f.length; i++) System.arraycopy(g.mix[i], 0, f[i], 0, f[i].length);
            System.arraycopy(g.mixType, 0, g.ptype, 0, g.ptype.length);
        }
    }

    private int edgeCells(int i, int j) {
        return Math.min(Math.min(i, j), Math.min(n - 1 - i, n - 1 - j));
    }

    private void mixPeers() {
        int c = n * n, m = peers.size() + 1;
        AtmosphereGrid[] gs = new AtmosphereGrid[m];
        float[][][] fs = new float[m][][];
        for (int a = 0; a < m; a++) { gs[a] = a == 0 ? this : peers.get(a - 1); fs[a] = gs[a].savedFields(); }
        int nf = fs[0].length;
        if (mix == null) { mix = new float[nf][c]; mixType = new byte[c]; }
        int[] at = new int[m];
        double[] w = new double[m];
        for (int k = 0; k < c; k++) {
            int covered = 0;
            for (int a = 0; a < m; a++) {
                AtmosphereGrid g = gs[a];
                int i = k % n + (originX - g.originX) / cs, j = k / n + (originZ - g.originZ) / cs;
                at[a] = i < 0 || j < 0 || i >= n || j >= n ? -1 : j * n + i;
                if (at[a] < 0) continue;
                w[a] = g.edgeCells(i, j) + 0.01;
                covered++;
            }
            if (covered == 1) {
                for (int f = 0; f < nf; f++) mix[f][k] = fs[0][f][k];
                mixType[k] = ptype[k];
                continue;
            }
            for (int f = 0; f < nf; f++) {
                double sum = 0, ws = 0;
                for (int a = 0; a < m; a++) {
                    if (at[a] < 0) continue;
                    float x = fs[a][f][at[a]];
                    if (Float.isNaN(x)) continue; // no pressure snapshot yet
                    sum += w[a] * x; ws += w[a];
                }
                mix[f][k] = ws == 0 ? Float.NaN : (float) (sum / ws);
            }
            // The kind of precipitation cannot be averaged: the one that gives most of it counts.
            byte type = NONE;
            double best = 0, rain = 0, ws = 0;
            for (int a = 0; a < m; a++) {
                if (at[a] < 0) continue;
                double pr = w[a] * gs[a].precip[at[a]];
                rain += pr; ws += w[a];
                byte t = gs[a].ptype[at[a]];
                // Equal shares: the lower code, so every grid picks the same.
                if (t != NONE && (pr > best || pr == best && t < type)) { best = pr; type = t; }
            }
            mixType[k] = rain / ws > 0.02 ? type : NONE;
        }
    }

    // ---- weather systems ----

    private void updateLows(double dt, double yearDays, double d) {
        int c = n * n;
        // Spawn: along the strongest temperature contrast, or over the warmest sea (late summer: cyclones).
        double spawnChance = dt / (NEW_LOW_DAYS * Season.DAY_SECONDS);
        if (lows.size() < MAX_LOWS && random.nextDouble() < spawnChance) {
            Low l = random.nextDouble() < FROM_OUTSIDE ? lowFromOutside() : lowFormsHere();
            if (l != null && !nearLow(l.x, l.z) && owns(l.x, l.z)) lows.add(l);
        }
        double allU = 0, allV = 0;
        for (int k = 0; k < c; k++) { allU += uUp[k] / c; allV += vUp[k] / c; }
        for (int a = lows.size() - 1; a >= 0; a--) {
            Low l = lows.get(a);
            if (inside(l.x, l.z) < -LOW_MARGIN) { lows.remove(a); continue; }
            int k = nearestCell(l.x, l.z);
            // Drift with the upper wind of the whole grid: by the wind of its own cell a low followed its own inflow and rocked on a
            // cell border for days, and by that of its surroundings all lows ended up on the same few tracks (G2.1.30).
            double mu = allU, mv = allV;
            // Tropical lows curve with the Coriolis spin.
            if (l.tropical) { double s = 0.3 * settings.spin(); double nu = mu - s * mv; mv = mv + s * mu; mu = nu; }
            // Steering: lows keep moving at 12-25 blocks/s (15-30 km a day, a few radii) so their rain passes over
            // instead of parking on one valley for days.
            double ms = Math.hypot(mu, mv), want = clamp(ms, 1.2, 2.5);
            if (ms < 1e-3) { mu = settings.spin() * want; mv = 0; }
            else { mu *= want / ms; mv *= want / ms; }
            // Momentum: where the steering wind converges (or points back at a low's core) it turned around every
            // step and the low sat on one cell corner for days.
            double turn = Math.min(1, dt / (0.25 * Season.DAY_SECONDS));
            double hu = l.hu + (mu - l.hu) * turn, hv = l.hv + (mv - l.hv) * turn, hs = Math.hypot(hu, hv);
            if (hs < 0.6) { hu = mu; hv = mv; }
            else { double ws = clamp(hs, 1.2, 2.5); hu *= ws / hs; hv *= ws / hs; }
            l.hu = hu; l.hv = hv;
            l.x += hu * 10 * dt;
            l.z += hv * 10 * dt;
            double days = dt / Season.DAY_SECONDS;
            l.age += days;
            if (l.tropical) {
                if (cWater[k] && sst[k] > 26) l.depth += (sst[k] - 26) * 6 * days;
                else l.depth -= (cWater[k] ? 6 : 20) * days;
                l.depth = Math.min(60, l.depth);
            } else {
                // Mid-latitude life cycle: deepens ~1 day (more over sea), then fills over 2-3 days.
                if (l.age < 1) l.depth += (cWater[k] ? 18 : 12) * days;
                else l.depth -= (cWater[k] ? 6 : 9) * days;
                l.depth = Math.min(28, l.depth);
            }
            if (l.depth < 1) lows.remove(a);
        }
        // Two lows that meet merge: steered by the same wind they travelled stacked, doubling the pressure dip.
        for (int a = lows.size() - 1; a >= 1; a--) {
            Low la = lows.get(a);
            for (int b = 0; b < a; b++) {
                Low lb = lows.get(b);
                if (Math.hypot(la.x - lb.x, la.z - lb.z) > 0.4 * Math.max(la.radius, lb.radius)) continue;
                Low keep = la.depth >= lb.depth ? la : lb, gone = keep == la ? lb : la;
                keep.depth = Math.min(keep.tropical ? 60 : 28, keep.depth + 0.3 * gone.depth);
                lows.remove(gone == la ? a : b);
                break;
            }
        }
    }

    /** Cooling by lift near a low's core, °C per hPa of its depth. */
    static final double LOW_LIFT = 0.15;
    /** Days between two new lows on average, the share of them that comes in over the edge, and how evenly the others form (°C of contrast every place counts for). */
    static final double NEW_LOW_DAYS = 0.3, FROM_OUTSIDE = 0.65, EVENLY = 4;
    /** Cells a low may be off the grid: a deep one that vanished at the edge would let the pressure jump over a third of the grid. */
    static final int LOW_MARGIN = 9;

    private int nearestCell(double x, double z) {
        return (int) clamp((z - originZ) / cs, 0, n - 1) * n + (int) clamp((x - originX) / cs, 0, n - 1);
    }

    /**
     * A new low somewhere on the grid, likelier where warm air meets cold, under the jet and over warm sea. Always taking the likeliest cell
     * made them all start at the same few coasts and ranges.
     */
    private Low lowFormsHere() {
        double[] upTo = new double[n * n];
        double all = 0;
        for (int k = 0; k < n * n; k++) {
            int i = k % n, j = k / n;
            if (i > 0 && j > 0 && i < n - 1 && j < n - 1) {
                double w = EVENLY + Math.min(4, Math.hypot(t[k + 1] - t[k - 1], t[k + n] - t[k - n]));
                if (jetS != null) w *= 1 + JET_SPAWN * jetS[k] / JetStream.CORE_SPEED;
                if (warmSea(k)) w += (sst[k] - 26) * 3;
                all += w;
            }
            upTo[k] = all;
        }
        double pick = random.nextDouble() * all;
        int k = 0;
        while (k < n * n - 1 && upTo[k] <= pick) k++;
        boolean tropical = warmSea(k);
        return new Low(originX + (k % n + 0.5) * cs, originZ + (k / n + 0.5) * cs, 6, tropical ? 3 * cs : 6 * cs, tropical);
    }

    private boolean warmSea(int k) {
        return cWater[k] && sst[k] > 26 && shear[k] < 1.0;
    }

    /** A low that formed somewhere upwind, at any time in its life: without these the upwind side of the grid never saw one. */
    private Low lowFromOutside() {
        double[] upTo = new double[4 * n];
        double all = 0;
        for (int e = 0; e < 4 * n; e++) {
            int k = edgeCell(e);
            double in = e < n ? vUp[k] : e < 2 * n ? -vUp[k] : e < 3 * n ? uUp[k] : -uUp[k];
            if (in > 0) all += in / Math.max(0.1, Math.hypot(uUp[k], vUp[k]));
            upTo[e] = all;
        }
        if (all <= 0) return null;
        double pick = random.nextDouble() * all;
        int e = 0;
        while (e < 4 * n - 1 && upTo[e] <= pick) e++;
        int k = edgeCell(e);
        double off = (LOW_MARGIN - 1) * cs, half = n * cs / 2.0, x = originX + (k % n + 0.5) * cs, z = originZ + (k / n + 0.5) * cs;
        if (e < n) z -= off; else if (e < 2 * n) z += off; else if (e < 3 * n) x -= off; else x += off;
        double age = 2.5 * random.nextDouble();
        Low l = new Low(x, z, age < 1 ? 6 + 15 * age : 21 - 7 * (age - 1), 6 * cs, false);
        l.age = age;
        l.hu = uUp[k]; l.hv = vUp[k];
        return l;
    }

    /** The cells along the edge: north, south, west, east. */
    private int edgeCell(int e) {
        int i = e % n;
        return e < n ? i : e < 2 * n ? (n - 1) * n + i : e < 3 * n ? i * n : i * n + n - 1;
    }

    /** True when cell k lies within the radius of an existing low (a new one there would stack on it). */
    boolean nearLow(int k) {
        return nearLow(originX + (k % n + 0.5) * cs, originZ + (k / n + 0.5) * cs);
    }

    private boolean nearLow(double x, double z) {
        for (Low l : lows) if (Math.hypot(l.x - x, l.z - z) < l.radius) return true;
        if (seenLows != null) for (Low l : seenLows) if (Math.hypot(l.x - x, l.z - z) < l.radius) return true;
        return false;
    }

    // ---- saving ----

    private float[][] savedFields() {
        return new float[][] {t, tUp, q, u, v, uUp, vUp, p, cloud, cover, cloudBase, cloudTop, precip, instab, shear, snow,
                soil, sst, fog, pSnap, pTrend};
    }

    /** Writes the live state (not the climate, which comes from the regions again). */
    void save(DataOutputStream out) throws IOException {
        out.writeInt(n); out.writeInt(cs); out.writeInt(originX); out.writeInt(originZ);
        out.writeDouble(day); out.writeLong(trendSlot);
        for (float[] f : savedFields()) for (float x : f) out.writeFloat(x);
        out.write(ptype);
        out.writeInt(lows.size());
        for (Low l : lows) {
            out.writeDouble(l.x); out.writeDouble(l.z); out.writeDouble(l.depth); out.writeDouble(l.radius);
            out.writeDouble(l.age); out.writeDouble(l.hu); out.writeDouble(l.hv); out.writeBoolean(l.tropical);
        }
    }

    /** Reads a state written by {@link #save}; fails when the grid has another size or a broken value. */
    static AtmosphereGrid load(ClimateSource climate, WeatherSettings s, long seed, DataInputStream in) throws IOException {
        int n = in.readInt(), cs = in.readInt(), ox = in.readInt(), oz = in.readInt();
        if (n != s.cells() || cs != s.cellBlocks()) throw new IOException("saved grid " + n + " x " + cs + " blocks, want " + s.cells() + " x " + s.cellBlocks());
        double day = in.readDouble();
        AtmosphereGrid g = new AtmosphereGrid(climate, s, ox + n / 2 * cs, oz + n / 2 * cs, seed, day);
        g.trendSlot = in.readLong();
        for (float[] f : g.savedFields()) {
            for (int k = 0; k < f.length; k++) {
                f[k] = in.readFloat();
                // One NaN would spread over the whole grid. Only the pressure snapshot may be unset.
                if (!Float.isFinite(f[k]) && f != g.pSnap) throw new IOException("broken value in the saved weather");
            }
        }
        in.readFully(g.ptype);
        for (byte b : g.ptype) if (b < 0 || b >= PRECIP_NAMES.length) throw new IOException("broken precipitation type");
        int count = in.readInt();
        if (count < 0 || count > 1000) throw new IOException("broken number of lows: " + count);
        for (int i = 0; i < count; i++) {
            Low l = new Low(in.readDouble(), in.readDouble(), in.readDouble(), in.readDouble(), false);
            l.age = in.readDouble(); l.hu = in.readDouble(); l.hv = in.readDouble(); l.tropical = in.readBoolean();
            g.lows.add(l);
        }
        return g;
    }

    /** A saved grid that is not running: its bytes as {@link #save} wrote them, checked, and where it lies. */
    record Saved(byte[] bytes, int n, int cs, int originX, int originZ, double day) {
        boolean covers(double x, double z) {
            return x >= originX && z >= originZ && x < originX + (double) n * cs && z < originZ + (double) n * cs;
        }

        int centreX() { return originX + n / 2 * cs; }

        int centreZ() { return originZ + n / 2 * cs; }
    }

    private static final ClimateSource NO_CLIMATE = (x, z, s) -> {};

    Saved toSaved() {
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
        try {
            save(new DataOutputStream(b));
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e); // writing to memory
        }
        return new Saved(b.toByteArray(), n, cs, originX, originZ, day);
    }

    /** Reads a grid without its climate, so without needing its regions; fails like {@link #load}. */
    static Saved readSaved(WeatherSettings s, DataInputStream in) throws IOException {
        return load(NO_CLIMATE, s, 0, in).toSaved();
    }

    // ---- helpers ----

    private void advect(float[] f, float[] au, float[] av, float[] bu, float[] bv, double dt) {
        int c = n * n;
        System.arraycopy(f, 0, scratch, 0, c);
        double scale = 10 * dt / cs; // wind 1 = 10 blocks/s
        for (int k = 0; k < c; k++) {
            double wu = au[k], wv = av[k];
            if (bu != null) { wu = 0.5 * (wu + bu[k]); wv = 0.5 * (wv + bv[k]); }
            double si = k % n - wu * scale, sj = k / n - wv * scale;
            f[k] = bilinear(scratch, si, sj);
        }
    }

    private float bilinear(float[] f, double x, double y) {
        x = clamp(x, 0, n - 1.001); y = clamp(y, 0, n - 1.001);
        int i = (int) x, j = (int) y;
        double fx = x - i, fy = y - j;
        int k = j * n + i;
        return (float) ((f[k] * (1 - fx) + f[k + 1] * fx) * (1 - fy) + (f[k + n] * (1 - fx) + f[k + n + 1] * fx) * fy);
    }

    /** Cell index containing block (x, z), or -1 outside the grid. */
    public int cellAt(double x, double z) {
        int i = (int) Math.floor((x - originX) / cs), j = (int) Math.floor((z - originZ) / cs);
        return i < 0 || j < 0 || i >= n || j >= n ? -1 : j * n + i;
    }

    /** Bilinear sample of any field at block (x, z) (clamped to the grid). */
    public float sampleAt(float[] f, double x, double z) {
        return bilinear(f, (x - originX) / cs - 0.5, (z - originZ) / cs - 0.5);
    }

    public boolean isWater(int k) {
        return cWater[k];
    }

    public float climateTempAt(int k) {
        return (float) climateTemp(k, day);
    }

    /** Humidity at cell k compared to its climate today (1 = normal). */
    double humidityRatio(int k) {
        return q[k] / Math.max(0.01, climateHumidity(k, day));
    }

    /** Saturation humidity (g/kg) at temperature °C (Magnus formula, sea-level pressure). */
    public static double qs(double tc) {
        return 3.8 * Math.exp(17.27 * tc / (tc + 237.3));
    }

    public static double dewPoint(double q) {
        double g = Math.log(Math.max(1e-4, q) / 3.8);
        return 237.3 * g / (17.27 - g);
    }

    /** 0 below HIGH_FROM blocks, 1 from 150 blocks above it. */
    private double highFactor(int k) {
        return clamp((cHeight[k] - HIGH_FROM) / 150, 0, 1);
    }

    private static double gauss(double dx, double dz, double r) {
        return Math.exp(-(dx * dx + dz * dz) / (r * r));
    }

    static double clamp(double x, double a, double b) {
        return x < a ? a : x > b ? b : x;
    }
}
