package com.earthterrain.gen.region;

import com.earthterrain.gen.core.GenSettings;
import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.gen.core.Simplex;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/**
 * Region files: {@code <world>/earth_terrain/regions/r.<rx>.<rz>.bin}.
 * Uncompressed header (magic, format version, seed hash, settings hash, cell size, grid size, map list),
 * then the maps, Deflate-compressed.
 */
public final class RegionStore {
    public static final int MAGIC = 0x45545247; // "ETRG"
    public static final int FORMAT_VERSION = 3; // 3: the sea floor without its shelf (G1.9.38)
    /**
     * Bump whenever generation code changes what a region looks like (constants, formulas). Saved regions from an older
     * generator are not used, so new terrain never meets old terrain with a seam.
     */
    public static final int GENERATOR_VERSION = 53; // 53: terrain batch 53: river trenches and deep shore notches mended (G1.9.43, G1.9.42), a few hotspot volcanoes on land (G4.1.1.4); 52: terrain batch 52: very steep streams cut deeper so they fall evenly (G1.9.40), no holes in the sea shelf at shores away from fjords (G1.9.39). 51: terrain batch 51: badlands from 250 up instead of 150, so more desert (G1.4.14), plan rivers keep their bends and run on to the sea (G1.5.5.2.5), foothills and peaks held back near the sea (G1.9.37). 50: terrain batch 50: regions eroded on a wider grid so rivers agree at borders (G1.5.5.36), a shelf in front of coasts and river biome at mouths (G1.9.38, G1.4.17), chalk cliffs with coves and headlands (G1.7.2.1.11), simpler lake drawing and still lake shores (G1.5.5.4, G1.9.17). 49: terrain batch 49: large sea stacks and arches, raised hard coasts (G1.7.2.1.10); 48: terrain batch 48: river and lake water gets the river or frozen river biome and no sea biome on dry ground, overhangs on bare forest cliffs, river bars and crevasse splays; 47: terrain batch 47: chunks store the biome checked against the ground, sampled once (G1.4.13), streams that feed cave rivers through sinkholes, structures and features kept clear of them (G1.6.5.1, G1.6.4.1), boats no longer stopped, no dry gap, level hairpin bends (G1.9.15.2.14, .15, .16). 46: terrain batch 46: one climate for all regions, so none jump at borders (G1.4.12, G1.5.5.33), torrents that open gradually and deltas that no longer vanish by chance (G1.9.15.2.13, G1.9.15.3.1, .2), coves of varied length and sea biome where waves made sea (G1.7.2.1.8, .9), groundwater in caves (G1.6.3), structures fitted to our ground and depths (G1.6.4). 45: terrain batch 45: giant falls on main rivers (G1.9.15.2.5), levees, backswamps and oxbow lakes (G1.7.1), deep cave rivers (G1.6.5), rounded gully edges, one snow line, cold sea (G4.1.1.3, G1.4.8.6, .7), faster plan tiles, regions and deltas (G1.5.5.35, G5.2.6, .7). 44: terrain batch 44: staircase falls and caves behind falls (G1.9.15.2.10, .9), sea arches and stacks (G1.7.2.1.3, .4), main rivers without dry banks (G1.9.15.2.12), underwater volcanoes and islands (G4.1.1.2), river deltas (G1.9.15.3). 43: terrain batch 43: volcanoes where the plates melt rock (G4.1.1.1), sea caves (G1.7.2.1.2), worn rock round waterfalls (G1.9.15.2.8), wider biome transitions (G1.4.8.4), big rivers run on over plan tile edges (G1.5.5.30-.32). 42: terrain batch 42: main rivers go on through small pockets under sea level, rapids of 3 blocks (G1.9.15.2.7, .2); 41: terrain batch 41: coves in hard sea cliffs, waves that bend round headlands (G1.7.2.1.1/6/7), small biome islands on high ground merge (G1.4.11). 40: terrain batch 8: waterfalls on side streams (G1.9.15.2.1), overhangs under hard layers (G1.9.35), far-apart biomes keep their distance and less alpine tundra (G1.4.8.3, G1.4.10), fewer ore tries (G1.6.1.9). 39: plan rivers leaving their plan tile flow on downhill, held up to lakes they pass through (G1.5.5.29). 38: no fjords on coasts too warm for them (G1.9.15.8). 37: terrain batch 7: fjords, also on milder coasts (G1.9.15.1, G1.9.15.6), narrow steep streams (G1.9.15.7), overhangs (G1.9.8), bare cliffs on forested mountains (G1.9.29), ledges in all deserts (G1.9.30), deep beds in wide lakes (G1.9.32). 36: terrain batch 6: lake levels across region borders and banks between rivers (G1.5.5.27), rivers end at sea level (G1.9.25, G1.9.28), one slope for lake rims and banks, rivers held at lake level (G1.9.31, G1.5.5.19), valley sides follow the rock: canyons and gorges (G1.9.15). 35: terrain batch 5: snow only in tundra and above Y 800 (G1.4.9), fewer slope shelves (G1.9.21), by rock type (G1.9.24), sandstone only exposed in deserts (G1.9.23), forest slopes keep soil (G1.9.22). 34: terrain batch 4: lake bank beside a lower river (G1.9.18), coast types: waves, fjords, sea cliffs, shore blocks (G1.7.3), river/lake test-spot fixes (G1.5.5.27), lower ranges at rift and sliding plate borders (G1.9.20). 33: terrain batch 3: SpotFinder tests (G1.9.12.1), checker fixes (G1.5.5.25/26, G1.9.19, G5.2.5), region stalls (G5.2.3/4), Distant Horizons terrain (G5.6.1), shore ponds (G1.5.5.22). 32: terrain batch 2: plate map (G1.9.10), rock types with cliffs and ores (G1.9.9), gullies (G1.9.14), river ends (G1.5.5.23), rivers carried across region borders (G1.5.5.24). 31: terrain batch: plateaus and escarpments (G1.9.4), cubic ground between map cells (G1.9.11), small relief and rocks (G1.9.7), folded strata (G1.9.2), cave gap under rivers (G1.6.1.10). 30: rolling hills (G1.9.3). 29: long mountain ranges with foothills (RangeField), land rain recalibrated. 28: glacial carving along ice flow (troughs, U-walls, cirques, G1.3.4). 27: lakes drawn as round cells, rivers at most 1 below a lake cut into it. 26: cave biomes (lush, dripstone, deep dark) well below the ground. 25: river biome only on river or wet columns, clash step, badlands/desert patch minimum (G1.4.7.2/7/8). 24: plan rivers drawn from the regions' networks like other rivers, one width rule (23 biomes branch). 22: cave features (geodes, dripstone, lichen, ...) at fitted heights (23 biomes, 24 rivers branches). 21: cave entrances bigger and commoner, carvers open at the surface in patches. 20: biome fixes (G1.4.7.1-6), jungle edges step through sparse jungle, stray patches. 19: the plan sets the plan rivers' water levels and the ground is held to them, with gentle banks (17 on its branch). 18: the biomes' own carvers (17 is the plan river levels branch). 16: cave entrances (15 is the plan river levels branch). 14: caves (chunk fill only, but old worlds would have caves next to chunks without; 13 is the plan river levels branch). 12: plan rivers are part of each region's drainage. 11: land rain calibrated to the spec's quantiles. 10: D8-LTD receivers follow the true slope. 9: tiny biome patches merge only into a biome that fits every touching cell, diagonals too (also covers the unbumped G1.5.3.1 climate blend and G1.4.6 merges). 8: treeline belt steps hot > forest > taiga > snow. 7: custom biomes. 6: treeline taiga belt. 5: ocean geography, bigger seas, 768-block margin. 4: plan valleys carved along the meandering path to solved levels. Chunk-fill-only changes need no bump

