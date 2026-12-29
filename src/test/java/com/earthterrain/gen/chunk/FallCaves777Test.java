package com.earthterrain.gen.chunk;

import org.junit.jupiter.api.BeforeAll;

/** {@link FallCavesTest} in the mountains of another seed, with many more falls. */
class FallCaves777Test extends FallCavesTest {
    @BeforeAll
    static void build() {
        load(777, -1, -1);
    }
}
