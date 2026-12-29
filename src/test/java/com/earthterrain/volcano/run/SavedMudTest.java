package com.earthterrain.volcano.run;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

class SavedMudTest {
    @Test
    void comesBackAsSaved() {
        SavedMud s = new SavedMud();
        s.next = 4;
        s.all.add(new SavedMud.Mud(2, 7, 1, 1.25, 5000));
        s.all.add(new SavedMud.Mud(3, 7, 2, 0.8, SavedFlows.SOON));
        SavedMud.Rain r = new SavedMud.Rain();
        r.see(1, 3, 10, 5);
        r.see(1 + 1 / 24.0, 3, 9, 5);
        r.last = 0.5;
        r.taken = 2;
        r.melted = true;
        s.rain.put(7L, r);
        SavedMud t = SavedMud.load(s.save(new CompoundTag(), null), null);
        assertEquals(s.all, t.all);
        assertEquals(4, t.next);
        SavedMud.Rain o = t.rain.get(7L);
        assertArrayEquals(r.hours, o.hours);
        assertTrue(o.day == r.day && o.snow == r.snow && o.last == r.last && o.taken == 2 && o.melted);
    }

    @Test
    void addsUpSixHoursOfRainAndMeltedSnow() {
        SavedMud.Rain r = new SavedMud.Rain();
        for (int h = 0; h <= 10; h++) r.see(5 + h / 24.0, 2, 0, 8);
        assertEquals(12, r.water(), 0.01);
        for (int h = 11; h <= 13; h++) r.see(5 + h / 24.0, 0, 0, 8);
        assertEquals(6, r.water(), 0.01);
        // 1 cm of snow is 1 mm of water, and no more melts than the warmth can.
        SavedMud.Rain s = new SavedMud.Rain();
        s.see(1, 0, 50, 5);
        s.see(1 + 1 / 24.0, 0, 48, 5);
        assertEquals(2, s.water(), 0.01);
        s.see(1 + 2 / 24.0, 0, 0, 5);
        assertEquals(5.5, s.water(), 0.01);
        // Snow that goes in the frost has not melted.
        s.see(1 + 3 / 24.0, 0, 40, -5);
        s.see(1 + 4 / 24.0, 0, 0, -5);
        assertEquals(5.5, s.water(), 0.01);
    }

    @Test
    void nothingIsMadeOfHoursNobodySaw() {
        SavedMud.Rain r = new SavedMud.Rain();
        r.see(1, 5, 0, 8);
        r.see(1 + 2 / 24.0, 5, 0, 8);
        assertEquals(10, r.water(), 0.01);
        r.see(3, 5, 0, 8);
        assertEquals(0, r.water(), 0);
    }

    @Test
    void theMudOfAChunkComesBackAsSaved() {
        MudGround g = new MudGround();
        g.done = 3;
        assertEquals(3, MudGround.fromBytes(g.toBytes()).done);
        g.begin(4);
        g.filled = 0x8001;
        g.washed = true;
        g.ground[17] = 80;
        g.top[17] = 83;
        g.ground[18] = MudGround.SPARED;
        MudGround h = MudGround.fromBytes(g.toBytes());
        assertEquals(4, h.now);
        assertEquals(0x8001, h.filled);
        assertTrue(h.washed);
        assertArrayEquals(g.ground, h.ground);
        assertArrayEquals(g.top, h.top);
        h.end();
        assertEquals(4, MudGround.fromBytes(h.toBytes()).done);
        assertEquals(0, MudGround.fromBytes(h.toBytes()).now);
    }
}