    /** Thrown when a saved region was made with other settings, seed or format: loading it would create seams. */
    public static final class MismatchException extends RuntimeException {
        public MismatchException(String msg) {
            super(msg);
        }
    }

    private final Path dir;
    private final long seedHash, settingsHash;
    private final GenSettings settings;

    public RegionStore(Path dir, long seed, GenSettings settings) {
        this.dir = dir;
        this.seedHash = Simplex.mix(seed);
        this.settingsHash = settings.hash();
        this.settings = settings;
    }

    public Path file(int rx, int rz) {
        return dir.resolve("r." + rx + "." + rz + ".bin");
    }

    private static Map<String, float[]> floats(RegionMaps m) {
        Map<String, float[]> f = new LinkedHashMap<>();
        f.put("height", m.height); f.put("bare", m.bare); f.put("preHeight", m.preHeight); f.put("rock", m.rock);
        f.put("sun", m.sun); f.put("tsl", m.tsl); f.put("temp", m.temp); f.put("rain", m.rain);
        f.put("pressure", m.pressure); f.put("windU", m.windU); f.put("windV", m.windV); f.put("windSpeed", m.windSpeed);
        f.put("flow", m.flow); f.put("slope", m.slope); f.put("hand", m.hand); f.put("lakeSurface", m.lakeSurface);
        return f;
    }

