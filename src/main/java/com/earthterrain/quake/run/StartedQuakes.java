package com.earthterrain.quake.run;

import com.earthterrain.quake.core.Quake;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** The quakes started by hand with their aftershocks, saved with the world (data/earth_terrain_quakes.dat). All others follow from the seed and the day. */
final class StartedQuakes extends SavedData {
    private static final Factory<StartedQuakes> FACTORY = new Factory<>(StartedQuakes::new, StartedQuakes::load);
    /** Days a past one is kept for /tc quake. */
    static final double KEPT = 30;

    /** Never changed, only replaced, so other threads may read it. */
    private volatile List<Quake> all = List.of();

    static StartedQuakes of(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, "earth_terrain_quakes");
    }

    List<Quake> between(double from, double to) {
        List<Quake> all = this.all;
        return all.isEmpty() ? all : all.stream().filter(q -> q.day() > from && q.day() <= to).toList();
    }

    /** Whether any is still to come. */
    boolean any(double day) {
        for (Quake q : all) if (q.day() > day) return true;
        return false;
    }

    void add(List<Quake> more, double day) {
        List<Quake> next = new ArrayList<>(between(day - KEPT, Double.POSITIVE_INFINITY));
        next.addAll(more);
        all = List.copyOf(next);
        setDirty();
    }

    /** Forgets those still to come; returns how many. */
    int stop(double day) {
        List<Quake> past = between(Double.NEGATIVE_INFINITY, day);
        int gone = all.size() - past.size();
        all = List.copyOf(past);
        setDirty();
        return gone;
    }

    static StartedQuakes load(CompoundTag tag, HolderLookup.Provider registries) {
        StartedQuakes s = new StartedQuakes();
        List<Quake> list = new ArrayList<>();
        for (Tag t : tag.getList("quakes", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) t;
            list.add(new Quake(c.getLong("id"), c.getDouble("day"), c.getDouble("x"), c.getDouble("z"), c.getDouble("depth"), c.getDouble("top"),
                    c.getDouble("magnitude"), Quake.Cause.INSIDE, c.getDouble("alongX"), c.getDouble("alongZ"), c.getDouble("length"), c.getLong("main")));
        }
        s.all = List.copyOf(list);
        return s;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Quake q : all) {
            CompoundTag c = new CompoundTag();
            c.putLong("id", q.id()); c.putDouble("day", q.day()); c.putDouble("x", q.x()); c.putDouble("z", q.z()); c.putDouble("depth", q.depth());
            c.putDouble("top", q.top()); c.putDouble("magnitude", q.magnitude()); c.putDouble("alongX", q.alongX()); c.putDouble("alongZ", q.alongZ());
            c.putDouble("length", q.length()); c.putLong("main", q.main());
            list.add(c);
        }
        tag.put("quakes", list);
        return tag;
    }
}
