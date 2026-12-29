package com.earthterrain.volcano.run;

import com.earthterrain.volcano.core.EruptionClock.Eruption;
import com.earthterrain.volcano.core.Eruptions;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** The eruptions started by hand, saved with the world (data/earth_terrain_eruptions.dat). All others follow from the seed and the day. */
final class StartedEruptions extends SavedData {
    private static final Factory<StartedEruptions> FACTORY = new Factory<>(StartedEruptions::new, StartedEruptions::load);

    final Map<Long, Eruption> all = new TreeMap<>();

    static StartedEruptions of(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, "earth_terrain_eruptions");
    }

    /** A volcano has one at a time: returns the one this takes the place of, or null if it had none under way. */
    Eruption put(long key, Eruption e, double day) {
        Map<Long, Eruption> kept = Eruptions.notOver(all, day);
        all.clear();
        all.putAll(kept);
        setDirty();
        return all.put(key, e);
    }

    boolean remove(long key) {
        if (all.remove(key) == null) return false;
        setDirty();
        return true;
    }

    private static StartedEruptions load(CompoundTag tag, HolderLookup.Provider registries) {
        StartedEruptions s = new StartedEruptions();
        for (Tag t : tag.getList("eruptions", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) t;
            s.all.put(c.getLong("volcano"), read(c));
        }
        return s;
    }

    static Eruption read(CompoundTag c) {
        return new Eruption(c.getLong("number"), c.getDouble("smoke"), c.getDouble("rumbling"), c.getDouble("start"), c.getDouble("end"), c.getDouble("cold"), c.getInt("lava"),
                c.getLong("seed"));
    }

    static CompoundTag write(Eruption e) {
        CompoundTag c = new CompoundTag();
        c.putLong("number", e.number()); c.putDouble("smoke", e.smoke()); c.putDouble("rumbling", e.rumbling());
        c.putDouble("start", e.start()); c.putDouble("end", e.end()); c.putDouble("cold", e.cold()); c.putInt("lava", e.lava()); c.putLong("seed", e.seed());
        return c;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        all.forEach((key, e) -> {
            CompoundTag c = write(e);
            c.putLong("volcano", key);
            list.add(c);
        });
        tag.put("eruptions", list);
        return tag;
    }
}
