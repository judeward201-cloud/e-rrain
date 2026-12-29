package com.earthterrain.weather.core;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The weather for any number of players (G2.1.29): an active grid per player, shared by players close together, inside
 * background grids that are shared over wider distances. One player alone gets exactly what {@link WeatherWorld} gives.
 *
 * <p>All backgrounds act under one set of lows, and grids of one size that overlap are blended after every step
 * ({@link AtmosphereGrid#blend}), so every place has one weather whichever grid is asked. Pure Java; one thread steps
 * it, and nobody reads it meanwhile.
 */
public final class WeatherGrids {
    /** Where a player is, block coordinates; the id only has to stay the same from update to update. */
    public record Player(Object id, int x, int z) {}

    /** Whether the terrain under a square (blocks) can be read now; asks for it when not. */
    public interface Ready {
        boolean ready(double minX, double minZ, double maxX, double maxZ);
    }

    /** Players (or, for backgrounds, active grids) within this many cells share a grid; they part beyond {@link #SPLIT}. */
    static final int JOIN = 8, SPLIT = 12;
    /** Updates an active grid is kept after its last player left (death, the Nether, a lost connection): ~10 minutes. */
    static final int LINGER = 300;
    /** Active grids stepped at the full rate; with more, {@link #stepEvery} slows all of them alike. */
    public static final int FULL_RATE = 8;
    /** A background has to reach this many of its cells beyond a player before an active grid is put there. */
    private static final int PARENT_MARGIN = 5;
    /** Lows of a background this many cells away still reach over the edge (3 radii of 6 cells). */
    private static final int LOW_REACH = 18;
    /** Saved grids nobody came back to are forgotten after this many days. */
    private static final double SAVED_DAYS = 3;

    /** Those who share one grid. */
    private static final class Group {
        final Map<Object, int[]> at = new LinkedHashMap<>();
        AtmosphereGrid grid;
        int idle;
        /** The grid was made in this update, so its weather is still the plain climate. */
        boolean fresh;

        /** Middle of the members, or of the grid when nobody is left. */
        int[] middle() {
            if (at.isEmpty()) return new int[] {grid.centreX(), grid.centreZ()};
            int[] b = bounds(List.of());
            return new int[] {Math.floorDiv(b[0] + b[2], 2), Math.floorDiv(b[1] + b[3], 2)};
        }

        private int[] bounds(Collection<int[]> more) {
            int[] b = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
            for (int[] p : at.values()) grow(b, p);
            if (at.isEmpty()) grow(b, middle());
            for (int[] p : more) grow(b, p);
            return b;
        }

        private static void grow(int[] b, int[] p) {
            b[0] = Math.min(b[0], p[0]); b[1] = Math.min(b[1], p[1]);
            b[2] = Math.max(b[2], p[0]); b[3] = Math.max(b[3], p[1]);
        }

        /** Widest distance between the members, with {@code more} among them. */
        double span(Collection<int[]> more) {
            int[] b = bounds(more);
            return Math.max((double) b[2] - b[0], (double) b[3] - b[1]);
        }

        double distance(int[] p) {
            int[] c = grid != null ? new int[] {grid.centreX(), grid.centreZ()} : middle();
            return Math.hypot((double) p[0] - c[0], (double) p[1] - c[1]);
        }
    }

    /** All grids of one size. */
    private static final class Level {
        final WeatherSettings s;
        final List<Group> groups = new ArrayList<>();
        /** Grids before this update, also those just dropped: their weather is copied to new ground of the others. */
        final List<AtmosphereGrid> before = new ArrayList<>();
        final List<AtmosphereGrid.Saved> saved = new ArrayList<>();

        Level(WeatherSettings s) { this.s = s; }

        List<AtmosphereGrid> grids() {
            List<AtmosphereGrid> l = new ArrayList<>(groups.size());
            for (Group g : groups) if (g.grid != null) l.add(g.grid);
            return l;
        }

        /** Sorts everyone into groups; {@code linger} = updates an empty group is kept. */
        void sort(Map<Object, int[]> where, int linger) {
            before.clear();
            before.addAll(grids());
            double join = JOIN * (double) s.cellBlocks(), split = SPLIT * (double) s.cellBlocks();
            Map<Object, int[]> loose = new LinkedHashMap<>(where);
            for (Group g : groups) {
                g.fresh = false;
                g.at.keySet().retainAll(where.keySet());
                g.at.replaceAll((id, p) -> where.get(id));
                while (g.at.size() > 1 && g.span(List.of()) > split) {
                    Object far = null;
                    for (Map.Entry<Object, int[]> e : g.at.entrySet())
                        if (far == null || g.distance(e.getValue()) > g.distance(g.at.get(far))) far = e.getKey();
                    g.at.remove(far);
                }
                for (Object id : g.at.keySet()) loose.remove(id);
            }
            groups.removeIf(g -> g.at.isEmpty() && g.grid == null);
            for (Map.Entry<Object, int[]> e : loose.entrySet()) {
                int[] p = e.getValue();
                Group best = null;
                for (Group g : groups) {
                    // An empty grid is taken over by anyone who turns up on it.
                    boolean fits = g.at.isEmpty() ? g.grid.cellAt(p[0], p[1]) >= 0 : g.span(List.of(p)) <= join;
                    if (fits && (best == null || g.distance(p) < best.distance(p))) best = g;
                }
                if (best == null) groups.add(best = new Group());
                best.at.put(e.getKey(), p);
            }
            for (int a = 0; a < groups.size(); a++) for (int b = groups.size() - 1; b > a; b--) {
                Group ga = groups.get(a), gb = groups.get(b);
                List<int[]> pb = gb.at.isEmpty() ? List.of(gb.middle()) : List.copyOf(gb.at.values());
                if (ga.span(pb) > join) continue;
                // The grid that already lies where they met is kept.
                int[] ma = ga.middle(), mb = gb.middle();
                int[] m = {Math.floorDiv(ma[0] + mb[0], 2), Math.floorDiv(ma[1] + mb[1], 2)};
                if (ga.grid == null || gb.grid != null && gb.distance(m) < ga.distance(m)) ga.grid = gb.grid;
                ga.at.putAll(gb.at);
                groups.remove(b);
            }
            for (Iterator<Group> it = groups.iterator(); it.hasNext();) {
                Group g = it.next();
                g.idle = g.at.isEmpty() ? g.idle + 1 : 0;
                if (g.idle > linger) it.remove();
            }
        }
    }

    private final ClimateSource climate;
    private final Level fine, coarse;
    private long nextSeed;
    private JetStream jet;
    private double day = Double.NaN;

    public WeatherGrids(ClimateSource climate, WeatherSettings active, WeatherSettings background, long seed) {
        this.climate = climate;
        this.fine = new Level(active);
        this.coarse = new Level(background);
        this.nextSeed = seed;
    }

    /** Gives every grid, also later ones, the seed's jet stream. */
    public void setJet(JetStream jet) {
        this.jet = jet;
        for (AtmosphereGrid g : coarse.grids()) g.jet = jet;
        for (AtmosphereGrid g : fine.grids()) g.jet = jet;
    }

    // ---- following the players ----

    /**
     * Makes, shares, moves and drops grids for where the players are now. {@code now} is the day the very first grid
     * starts at. Returns false while somebody waits for terrain: grids stay where they were until it is ready, one place
     * at a time, so the region generator is never flooded. Without players nothing changes.
     */
    public boolean update(Collection<Player> players, double now, Ready ready) {
        if (players.isEmpty()) return true;
        Map<Object, int[]> where = new LinkedHashMap<>();
        for (Player p : players) where.put(p.id(), new int[] {p.x(), p.z()});
        fine.sort(where, fine.groups.size() > FULL_RATE ? 0 : LINGER);
        Map<Object, int[]> actives = new LinkedHashMap<>();
        for (Group g : fine.groups) actives.put(g, g.middle());
        coarse.sort(actives, 0);

        boolean[] waiting = {false};
        for (Group g : coarse.groups) place(g, coarse, null, now, ready, waiting);
        // Lows of a background that was just dropped go on in one that covers them.
        List<AtmosphereGrid> bgs = coarse.grids();
        for (AtmosphereGrid gone : coarse.before) if (!bgs.contains(gone)) giveAway(gone, bgs);
        Map<Object, Group> parents = new HashMap<>();
        for (Group g : coarse.groups) for (Object a : g.at.keySet()) parents.put(a, g);
        for (Group g : fine.groups) {
            Group parent = parents.get(g);
            int[] m = g.middle();
            // A background that still waits for its terrain holds its active grids back too.
            if (parent.grid != null && parent.grid.inside(m[0], m[1]) >= PARENT_MARGIN) place(g, fine, parent, now, ready, waiting);
            if (g.grid != null && parent.grid != null && g.grid.parent() != parent.grid) g.grid.setParent(parent.grid);
        }
        link(coarse);
        link(fine);
        for (Hold h : holds) if (h.who != null) for (Player p : players) {
            if (h.who.equals(p.id().toString())) { h.x = p.x(); h.z = p.z(); }
        }
        return !waiting[0];
    }

    private void place(Group g, Level l, Group parent, double now, Ready ready, boolean[] waiting) {
        int[] m = g.middle();
        if (g.grid == null) {
            AtmosphereGrid.Saved old = null;
            for (AtmosphereGrid.Saved s : l.saved) if (s.covers(m[0], m[1])) { old = s; break; }
            int cx = old != null ? old.centreX() : m[0], cz = old != null ? old.centreZ() : m[1];
            if (!terrain(l, cx, cz, ready, waiting)) return;
            if (old != null) {
                l.saved.remove(old);
                g.grid = restore(old, l);
            } else {
                g.grid = new AtmosphereGrid(climate, l.s, m[0], m[1], nextSeed++, Double.isNaN(day) ? now : day);
                g.grid.jet = jet;
                if (parent != null) {
                    g.grid.setParent(parent.grid);
                    if (!parent.fresh) g.grid.startFromParent();
                }
                for (AtmosphereGrid o : l.before) g.grid.copyFrom(o, null);
                g.fresh = true;
                boolean[] all = new boolean[l.s.cells() * l.s.cells()];
                java.util.Arrays.fill(all, true);
                noteNew(g.grid, l, all);
            }
            if (Double.isNaN(day)) day = g.grid.day;
            else g.grid.day = day;
            return;
        }
        boolean move = false;
        for (int[] p : g.at.values()) move |= g.grid.needsRecentre(p[0], p[1]);
        if (!move || !terrain(l, m[0], m[1], ready, waiting)) return;
        boolean[] fresh = g.grid.moveTo(m[0], m[1]);
        if (fresh == null) return;
        for (AtmosphereGrid o : l.before) if (o != g.grid) g.grid.copyFrom(o, fresh);
        noteNew(g.grid, l, fresh);
    }

    /** Cells that got no weather from any grid in this update: only the plain climate, or the coarse background. */
    private final Map<AtmosphereGrid, boolean[]> newGround = new java.util.IdentityHashMap<>();

    private void noteNew(AtmosphereGrid g, Level l, boolean[] fresh) {
        for (int k = 0; k < fresh.length; k++) {
            double x = g.originX + (k % g.n + 0.5) * g.cs, z = g.originZ + (k / g.n + 0.5) * g.cs;
            for (AtmosphereGrid o : l.before) if (o != g && o.cellAt(x, z) >= 0) fresh[k] = false;
        }
        newGround.put(g, fresh);
    }

    /** One wait at a time: the gate loads the regions of a single place. */
    private static boolean terrain(Level l, int x, int z, Ready ready, boolean[] waiting) {
        if (waiting[0]) return false;
        double r = (l.s.cells() / 2 + 1) * (double) l.s.cellBlocks();
        waiting[0] = !ready.ready(x - r, z - r, x + r, z + r);
        return !waiting[0];
    }

    private AtmosphereGrid restore(AtmosphereGrid.Saved s, Level l) {
        try (DataInputStream in = new DataInputStream(new java.io.ByteArrayInputStream(s.bytes()))) {
            AtmosphereGrid g = AtmosphereGrid.load(climate, l.s, nextSeed++, in);
            g.jet = jet;
            return g;
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e); // it was checked when the file was read
        }
    }

    /** Hands each low to the background that has it nearest its middle. */
    private static void giveAway(AtmosphereGrid from, List<AtmosphereGrid> all) {
        boolean kept = all.contains(from);
        for (int i = from.lows.size() - 1; i >= 0; i--) {
            AtmosphereGrid.Low l = from.lows.get(i);
            AtmosphereGrid best = null;
            double most = kept ? Math.max(0, from.inside(l.x, l.z)) : 0;
            for (AtmosphereGrid g : all) if (g != from && g.inside(l.x, l.z) > most) { best = g; most = g.inside(l.x, l.z); }
            if (best == null) continue;
            from.lows.remove(i);
            best.lows.add(l);
        }
    }

    private static void link(Level l) {
        List<AtmosphereGrid> all = l.grids();
        for (AtmosphereGrid g : all) {
            List<AtmosphereGrid> near = new ArrayList<>();
            for (AtmosphereGrid o : all) if (o != g && gap(g, o) < 0) near.add(o);
            g.peers = near;
        }
    }

    /** Cells between two grids of one size; negative when they overlap. */
    private static double gap(AtmosphereGrid a, AtmosphereGrid b) {
        return Math.max(Math.abs((double) a.originX - b.originX), Math.abs((double) a.originZ - b.originZ)) / a.cs - a.n;
    }

    // ---- stepping ----

    private static void shareLows(List<AtmosphereGrid> all) {
        if (all.size() > 1) for (AtmosphereGrid g : all) giveAway(g, all);
        for (AtmosphereGrid g : all) {
            List<AtmosphereGrid.Low> seen = null;
            for (AtmosphereGrid o : all) {
                if (o == g || gap(g, o) >= LOW_REACH || o.lows.isEmpty()) continue;
                if (seen == null) seen = new ArrayList<>(g.lows);
                seen.addAll(o.lows);
            }
            g.seenLows = seen;
        }
    }

    /** Steps all grids to world time {@code to} (days), in pieces like {@link WeatherWorld#step}. */
    public void step(double to) {
        if (Double.isNaN(day)) return;
        run(to, holds, true, null);
        pushed.clear();
    }

    /** {@link #step} that calls {@code each} after every piece ({@link WeatherWorld#PIECE}). */
    void stepThrough(double to, Runnable each) {
        run(to, holds, true, each);
    }

    /**
     * The active grid over (x, z) and its background as weather of their own, to run ahead on another thread; null
     * where there is none. Held weather comes along. Takes a fraction of a millisecond.
     */
    public WeatherGrids copyAt(double x, double z, long seed) {
        AtmosphereGrid a = activeAt(x, z), b = a == null ? null : a.parent();
        if (b == null) return null;
        WeatherGrids w = new WeatherGrids(climate, fine.s, coarse.s, seed);
        Group ga = new Group(), gb = new Group();
        gb.grid = new AtmosphereGrid(b, seed);
        ga.grid = new AtmosphereGrid(a, seed + 1);
        ga.grid.setParent(gb.grid);
        w.coarse.groups.add(gb);
        w.fine.groups.add(ga);
        w.jet = jet;
        w.day = day;
        for (Hold h : holds) w.holds.add(new Hold(h.who, h.x, h.z, h.order, h.left));
        return w;
    }

    /** {@code held}: the ordered weather that is kept up meanwhile; {@code count}: its time runs. */
    private void run(double to, List<Hold> held, boolean count, Runnable each) {
        List<AtmosphereGrid> bgs = coarse.grids(), acts = fine.grids();
        double from = day, before = day;
        int pieces = (int) Math.max(1, Math.ceil((to - from) / WeatherWorld.PIECE - 1e-6));
        for (int i = 1; i <= pieces; i++) {
            double d = i == pieces ? to : from + (to - from) * i / pieces;
            shareLows(bgs);
            for (AtmosphereGrid g : bgs) g.step(d, to);
            AtmosphereGrid.blend(bgs);
            shareLows(bgs);
            for (AtmosphereGrid g : acts) g.step(d, to);
            AtmosphereGrid.blend(acts);
            if (!held.isEmpty()) keepUp(held, count ? Math.max(0, d - before) : 0, bgs, acts);
            before = d;
            if (each != null) each.run();
        }
        day = to;
    }

    private static void keepUp(List<Hold> held, double passed, List<AtmosphereGrid> bgs, List<AtmosphereGrid> acts) {
        for (Iterator<Hold> it = held.iterator(); it.hasNext();) { // oldest first: the last command wins
            Hold h = it.next();
            h.left -= passed;
            double strength = h.left >= 0 ? 1 : 1 + h.left / FADE_DAYS;
            if (strength <= 0) { it.remove(); continue; }
            for (AtmosphereGrid g : bgs) g.hold(h.x, h.z, reach(h.order), h.order, strength);
            for (AtmosphereGrid g : acts) g.hold(h.x, h.z, reach(h.order), h.order, strength);
        }
    }

    // ---- standing still (doWeatherCycle false) ----

    /** Weather time an order gets at once while the weather stands still, and new ground gets to make its clouds, days. */
    private static final double PUSH_DAYS = 10 / Season.DAY_SECONDS, SETTLE_DAYS = 300 / Season.DAY_SECONDS;

    /** Time passes without the weather moving, so nothing has to be caught up later; orders still work. */
    private void standStill(double to, boolean frozen) {
        if (frozen && !newGround.isEmpty()) {
            // Cells that came in have only the climate: let the weather form there, then put all other cells back.
            List<AtmosphereGrid> all = new ArrayList<>(coarse.grids());
            all.addAll(fine.grids());
            List<AtmosphereGrid.Kept> was = new ArrayList<>();
            for (AtmosphereGrid g : all) was.add(g.keep());
            setDay(to - SETTLE_DAYS);
            run(to, holds, false, null);
            for (int i = 0; i < all.size(); i++) all.get(i).putBack(was.get(i), newGround.get(all.get(i)));
        }
        if (!pushed.isEmpty()) {
            setDay(to - PUSH_DAYS);
            run(to, pushed, false, null);
            pushed.clear();
            stepped = true;
        }
        setDay(to);
    }

    private void setDay(double d) {
        for (AtmosphereGrid g : coarse.grids()) g.day = d;
        for (AtmosphereGrid g : fine.grids()) g.day = d;
        day = d;
    }

    /** Step only every this many updates, so a full server costs no more than {@link #FULL_RATE} players apart. */
    public int stepEvery() {
        return Math.max(1, (fine.groups.size() + FULL_RATE - 1) / FULL_RATE);
    }

    /** Sim day of the last step; NaN before the first grid. */
    public double day() {
        return day;
    }

    private int updates;

    /**
     * One update of the game: follows the players, then steps to {@code to}, less often with many grids ({@link #stepEvery}).
     * As with a single pair, the update that makes the first grid doesn't step it. Returns whether nobody waits for terrain.
     */
    public boolean advance(Collection<Player> players, double to, Ready ready) {
        return advance(players, to, ready, false);
    }

    /** {@code frozen}: the weather stays as it is (doWeatherCycle false) while the clock goes on. */
    public boolean advance(Collection<Player> players, double to, Ready ready, boolean frozen) {
        freeWind();
        boolean placed = follow(players, to, ready, frozen);
        showFixedWind();
        return placed;
    }

    private boolean follow(Collection<Player> players, double to, Ready ready, boolean frozen) {
        boolean first = Double.isNaN(day);
        newGround.clear();
        boolean placed = update(players, to, ready);
        if (!Double.isNaN(day) && (frozen || !first && to <= day)) { // also with a stopped day clock
            stepped = false;
            standStill(to, frozen);
            return placed;
        }
        stepped = !first && updates++ % stepEvery() == 0;
        if (stepped) step(to);
        return placed;
    }

    private boolean stepped;

    // ---- fixed wind (test tool) ----

    /** The wind every active grid shows, weather units, or null for the simulation's own. */
    private float[] fixedWind;

    /**
     * Test tool (G2.6.5): the same wind everywhere on the active grids and at every height, for ships and instruments.
     * The simulation keeps its own wind underneath, so the weather goes on undisturbed. Speed in m/s, 0 = calm;
     * {@code towardDeg}: where it blows to, 0 = north, 90 = east. It is not saved.
     */
    public void fixWind(double speed, double towardDeg) {
        double a = Math.toRadians(towardDeg);
        fixedWind = new float[] {(float) (speed / 10 * Math.sin(a)), (float) (-speed / 10 * Math.cos(a))};
        showFixedWind();
    }

    /** Ends {@link #fixWind}. Returns whether a wind was fixed. */
    public boolean letWindGo() {
        boolean was = fixedWind != null;
        fixedWind = null;
        freeWind();
        return was;
    }

    public boolean windFixed() {
        return fixedWind != null;
    }

    private void showFixedWind() {
        if (fixedWind != null) for (AtmosphereGrid g : fine.grids()) g.fixWind(fixedWind[0], fixedWind[1]);
    }

    private void freeWind() {
        for (AtmosphereGrid g : fine.grids()) g.freeWind();
    }

    /** Whether the last {@link #advance} stepped the weather. */
    public boolean stepped() {
        return stepped;
    }

    /** Test tool: a small, very deep low beside (x, z), see {@link WeatherWorld#addStorm}. False where no weather runs. */
    public boolean addStorm(double x, double z) {
        AtmosphereGrid g = backgroundAt(x, z);
        if (g == null) return false;
        endHolds(x, z, RAIN_REACH, null);
        for (AtmosphereGrid o : coarse.grids()) WeatherWorld.clearForStorm(o, x, z);
        WeatherWorld.addStorm(g, x, z);
        return true;
    }

    /** What /weather can ask for around a player. */
    public enum Order { CLEAR, RAIN, THUNDER }

    /**
     * /weather (G2.2.5): changes the air around (x, z) once; from there the simulation goes on by itself. CLEAR takes away
     * the lows that reach the place and dries the air; RAIN fills it with cloud and puts a low over it (snow where it is cold);
     * THUNDER brings the cloud, cold air aloft (so it also thunders where it is cold) and the test storm ({@link #addStorm}). False where no weather runs.
     */
    public boolean order(double x, double z, Order order) {
        return order(x, z, order, 0, null);
    }

    /**
     * The same, and with {@code days} over 0 the weather stays like that for so long and then goes back to nature within
     * a few minutes. {@code who}: the player it goes along with (their {@link Player#id}), or null to stay at the place.
     */
    public boolean order(double x, double z, Order order, double days, Object who) {
        AtmosphereGrid own = backgroundAt(x, z);
        if (own == null) return false;
        String id = who == null ? null : who.toString();
        endHolds(x, z, reach(order), id);
        for (AtmosphereGrid g : coarse.grids()) {
            if (order == Order.CLEAR) g.lows.removeIf(l -> Math.hypot(l.x - x, l.z - z) < CLEAR_REACH + 1.5 * l.radius);
            g.moisten(x, z, order == Order.CLEAR ? CLEAR_REACH : RAIN_REACH, order != Order.CLEAR);
        }
        for (AtmosphereGrid g : fine.grids()) g.moisten(x, z, order == Order.CLEAR ? CLEAR_REACH : RAIN_REACH, order != Order.CLEAR);
        if (order == Order.RAIN) {
            WeatherWorld.clearForStorm(own, x, z);
            AtmosphereGrid.Low l = new AtmosphereGrid.Low(x, z, 18, 4 * own.cs, false);
            l.age = 0.6;
            own.lows.add(l);
        } else if (order == Order.THUNDER) {
            for (AtmosphereGrid g : coarse.grids()) g.unsettle(x, z, RAIN_REACH);
            for (AtmosphereGrid g : fine.grids()) g.unsettle(x, z, RAIN_REACH);
            addStorm(x, z);
        }
        Hold h = new Hold(id, x, z, order, days > 0 ? days : Double.POSITIVE_INFINITY);
        if (days > 0) holds.add(h);
        pushed.add(h);
        return true;
    }

    /** Weather that /weather with a duration keeps up. */
    public static final class Hold {
        final String who; // the player it follows, or null
        double x, z;
        final Order order;
        double left; // days; below 0 it fades out

        Hold(String who, double x, double z, Order order, double left) {
            this.who = who; this.x = x; this.z = z; this.order = order; this.left = left;
        }

        public Order order() { return order; }

        /** Days it still holds. */
        public double left() { return Math.max(0, left); }
    }

    /** Held weather takes this long to fade out, days (3 minutes). */
    static final double FADE_DAYS = 180 / Season.DAY_SECONDS;

    /** Held weather, oldest first. */
    private final List<Hold> holds = new ArrayList<>();
    /** Orders since the last step: with the weather standing still they are carried out alone. */
    private final List<Hold> pushed = new ArrayList<>();

    private static double reach(Order o) {
        return o == Order.CLEAR ? CLEAR_REACH : RAIN_REACH;
    }

    /** A new command ends the held weather it would work against. */
    private void endHolds(double x, double z, double reach, String who) {
        holds.removeIf(h -> who != null && who.equals(h.who) || Math.hypot(h.x - x, h.z - z) < Math.max(reach, reach(h.order)));
    }

    /** The held weather over (x, z), or null. */
    public Hold heldAt(double x, double z) {
        for (int i = holds.size() - 1; i >= 0; i--) {
            Hold h = holds.get(i);
            if (h.left > 0 && Math.hypot(h.x - x, h.z - z) < reach(h.order)) return h;
        }
        return null;
    }

    /** How far /weather clears the air, and how far it fills it with cloud, blocks. */
    static final double CLEAR_REACH = 8192, RAIN_REACH = 2048;

    // ---- reading by place ----

    /** Which grid to read at a place. */
    public interface ByPlace {
        AtmosphereGrid at(double x, double z);
    }

    /**
     * The finest grid per place for a picture of {@code reach} blocks around (x, z); outside all grids the background
     * that {@link #backgroundNear} gives. Looks only at the grids in reach, so it stays cheap on a full server.
     */
    public ByPlace view(double x, double z, double reach) {
        List<AtmosphereGrid> near = new ArrayList<>(), far = new ArrayList<>();
        for (AtmosphereGrid g : fine.grids()) if (g.inside(x, z) * g.cs > -reach - g.cs) near.add(g);
        for (AtmosphereGrid g : coarse.grids()) if (g.inside(x, z) * g.cs > -reach - g.cs) far.add(g);
        AtmosphereGrid rest = backgroundNear(x, z);
        return (px, pz) -> {
            AtmosphereGrid g = covering(near, px, pz);
            if (g == null) g = covering(far, px, pz);
            return g != null ? g : rest;
        };
    }

    /** The active grid over (x, z), else the nearest one (a player whose terrain is still being made); null before the first. */
    public AtmosphereGrid activeNear(double x, double z) {
        AtmosphereGrid best = activeAt(x, z);
        if (best != null) return best;
        for (AtmosphereGrid g : fine.grids()) if (best == null || g.inside(x, z) > best.inside(x, z)) best = g;
        return best;
    }

    /** The background over (x, z), else that of {@link #activeNear}; null before the first. */
    public AtmosphereGrid backgroundNear(double x, double z) {
        AtmosphereGrid g = backgroundAt(x, z);
        if (g != null) return g;
        g = activeNear(x, z);
        return g == null ? null : g.parent();
    }

    public List<AtmosphereGrid> actives() {
        return fine.grids();
    }

    public List<AtmosphereGrid> backgrounds() {
        return coarse.grids();
    }

    /** The active grid over (x, z) that has it nearest its middle, or null outside all of them. */
    public AtmosphereGrid activeAt(double x, double z) {
        return covering(fine.grids(), x, z);
    }

    /** The background over (x, z), or null. */
    public AtmosphereGrid backgroundAt(double x, double z) {
        return covering(coarse.grids(), x, z);
    }

    /** The finest grid over (x, z): active, else background, else null (no weather is simulated there). */
    public AtmosphereGrid at(double x, double z) {
        AtmosphereGrid g = activeAt(x, z);
        return g != null ? g : backgroundAt(x, z);
    }

    private static AtmosphereGrid covering(List<AtmosphereGrid> grids, double x, double z) {
        AtmosphereGrid best = null;
        for (AtmosphereGrid g : grids) {
            if (g.cellAt(x, z) < 0) continue;
            if (best == null || g.inside(x, z) > best.inside(x, z)) best = g;
        }
        return best;
    }

    // ---- saving ----

    /** Writes all grids, and saved ones nobody has come back to yet. */
    void save(DataOutputStream out) throws IOException {
        freeWind();
        try {
            write(out);
        } finally {
            showFixedWind();
        }
    }

    private void write(DataOutputStream out) throws IOException {
        for (Level l : List.of(coarse, fine)) {
            List<AtmosphereGrid> live = l.grids();
            List<AtmosphereGrid.Saved> keep = new ArrayList<>();
            for (AtmosphereGrid.Saved s : l.saved) {
                boolean old = !Double.isNaN(day) && Math.abs(day - s.day()) > SAVED_DAYS;
                for (AtmosphereGrid g : live) old |= g.cellAt(s.centreX(), s.centreZ()) >= 0;
                if (!old) keep.add(s);
            }
            out.writeInt(live.size() + keep.size());
            for (AtmosphereGrid g : live) g.save(out);
            for (AtmosphereGrid.Saved s : keep) out.write(s.bytes());
        }
        // At the end, where versions before 2026-12-22 don't look: files work both ways.
        out.writeInt(holds.size());
        for (Hold h : holds) {
            out.writeUTF(h.who == null ? "" : h.who);
            out.writeDouble(h.x); out.writeDouble(h.z); out.writeByte(h.order.ordinal()); out.writeDouble(h.left);
        }
    }

    /** Reads saved grids; each comes back when a player turns up on it. {@code counted}: false for the old one-pair file. */
    void load(DataInputStream in, boolean counted) throws IOException {
        for (Level l : List.of(coarse, fine)) {
            int count = counted ? in.readInt() : 1;
            if (count < 0 || count > 10_000) throw new IOException("broken number of grids: " + count);
            for (int i = 0; i < count; i++) l.saved.add(AtmosphereGrid.readSaved(l.s, in));
        }
        int first = in.read();
        if (first < 0) return; // an older file ends here
        int count = first << 24 | in.readUnsignedByte() << 16 | in.readUnsignedShort();
        if (count < 0 || count > 10_000) throw new IOException("broken number of held weathers: " + count);
        for (int i = 0; i < count; i++) {
            String who = in.readUTF();
            double x = in.readDouble(), z = in.readDouble();
            int order = in.readUnsignedByte();
            double left = in.readDouble();
            if (order >= Order.values().length || !Double.isFinite(x) || !Double.isFinite(z) || !Double.isFinite(left)) throw new IOException("broken held weather");
            holds.add(new Hold(who.isEmpty() ? null : who, x, z, Order.values()[order], left));
        }
    }
}
