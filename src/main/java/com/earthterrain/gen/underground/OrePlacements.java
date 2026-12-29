package com.earthterrain.gen.underground;

import com.earthterrain.EarthTerrain;
import java.lang.ref.Reference;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.configurations.OreConfiguration;
import net.minecraft.world.level.levelgen.placement.BiomeFilter;
import net.minecraft.world.level.levelgen.placement.HeightRangePlacement;
import net.minecraft.world.level.levelgen.placement.InSquarePlacement;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.PlacementFilter;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;
import net.minecraft.world.level.levelgen.placement.PlacementModifierType;
import net.minecraft.world.level.levelgen.placement.RarityFilter;
import net.minecraft.world.level.levelgen.placement.RepeatingPlacement;

/**
 * Fits every ore in the biomes' feature lists, vanilla or modded, to this world's height. The generator reads biomes
 * through {@link #settings}, which swaps each ore's placed feature for a copy that asks the ore for a height as if the
 * world were vanilla's, then moves that height with {@link OreHeights}. The registries are not changed, and no ore or
 * mod is named here. Placed features in the tag {@code earth_terrain:exact_heights} are left as they are.
 *
 * <p>Amounts per block of rock stay the ore's own: one vanilla layer becomes up to 8 layers here, so the whole feature
 * is tried that many times and tries in less stretched layers are thinned out. Repeating the feature, not its last
 * position, keeps the veins apart.
 */
public final class OrePlacements {
    public static final TagKey<PlacedFeature> EXACT_HEIGHTS = TagKey.create(Registries.PLACED_FEATURE,
            ResourceLocation.fromNamespaceAndPath(EarthTerrain.MODID, "exact_heights"));
    private static final int ORE_STEP = GenerationStep.Decoration.UNDERGROUND_ORES.ordinal();
    /** Steps whose height-ranged features are cave features: geodes, monster rooms, dripstone, glow lichen, lush caves, sculk. */
    private static final java.util.Set<Integer> CAVE_STEPS = java.util.Set.of(
            GenerationStep.Decoration.LOCAL_MODIFICATIONS.ordinal(),
            GenerationStep.Decoration.UNDERGROUND_STRUCTURES.ordinal(),
            GenerationStep.Decoration.UNDERGROUND_DECORATION.ordinal(),
            GenerationStep.Decoration.VEGETAL_DECORATION.ordinal());
    private static final LevelHeightAccessor VANILLA = LevelHeightAccessor.create(OreHeights.VANILLA_MIN,
            OreHeights.VANILLA_TOP - OreHeights.VANILLA_MIN);
    /** Farthest a modifier after the height (a scan for a cave wall, up to 32 blocks) can bring a try down again. */
    private static final int MOVES = 32;

    private final OreHeights heights;
    private final OreRichness richness;
    // Keyed by identity: biome modifiers give a biome new settings, and one placed feature must map to one copy in
    // every biome, because vanilla orders and looks up features by equality.
    private final Map<BiomeGenerationSettings, BiomeGenerationSettings> biomes = Collections.synchronizedMap(new IdentityHashMap<>());
    private final Map<PlacedFeature, Holder<PlacedFeature>> ores = new IdentityHashMap<>();

    public OrePlacements(int minY, int topY, OreRichness richness) {
        this.heights = new OreHeights(minY, topY);
        this.richness = richness;
    }

    /** The biome's generation settings with its ores fitted to this world. Thread-safe. */
    public BiomeGenerationSettings settings(Holder<Biome> biome) {
        return biomes.computeIfAbsent(biome.value().getGenerationSettings(), this::convert);
    }

    // Only runs inside the biomes lock, so the ores map needs none.
    private BiomeGenerationSettings convert(BiomeGenerationSettings s) {
        BiomeGenerationSettings.PlainBuilder b = new BiomeGenerationSettings.PlainBuilder();
        for (GenerationStep.Carving c : s.getCarvingStages()) s.getCarvers(c).forEach(h -> b.addCarver(c, h));
        List<HolderSet<PlacedFeature>> steps = s.features();
        for (int i = 0; i < steps.size(); i++) {
            for (Holder<PlacedFeature> h : steps.get(i)) {
                Holder<PlacedFeature> out = h;
                if (isOre(h, i)) out = ores.computeIfAbsent(h.value(), f -> fit(f, true));
                else if (isCaveFeature(h, i)) out = ores.computeIfAbsent(h.value(), f -> fit(f, false));
                b.addFeature(i, out);
            }
        }
        return b.build();
    }

