package com.earthterrain.flood.run;

import com.earthterrain.flood.core.Flood;
import com.earthterrain.flood.core.FloodSource;
import com.earthterrain.flood.watch.Catchment;
import com.earthterrain.flood.watch.FloodRate;
import com.earthterrain.flood.watch.FloodWatch;
import com.earthterrain.flood.watch.Gauge;
import com.earthterrain.flood.watch.Place;
import com.earthterrain.flood.watch.Sky;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiFunction;
import java.util.function.Consumer;

/**
 * Makes floods of what the {@link FloodWatch} says (G3.1.1.2): keeps the squares round the players in which rivers are watched, warns when one
 * is about to flood, and leads its source from then on until the river is down again. One for each dimension, on the thread of its
 * {@link FloodRunner}. Plain Java, no Minecraft.
 */
public final class RiverWatch {
    /** Blocks to each side of a player in which rivers are watched, and how far a player may go before their square moves with them. */
    static final int RADIUS = 2000, MOVED = 500;
    /** Rivers that may flood at a time, and moving tiles with which no other one starts: together they fit the {@link Flood#MOVING} tiles. */
    static final int MOST_FLOODS = 3, MOST_TILES = 130;
    /** All floods together, blocks³ a second. */
    static final double MOST_POURED = 4000;
    /** From this width on (blocks) the drawn river is only partly seen ({@link FloodLand.River#carries}), so the gauge's own channel counts. */
    private static final double WIDE = 30;
    /** Water in a full drawn channel runs at most this fast, as the gauge has it. */
    private static final double SPEED = 1.5;
    /** Hours of the game from the warning to the water, and until a square is looked at again when maps were missing. */
    static final double AHEAD = 0.9, AGAIN = 6;
    /** Gauges at most, however many players. */
    private static final int MOST_GAUGES = 200;
    /** How far from the drawn river a gauge may stand: map cells are 32 blocks. */
    private static final int ASTRAY = 160;
    private static final int VERSION = 1;

    /** What was found in a square; not {@code whole} when maps of its surroundings are not made yet. */
    public record Found(List<Place> places, boolean whole) {}

    /** Finds the gauges round a place from finished maps; null while its own maps are missing. Must not wait for any. */
    public interface Finder {
        Found find(int x, int z);
    }

    /** RISES: warned, no water yet. FLOODS: its source runs. QUIET: ended by hand or without a river to be found, left alone until it is down. */
    public enum State { NORMAL, RISES, FLOODS, QUIET }

    /** A watched river for {@code /tc flood watch}: its flow in times the normal one, and what it pours now going by the last hour, blocks³ a second. */
    public record Status(Gauge gauge, double times, State state, double pours) {}

    /** Blocks from the river in which players are warned. */
    static final int NEAR = 300;
    /**
     * Blocks a second the front of a flood runs down its river, along the map cells, and seconds from the start of its source until it is over the banks there.
     * Measured on 8 rivers of 4 to 35 blocks width ({@code FloodArrival}): 7 to 11, hardly depending on their size or on how much comes.
     */
    static final double FRONT = 9, BANKS = 10;
    /** Seconds an hour of the game takes. */
    static final double HOUR = 50;

    /**
     * A river that is about to flood.
     *
     * @param river  the middles of its map cells {x, z, x, z, ...} from where the water comes in, as far as the flood goes
     * @param starts seconds until the water comes in there
     */
    public record Warning(int[] river, double starts) {
        /** Seconds until the water comes over the banks at the part of the river nearest to this place; infinite if that is over {@link #NEAR} blocks away. */
        public double seconds(double x, double z) {
            double best = NEAR, along = 0, at = Double.POSITIVE_INFINITY;
            for (int k = 0; k < river.length; k += 2) {
                if (k > 0) along += Math.hypot(river[k] - river[k - 2], river[k + 1] - river[k - 1]);
                double away = Math.hypot(river[k] - x, river[k + 1] - z);
                if (away > best || away == best && at < Double.POSITIVE_INFINITY) continue;
                best = away;
                at = along;
            }
            return starts + BANKS + at / FRONT;
        }
    }

    /** A time as a warning says it: whole hours of the game, and seconds in tens (under two minutes) or whole minutes. */
    public record Ahead(int hours, int real, boolean minutes) {
        static Ahead of(double seconds) {
            boolean minutes = seconds >= 115;
            return new Ahead(Math.max(1, (int) Math.round(seconds / HOUR)), (int) (minutes ? Math.round(seconds / 60) : 10 * Math.max(1, Math.round(seconds / 10))), minutes);
        }
    }

    private static final class Square {
        final int x, z;
        List<Place> found;
        double again;

