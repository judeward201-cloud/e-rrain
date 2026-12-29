package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

/** The weather waits for regions without flooding the generator (G2.1.13). */
class RegionGateTest {
    private final Map<String, CompletableFuture<Object>> pending = new HashMap<>();
    private final List<String> order = new ArrayList<>();

    private RegionGate gate() {
        return new RegionGate((rx, rz) -> {
            String k = rx + "," + rz;
            order.add(k);
            return pending.computeIfAbsent(k, x -> new CompletableFuture<>());
        }, 8192);
    }

    private long open() {
        return pending.values().stream().filter(f -> !f.isDone()).count();
    }

    @Test
    void asksNearestFirstAndAFewAtATime() {
        RegionGate g = gate();
        // 32 km square centred on region (2, 2): regions 0..4 both ways = 25.
        double c = 2.5 * 8192, h = 16384;
        for (int round = 0; round < 40; round++) {
            boolean ready = g.ready(c - h, c - h, c + h, c + h);
            assertTrue(open() <= RegionGate.MAX_OUTSTANDING, "at most a few outstanding");
            if (ready) {
                assertEquals(25, order.size(), "each region asked once");
                assertEquals("2,2", order.get(0), "the centre first");
                return;
            }
            pending.values().forEach(f -> f.complete(null)); // the generator finishes what it was given
        }
        throw new AssertionError("never ready");
    }

    @Test
    void readyAtOnceWhenEverythingIsCached() {
        RegionGate g = new RegionGate((rx, rz) -> CompletableFuture.completedFuture(null), 8192);
        assertTrue(g.ready(0, 0, 30000, 30000));
    }

    @Test
    void aNewPlaceForgetsTheOldOne() {
        RegionGate g = gate();
        assertFalse(g.ready(0, 0, 30000, 30000));
        int before = order.size();
        assertFalse(g.ready(200000, 200000, 230000, 230000));
        assertTrue(order.size() > before, "asks for the new place even though old requests are still open");
    }
}