    /**
     * Anything that digs veins, and anything else a mod lists among the ores, if it picks its height from a range or
     * might pick it with a modifier of its own ({@link #heightPicker}).
     */
    private static boolean isOre(Holder<PlacedFeature> h, int step) {
        PlacedFeature f = h.value();
        return (step == ORE_STEP || f.feature().value().config() instanceof OreConfiguration)
                && heightPicker(f.placement()) >= 0
                && !h.is(EXACT_HEIGHTS);
    }

    /**
     * Index of the modifier that picks the height: the last {@code height_range}, or else the last modifier a mod made
     * itself that is neither a filter nor a count (Mekanism-style config heights, or anything else); -1 if none.
     * Vanilla's own other modifiers (heightmap, offsets, scans) are never guessed.
     */
    static int heightPicker(List<PlacementModifier> mods) {
        for (int i = mods.size() - 1; i >= 0; i--) if (mods.get(i) instanceof HeightRangePlacement) return i;
        for (int i = mods.size() - 1; i >= 0; i--) if (isModHeight(mods.get(i))) return i;
        return -1;
    }

    static boolean isModHeight(PlacementModifier m) {
        return !(m instanceof PlacementFilter) && !(m instanceof RepeatingPlacement) && !(m instanceof Unsaved)
                && !m.getClass().getName().startsWith("net.minecraft.");
    }

    /**
     * A feature of a cave step that picks its height from a range (surface plants use heightmaps instead). Its range is
     * read against a vanilla world and moved like an ore's; amounts per block of rock stay vanilla's, no rock richness.
     */
    static boolean isCaveFeature(Holder<PlacedFeature> h, int step) {
        return CAVE_STEPS.contains(step)
                && h.value().placement().stream().anyMatch(m -> m instanceof HeightRangePlacement)
                && !h.is(EXACT_HEIGHTS);
    }

    private Holder<PlacedFeature> fit(PlacedFeature ore, boolean isOre) {
        List<PlacementModifier> mods = new ArrayList<>(ore.placement());
        int last = heightPicker(mods);
        boolean guessed = !(mods.get(last) instanceof HeightRangePlacement);
        if (guessed) EarthTerrain.LOGGER.info("Ore {} picks heights with {}: fitted by guess", ore.feature(), mods.get(last).getClass().getName());
        // Tries stay in their own chunk until the height is picked, unless a mod's modifier moves them.
        boolean inChunk = !guessed && mods.subList(0, last).stream().allMatch(m -> m instanceof RepeatingPlacement
                || m instanceof InSquarePlacement || m instanceof RarityFilter);
        boolean moves = mods.subList(last + 1, mods.size()).stream().anyMatch(m -> !(m instanceof BiomeFilter));
        Plan plan = new Plan(ore, isOre, mods.get(last), guessed, inChunk, OreTries.ABOVE_GROUND + (moves ? MOVES : 0));
        mods.set(last, new FittedHeight(plan));
        int end = mods.size();
        if (mods.get(end - 1) instanceof BiomeFilter) end--; // cheaper check first
        mods.add(end, new Site(plan));
        mods.add(0, new Tries(plan));
        return Holder.direct(new PlacedFeature(ore.feature(), List.copyOf(mods)));
    }

    /** What the three modifiers of one fitted feature share. */
    private final class Plan {
        final PlacedFeature ore;
        final boolean isOre, guessed, inChunk;
        final PlacementModifier range;
        /** Tries this far above the ground are dropped as soon as their height is known. */
        final int air;
        private volatile OreTries tries;

        Plan(PlacedFeature ore, boolean isOre, PlacementModifier range, boolean guessed, boolean inChunk, int air) {
            this.ore = ore;
            this.isOre = isOre;
            this.range = range;
            this.guessed = guessed;
            this.inChunk = inChunk;
            this.air = air;
        }

        double max() {
            return isOre ? richness.max(ore) : 1;
        }

        /** Worked out at the first chunk, not in {@link #fit}: block tags may not be loaded there yet. */
        OreTries tries(PlacementContext ctx) {
            OreTries t = tries;
            if (t != null) return t;
            int low = OreHeights.VANILLA_MIN, high = OreHeights.VANILLA_TOP - 1;
            if (!guessed) {
                // The range's ends aren't readable (mods add their own kinds), so look at what it gives.
                RandomSource r = RandomSource.create(0);
                PlacementContext v = vanilla(ctx);
                int[] ends = {Integer.MAX_VALUE, Integer.MIN_VALUE};
                for (int i = 0; i < 4000; i++) range.getPositions(v, r, BlockPos.ZERO).forEach(p -> {
                    ends[0] = Math.min(ends[0], p.getY());
                    ends[1] = Math.max(ends[1], p.getY());
                });
                if (ends[0] <= ends[1]) {
                    int spare = (ends[1] - ends[0]) / 50; // rare ends of a triangle
                    low = ends[0] - spare;
                    high = ends[1] + spare;
                }
            }
            return tries = new OreTries(heights, max(), low, high);
        }
    }

