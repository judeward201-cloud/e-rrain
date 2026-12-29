package com.earthterrain.slide.write;

import com.earthterrain.slide.core.SlidePlan;
import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.Arrays;
import java.util.Random;

/**
 * Plays a {@link SlidePlan} into the world (G4.3.4), a bounded number of block changes per tick. Every column remembers how high its ground was
 * and is brought to where the film has it; when the budget runs short, pictures in between are left out. It counts the blocks it takes away
 * and puts down, and evens them out in the end, so the amount of ground stays the same also where a build was in the way. Land that is not
 * loaded waits. After a restart it goes on from the end of the film: the ground settles where it was going to lie.
 *
 * <p>Plain Java, no Minecraft; one thread.
 */
public final class SlideWriter {
    /** Speed (blocks a second) from which mud smashes what is weak. */
    private static final int SMASHES = 2;
    private static final short NEW = Short.MIN_VALUE, SPARED = Short.MIN_VALUE + 1;
    /** Layers put on or taken off the rubble at most to even out the amount of ground. */
    private static final int EVENS = 6;

    /** Lowest corner, blocks per cell, cells along x and z. */
    public final int x0, z0, cell, w, h;
    private final SlideGround ground;
    private final byte[] end;
    private final boolean[] touched;
    /** Height of each column's ground before the slide. */
    private final short[] base;
    private final byte[] level, mud, motion;
    /** Cells to look at, in the order they changed; each at most once. */
    private final int[] queue;
    private final boolean[] queued;
    private int first, count;
    private SlidePlan plan;
    private int frame;
    /** Ground blocks put down less those taken away. */
    private long balance;
    private long moved;
    private int evens, trunkAt = -1;
    /** Cells in a row whose land was not loaded. */
    private int absent;
    private boolean settled, over;

    public SlideWriter(SlidePlan p, SlideGround ground) {
        this(p.x0, p.z0, p.cell, p.w, p.h, p.end, p.touched, ground);
        plan = p;
    }

    private SlideWriter(int x0, int z0, int cell, int w, int h, byte[] end, boolean[] touched, SlideGround ground) {
        this.x0 = x0;
        this.z0 = z0;
        this.cell = cell;
        this.w = w;
        this.h = h;
        this.end = end.clone();
        this.touched = touched;
        this.ground = ground;
        base = new short[w * h * cell * cell];
        Arrays.fill(base, NEW);
        level = new byte[w * h];
        mud = new byte[w * h];
        motion = new byte[w * h];
        queue = new int[w * h];
        queued = new boolean[w * h];
    }

    /** The next picture of the film. False when it is over and the ground only has to settle. */
    public boolean next() {
        if (plan == null) return false;
        if (frame == plan.film.size()) {
            plan = null;
            settle();
            return false;
        }
        SlidePlan.Frame f = plan.film.get(frame++);
        for (int k = 0; k < f.cells().length; k++) {
            int c = f.cells()[k];
            level[c] = f.level()[k];
            mud[c] = f.mud()[k];
            motion[c] = f.motion()[k];
            look(c);
        }
        return true;
    }

    /** From here on every cell goes to where it is in the end. */
    private void settle() {
        settled = true;
        Arrays.fill(motion, (byte) 0);
        for (int c = 0; c < end.length; c++) {
            level[c] = end[c];
            if (touched[c] || end[c] != 0) look(c);
        }
    }

    private void look(int c) {
        if (queued[c]) return;
        queued[c] = true;
        queue[(first + count++) % queue.length] = c;
    }

    /** Changes at most about {@code budget} blocks (a whole cell is always finished) and looks at no more than {@code looks} cells. Returns the changes. */
    public int tick(int budget, int looks) {
        ground.changed();
        int done = 0;
        for (int k = Math.min(count, looks); k > 0 && done < budget; k--) {
            int c = queue[first];
            first = (first + 1) % queue.length;
            count--;
            queued[c] = false;
            if (bring(c)) {
                absent = 0;
            } else {
                absent++;
                look(c);
            }
            done += ground.changed();
        }
        if (settled && count == 0 && !over && done < budget) {
            if (balance != 0 && evens < EVENS) even();
            else done += trunks(budget - done);
        }
        moved += done;
        return done;
    }

    /** Brings a cell to its height. False if its land is not loaded. */
    private boolean bring(int c) {
        int x = x0 + c % w * cell, z = z0 + c / w * cell;
        if (!ground.ready(x >> 4, z >> 4)) return false; // cells never cross chunks: x0 and cell are even
        for (int k = 0; k < cell * cell; k++) {
            int cx = x + k % cell, cz = z + k / cell, b = c * cell * cell + k;
            if (base[b] == SPARED) continue;
            boolean fresh = base[b] == NEW;
            // Somebody may build there while the slide is on its way.
            if (ground.spared(cx, cz)) {
                base[b] = SPARED;
                continue;
            }
            if (fresh && level[c] == 0 && mud[c] == 0 && !settled) continue;
            if (fresh) base[b] = (short) ground.top(cx, cz);
            if (fresh || SlidePlan.speed(motion[c]) >= SMASHES) ground.sweep(cx, cz, SlidePlan.speed(motion[c]) >= SMASHES);
            int want = base[b] + level[c], top = ground.top(cx, cz);
            if (top > want) balance -= ground.cut(cx, cz, want);
            else if (top < want) balance += ground.fill(cx, cz, want);
            if (fresh && level[c] <= 0) ground.churn(cx, cz);
            if (settled && mud[c] > 0 && level[c] < 0) ground.churn(cx, cz);
        }
        return true;
    }

