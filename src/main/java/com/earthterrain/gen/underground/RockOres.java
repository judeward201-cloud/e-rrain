package com.earthterrain.gen.underground;

import com.earthterrain.gen.core.RockField;
import com.earthterrain.gen.core.WorldNoise;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.feature.configurations.OreConfiguration;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

/**
 * Ore amounts by rock type (G1.9.9): each ore has rocks it is common in and is scarcer elsewhere, with the same amount
 * over the whole world. An ore is known by the common tags of the blocks it places (c:ores/coal, ...), so other mods'
 * versions of these ores follow along and any other ore stays as it is everywhere.
 */
public final class RockOres implements OreRichness {
    private static final Map<OreKind, TagKey<Block>> TAGS = new java.util.EnumMap<>(OreKind.class);
    static {
        for (OreKind k : OreKind.values()) TAGS.put(k, TagKey.create(Registries.BLOCK,
                ResourceLocation.fromNamespaceAndPath("c", "ores/" + k.name().toLowerCase(java.util.Locale.ROOT))));
    }

    private final Supplier<WorldNoise> noise;
    private final Map<PlacedFeature, java.util.Optional<OreKind>> kinds = new ConcurrentHashMap<>();
    private final ThreadLocal<Local> local = new ThreadLocal<>();

    private record Local(WorldNoise wn, RockField rocks) {}

    public RockOres(Supplier<WorldNoise> noise) {
        this.noise = noise;
    }

    @Override
    public double at(PlacedFeature ore, int x, int y, int z) {
        OreKind k = kinds.computeIfAbsent(ore, RockOres::kind).orElse(null);
        if (k == null || !RockField.ENABLED) return 1;
        WorldNoise wn = noise.get();
        Local l = local.get();
        if (l == null || l.wn != wn) local.set(l = new Local(wn, new RockField(wn)));
        l.rocks.column(x, z);
        return k.factor( l.rocks.rock(y));
    }

    @Override
    public double min(PlacedFeature ore) {
        OreKind k = kinds.computeIfAbsent(ore, RockOres::kind).orElse(null);
        return k == null || !RockField.ENABLED ? 1 : k.poor();
    }

    @Override
    public double max(PlacedFeature ore) {
        OreKind k = kinds.computeIfAbsent(ore, RockOres::kind).orElse(null);
        return k == null || !RockField.ENABLED ? 1 : k.rich();
    }

    private static java.util.Optional<OreKind> kind(PlacedFeature ore) {
        if (ore.feature().value().config() instanceof OreConfiguration c)
            for (var t : c.targetStates) for (OreKind k : OreKind.values()) if (t.state.is(TAGS.get(k))) return java.util.Optional.of(k);
        return java.util.Optional.empty();
    }
}
