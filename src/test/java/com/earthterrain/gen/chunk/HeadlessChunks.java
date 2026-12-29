package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.GenSettings;
import com.earthterrain.gen.region.RegionManager;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.Lifecycle;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;

/**
 * Real chunks without the game (G1.6.1.7): the generator's own fill, ore veins, caves and carvers, vanilla's too, in the real blocks. Left out are
 * structures and features (ores, plants, monster rooms), which need a level. One seed at a time in a process ({@link RegionManager}).
 */
public final class HeadlessChunks {
    private static MappedRegistry<Biome> biomes;
    private static HolderLookup.Provider vanilla;

    final long seed;
    private final TerrainChunkGenerator generator;
    private final RandomState random;
    /** No structures. */
    private final StructureManager none = new StructureManager(null, null, null) {
        @Override
        public List<StructureStart> startsForStructure(ChunkPos pos, Predicate<Structure> which) {
            return List.of();
        }
    };

    /** A new generator with nothing remembered. {@code dir}: keeps region files, or null. */
    public HeadlessChunks(long seed, Path dir) {
        boot();
        this.seed = seed;
        RegionManager.setSeed(seed, dir == null ? null : RegionCache.folder(dir));
        generator = new TerrainChunkGenerator(new ClimateBiomeSource(biomes.asLookup()), GenSettings.DEFAULT);
        random = RandomState.create(vanilla.asGetterLookup(), NoiseGeneratorSettings.OVERWORLD, seed);
    }

    TerrainChunkGenerator generator() {
        return generator;
    }

    /** Only the chunk's biomes, the step before its ground, as the game does it. */
    void biomes(int cx, int cz) {
        ProtoChunk c = new ProtoChunk(new ChunkPos(cx, cz), UpgradeData.EMPTY, LevelHeightAccessor.create(TerrainChunkGenerator.MIN_Y, TerrainChunkGenerator.HEIGHT), biomes, null);
        generator.createBiomes(random, Blender.empty(), none, c).join();
    }

    /** The chunk with its ground, water and ore veins, before anything is dug. */
    public ProtoChunk fill(int cx, int cz) {
        ProtoChunk c = new ProtoChunk(new ChunkPos(cx, cz), UpgradeData.EMPTY, LevelHeightAccessor.create(TerrainChunkGenerator.MIN_Y, TerrainChunkGenerator.HEIGHT), biomes, null);
        generator.fillFromNoise(Blender.empty(), random, none, c).join();
        return c;
    }

    /** Digs caves, entrances, the biomes' carvers and cave rivers out of a filled chunk. */
    public ProtoChunk carve(ProtoChunk c) {
        generator.carve(null, seed, random, none, c);
        return c;
    }

    /** Starts Minecraft's registries, without mods. Safe to call again. */
    public static synchronized void boot() {
        if (biomes != null) return;
        // Not the game's logging: it would write into logs/, which is in the repository.
        if (System.getProperty("log4j2.loggerContextFactory") == null) System.setProperty("log4j2.loggerContextFactory", "org.apache.logging.log4j.simple.SimpleLoggerContextFactory");
        PrintStream out = System.out, err = System.err;
        if (net.neoforged.fml.loading.LoadingModList.get() == null) net.neoforged.fml.loading.LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        System.setOut(out); // it sends both to the log
        System.setErr(err);
        bindBlockTags();
        vanilla = net.minecraft.data.registries.VanillaRegistries.createLookup();
        MappedRegistry<Biome> r = new MappedRegistry<>(Registries.BIOME, Lifecycle.stable());
        HolderLookup.RegistryLookup<Biome> have = vanilla.lookupOrThrow(Registries.BIOME);
        have.listElements().forEach(h -> r.register(h.key(), h.value(), RegistrationInfo.BUILT_IN));
        // Our own biomes have the same carvers as the plains; nothing else of a biome matters before features.
        Biome plains = have.getOrThrow(Biomes.PLAINS).value();
        for (var id : com.earthterrain.gen.core.BiomeId.values()) {
            ResourceKey<Biome> k = ResourceKey.create(Registries.BIOME, ResourceLocation.fromNamespaceAndPath(id.namespace(), id.vanillaName()));
            if (r.containsKey(k)) continue;
            r.register(k, new Biome.BiomeBuilder().hasPrecipitation(true).temperature(0.8f).downfall(0.4f).specialEffects(plains.getSpecialEffects())
                    .mobSpawnSettings(plains.getMobSettings()).generationSettings(plains.getGenerationSettings()).build(), RegistrationInfo.BUILT_IN);
        }
        r.freeze();
        biomes = r;
    }

    /** The tag of what carvers may dig, which a server reads from vanilla's data. */
    private static void bindBlockTags() {
        TagKey<Block> tag = net.minecraft.tags.BlockTags.OVERWORLD_CARVER_REPLACEABLES;
        Set<Holder<Block>> in = new LinkedHashSet<>();
        read(tag.location(), in);
        Map<TagKey<Block>, List<Holder<Block>>> all = new HashMap<>();
        all.put(tag, new ArrayList<>(in));
        BuiltInRegistries.BLOCK.bindTags(all);
    }

    private static void read(ResourceLocation tag, Set<Holder<Block>> in) {
        String path = "/data/" + tag.getNamespace() + "/tags/block/" + tag.getPath() + ".json";
        try (var s = Block.class.getResourceAsStream(path)) {
            if (s == null) throw new IllegalStateException("no " + path);
            for (JsonElement e : JsonParser.parseReader(new InputStreamReader(s, StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonArray("values")) {
                String v = e.isJsonObject() ? e.getAsJsonObject().get("id").getAsString() : e.getAsString();
                if (v.startsWith("#")) read(ResourceLocation.parse(v.substring(1)), in);
                else BuiltInRegistries.BLOCK.getHolder(ResourceLocation.parse(v)).ifPresent(in::add);
            }
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
