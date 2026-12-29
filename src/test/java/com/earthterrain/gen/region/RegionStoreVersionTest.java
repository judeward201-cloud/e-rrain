package com.earthterrain.gen.region;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.earthterrain.gen.core.GenSettings;
import com.earthterrain.gen.core.RegionMaps;
import java.io.RandomAccessFile;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * G1.9.12: a saved region of another generator version is refused. RiverScan's region folder (--probe and the rest)
 * relies on it: its Source makes a refused region anew and saves it over the old file.
 */
class RegionStoreVersionTest {
    @Test
    void otherGeneratorVersionIsRefused(@TempDir Path dir) throws Exception {
        GenSettings s = GenSettings.DEFAULT;
        RegionStore store = new RegionStore(dir, 7L, s);
        store.save(new RegionMaps(0, 0, s.cellsPerRegion(), s.marginCells(), s.cellSize()));
        assertNotNull(store.load(0, 0));
        try (RandomAccessFile f = new RandomAccessFile(store.file(0, 0).toFile(), "rw")) {
            f.seek(8); // after the magic number and the format version
            f.writeInt(RegionStore.GENERATOR_VERSION - 1);
        }
        assertThrows(RegionStore.MismatchException.class, () -> store.load(0, 0));
    }
}