    public void save(RegionMaps m) throws IOException {
        Files.createDirectories(dir);
        Path target = file(m.rx, m.rz);
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        Map<String, float[]> f = floats(m);
        try (OutputStream raw = new BufferedOutputStream(Files.newOutputStream(tmp))) {
            DataOutputStream h = new DataOutputStream(raw);
            h.writeInt(MAGIC);
            h.writeInt(FORMAT_VERSION);
            h.writeInt(GENERATOR_VERSION);
            h.writeLong(seedHash);
            h.writeLong(settingsHash);
            h.writeInt(m.cellSize);
            h.writeInt(m.inner);
            h.writeInt(m.margin);
            h.writeInt(f.size() + 3);
            for (String k : f.keySet()) h.writeUTF(k);
            h.writeUTF("receiver");
            h.writeUTF("river");
            h.writeUTF("biome");
            h.flush();
            DeflaterOutputStream z = new DeflaterOutputStream(raw, new Deflater(Deflater.BEST_SPEED), 1 << 16);
            DataOutputStream d = new DataOutputStream(new BufferedOutputStream(z, 1 << 16));
            d.writeInt(m.sources);
            d.writeInt(m.mouths);
            d.writeInt(m.smoothedEdges);
            for (float[] a : f.values()) for (float v : a) d.writeFloat(v);
            for (int v : m.receiver) d.writeInt(v);
            d.write(m.river);
            d.write(m.biome);
            d.flush();
            z.finish();
        }
        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    /** Returns null if there is no file. Throws {@link MismatchException} if the file does not match this world. */
    public RegionMaps load(int rx, int rz) throws IOException {
        Path p = file(rx, rz);
        if (!Files.isRegularFile(p)) return null;
        try (InputStream raw = new BufferedInputStream(Files.newInputStream(p))) {
            DataInputStream h = new DataInputStream(raw);
            if (h.readInt() != MAGIC) throw new MismatchException(p.getFileName() + " is not an E-rrain region file");
            int version = h.readInt();
            if (version != FORMAT_VERSION) throw new MismatchException(p.getFileName() + " has format version " + version + ", this build reads " + FORMAT_VERSION);
            int gen = h.readInt();
            if (gen != GENERATOR_VERSION) throw new MismatchException(p.getFileName() + " was made by generator version " + gen + ", this build is " + GENERATOR_VERSION);
            if (h.readLong() != seedHash) throw new MismatchException(p.getFileName() + " was generated for a different world seed");
            if (h.readLong() != settingsHash) throw new MismatchException(p.getFileName() + " was generated with different generator settings");
            int cell = h.readInt(), inner = h.readInt(), margin = h.readInt();
            if (cell != settings.cellSize() || inner != settings.cellsPerRegion() || margin != settings.marginCells())
                throw new MismatchException(p.getFileName() + " has a different region layout");
            int count = h.readInt();
            for (int k = 0; k < count; k++) h.readUTF();
            RegionMaps m = new RegionMaps(rx, rz, inner, margin, cell);
            DataInputStream d = new DataInputStream(new BufferedInputStream(new InflaterInputStream(raw), 1 << 16));
            m.sources = d.readInt();
            m.mouths = d.readInt();
            m.smoothedEdges = d.readInt();
            m.bare = new float[m.height.length];
            for (float[] a : floats(m).values()) for (int i = 0; i < a.length; i++) a[i] = d.readFloat();
            if (java.util.Arrays.equals(m.bare, m.height)) m.bare = m.height;
            for (int i = 0; i < m.receiver.length; i++) m.receiver[i] = d.readInt();
            d.readFully(m.river);
            d.readFully(m.biome);
            return m;
        }
    }
}
