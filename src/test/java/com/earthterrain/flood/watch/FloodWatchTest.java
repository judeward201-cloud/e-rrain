package com.earthterrain.flood.watch;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.gen.core.GenSettings;
import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.weather.core.AtmosphereGrid;
import com.earthterrain.weather.core.WeatherSettings;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class FloodWatchTest {
    /** The same weather everywhere, set by hand. */
    private static final class Weather implements Sky {
        double rain, snow, temp = 12, soil = 0.5;

        public void read(int x, int z, Reading out) {
            out.rain = rain;
            out.snow = snow;
            out.temp = temp;
            out.soil = soil;
        }
    }

    private static Gauge river(double hours) {
        int[] s = new int[32];
        return new Gauge(3, -4, 112, -112, 112, -112, 1000, 500, 0.5, hours, 100, s, s);
    }

    private static final FloodRate N = FloodRate.NORMAL;

    /** Highest flow over so many hours of rain and the dry time after it. */
    private static double peak(double hours, double rain, int lasts, double soil) {
        Catchment c = new Catchment(river(hours));
        Weather w = new Weather();
        w.soil = soil;
        double most = 0;
        for (int h = 0; h < 200; h++) {
            w.rain = h < lasts ? rain : 0;
            c.advance(w, 1, N);
            most = Math.max(most, c.times(N));
        }
        return most;
    }

    @Test
    void aShortDownpourFloodsTheStreamAndLongSoftRainTheRiver() {
        double hard = 60 * new Catchment(river(1)).normal(N), soft = 8 * new Catchment(river(1)).normal(N);
        assertTrue(peak(1.5, hard, 1, 0.5) > Catchment.START);
        assertTrue(peak(40, hard, 1, 0.5) < Catchment.START);
        assertTrue(peak(40, soft, 72, 0.5) > Catchment.START);
        assertTrue(peak(40, soft, 6, 0.5) < Catchment.START);
    }

    @Test
    void theLargeRiverRisesAndFallsLater() {
        int[] top = new int[2], end = new int[2];
        for (int r = 0; r < 2; r++) {
            Catchment c = new Catchment(river(r == 0 ? 2 : 40));
            Weather w = new Weather();
            double most = 0;
            for (int h = 0; h < 400; h++) {
                w.rain = h < 24 ? 12 : 0;
                c.advance(w, 1, N);
                if (c.times(N) > most + 1e-9) { most = c.times(N); top[r] = h; }
                if (c.flooding()) end[r] = h;
            }
        }
        assertTrue(end[0] < 24 + 12, "" + end[0]);
        assertTrue(end[1] > end[0] + 10, "" + end[1]);
        assertTrue(top[1] >= top[0]);
    }

    @Test
    void soakedSoilFloodsWhereDrySoilDrinksTheRain() {
        double rain = 8 * new Catchment(river(1)).normal(N);
        assertTrue(peak(10, rain, 24, 1) > Catchment.START);
        assertTrue(peak(10, rain, 24, 0) < 1.5);
    }

    @Test
    void aWarmSpellOnDeepSnowFloods() {
        Catchment c = new Catchment(river(12));
        Weather w = new Weather();
        w.snow = 150;
        w.temp = -5;
        for (int h = 0; h < 48; h++) c.advance(w, 1, N);
        assertFalse(c.flooding());
        w.temp = 8;
        boolean flood = false;
        for (int h = 0; h < 48; h++) {
            w.snow = Math.max(0, w.snow - 3);
            c.advance(w, 1, N);
            if (c.flooding() && !flood) {
                flood = true;
                assertTrue(c.snowShare() > 0.6, "" + c.snowShare());
            }
        }
        assertTrue(flood);
        for (int h = 0; h < 100; h++) c.advance(w, 1, N);
        assertFalse(c.flooding());
    }

    @Test
    void snowThatVanishesWithoutMeltingIsNoWater() {
        Catchment c = new Catchment(river(2));
        Weather w = new Weather();
        w.snow = 1000;
        w.temp = -3;
        c.advance(w, 1, N);
        w.snow = 0; // a weather grid made anew
        c.advance(w, 1, N);
        assertEquals(0, c.snowShare());
        w.snow = 1000;
        c.advance(w, 1, N);
        w.snow = 0;
        w.temp = 1;
        double before = c.water();
        c.advance(w, 1, N);
        assertTrue(c.water() < before + 2.4);
    }

    @Test
    void noFlickerAtTheLimit() {
        Catchment c = new Catchment(river(2));
        Weather w = new Weather();
        double at = Catchment.START * c.normal(N) / (Catchment.RUNOFF_DRY + Catchment.RUNOFF_WET * w.soil);
        int changes = 0;
        for (int h = 0; h < 300; h++) {
            boolean was = c.flooding();
            w.rain = at * (h % 2 == 0 ? 1.12 : 0.92);
            c.advance(w, 1, N);
            if (c.flooding() != was) changes++;
        }
        assertEquals(2, changes, "it starts, and ends once the river is used to the water");
    }

    @Test
    void theWaterOfAFloodStartsAtNothingAndHasALimit() {
        Catchment c = new Catchment(river(20));
        Weather w = new Weather();
        w.rain = 30;
        assertEquals(0, c.extra(N));
        double last = 0, most = 0;
        for (int h = 0; h < 400; h++) {
            c.advance(w, 1, N);
            double x = c.extra(N);
            assertTrue(x - last < 200, "in one hour from " + last + " to " + x); // 2 x normal
            last = x;
            most = Math.max(most, x);
        }
        assertEquals(Catchment.MOST_TIMES * 100, most, 1e-6);
    }

    @Test
    void aRainySeasonIsNotOneLongFlood() {
        Catchment c = new Catchment(river(20));
        Weather w = new Weather();
        w.rain = 8 * c.normal(N) / 0.5;
        int hours = 0;
        for (int h = 0; h < 24 * 24; h++) {
            c.advance(w, 1, N);
            if (c.flooding()) hours++;
        }
        assertTrue(hours > 12 && hours < 5 * 24, hours + " hours of flood");
        assertFalse(c.flooding());
    }

    @Test
    void theSettingMakesFloodsRarer() {
        Weather w = new Weather();
        w.rain = 3;
        double last = Double.POSITIVE_INFINITY;
        for (FloodRate r : new FloodRate[] {FloodRate.VERY_OFTEN, FloodRate.OFTEN, FloodRate.NORMAL, FloodRate.RARE, FloodRate.NEVER}) {
            Catchment c = new Catchment(river(5));
            for (int h = 0; h < 50; h++) c.advance(w, 1, r);
            assertTrue(c.times(r) < last);
            last = c.times(r);
            if (r == FloodRate.NEVER) assertFalse(c.flooding());
        }
    }

    @Test
    void aJumpInTimeIsNoFlood() {
        Catchment c = new Catchment(river(30));
        Weather w = new Weather();
        w.rain = 2;
        c.advance(w, 24 * 48, N);
        assertFalse(c.flooding());
        assertTrue(c.water() < 0.01);
    }

    @Test
    void savedAndLoadedItGoesOnTheSame() throws IOException {
        Gauge[] g = {river(3), new Gauge(9, 9, 304, 304, 304, 304, 50, 20, 0.9, 30, 40, new int[5], new int[5])};
        FloodWatch a = new FloodWatch();
        a.watch(List.of(g));
        Weather w = new Weather();
        w.rain = 12;
        w.snow = 100;
        for (int h = 0; h < 30; h++) {
            w.snow -= 1.5;
            a.advance(w, 1);
        }
        assertEquals(2, a.floods().size());
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        a.write(new DataOutputStream(bytes));
        FloodWatch b = FloodWatch.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
        assertEquals(0, b.catchments().size());
        b.watch(List.of(g));
        for (int h = 0; h < 60; h++) {
            w.snow = Math.max(0, w.snow - 1);
            w.rain = h < 5 ? 3 : 0;
            a.advance(w, 1);
            b.advance(w, 1);
            var i = b.catchments().iterator();
            for (Catchment c : a.catchments()) {
                Catchment d = i.next();
                assertEquals(c.water(), d.water());
                assertEquals(c.snowShare(), d.snowShare());
                assertEquals(c.flooding(), d.flooding());
            }
        }
        byte[] all = bytes.toByteArray();
        assertThrows(IOException.class, () -> FloodWatch.read(new DataInputStream(new ByteArrayInputStream(all, 0, all.length - 9))));
        all[1] ^= 5;
        assertThrows(IOException.class, () -> FloodWatch.read(new DataInputStream(new ByteArrayInputStream(all))));
    }

    @Test
    void aRiverLeftBehindIsRememberedForAWhile() {
        for (int away : new int[] {10, 60}) {
            FloodWatch a = new FloodWatch();
            a.watch(List.of(river(40)));
            Weather w = new Weather();
            w.rain = 6;
            for (int h = 0; h < 60; h++) a.advance(w, 1);
            assertEquals(1, a.floods().size());
            a.watch(List.of());
            for (int h = 0; h < away; h++) a.advance(w, 1);
            a.watch(List.of(river(40)));
            assertEquals(away == 10 ? 1 : 0, a.floods().size());
        }
    }

    @Test
    void timesAndChannelsByHand() {
        assertEquals(1, Gauge.hours(200, 0.3));
        assertEquals(48, Gauge.hours(25000, 0.0015));
        double middle = Gauge.hours(3000, 0.1);
        assertTrue(middle > 4 && middle < 12, "" + middle);
        assertEquals(10 * 2 * Gauge.FAST, Gauge.carries(10, 2, 0.05));
        assertEquals(10 * 2 * Gauge.SLOW, Gauge.carries(10, 2, 0));
    }

    @Test
    void theWeatherGridIsReadAsMillimetres() {
        AtmosphereGrid g = new AtmosphereGrid((x, z, o) -> { o.height = 50; o.rain = 0.5f; o.tempC = 10; }, WeatherSettings.BACKGROUND, 0, 0, 1, 0);
        Arrays.fill(g.precip, 0.5f);
        Arrays.fill(g.snow, 12);
        Sky.Reading r = new Sky.Reading();
        for (byte type = 0; type < 6; type++) {
            Arrays.fill(g.ptype, type);
            Sky.of(g).read(100, 200, r);
            assertEquals(type == AtmosphereGrid.NONE || type == AtmosphereGrid.SNOW ? 0 : 1, r.rain, 1e-6);
            assertEquals(12, r.snow, 1e-6);
        }
    }

    // ---- gauges ----

    /**
     * Land that falls to the south. A main river runs down x = 0 (cell 0) and side streams come in from the west at every 40th row; every
     * other cell drains along its row to the main river, or to a side stream in its column's way.
     */
    private static final class Land {
        static final GenSettings S = GenSettings.DEFAULT;
        final Map<Long, RegionMaps> made = new HashMap<>();

        RegionMaps region(int rx, int rz) {
            if (rz < -1 || rz > 0 || rx < -1 || rx > 0) return null;
            return made.computeIfAbsent(Gauge.key(rx, rz), k -> {
                RegionMaps m = new RegionMaps(rx, rz, S.cellsPerRegion(), S.marginCells(), S.cellSize());
                for (int c = 0; c < m.height.length; c++) {
                    int i = m.globalI(c), j = m.globalJ(c), side = Math.floorMod(j, 40);
                    m.height[c] = 300 - j + Math.abs(i);
                    m.rain[c] = 0.5f;
                    boolean main = i == 0, stream = side == 0 && i < 0 && i > -60;
                    m.river[c] = (byte) (main || stream ? 1 : 0);
                    m.flow[c] = main ? 500 + j : stream ? 20 * (60 + i) / 60f : 0.5f;
                    boolean gather = i < 0 && i > -60 && side >= 30; // 10 rows drain south into each stream
                    int ti = main || gather ? i : i + (i < 0 ? 1 : -1), tj = main || gather ? j + 1 : j;
                    int li = ti - m.globalI(0), lj = tj - m.globalJ(0);
                    m.receiver[c] = li < 0 || lj < 0 || li >= m.n || lj >= m.n ? -1 : lj * m.n + li;
                }
                return m;
            });
        }

        Gauges gauges() {
            return new Gauges(this::region, S.cellsPerRegion(), S.cellSize(), Gauges.Channels.BY_FLOW);
        }
    }

    @Test
    void gaugesStandWhereRiversComeInAndWhereStreamsMeet() {
        Land land = new Land();
        int cs = Land.S.cellSize();
        // Rows -62 to 62: the main river comes in from the north; streams at rows -40, 0, 40.
        List<Gauge> found = land.gauges().find(cs / 2, cs / 2, 62 * cs);
        assertEquals(4, found.size(), found.toString());
        Gauge main = found.get(0);
        assertEquals(0, main.gi());
        assertEquals(-62, main.gj());
        assertEquals(main.x(), main.pourX());
        assertEquals(main.z(), main.pourZ());
        Set<Integer> rows = new HashSet<>();
        for (Gauge g : found.subList(1, 4)) {
            assertEquals(-1, g.gi());
            rows.add(g.gj());
            assertEquals(g.gj() * cs + cs / 2, g.pourZ());
            assertTrue(g.pourX() < -25 * cs && g.pourX() > -35 * cs, "half the water: " + g.pourX());
            assertTrue(g.channel() > 0);
        }
        assertEquals(Set.of(-40, 0, 40), rows);
    }

    @Test
    void catchmentsGoOnOverRegionBorders() {
        Land land = new Land();
        int cs = Land.S.cellSize();
        List<Gauge> found = land.gauges().find(cs / 2, cs / 2, 62 * cs);
        Gauge stream = found.stream().filter(g -> g.gj() == 0).findFirst().orElseThrow();
        // The stream at row 0 lies in region (-1,0); the rows that drain to it lie in (-1,-1).
        assertTrue(stream.cells() >= 59 * 11, "" + stream.cells());
        int over = 0;
        for (int z : stream.sampleZ()) if (z < 0) over++;
        assertTrue(over > 24, over + " of 32 beyond the border");
        assertEquals(32, stream.sampleX().length);
        assertEquals(0.5, stream.rain(), 1e-6);
        // The catchments share no water: the main river ends the square's gauges from above.
        assertTrue(found.get(0).cells() > 1000);
    }

    @Test
    void aPlaceKnowsTheWayOfItsRiver() {
        Gauges find = new Land().gauges();
        int cs = Land.S.cellSize();
        List<Place> p = find.find(cs / 2, cs / 2, 62 * cs).stream().map(g -> find.place(g, 100)).toList();
        Place main = p.get(0), stream = p.stream().filter(q -> q.gauge().gj() == 0).findFirst().orElseThrow();
        assertEquals(100, main.way().length);
        assertEquals(Gauge.key(0, -62), main.way()[0]);
        assertEquals(Gauge.key(0, 37), main.way()[99]);
        long[] way = stream.way();
        assertEquals(Math.floorDiv(stream.gauge().pourX(), cs), (int) (way[0] >> 32));
        int at = 0;
        while (way[at] != stream.gauge().key()) at++;
        assertEquals(Gauge.key(0, 0), way[at + 1], "on into the main river");
        assertFalse(main.runsTo(stream) || stream.runsTo(main));
        // 15 cells further north the main river is the same river, the stream isn't.
        Place up = find.place(find.find(cs / 2, -15 * cs, 62 * cs).get(0), 100);
        assertTrue(up.runsTo(main) && !main.runsTo(up) && up.same(main) && main.same(up));
        assertFalse(up.same(stream));
    }

    @Test
    void aGaugeTakesOverTheStateOfTheOneItFollows() {
        FloodWatch a = new FloodWatch();
        Gauge old = river(20), next = new Gauge(3, 9, 112, 304, 112, 304, 1100, 520, 0.5, 21, 100, new int[32], new int[32]);
        a.watch(List.of(old));
        Weather w = new Weather();
        w.rain = 12;
        for (int h = 0; h < 30; h++) a.advance(w, 1);
        double water = a.at(old.key()).water();
        a.watch(List.of(next), g -> old);
        assertEquals(water, a.at(next.key()).water());
        assertTrue(a.at(next.key()).flooding());
        assertNull(a.at(old.key()));
        a.rain(5);
        assertEquals(water + 5, a.at(next.key()).water(), 1e-9);
    }

    @Test
    void aSkyKeptForAnotherThreadReadsTheSame() {
        Gauge g = new Gauge(9, 9, 304, 304, 304, 304, 50, 20, 0.9, 30, 40, new int[] {5, -70}, new int[] {-8, 900});
        SkyShot s = new SkyShot();
        s.keep(g, (x, z, out) -> { out.rain = x; out.snow = z; out.temp = x + z; out.soil = 0.25; });
        Sky.Reading r = new Sky.Reading();
        s.read(-70, 900, r);
        assertEquals(-70, r.rain);
        assertEquals(900, r.snow);
        assertEquals(830, r.temp);
        assertEquals(0.25, r.soil);
        s.read(6, 6, r);
        assertEquals(0, r.rain + r.snow + r.temp + r.soil, "nothing kept: dry");
    }

    @Test
    void gaugesAreTheSameWhereverRegionsAreAskedFirst() {
        Land a = new Land(), b = new Land();
        b.region(0, 0);
        b.region(0, -1);
        int cs = Land.S.cellSize();
        String x = a.gauges().find(0, 0, 60 * cs).stream().map(g -> g.key() + " " + g.cells() + " " + g.hours() + Arrays.toString(g.sampleX())).toList().toString();
        assertEquals(x, b.gauges().find(0, 0, 60 * cs).stream().map(g -> g.key() + " " + g.cells() + " " + g.hours() + Arrays.toString(g.sampleX())).toList().toString());
    }
}