        Square(int x, int z) {
            this.x = x;
            this.z = z;
        }

        boolean holds(int px, int pz) {
            return Math.max(Math.abs(px - x), Math.abs(pz - z)) <= MOVED;
        }
    }

    private static final class Run {
        final Place place;
        State state = State.RISES;
        /** Day of the warning. */
        double since;
        double pours;
        /** What the drawn channel carries, blocks³ a second, at most the gauge's; 0: not known yet. Players are warned once it is known. */
        double channel;
        CompletableFuture<FloodLand.River> river;

        Run(Place place, double since) {
            this.place = place;
            this.since = since;
        }
    }

    private final FloodWatch watch;
    private final Finder finder;
    private final BiFunction<Integer, Integer, CompletableFuture<FloodLand.River>> rivers;
    private final Consumer<Warning> warn;
    private final int cell;
    private final List<Square> squares = new ArrayList<>();
    private List<Place> places = List.of();
    /** Rivers that are not in their normal state, by gauge. They are watched to their end, wherever the players go. */
    private final Map<Long, Run> runs = new LinkedHashMap<>();
    /** What {@link #places} is made of has changed. */
    private boolean stale;
    /** Day of the last {@link #hour}, or of the first sign of life: the next comes an hour later. */
    private double hour = Double.NaN;

    /**
     * @param cell   blocks along a map cell
     * @param rivers finds the drawn river nearest to a block ({@link FloodLand#nearestRiver})
     * @param warn   is told once of each flood, an hour or two before its water comes in
     */
    RiverWatch(Finder finder, int cell, BiFunction<Integer, Integer, CompletableFuture<FloodLand.River>> rivers, Consumer<Warning> warn) {
        this(new FloodWatch(), finder, cell, rivers, warn);
    }

    private RiverWatch(FloodWatch watch, Finder finder, int cell, BiFunction<Integer, Integer, CompletableFuture<FloodLand.River>> rivers, Consumer<Warning> warn) {
        this.watch = watch;
        this.finder = finder;
        this.cell = cell;
        this.rivers = rivers;
        this.warn = warn;
    }

    /** Lets the squares follow the players {x, z, x, z, ...}. Looks for gauges in at most one square (10 to 50 ms). */
    void follow(int[] players, double day) {
        if (Double.isNaN(hour)) hour = day;
        tell(day);
        stale |= squares.removeIf(s -> !anyone(s, players));
        for (int p = 0; p < players.length; p += 2) {
            int x = players[p], z = players[p + 1];
            if (squares.stream().noneMatch(s -> s.holds(x, z))) squares.add(new Square(x, z));
        }
        for (Square s : squares) {
            if (s.found != null && s.again > 0) continue;
            Found f = finder.find(s.x, s.z);
            if (f == null) continue;
            s.found = f.places;
            s.again = f.whole ? Double.POSITIVE_INFINITY : AGAIN;
            stale = true;
            break;
        }
        if (stale) merge();
    }

    private static boolean anyone(Square s, int[] players) {
        for (int p = 0; p < players.length; p += 2) if (s.holds(players[p], players[p + 1])) return true;
        return false;
    }

    /** All rivers of the squares, each once; those with a flood keep the gauge it was measured at. */
    private void merge() {
        // A square whose maps are still missing: go on with the old gauges until they come.
        if (!squares.isEmpty() && squares.stream().allMatch(s -> s.found == null)) return;
        stale = false;
        List<Place> all = new ArrayList<>();
        for (Run r : runs.values()) all.add(r.place);
        for (Square s : squares) {
            if (s.found == null) continue;
            int others = all.size(); // gauges of one square never measure the same water
            next:
            for (Place p : s.found) {
                if (all.size() >= MOST_GAUGES) break;
                for (int k = 0; k < others; k++) if (all.get(k).same(p)) continue next;
                all.add(p);
            }
        }
        List<Place> before = places;
        Map<Long, Place> of = new LinkedHashMap<>();
        for (Place p : all) of.put(p.gauge().key(), p);
        watch.watch(all.stream().map(Place::gauge).toList(), g -> {
            Place p = of.get(g.key());
            for (Place o : before) if (o.same(p)) return o.gauge();
            return null;
        });
        places = all;
    }

    /**
     * An hour of the game has passed, or several at a time jump.
     *
     * @param day     day of the game now
     * @param players as in {@link #follow}: without any, no flood starts
     */
    void hour(Flood flood, Sky sky, double hours, double day, FloodRate rate, int[] players) {
        hour = day;
        watch.rate = rate;
        watch.advance(sky, hours);
        for (Square s : squares) s.again -= hours;
        lead(flood, day);
        admit(flood, day, players);
        if (stale) merge();
    }

