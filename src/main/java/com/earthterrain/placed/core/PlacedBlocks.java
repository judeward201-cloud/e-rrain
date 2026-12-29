package com.earthterrain.placed.core;

import java.nio.ByteBuffer;
import java.util.Map;
import java.util.TreeMap;

/**
 * Which blocks of one chunk were placed by a player or a player's machine (G3.3.1): one bit per block, only for the
 * 16x16x16 sections that hold any. Also remembers whether the chunk was watched from the start: in one that was not (a world
 * from before this existed), a block without a mark may still be somebody's. Plain Java, no Minecraft.
 *
 * <p>Saved as bytes: format version, flags (bit 0: watched from the start), then per section its number (short), a kind and
 * the blocks: {@link #FEW} a count and that many positions (shorts), {@link #BITS} 512 bytes, {@link #ALL} nothing. Whichever is
 * shortest. Bytes this version can't read are kept and saved again unchanged, and the chunk counts as not watched.
 */
public final class PlacedBlocks {
    /** Who put a block there. */
    public enum Origin {
        /** Nobody: the land itself, or grown, flowed or generated (villages too). */
        NATURAL,
        PLAYER,
        /** No mark, but nobody watched this chunk from the start: treat it as a player's unless it is plainly terrain. */
        UNKNOWN
    }

    static final byte VERSION = 1;
    static final byte FEW = 0, BITS = 1, ALL = 2;
    private static final int LONGS = 64, BLOCKS = 4096;

    private final Map<Integer, long[]> sections = new TreeMap<>();
    private boolean watched;
    /** Saved data that could not be read, or null. */
    private byte[] unread;

    /** Never throws: damaged data reads as "not watched". */
    public static PlacedBlocks fromBytes(byte[] saved) {
        PlacedBlocks p = new PlacedBlocks();
        try {
            p.read(ByteBuffer.wrap(saved));
        } catch (RuntimeException e) {
            p = new PlacedBlocks();
            p.unread = saved.clone();
        }
        return p;
    }

    private void read(ByteBuffer in) {
        if (in.get() != VERSION) throw new IllegalArgumentException("another version");
        watched = (in.get() & 1) != 0;
        while (in.hasRemaining()) {
            int section = in.getShort();
            long[] bits = new long[LONGS];
            switch (in.get()) {
                case FEW -> {
                    for (int n = in.getShort(); n > 0; n--) {
                        int i = in.getShort();
                        bits[i >> 6] |= 1L << i; // outside the section: throws
                    }
                }
                case BITS -> {
                    for (int i = 0; i < LONGS; i++) bits[i] = in.getLong();
                }
                case ALL -> java.util.Arrays.fill(bits, -1L);
                default -> throw new IllegalArgumentException("unknown kind");
            }
            if (count(bits) > 0) sections.put(section, bits);
        }
    }

    public byte[] toBytes() {
        if (unread != null) return unread.clone();
        ByteBuffer out = ByteBuffer.allocate(2 + sections.size() * (3 + LONGS * 8));
        out.put(VERSION).put((byte) (watched ? 1 : 0));
        sections.forEach((section, bits) -> {
            int n = count(bits);
            out.putShort(section.shortValue());
            if (n == BLOCKS) {
                out.put(ALL);
            } else if (2 + 2 * n < LONGS * 8) {
                out.put(FEW).putShort((short) n);
                for (int w = 0; w < LONGS; w++) {
                    for (long b = bits[w]; b != 0; b &= b - 1) out.putShort((short) (w << 6 | Long.numberOfTrailingZeros(b)));
                }
            } else {
                out.put(BITS);
                for (long b : bits) out.putLong(b);
            }
        });
        return java.util.Arrays.copyOf(out.array(), out.position());
    }

    /** Nothing worth saving. */
    public boolean isBlank() {
        return !watched && sections.isEmpty() && unread == null;
    }

    /** From now on everything placed here is seen, and nothing was placed before. */
    public void watchFromStart() {
        if (unread == null) watched = true;
    }

    public boolean watchedFromStart() {
        return watched;
    }

    /** x and z may be world coordinates. */
    public boolean has(int x, int y, int z) {
        if (sections.isEmpty()) return false;
        long[] bits = sections.get(y >> 4);
        int i = index(x, y, z);
        return bits != null && (bits[i >> 6] >>> i & 1) != 0;
    }

    public Origin origin(int x, int y, int z) {
        return has(x, y, z) ? Origin.PLAYER : watched ? Origin.NATURAL : Origin.UNKNOWN;
    }

    /** Marks or unmarks a block; true if that changed anything. Data that could not be read is left alone. */
    public boolean set(int x, int y, int z, boolean placed) {
        if (unread != null || has(x, y, z) == placed) return false;
        int i = index(x, y, z);
        long[] bits = sections.computeIfAbsent(y >> 4, s -> new long[LONGS]);
        bits[i >> 6] ^= 1L << i;
        if (!placed && count(bits) == 0) sections.remove(y >> 4);
        return true;
    }

    public int count() {
        return sections.values().stream().mapToInt(PlacedBlocks::count).sum();
    }

    private static int count(long[] bits) {
        int n = 0;
        for (long b : bits) n += Long.bitCount(b);
        return n;
    }

    private static int index(int x, int y, int z) {
        return (y & 15) << 8 | (z & 15) << 4 | x & 15;
    }

    /**
     * Whether a position is marked after its block changed.
     *
     * @param marked      it was marked
     * @param placing     a player or a machine is putting blocks down right now
     * @param sameBlock   only the state changed (a door opened, a crop grew)
     * @param nowEmpty    air, liquid or fire is there now
     * @param wasReplaceable the old block was one that others simply take the place of (grass, snow layers)
     */
    public static boolean after(boolean marked, boolean placing, boolean sameBlock, boolean nowEmpty, boolean wasReplaceable) {
        if (nowEmpty) return false;
        if (sameBlock) return marked;
        // Stripped logs, hardened concrete, weathered copper and pushed blocks stay the player's.
        return placing || marked && !wasReplaceable;
    }
}
