package com.earthterrain.volcano.run;

import com.earthterrain.gen.core.LostTop;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** The volcanoes that have lost their tops, saved with the world (data/earth_terrain_lost_tops.dat). Only this list decides the shape of the land, never the clock again. */
final class SavedTops extends SavedData {
    /**
     * {@code eruption}: seed of the eruption that did it; {@code day}: when it was due; {@code from}: game time from which the land is changed;
     * {@code seen}: whether it happened now, not while nobody was near; {@code rest}: whether lava ran before, whose rest comes out of the opening.
     */
    record Entry(LostTop top, long eruption, double day, long from, boolean seen, boolean rest) {}

    private static final Factory<SavedTops> FACTORY = new Factory<>(SavedTops::new, SavedTops::load);

    final List<Entry> all = new ArrayList<>();
    /** Eruptions that would have, but a build stood there. */
    final LongSet spared = new LongOpenHashSet();
    /** The day this world began to keep the list: no top is lost for what came before, or old worlds would change without a warning. */
    double since = Double.NaN;

    static SavedTops of(ServerLevel level) {
        SavedTops s = level.getDataStorage().computeIfAbsent(FACTORY, "earth_terrain_lost_tops");
        if (Double.isNaN(s.since)) {
            s.since = Volcanism.day(level);
            s.setDirty();
        }
        return s;
    }

    Entry get(long key) {
        for (Entry e : all) if (e.top.key() == key) return e;
        return null;
    }

    static SavedTops load(CompoundTag tag, HolderLookup.Provider registries) {
        SavedTops s = new SavedTops();
        s.since = tag.getDouble("since");
        for (long k : tag.getLongArray("spared")) s.spared.add(k);
        for (Tag t : tag.getList("tops", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) t;
            LostTop top = new LostTop(c.getLong("volcano"), c.getLong("seed"), c.getDouble("x"), c.getDouble("z"), c.getDouble("ux"), c.getDouble("uz"), c.getDouble("floor"),
                    c.getDouble("room"), c.getDouble("open"), c.getDouble("reach"), c.getDouble("run"));
            s.all.add(new Entry(top, c.getLong("eruption"), c.getDouble("day"), c.getLong("from"), c.getBoolean("seen"), c.getBoolean("rest")));
        }
        return s;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Entry e : all) {
            CompoundTag c = new CompoundTag();
            LostTop t = e.top;
            c.putLong("volcano", t.key()); c.putLong("seed", t.seed()); c.putDouble("x", t.x()); c.putDouble("z", t.z()); c.putDouble("ux", t.ux()); c.putDouble("uz", t.uz());
            c.putDouble("floor", t.floor()); c.putDouble("room", t.room()); c.putDouble("open", t.open()); c.putDouble("reach", t.reach()); c.putDouble("run", t.run());
            c.putLong("eruption", e.eruption); c.putDouble("day", e.day); c.putLong("from", e.from); c.putBoolean("seen", e.seen); c.putBoolean("rest", e.rest);
            list.add(c);
        }
        tag.put("tops", list);
        tag.putLongArray("spared", spared.toLongArray());
        tag.putDouble("since", since);
        return tag;
    }
}