    private static PlacementContext vanilla(PlacementContext ctx) {
        return new PlacementContext(ctx.getLevel(), ctx.generator(), ctx.topFeature()) {
            @Override
            public int getMinGenY() {
                return VANILLA.getMinBuildHeight();
            }

            @Override
            public int getGenDepth() {
                return VANILLA.getHeight();
            }

            @Override
            public int getMinBuildHeight() {
                return VANILLA.getMinBuildHeight();
            }
        };
    }

    /** Highest ground of the chunk a thread is on; every ore of a chunk asks for the same one. */
    private static final class Top {
        Reference<Object> level = new WeakReference<>(null);
        int x, z, y;
    }

    private static final ThreadLocal<Top> TOP = ThreadLocal.withInitial(Top::new);

    private static int highestGround(PlacementContext ctx, BlockPos corner) {
        Top t = TOP.get();
        if (!t.level.refersTo(ctx.getLevel()) || t.x != corner.getX() || t.z != corner.getZ()) {
            int y = Integer.MIN_VALUE;
            for (int i = 0; i < 256; i++) y = Math.max(y, ctx.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, corner.getX() + (i & 15), corner.getZ() + (i >> 4)));
            t.level = new WeakReference<>(ctx.getLevel());
            t.x = corner.getX();
            t.z = corner.getZ();
            t.y = y;
        }
        return t.y;
    }

    /** These modifiers only live in the generator's own lists and are never saved, so they have no codec. */
    private abstract static class Unsaved extends PlacementModifier {
        @Override
        public PlacementModifierType<?> type() {
            throw new UnsupportedOperationException("E-rrain ore placement is made at run time and can't be saved");
        }
    }

    private static final class Tries extends Unsaved {
        private final Plan plan;

        Tries(Plan plan) {
            this.plan = plan;
        }

        @Override
        public Stream<BlockPos> getPositions(PlacementContext ctx, RandomSource random, BlockPos pos) {
            OreTries t = plan.tries(ctx);
            if (plan.inChunk && plan.isOre && !t.reaches(highestGround(ctx, pos))) return Stream.empty();
            return IntStream.range(0, t.n).mapToObj(i -> pos);
        }
    }

    private final class FittedHeight extends Unsaved {
        private final Plan plan;

        FittedHeight(Plan plan) {
            this.plan = plan;
        }

        @Override
        public Stream<BlockPos> getPositions(PlacementContext ctx, RandomSource random, BlockPos pos) {
            OreTries t = plan.tries(ctx);
            return plan.range.getPositions(vanilla(ctx), random, pos).mapMulti((p, out) -> {
                int y = plan.guessed ? heights.fitGuessed(t.n, t.max, pos.getY(), p.getY(), random::nextDouble)
                        : t.height(p.getY(), random::nextDouble);
                // In the air here: gone before the scans for a cave wall that may follow.
                if (y != OreHeights.DROP && y <= ground(ctx, p) + plan.air) out.accept(p.atY(y));
            });
        }
    }

    private static int ground(PlacementContext ctx, BlockPos p) {
        return ctx.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, p.getX(), p.getZ());
    }

    /** Drops veins that would hang in the air or outside the world, and applies the rock's richness. */
    private final class Site extends Unsaved {
        private final Plan plan;

        Site(Plan plan) {
            this.plan = plan;
        }

        @Override
        public Stream<BlockPos> getPositions(PlacementContext ctx, RandomSource random, BlockPos p) {
            if (p.getY() < ctx.getMinBuildHeight()) return Stream.empty();
            if (p.getY() > ground(ctx, p) + OreTries.ABOVE_GROUND) return Stream.empty();
            if (!plan.isOre) return Stream.of(p);
            return OreTries.stays(richness.min(plan.ore), plan.max(), () -> richness.at(plan.ore, p.getX(), p.getY(), p.getZ()),
                    random::nextDouble) ? Stream.of(p) : Stream.empty();
        }
    }
}