    /** Test tool: so many mm of water into every catchment at once. What floods from it is warned of now and comes in an hour. */
    void rain(Flood flood, double mm, double day, FloodRate rate, int[] players) {
        watch.rate = rate;
        watch.rain(mm);
        admit(flood, day, players);
    }

    /** Warns of new floods as soon as their drawn river is found; without one there is no flood. */
    private void tell(double day) {
        for (Run r : runs.values()) {
            if (r.state != State.RISES || r.channel > 0 || r.river == null || !r.river.isDone()) continue;
            FloodLand.River v = r.river.isCompletedExceptionally() ? null : r.river.join();
            if (v == null) {
                r.state = State.QUIET;
                r.river = null;
                continue;
            }
            double own = r.place.gauge().channel();
            r.channel = Math.max(1, v.width() >= WIDE ? own : Math.min(own, Math.max(2, v.width()) * v.depth() * SPEED));
            r.since = day;
            long[] way = r.place.way();
            int[] at = new int[2 * way.length];
            int n = 0;
            for (long w : way) {
                int x = (int) (w >> 32) * cell + cell / 2, z = (int) w * cell + cell / 2;
                if (!Flood.reaches(v.cellX()[0], v.cellZ()[0], Math.floorDiv(x, Flood.CELL), Math.floorDiv(z, Flood.CELL))) break;
                at[n++] = x;
                at[n++] = z;
            }
            warn.accept(new Warning(Arrays.copyOf(at, n), starts(day) * HOUR));
        }
    }

    /** Hours until the source of a river warned of now starts: at the first {@link #hour} that is {@link #AHEAD} away. */
    private double starts(double day) {
        double next = Double.isNaN(hour) ? 1 : (hour - day) * 24 + 1;
        while (next < AHEAD) next++;
        return Math.min(next, 2);
    }

    /** Sets the sources by the rivers' flow, starts those whose hour is over and ends those that are down. */
    private void lead(Flood flood, double day) {
        tell(day);
        for (var it = runs.values().iterator(); it.hasNext(); ) {
            Run r = it.next();
            long key = r.place.gauge().key();
            FloodSource source = flood.led(key);
            if (!watch.at(key).flooding()) {
                r.pours = 0;
                if (source != null) source.end();
                else {
                    it.remove();
                    stale = true;
                }
                continue;
            }
            if (r.state == State.FLOODS && source == null) { // lost with the flood, after an error
                r.state = State.RISES;
                r.since = day - 1; // told already
            }
            if (r.state != State.RISES) continue;
            r.since = Math.min(r.since, day);
            if (r.river == null) r.river = river(r.place.gauge()); // read from a file, or lost
            if (r.channel == 0 || (day - r.since) * 24 < AHEAD || !r.river.isDone()) continue;
            FloodLand.River v = r.river.isCompletedExceptionally() ? null : r.river.join();
            r.river = null;
            r.state = v == null ? State.QUIET : State.FLOODS;
            if (v != null) flood.add(FloodSource.led(key, v.cellX(), v.cellZ()));
        }
        // From the springs down: what a flood further up already pours in comes past by itself.
        List<Run> on = new ArrayList<>();
        for (Run r : runs.values()) if (r.state == State.FLOODS && watch.at(r.place.gauge().key()).flooding()) on.add(r);
        on.sort(Comparator.comparingInt(r -> r.place.gauge().cells()));
        for (int n = 0; n < on.size(); n++) {
            Run r = on.get(n);
            double most = watch.at(r.place.gauge().key()).extra(watch.rate) * r.channel / Math.max(1e-9, r.place.gauge().channel());
            for (Run up : on.subList(0, n)) if (up.place.runsTo(r.place)) most -= up.pours;
            r.pours = most < 0.02 * r.channel ? 0 : most; // a trickle would only keep the flood from draining
        }
        // Too much for the simulation: the largest give way first.
        on.sort(Comparator.comparingDouble(r -> r.pours));
        double room = MOST_POURED;
        for (int n = 0; n < on.size(); n++) {
            Run r = on.get(n);
            room -= r.pours = Math.min(r.pours, room / (on.size() - n));
            flood.led(r.place.gauge().key()).set(r.pours);
        }
    }

    private CompletableFuture<FloodLand.River> river(Gauge g) {
        return rivers.apply(g.pourX(), g.pourZ()).thenApply(v -> v == null || Math.max(Math.abs(v.x() - g.pourX()), Math.abs(v.z() - g.pourZ())) > ASTRAY ? null : v);
    }

