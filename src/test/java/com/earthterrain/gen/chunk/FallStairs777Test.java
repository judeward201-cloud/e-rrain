package com.earthterrain.gen.chunk;

import org.junit.jupiter.api.BeforeAll;

/** {@link FallStairsTest} in the mountains of another seed, with many more falls. */
class FallStairs777Test extends FallStairsTest {
    @BeforeAll
    static void build() {
        load(777, -1, -1);
    }
}
