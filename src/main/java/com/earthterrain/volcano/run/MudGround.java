package com.earthterrain.volcano.run;

import java.nio.ByteBuffer;
import java.util.Arrays;

/** How far a mudflow has come in one chunk, kept with the chunk while it runs there: which mudflow, and for each column the ground before it and the mud on it. */
final class MudGround {
    /** Not come to yet; left alone. */
    static final short UNSEEN = Short.MAX_VALUE, SPARED = Short.MIN_VALUE;

    /** The last mudflow that is done here, and the one under way (0: none). */
    long done, now;
    /** Cells whose water has been filled, as bits; whether the ash was washed off. */
    int filled;
    boolean washed;
    /** Y of the highest block of ground before, and with the mud on it now; null while none is under way. */
    short[] ground, top;

    void begin(long id) {
        now = id;
        filled = 0;
        washed = false;
        ground = new short[256];
        top = new short[256];
        Arrays.fill(ground, UNSEEN);
    }

    void end() {
        done = now;
        now = 0;
        ground = top = null;
    }

    ByteBuffer toBytes() {
        ByteBuffer b = ByteBuffer.allocate(now == 0 ? 17 : 22 + 1024);
        b.put((byte) 1).putLong(done).putLong(now);
        if (now != 0) {
            b.putInt(filled).put((byte) (washed ? 1 : 0));
            for (short s : ground) b.putShort(s);
            for (short s : top) b.putShort(s);
        }
        return b.flip();
    }

    static MudGround fromBytes(ByteBuffer from) {
        ByteBuffer b = from.duplicate();
        MudGround m = new MudGround();
        if (b.remaining() < 17) return m;
        b.get();
        m.done = b.getLong();
        long now = b.getLong();
        if (now == 0 || b.remaining() < 5 + 1024) return m;
        m.begin(now);
        m.filled = b.getInt();
        m.washed = b.get() != 0;
        for (int k = 0; k < 256; k++) m.ground[k] = b.getShort();
        for (int k = 0; k < 256; k++) m.top[k] = b.getShort();
        return m;
    }
}
