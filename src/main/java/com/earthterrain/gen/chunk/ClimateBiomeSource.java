package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.BiomeId;
import com.earthterrain.gen.core.GenSettings;
import com.earthterrain.gen.region.RegionManager;
import com.earthterrain.gen.underground.CaveBiomes;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Arrays;
import java.util.stream.Stream;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;

/** Biomes from the region maps (vanilla biomes only). */
public final class ClimateBiomeSource extends BiomeSource {
    public static final MapCodec<ClimateBiomeSource> CODEC = RecordCodecBuilder.mapCodec(
            i -> i.group(RegistryOps.retrieveGetter(Registries.BIOME)).apply(i, i.stable(ClimateBiomeSource::new)));

    private final HolderGetter<Biome> getter;
    private final Holder<Biome>[] holders;
    /** Cave biomes by {@link CaveBiomes.Kind} ordinal (index 0 unused). */
    private final Holder<Biome>[] caves;
    private volatile CaveBiomes caveBiomes;
    /** Set by the chunk generator that owns this source. */
    volatile GenSettings settings = GenSettings.DEFAULT;

    @SuppressWarnings("unchecked")
    public ClimateBiomeSource(HolderGetter<Biome> getter) {
        this.getter = getter;
        BiomeId[] ids = BiomeId.values();
        holders = new Holder[ids.length];
        for (BiomeId id : ids) {
            holders[id.ordinal()] = getter.getOrThrow(ResourceKey.create(Registries.BIOME, ResourceLocation.fromNamespaceAndPath(id.namespace(), id.vanillaName())));
        }
        caves = new Holder[4];
        String[] names = {null, "lush_caves", "dripstone_caves", "deep_dark"};
        for (int i = 1; i < 4; i++) caves[i] = getter.getOrThrow(ResourceKey.create(Registries.BIOME, ResourceLocation.withDefaultNamespace(names[i])));
    }

    public Holder<Biome> holder(BiomeId id) {
        return holders[id.ordinal()];
    }

    @Override
    protected MapCodec<? extends BiomeSource> codec() {
        return CODEC;
    }

    @Override
    protected Stream<Holder<Biome>> collectPossibleBiomes() {
        return Stream.concat(Arrays.stream(holders), Arrays.stream(caves, 1, 4));
    }

    @Override
    public Holder<Biome> getNoiseBiome(int x, int y, int z, Climate.Sampler sampler) {
        RegionManager rm = RegionManager.get(settings);
        if (rm == null) return holder(BiomeId.PLAINS);
        ColumnSampler cs = ColumnSampler.forThread(rm);
        int bx = x * 4 + 2, by = y * 4 + 2, bz = z * 4 + 2;
        Holder<Biome> cave = caveAt(cs, rm.seed, bx, by, bz);
        return cave != null ? cave : holder(cs.surfaceBiomeAt(bx, bz));
    }

    /** The cave biome at a block position well below the ground, or null for the surface biome (G1.6.1.4.2). */
    Holder<Biome> caveAt(ColumnSampler cs, long seed, int bx, int by, int bz) {
        if (by >= ColumnSampler.SEA_TOP) return null;
        CaveBiomes cb = caveBiomes;
        if (cb == null || cb.seed != seed) caveBiomes = cb = new CaveBiomes(seed);
        CaveBiomes.Kind k = cs.caveKindAt(cb, bx, by, bz);
        return k == CaveBiomes.Kind.NONE ? null : caves[k.ordinal()];
    }
}
