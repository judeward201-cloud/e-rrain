package com.earthterrain.volcano.run;

import com.earthterrain.volcano.core.EruptionClock.Eruption;
import com.earthterrain.volcano.core.LavaFlow;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** The lava flows of a world that are not in all their chunks yet, saved with it (data/earth_terrain_lava.dat). */
final class SavedLavas extends SavedData {
    /** Eruptions remembered as having had their lava. */
    private static final int REMEMBERED = 512;

    static final class Lava {
        final long id, key;
        /** The volcano's place. */
        final int x, z;
        final boolean runny;
        final Eruption eruption;
        /** Ticks of the day since the eruption began; those the flow has got to. */
        long clock, ran;
        /** Where it comes out: null until that is found. */
        int[] vent;
        /** The flow as saved, until it is made again; null if it has not begun. */
        byte[] state;
        LavaFlow flow;

        Lava(long id, long key, int x, int z, boolean runny, Eruption eruption) {
            this.id = id;
            this.key = key;
            this.x = x;
            this.z = z;
            this.runny = runny;
            this.eruption = eruption;
        }
    }

    private static final Factory<SavedLavas> FACTORY = new Factory<>(SavedLavas::new, SavedLavas::load);

    /** Oldest first. */
    final List<Lava> all = new ArrayList<>();
    /** Seeds of eruptions whose lava has begun, oldest first. */
    final Set<Long> seen = new LinkedHashSet<>();
    long next = 1;

    static SavedLavas of(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, "earth_terrain_lava");
    }

    void saw(long seed) {
        seen.add(seed);
        if (seen.size() > REMEMBERED) seen.remove(seen.iterator().next());
    }

    static SavedLavas load(CompoundTag tag, HolderLookup.Provider registries) {
        SavedLavas s = new SavedLavas();
        s.next = Math.max(1, tag.getLong("next"));
        for (long l : tag.getLongArray("seen")) s.seen.add(l);
        for (Tag t : tag.getList("flows", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) t;
            Lava l = new Lava(c.getLong("id"), c.getLong("volcano"), c.getInt("x"), c.getInt("z"), c.getBoolean("runny"), StartedEruptions.read(c.getCompound("eruption")));
            l.clock = c.getLong("clock");
            l.ran = c.getLong("ran");
            if (c.contains("vent")) l.vent = c.getIntArray("vent");
            if (c.contains("lava")) l.state = c.getByteArray("lava");
            s.all.add(l);
        }
        return s;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Lava l : all) {
            CompoundTag c = new CompoundTag();
            c.putLong("id", l.id); c.putLong("volcano", l.key); c.putInt("x", l.x); c.putInt("z", l.z); c.putBoolean("runny", l.runny);
            c.put("eruption", StartedEruptions.write(l.eruption));
            c.putLong("clock", l.clock); c.putLong("ran", l.ran);
            if (l.vent != null) c.putIntArray("vent", l.vent);
            byte[] state = l.flow == null ? l.state : bytes(l.flow);
            if (state != null) c.putByteArray("lava", state);
            list.add(c);
        }
        tag.put("flows", list);
        tag.putLongArray("seen", seen.stream().mapToLong(Long::longValue).toArray());
        tag.putLong("next", next);
        return tag;
    }

    static byte[] bytes(LavaFlow f) {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        try {
            f.write(new DataOutputStream(b));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return b.toByteArray();
    }
}
