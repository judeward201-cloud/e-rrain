package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/** Area arguments of the river scan tool (G5.4.8). */
class RiverScanAreaTest {
    @Test
    void negativeAndSwappedCorners() {
        assertEquals(new RiverScan.Area(-500, 0, -300, 200, "mouth"), RiverScan.Area.parse("-500,0,-300,200,mouth"));
        assertEquals(new RiverScan.Area(-500, -20, -300, 200, "-500_-20"), RiverScan.Area.parse("-300,200,-500,-20"));
    }

    @Test
    void badAreasSayWhy() {
        for (String s : new String[] {"", "5,x", "1,2,3,x", "1,2,3", "1,2,3,4,a,5,6,7,8,b"}) {
            assertThrows(IllegalArgumentException.class, () -> RiverScan.Area.parse(s), s);
        }
    }
}