    /** New floods, those nearest to a player first, as long as there is room. */
    private void admit(Flood flood, double day, int[] players) {
        if (players.length == 0) return;
        List<Place> next = new ArrayList<>();
        for (Place p : places) if (!runs.containsKey(p.gauge().key()) && watch.at(p.gauge().key()).flooding()
                && watch.at(p.gauge().key()).times(watch.rate) > Catchment.START) next.add(p); // not one that is nearly down again
        next.sort(Comparator.comparingDouble(p -> away(p.gauge().pourX(), p.gauge().pourZ(), players)));
        for (Place p : next) {
            if (runs.values().stream().filter(r -> r.state != State.QUIET).count() >= MOST_FLOODS || flood.sim.full() || flood.sim.awakeTiles() > MOST_TILES) break;
            Run r = new Run(p, day);
            r.river = river(p.gauge());
            runs.put(p.gauge().key(), r);
        }
        tell(day);
    }

    /** Distance from a block to the nearest of these places {x, z, x, z, ...}. */
    static double away(double x, double z, int[] places) {
        double best = Double.POSITIVE_INFINITY;
        for (int p = 0; p < places.length; p += 2) best = Math.min(best, Math.hypot(places[p] - x, places[p + 1] - z));
        return best;
    }

    /** The floods were ended by hand or lost: their rivers are left alone until they are down. */
    void quiet() {
        for (Run r : runs.values()) {
            r.state = State.QUIET;
            r.pours = 0;
            r.river = null;
        }
    }

    /** Never changes. */
    List<Status> status() {
        List<Status> out = new ArrayList<>();
        for (Place p : places) {
            Run r = runs.get(p.gauge().key());
            out.add(new Status(p.gauge(), watch.at(p.gauge().key()).times(watch.rate), r == null ? State.NORMAL : r.state, r == null ? 0 : r.pours));
        }
        return List.copyOf(out);
    }

    byte[] write() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(VERSION);
        out.writeInt(places.size());
        for (Place p : places) p.write(out);
        watch.write(out);
        List<Square> done = squares.stream().filter(s -> s.found != null).toList();
        out.writeInt(done.size());
        for (Square s : done) {
            out.writeInt(s.x);
            out.writeInt(s.z);
            out.writeDouble(s.again);
            out.writeInt(s.found.size());
            for (Place p : s.found) p.write(out);
        }
        out.writeInt(runs.size());
        for (Run r : runs.values()) {
            r.place.write(out);
            out.writeByte(r.state.ordinal());
            out.writeDouble(r.since);
            out.writeDouble(r.pours);
            out.writeDouble(r.channel);
        }
        return bytes.toByteArray();
    }

    /** What {@link #write} wrote; it goes on with the same rivers and floods. */
    static RiverWatch read(byte[] bytes, Finder finder, int cell, BiFunction<Integer, Integer, CompletableFuture<FloodLand.River>> rivers, Consumer<Warning> warn) throws IOException {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            int version = in.readInt();
            if (version != VERSION) throw new IOException("a flood watch of version " + version);
            List<Place> places = places(in);
            RiverWatch w = new RiverWatch(FloodWatch.read(in), finder, cell, rivers, warn);
            for (int n = count(in); n > 0; n--) {
                Square s = new Square(in.readInt(), in.readInt());
                s.again = in.readDouble();
                s.found = places(in);
                w.squares.add(s);
            }
            for (int n = count(in); n > 0; n--) {
                Place p = Place.read(in);
                int state = in.readUnsignedByte();
                if (state >= State.values().length) throw new IOException("state " + state);
                Run r = new Run(p, 0);
                r.state = State.values()[state];
                r.since = in.readDouble();
                r.pours = in.readDouble();
                r.channel = in.readDouble();
                if (r.state == State.RISES) r.river = w.river(p.gauge());
                if (!(r.pours >= 0 && r.pours < 1e6 && r.channel >= 0 && r.channel < 1e6)) throw new IOException("a flood of " + r.pours);
                w.runs.put(p.gauge().key(), r);
            }
            w.places = places;
            w.watch.watch(places.stream().map(Place::gauge).toList());
            for (long key : w.runs.keySet()) if (w.watch.at(key) == null) throw new IOException("a flood without its river");
            return w;
        } catch (RuntimeException e) {
            throw new IOException("damaged: " + e, e);
        }
    }

    private static int count(DataInputStream in) throws IOException {
        int n = in.readInt();
        if (n < 0 || n > 10_000) throw new IOException(n + " of them");
        return n;
    }

    private static List<Place> places(DataInputStream in) throws IOException {
        List<Place> out = new ArrayList<>();
        for (int n = count(in); n > 0; n--) out.add(Place.read(in));
        return out;
    }
}
