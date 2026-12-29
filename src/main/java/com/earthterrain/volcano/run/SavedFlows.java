package com.earthterrain.volcano.run;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** The pyroclastic flows of a world, saved with it (data/earth_terrain_flows.dat). Their ways follow from the seed and the land. */
final class SavedFlows extends SavedData {
    /**
     * {@code id}: counts up from 1. The volcano by its key and place; the seed of its eruption. {@code start}: game time at which it breaks out,
     * or {@link #SOON} until its way is worked out. {@code since}: game time it was due.
     */
    record Flow(long id, long key, int x, int z, long seed, long start, long since) {}

    static final long SOON = Long.MIN_VALUE;
    private static final Factory<SavedFlows> FACTORY = new Factory<>(SavedFlows::new, SavedFlows::load);

    final List<Flow> all = new ArrayList<>();
    long next = 1;

    static SavedFlows of(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, "earth_terrain_flows");
    }

    static SavedFlows load(CompoundTag tag, HolderLookup.Provider registries) {
        SavedFlows s = new SavedFlows();
        s.next = Math.max(1, tag.getLong("next"));
        for (Tag t : tag.getList("flows", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) t;
            s.all.add(new Flow(c.getLong("id"), c.getLong("volcano"), c.getInt("x"), c.getInt("z"), c.getLong("seed"), c.getLong("start"), c.getLong("since")));
        }
        return s;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Flow f : all) {
            CompoundTag c = new CompoundTag();
            c.putLong("id", f.id); c.putLong("volcano", f.key); c.putInt("x", f.x); c.putInt("z", f.z);
            c.putLong("seed", f.seed); c.putLong("start", f.start); c.putLong("since", f.since);
            list.add(c);
        }
        tag.put("flows", list);
        tag.putLong("next", next);
        return tag;
    }
}
