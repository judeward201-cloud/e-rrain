package com.earthterrain.volcano.run;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** The mudflows of a world and the rain on the ash they come from (data/earth_terrain_mudflows.dat). Their ways follow from the hot flow and the land. */
final class SavedMud extends SavedData {
    /** {@code id} counts up from 1; {@code flow}: id of the hot flow whose ash it is; {@code before}: mudflows that took of it already; {@code water}: how much there was, 1 is just enough; {@code start}: game time it sets out, or {@link SavedFlows#SOON}. */
    record Mud(long id, long flow, int before, double water, long start) {}

    /** What has happened to the ash of one hot flow. */
    static final class Rain {
        /** Water of the last hours in mm, newest first, and up to which day it is known. */
        final double[] hours = new double[HOURS];
        double day = Double.NaN, snow;
        /** Day the last mudflow set out. */
        double last = Double.NEGATIVE_INFINITY;
        /** Mudflows that came of it; whether snow and ice under the hot flow have been looked at. */
        int taken;
        boolean melted;

        double water() {
            double sum = 0;
            for (double h : hours) sum += h;
            return sum;
        }

        /** The weather now: rain in mm an hour, snow on the ground in cm (1 cm is 1 mm of water), air in degrees. */
        void see(double now, double rain, double snowNow, double temp) {
            double gone = (now - day) * 24;
            if (Double.isNaN(gone) || gone < 0 || gone > LONGEST) {
                // Nobody saw what fell since.
                java.util.Arrays.fill(hours, 0);
            } else {
                // No more than can melt: snow also goes when a weather grid is made anew.
                double melt = temp <= 0 ? 0 : Math.max(0, Math.min(snow - snowNow, (0.3 * temp + 2) * gone)), all = rain * gone + melt;
                int slots = Math.max(1, (int) Math.round(gone));
                for (int k = 0; k < slots; k++) {
                    System.arraycopy(hours, 0, hours, 1, HOURS - 1);
                    hours[0] = all / slots;
                }
            }
            day = now;
            snow = snowNow;
        }
    }

    static final int HOURS = 6;
    /** Weather seen now stands for at most so many hours. */
    private static final double LONGEST = 3;
    private static final Factory<SavedMud> FACTORY = new Factory<>(SavedMud::new, SavedMud::load);

    final List<Mud> all = new ArrayList<>();
    final java.util.Map<Long, Rain> rain = new java.util.TreeMap<>();
    long next = 1;

    static SavedMud of(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, "earth_terrain_mudflows");
    }

    static SavedMud load(CompoundTag tag, HolderLookup.Provider registries) {
        SavedMud s = new SavedMud();
        s.next = Math.max(1, tag.getLong("next"));
        for (Tag t : tag.getList("mudflows", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) t;
            s.all.add(new Mud(c.getLong("id"), c.getLong("flow"), c.getInt("before"), c.getDouble("water"), c.getLong("start")));
        }
        for (Tag t : tag.getList("ash", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) t;
            Rain r = new Rain();
            for (int k = 0; k < HOURS; k++) r.hours[k] = c.getDouble("h" + k);
            r.day = c.getDouble("day");
            r.snow = c.getDouble("snow");
            r.last = c.getDouble("last");
            r.taken = c.getInt("taken");
            r.melted = c.getBoolean("melted");
            s.rain.put(c.getLong("flow"), r);
        }
        return s;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag(), ash = new ListTag();
        for (Mud m : all) {
            CompoundTag c = new CompoundTag();
            c.putLong("id", m.id); c.putLong("flow", m.flow); c.putInt("before", m.before); c.putDouble("water", m.water); c.putLong("start", m.start);
            list.add(c);
        }
        rain.forEach((flow, r) -> {
            CompoundTag c = new CompoundTag();
            c.putLong("flow", flow);
            for (int k = 0; k < HOURS; k++) c.putDouble("h" + k, r.hours[k]);
            c.putDouble("day", r.day); c.putDouble("snow", r.snow); c.putDouble("last", r.last); c.putInt("taken", r.taken); c.putBoolean("melted", r.melted);
            ash.add(c);
        });
        tag.put("mudflows", list);
        tag.put("ash", ash);
        tag.putLong("next", next);
        return tag;
    }
}
