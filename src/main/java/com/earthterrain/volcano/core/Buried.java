package com.earthterrain.volcano.core;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The water of one chunk that hot rock lies in (G4.1.1.16, .18): what stood there, since when, and when each column opens again. Kept with the chunk, so nothing
 * has to be asked of the land to give it back exactly as it was. Times are seconds of a clock that only goes forward. Plain Java.
 */
public final class Buried {
    /** What filled a column, softest first. */
    public static final int MUD = 0, FLOW = 1, LAVA = 2;
    /** Never opens again. */
    public static final int NEVER = Integer.MAX_VALUE;
    /** Seconds in a game day; seconds after which a column that could not be opened is tried again, and it steams. */
    public static final int DAY = 1200, RETRY = 30, STEAMS = 2 * DAY, HISSES = DAY / 2;
    /** Blocks of ash, snow, plants and lava over a column that are taken away with it. */
    private static final int OVER = 40;

    /** What a block is to a filled column. */
    public enum Kind {
        AIR, WATER,
        /** What the fill is made of. */
        FILL,
        /** What lies on it and goes with it: ash, snow, plants, lava turned to rock. */
        LOOSE,
        /** Anything else, as a player's block: the column stays as it is. */
        OTHER
    }

    /** The blocks of the world. */
    public interface World {
        Kind kind(int x, int y, int z);

        /** The water there, or what grows in it, as text that {@link #put} understands; null if it is something else. */
        String water(int x, int y, int z);

        void put(int x, int y, int z, String water);

        void fill(int x, int y, int z, int by);

        void clear(int x, int y, int z);
    }

    private static final class Column {
        byte by, pit;
        boolean brook;
        int since, blast, opens, bottom, retry;
        /** Blocks filled from the bottom when closed; those above it, up to the length of {@link #was}, are falling water that is gone. */
        int full, now;
        short[] was;

        int wants(int clock) {
            return clock >= opens ? 0 : pit > 0 && clock >= blast ? full - pit : full;
        }

        int next(int clock) {
            int n = pit > 0 && clock < blast ? Math.min(blast, opens) : opens;
            return opens == NEVER && n == NEVER ? since + HISSES : n;
        }
    }

    private final List<String> words = new ArrayList<>();
    private final Column[] columns = new Column[256];
    private int size;
    /** Second from which none of it steams any more. */
    private int cold;

    public boolean isEmpty() {
        return size == 0;
    }

    public int size() {
        return size;
    }

    public boolean has(int c) {
        return columns[c] != null;
    }

    /**
     * Fills the water of a column up to its top. Of what a chunk has filled already only what is open is closed again, and the days count anew.
     *
     * @param bed   Y of the bed, {@code top} of the highest standing water, {@code fall} of the water falling onto it (or lower)
     * @param since when the hot rock came; {@code opens}: when the column is open again
     * @param pit   blocks a steam blast takes away at {@code blast}
     * @return blocks changed; 0 if there is no such water
     */
    public int fill(int chunkX, int chunkZ, int c, int bed, int top, int fall, int by, int since, int opens, int pit, int blast, boolean brook, World w) {
        int x = (chunkX << 4) + (c & 15), z = (chunkZ << 4) + (c >> 4), done = 0;
        Column o = columns[c];
        if (o == null) {
            int lo = top + 1;
            while (lo > bed + 1 && w.water(x, lo - 1, z) != null) lo--;
            if (lo > top) return 0;
            int hi = top;
            while (hi < fall && w.water(x, hi + 1, z) != null) hi++;
            o = new Column();
            o.bottom = lo;
            o.full = top - lo + 1;
            o.was = new short[hi - lo + 1];
            for (int y = lo; y <= hi; y++) o.was[y - lo] = word(w.water(x, y, z));
            for (int y = hi; y > top; y--, done++) w.clear(x, y, z);
            columns[c] = o;
            size++;
        } else if (o.by > by) {
            by = o.by; // what lies under lava stays as hard as it is
            opens = Math.max(opens, o.opens);
            pit = 0;
        }
        for (int y = o.bottom; y < o.bottom + o.full; y++) {
            Kind k = w.kind(x, y, z);
            if (k != Kind.AIR && k != Kind.WATER) continue;
            w.fill(x, y, z, by);
            done++;
        }
        o.now = o.full;
        o.by = (byte) by;
        o.pit = (byte) Math.min(pit, o.full - 1); // never down to the bed: that would be open
        o.blast = blast;
        o.since = since;
        o.opens = opens;
        o.brook = brook;
        o.retry = 0;
        cold = Math.max(cold, since + STEAMS);
        return Math.max(1, done);
    }

    /**
     * The land round a column was cut down (G4.1.1.12): if its water would now stand in the air or open in the new wall, it is gone for good.
     *
     * @param cap    Y of the highest block left there; {@code beside}: the lowest of that at its four neighbours
     */
    public void lost(int c, int cap, int beside) {
        Column o = columns[c];
        if (o == null || o.bottom + o.was.length - 1 <= cap && o.bottom + o.full - 1 <= beside) return;
        columns[c] = null;
        size--;
    }

    /** Hot rock came over a column that is filled: its days count anew. False if it is not. */
    public boolean again(int c, int by, int since, int opens) {
        Column o = columns[c];
        if (o == null || o.now == 0) return false;
        if (by >= o.by) {
            o.by = (byte) by;
            o.opens = opens;
        }
        o.since = since;
        o.pit = 0;
        cold = Math.max(cold, since + STEAMS);
        return true;
    }