    /** One layer more or less on part of the rubble, where the amount of ground does not add up. */
    private void even() {
        evens++;
        int by = balance > 0 ? -1 : 1, columns = cell * cell;
        long left = (Math.abs(balance) + columns / 2) / columns;
        int from = new Random(x0 * 31L + z0 + evens).nextInt(Math.max(1, end.length));
        // A layer must stay; first the thick rubble, so that it does not end in a step at its rim.
        for (int least = 3; least > 0 && left > 0; least--) for (int k = 0; k < end.length && left > 0; k++) {
            int c = (int) ((from + k * 7919L) % end.length);
            if (end[c] < least + (by < 0 ? 1 : 0) || queued[c] || Math.abs(end[c]) > 119 || base[c * columns] == SPARED) continue;
            end[c] += by;
            level[c] = end[c];
            look(c);
            left--;
        }
        if (count == 0) evens = EVENS; // nowhere to put it
    }

    private int trunks(int budget) {
        int done = 0;
        for (trunkAt = Math.max(0, trunkAt); trunkAt < end.length && done < budget; trunkAt++) {
            int c = trunkAt, x = x0 + c % w * cell, z = z0 + c / w * cell;
            if (end[c] < 2 || (x * 31 + z * 17 & 0xFFFF) * 40503 % 11 != 0 || !ground.ready(x >> 4, z >> 4) || base[c * cell * cell] == SPARED) continue;
            ground.trunk(x, z, (x + z & 4) == 0);
            done += ground.changed();
        }
        over = trunkAt >= end.length;
        return done;
    }

    /** Whether the film still runs; whether all is done. */
    public boolean moving() {
        return plan != null;
    }

    public boolean over() {
        return over;
    }

    /** Whether some of its land still waits to be loaded: nothing else is left to do. */
    public boolean waits() {
        return settled && stuck();
    }

    /** Whether none of the cells that are left to do lies on loaded land. */
    public boolean stuck() {
        return count > 0 && absent >= count;
    }

    /** Ground blocks put down less those taken away so far; blocks changed so far; cells still to do. */
    public long balance() {
        return balance;
    }

    public long moved() {
        return moved;
    }

    public int left() {
        return count;
    }

    /** Half blocks of mud on a column now, and how it moves ({@link SlidePlan#speed}); 0 outside. */
    public int mud(int x, int z) {
        int c = at(x, z);
        return c < 0 ? 0 : mud[c];
    }

    public byte motion(int x, int z) {
        int c = at(x, z);
        return c < 0 ? 0 : motion[c];
    }

    /** Some cells that move now, at random: the corner {x, z} of each. Empty when all lies still. */
    public java.util.List<int[]> moving(Random random, int most) {
        java.util.List<int[]> out = new java.util.ArrayList<>(most);
        int n = 0;
        for (int c = 0; c < motion.length; c++) {
            if (motion[c] == 0) continue;
            int k = n++ < most ? n - 1 : random.nextInt(n);
            if (k >= most) continue;
            int[] at = {x0 + c % w * cell, z0 + c / w * cell};
            if (k < out.size()) out.set(k, at); else out.add(at);
        }
        return out;
    }

    private int at(int x, int z) {
        int i = Math.floorDiv(x - x0, cell), j = Math.floorDiv(z - z0, cell);
        return i < 0 || j < 0 || i >= w || j >= h ? -1 : j * w + i;
    }

    /** What has to be known to go on after a restart. The film is not kept. */
    public void write(DataOutput out) throws IOException {
        for (int v : new int[] {x0, z0, cell, w, h, evens}) out.writeInt(v);
        out.writeLong(balance);
        out.writeLong(moved);
        for (int c = 0; c < end.length; c++) {
            out.writeByte(end[c]);
            out.writeByte(mud[c]);
            out.writeBoolean(touched[c]);
            for (int k = 0; k < cell * cell; k++) out.writeShort(base[c * cell * cell + k]);
        }
    }

    public static SlideWriter read(DataInput in, SlideGround ground) throws IOException {
        int x0 = in.readInt(), z0 = in.readInt(), cell = in.readInt(), w = in.readInt(), h = in.readInt(), evens = in.readInt();
        if (cell < 1 || cell > 4 || w < 0 || h < 0 || w > 2048 || h > 2048) throw new IOException("a slide of " + w + " x " + h + " cells of " + cell);
        long balance = in.readLong(), moved = in.readLong();
        byte[] end = new byte[w * h];
        byte[] mud = new byte[w * h];
        boolean[] touched = new boolean[w * h];
        short[] base = new short[w * h * cell * cell];
        for (int c = 0; c < end.length; c++) {
            end[c] = in.readByte();
            mud[c] = in.readByte();
            touched[c] = in.readBoolean();
            for (int k = 0; k < cell * cell; k++) base[c * cell * cell + k] = in.readShort();
        }
        SlideWriter s = new SlideWriter(x0, z0, cell, w, h, end, touched, ground);
        System.arraycopy(base, 0, s.base, 0, base.length);
        System.arraycopy(mud, 0, s.mud, 0, mud.length);
        s.balance = balance;
        s.moved = moved;
        s.evens = evens;
        s.settle();
        return s;
    }
}