    /** Opens what is due, up to about {@code budget} blocks. Blocks changed; less than the budget: all that can be done is done. {@code pits} gets the columns where steam broke out. */
    public int sync(int chunkX, int chunkZ, int clock, int budget, World w, java.util.function.IntConsumer pits) {
        int done = 0;
        for (int c = 0; c < 256 && done < budget; c++) {
            Column o = columns[c];
            if (o == null) continue;
            if (o.opens == NEVER && clock >= o.since + HISSES) {
                columns[c] = null;
                size--;
                continue;
            }
            int want = o.wants(clock);
            if (want == o.now || clock < o.retry) continue;
            int n = open((chunkX << 4) + (c & 15), (chunkZ << 4) + (c >> 4), o, want, w);
            if (n < 0) {
                o.retry = clock + RETRY;
                continue;
            }
            done += n;
            o.now = want;
            if (want == 0) {
                columns[c] = null;
                size--;
            } else {
                pits.accept(c);
            }
        }
        return done;
    }

    /** Takes a column down to {@code want} blocks of fill; -1, with nothing changed, if somebody has built in it or right on it. */
    private int open(int x, int z, Column o, int want, World w) {
        int over = o.bottom + (want == 0 ? o.full : o.now); // a pit may have been built in
        for (int y = o.bottom + want; y < over; y++) if (w.kind(x, y, z) == Kind.OTHER) return -1;
        int top = over;
        while (top < over + OVER) {
            Kind k = w.kind(x, top, z);
            if (k == Kind.OTHER) return -1;
            if (k != Kind.LOOSE && k != Kind.FILL) break;
            top++;
        }
        int done = 0;
        for (int y = top - 1; y >= o.bottom + want; y--, done++) if (want > 0 || y >= o.bottom + o.was.length) w.clear(x, y, z);
        if (want == 0) for (int k = 0; k < o.was.length; k++, done++) {
            // Above the standing water only what was falling through air.
            if (k >= o.full && w.kind(x, o.bottom + k, z) == Kind.OTHER) break;
            w.put(x, o.bottom + k, z, words.get(o.was[k]));
        }
        return done;
    }

    /** When something is to be done next, or {@link #NEVER}. */
    public int next(int clock) {
        int n = NEVER;
        for (Column o : columns) if (o != null) n = Math.min(n, o.wants(clock) != o.now ? Math.max(clock, o.retry) : o.next(clock));
        return n;
    }

    /** Gets a place that steams: its column, Y of its top and how much, 0 to 1. */
    public interface Steam {
        void at(int c, int y, double strength);
    }

    /** Where steam comes up now: along the line of buried streams, wherever lava lies in water, one place in each square of 4 blocks. */
    public void steam(int clock, Steam to) {
        if (clock >= cold) return;
        for (int q = 0; q < 16; q++) {
            int best = -1;
            double most = 0;
            for (int n = 0; n < 16; n++) {
                int c = (q / 4 * 4 + n / 4) * 16 + q % 4 * 4 + n % 4;
                Column o = columns[c];
                if (o == null || o.now == 0 || o.by == MUD || o.by == FLOW && !o.brook) continue;
                double s = 1 - (clock - o.since) / (double) (o.by == LAVA ? HISSES : STEAMS);
                if (s > most) { most = Math.min(1, s); best = c; }
            }
            if (best >= 0) to.at(best, columns[best].bottom + columns[best].now - 1, most);
        }
    }

    private short word(String s) {
        int k = words.indexOf(s);
        if (k < 0) { k = words.size(); words.add(s); }
        return (short) k;
    }

    public byte[] toBytes() {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        try (DataOutputStream o = new DataOutputStream(b)) {
            o.writeByte(1);
            o.writeShort(words.size());
            for (String s : words) o.writeUTF(s);
            o.writeShort(size);
            for (int k = 0; k < 256; k++) {
                Column c = columns[k];
                if (c == null) continue;
                o.writeByte(k);
                o.writeByte(c.by);
                o.writeByte(c.pit);
                o.writeBoolean(c.brook);
                for (int v : new int[]{c.since, c.blast, c.opens}) o.writeInt(v);
                for (int v : new int[]{c.bottom, c.full, c.now, c.was.length}) o.writeShort(v);
                for (short v : c.was) o.writeShort(v);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return b.toByteArray();
    }

    public static Buried fromBytes(byte[] bytes) {
        Buried r = new Buried();
        if (bytes.length == 0) return r;
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            in.readByte();
            for (int n = in.readShort(); n > 0; n--) r.words.add(in.readUTF());
            for (int n = in.readShort(); n > 0; n--) {
                int at = in.readUnsignedByte();
                Column c = new Column();
                c.by = in.readByte();
                c.pit = in.readByte();
                c.brook = in.readBoolean();
                c.since = in.readInt(); c.blast = in.readInt(); c.opens = in.readInt();
                c.bottom = in.readShort(); c.full = in.readShort(); c.now = in.readShort();
                c.was = new short[in.readShort()];
                for (int k = 0; k < c.was.length; k++) c.was[k] = in.readShort();
                r.columns[at] = c;
                r.size++;
                r.cold = Math.max(r.cold, c.since + STEAMS);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return r;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Buried b && Arrays.equals(toBytes(), b.toBytes());
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(toBytes());
    }
}
