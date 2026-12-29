package com.earthterrain.volcano.run;

import com.earthterrain.EarthTerrain;
import com.earthterrain.gen.chunk.ColumnSampler;
import com.earthterrain.gen.core.BiomeGaps;
import com.earthterrain.gen.core.Volcanoes.Volcano;
import com.earthterrain.gen.region.RegionManager;
import com.earthterrain.placed.PlayerBlocks;
import com.earthterrain.placed.core.PlacedBlocks.Origin;
import com.earthterrain.volcano.core.BadAir;
import com.earthterrain.volcano.core.CraterLake;
import com.earthterrain.volcano.core.PyroFlow;
import com.earthterrain.volcano.core.Restless;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.level.BlockGrowFeatureEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * What a restless volcano does to the land (G4.1.1.22, .24): its crater lake sinks a little and comes back, and in hollows round it the trees lose their leaves.
 * Each chunk remembers how far it is, so one that loads later, or after a restart, is brought to where the volcano is then. Server thread, loaded chunks only.
 */
public final class SignGround {
    /** Blocks changed and nanoseconds spent in a tick at most; ticks between two looks at which chunks are behind; blocks from which a volcano's land is looked at. */
    private static final int CHANGES = 300, TIME = 1_000_000, EVERY = 40, NEAR = 2500;
    /** Steps in which a wood dies; blocks round a planted tree whose leaves are its own; blocks a crown is looked down through. */
    private static final int STEPS = 8, CROWN = 8, DEEP = 48;
    /** Below this a volcano is calm: trees that grow from now on can die again. */
    private static final double CALM = 0.2;
    private static final int QUIET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;
    private static final int PLANTED = 512;
    private static final BlockState AIR = Blocks.AIR.defaultBlockState(), WATER = Blocks.WATER.defaultBlockState();

    /** Of a chunk: blocks its crater lake has sunk, steps its trees have died, the volcano, and trees somebody planted (x + 16 z + 256 y). */
    record Saved(int sunk, int dead, long volcano, List<Integer> planted) {
        static final Saved NONE = new Saved(0, 0, 0, List.of());
        static final Codec<Saved> CODEC = RecordCodecBuilder.create(i -> i.group(Codec.INT.optionalFieldOf("sunk", 0).forGetter(Saved::sunk),
                Codec.INT.optionalFieldOf("dead", 0).forGetter(Saved::dead), Codec.LONG.optionalFieldOf("volcano", 0L).forGetter(Saved::volcano),
                Codec.INT.listOf().optionalFieldOf("planted", List.of()).forGetter(Saved::planted)).apply(i, Saved::new));

        boolean changed() {
            return sunk > 0 || dead > 0;
        }
    }

    private static final DeferredRegister<AttachmentType<?>> TYPES = DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, EarthTerrain.MODID);
    private static final Supplier<AttachmentType<Saved>> SAVED = TYPES.register("volcano_signs", () -> AttachmentType.builder(() -> Saved.NONE)
            .serialize(Saved.CODEC, s -> s.changed() || !s.planted.isEmpty()).build());

    private record Plan(CraterLake lake, Map<Long, List<BadAir.Patch>> patches) {}

    private record Want(double restless, boolean lost) {}

    private record Job(long volcano, long chunk) {}

    private static final Map<Long, CompletableFuture<Plan>> plans = new HashMap<>();
    /** Volcanoes near players since the last look. */
    private static final Map<Long, Want> wants = new HashMap<>();
    /** Loaded chunks that are not as the land was made, by chunk: their volcano. */
    private static final Map<Long, Long> changed = new HashMap<>();
    private static final ArrayDeque<Job> jobs = new ArrayDeque<>();
    private static final Set<Job> waiting = new HashSet<>();
    private static double worst;
    private static long blocks;

    private SignGround() {}

    static void register(IEventBus modBus, IEventBus game) {
        TYPES.register(modBus);
        game.addListener((ChunkEvent.Load e) -> {
            if (!(e.getLevel() instanceof ServerLevel l) || l.dimension() != Level.OVERWORLD || !(e.getChunk() instanceof LevelChunk c)) return;
            Saved s = c.getExistingDataOrNull(SAVED.get());
            if (s != null && s.changed()) changed.put(PyroFlow.key(c.getPos().x, c.getPos().z), s.volcano);
        });
        game.addListener((ChunkEvent.Unload e) -> {
            if (e.getLevel() instanceof ServerLevel l && l.dimension() == Level.OVERWORLD) changed.remove(PyroFlow.key(e.getChunk().getPos().x, e.getChunk().getPos().z));
        });
        game.addListener(SignGround::grows);
        game.addListener((ServerTickEvent.Post e) -> tick(e.getServer().overworld()));
        game.addListener((ServerStoppedEvent e) -> {
            plans.clear();
            wants.clear();
            changed.clear();
            jobs.clear();
            waiting.clear();
            worst = blocks = 0;
        });
    }

    /** Only trees from saplings grow while the game runs: somebody planted them. */
    private static void grows(BlockGrowFeatureEvent e) {
        if (!(e.getLevel() instanceof ServerLevel l) || l.dimension() != Level.OVERWORLD) return;
        LevelChunk c = l.getChunkSource().getChunkNow(e.getPos().getX() >> 4, e.getPos().getZ() >> 4);
        if (c == null) return;
        Saved s = c.getData(SAVED.get());
        int at = (e.getPos().getX() & 15) + 16 * (e.getPos().getZ() & 15) + 256 * e.getPos().getY();
        if (s.planted.contains(at) || s.planted.size() >= PLANTED) return;
        List<Integer> more = new ArrayList<>(s.planted);
        more.add(at);
        c.setData(SAVED.get(), new Saved(s.sunk, s.dead, s.volcano, List.copyOf(more)));
    }

    /** Told every two seconds of each volcano near a player. {@code lost}: it has lost its top, and the lake with it. */
    static void look(RegionManager rm, Volcano v, double restless, boolean lost, double far) {
        if (far > NEAR + v.crater()) return;
        boolean calm = Restless.sunk(restless) == 0 && restless < Restless.KILLS;
        if (calm && !changed.containsValue(v.key())) return;
        wants.put(v.key(), new Want(restless, lost));
        if (!plans.containsKey(v.key())) plans.put(v.key(), plan(rm, v));
    }

    /** Works out in the background which water sinks and where trees die, once the land there is known. */
    private static CompletableFuture<Plan> plan(RegionManager rm, Volcano v) {
        int x = (int) Math.floor(v.x()), z = (int) Math.floor(v.z()), r = (int) Math.max(1.5 * v.crater(), BadAir.reach(v)) + 64;
        return CompletableFuture.supplyAsync(() -> rm.requestArea(x - r, z - r, x + r, z + r, (BiomeGaps.ASK + 3) * rm.settings.cellSize()), Util.backgroundExecutor())
                .thenCompose(f -> f).thenApplyAsync(o -> {
                    ColumnSampler s = new ColumnSampler(rm);
                    Map<Long, List<BadAir.Patch>> patches = new HashMap<>();
                    for (BadAir.Patch p : BadAir.of(v, s::surfaceYAt)) {
                        for (int j = p.z() - p.radius() >> 4; j <= p.z() + p.radius() >> 4; j++) for (int i = p.x() - p.radius() >> 4; i <= p.x() + p.radius() >> 4; i++)
                            patches.computeIfAbsent(PyroFlow.key(i, j), k -> new ArrayList<>()).add(p);
                    }
                    return new Plan(CraterLake.of(x, z, v.crater(), new Waters(s)), patches);
                }, Util.backgroundExecutor()).exceptionally(e -> {
                    EarthTerrain.LOGGER.warn("Cannot tell what the volcano at {}, {} does to its land", x, z, e);
                    return new Plan(CraterLake.NONE, Map.of());
                });
    }

    /** The water the land is made with, chunk by chunk. */
    public static final class Waters implements CraterLake.Water {
        private final ColumnSampler sampler;
        private final ColumnSampler.Column column = new ColumnSampler.Column();
        private final Map<Long, int[]> chunks = new HashMap<>();

        public Waters(ColumnSampler sampler) {
            this.sampler = sampler;
        }

        private int[] chunk(int x, int z) {
            return chunks.computeIfAbsent(PyroFlow.key(x >> 4, z >> 4), k -> {
                int x0 = x & ~15, z0 = z & ~15;
                int[] y = new int[512];
                sampler.prepareRivers(x0, z0, x0 + 15, z0 + 15);
                for (int c = 0; c < 256; c++) {
                    sampler.sample(x0 + (c & 15), z0 + (c >> 4), column);
                    y[2 * c] = column.waterTop > column.surfaceY ? column.waterTop : Integer.MIN_VALUE;
                    y[2 * c + 1] = column.waterTop - column.surfaceY;
                }
                return y;
            });
        }

        @Override
        public int top(int x, int z) {
            return chunk(x, z)[2 * ((z & 15) * 16 + (x & 15))];
        }

        @Override
        public int depth(int x, int z) {
            return chunk(x, z)[2 * ((z & 15) * 16 + (x & 15)) + 1];
        }
    }

    private static void tick(ServerLevel level) {
        if (level == null) return;
        long t0 = System.nanoTime();
        if (level.getGameTime() % EVERY == 11) behind(level);
        int left = CHANGES;
        for (int n = jobs.size(); n > 0 && left > 0 && System.nanoTime() - t0 < TIME; n--) {
            Job j = jobs.poll();
            waiting.remove(j);
            left -= work(level, j);
        }
        worst = Math.max(worst * 0.9995, (System.nanoTime() - t0) / 1e6);
    }

    private static int sinks(Want w, Plan p) {
        return w.lost ? 0 : Math.min(p.lake.most, Restless.sunk(w.restless));
    }

    private static int dies(Want w) {
        return (int) (STEPS * Restless.dead(w.restless));
    }

    private static void behind(ServerLevel level) {
        for (var e : wants.entrySet()) {
            Plan p = plans.get(e.getKey()).getNow(null);
            if (p == null) continue;
            for (long k : p.lake.columns.keySet()) if (saved(level, k) instanceof Saved s && s.sunk != sinks(e.getValue(), p)) add(new Job(e.getKey(), k));
            for (long k : p.patches.keySet()) if (saved(level, k) instanceof Saved s && (s.dead < dies(e.getValue()) || s.dead > 0 && e.getValue().restless < CALM)) add(new Job(e.getKey(), k));
        }
        // Those of jobs still waiting are needed.
        if (jobs.isEmpty()) wants.clear();
    }

    private static void add(Job j) {
        if (waiting.add(j)) jobs.add(j);
    }

    /** Null if the chunk is not loaded. */
    private static Saved saved(ServerLevel level, long k) {
        LevelChunk c = level.getChunkSource().getChunkNow((int) k, (int) (k >> 32));
        Saved s = c == null ? null : c.getExistingDataOrNull(SAVED.get());
        return c == null ? null : s == null ? Saved.NONE : s;
    }

    /** Brings one chunk to where its volcano is; blocks changed, and some for looking. */
    private static int work(ServerLevel level, Job j) {
        int cx = (int) j.chunk, cz = (int) (j.chunk >> 32);
        LevelChunk c = level.getChunkSource().getChunkNow(cx, cz);
        Want w = wants.get(j.volcano);
        Plan p = plans.containsKey(j.volcano) ? plans.get(j.volcano).getNow(null) : null;
        // Hot rock on its way and a mountain that falls come first; it is looked at again.
        if (c == null || w == null || p == null || !Flows.surrounded(level, cx, cz) || Lavas.runs(c.getPos().getWorldPosition()) || Flows.comes(j.chunk) || LostTops.waits(c.getPos().toLong())) return 1;
        Saved s = c.getData(SAVED.get());
        int n = 10, sunk = s.sunk, dead = s.dead;
        byte[] lake = p.lake.columns.get(j.chunk);
        if (lake != null && sunk != sinks(w, p)) {
            sunk = sinks(w, p);
            // A lake that went with the mountain's top does not come back.
            if (!w.lost) n += lake(level, c, p.lake, lake, sunk);
        }
        List<BadAir.Patch> patches = p.patches.get(j.chunk);
        if (patches != null && dead < dies(w)) {
            dead = dies(w);
            n += trees(level, c, patches, dead / (double) STEPS);
        } else if (w.restless < CALM) dead = 0;
        Saved now = new Saved(sunk, dead, j.volcano, s.planted);
        c.setData(SAVED.get(), now);
        if (now.changed()) changed.put(j.chunk, j.volcano); else changed.remove(j.chunk);
        blocks += n - 10;
        return n;
    }

    /**
     * Lets a chunk's part of the lake stand {@code sunk} blocks lower than it was made. No block hears of it: still water does not run while nothing beside it changes, and
     * water never stands above an edge, as the whole body sinks as one.
     */
    private static int lake(ServerLevel level, LevelChunk chunk, CraterLake lake, byte[] columns, int sunk) {
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        int n = 0;
        for (int c = 0; c < 256; c++) {
            if (columns[c] == 0) continue;
            int x = chunk.getPos().getMinBlockX() + (c & 15), z = chunk.getPos().getMinBlockZ() + (c >> 4);
            // From below, so that water comes back on water.
            for (int y = lake.top - lake.most + 1; y <= lake.top; y++) {
                BlockState s = chunk.getBlockState(at.set(x, y, z));
                boolean dry = y > lake.top - sunk, wet = s.getFluidState().is(FluidTags.WATER) || s.is(BlockTags.ICE);
                if (!lake.wet(columns[c], y) || PlayerBlocks.origin(level, at) == Origin.PLAYER) continue;
                if (dry && wet && (s.is(BlockTags.ICE) || s.getCollisionShape(level, at).isEmpty())) {
                    level.setBlock(at.immutable(), AIR, QUIET);
                    n++;
                    // Snow or a lily pad that lay on it.
                    if (loose(chunk.getBlockState(at.move(0, 1, 0))) && PlayerBlocks.origin(level, at) != Origin.PLAYER) level.setBlock(at.immutable(), AIR, QUIET);
                } else if (!dry && (s.isAir() || loose(s) || s.is(Blocks.WATER) && !s.getFluidState().isSource() || s.is(BlockTags.ICE) && sunk > 0)) {
                    // Not over a hole somebody dug.
                    if (chunk.getBlockState(at.move(0, -1, 0)).isAir()) continue;
                    level.setBlock(new BlockPos(x, y, z), WATER, QUIET);
                    n++;
                }
            }
        }
        return n;
    }

    private static boolean loose(BlockState s) {
        return s.is(Blocks.SNOW) || s.is(AshBlock.BLOCK) || s.getBlock() instanceof BushBlock && s.getFluidState().isEmpty();
    }

    /** Takes the leaves that have died off a chunk's trees; the trunks stay. */
    private static int trees(ServerLevel level, LevelChunk chunk, List<BadAir.Patch> patches, double share) {
        List<int[]> planted = new ArrayList<>();
        for (int j = -1; j <= 1; j++) for (int i = -1; i <= 1; i++) {
            Saved s = saved(level, PyroFlow.key(chunk.getPos().x + i, chunk.getPos().z + j));
            if (s != null) for (int t : s.planted) planted.add(new int[]{(chunk.getPos().x + i << 4) + (t & 15), (chunk.getPos().z + j << 4) + (t >> 4 & 15), t >> 8});
        }
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        int n = 0;
        for (int c = 0; c < 256; c++) {
            int x = chunk.getPos().getMinBlockX() + (c & 15), z = chunk.getPos().getMinBlockZ() + (c >> 4);
            BadAir.Patch p = null;
            for (BadAir.Patch o : patches) if (Math.hypot(x - o.x(), z - o.z()) <= o.radius()) p = o;
            if (p == null) continue;
            int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
            for (int y = top; y > Math.max(top - DEEP, level.getMinBuildHeight()); y--) {
                BlockState s = chunk.getBlockState(at.set(x, y, z));
                boolean leaves = s.is(BlockTags.LEAVES);
                if (!leaves && !s.is(Blocks.VINE)) {
                    if (s.isAir() || s.is(BlockTags.LOGS) || s.is(Blocks.SNOW) || s.getBlock() instanceof BushBlock) continue;
                    break;
                }
                if (!BadAir.dead(p, x, y, z, share) || leaves && s.hasProperty(LeavesBlock.PERSISTENT) && s.getValue(LeavesBlock.PERSISTENT)
                        || PlayerBlocks.origin(level, at) == Origin.PLAYER || own(planted, x, y, z)) continue;
                level.setBlock(at.immutable(), AIR, QUIET);
                n++;
                if (chunk.getBlockState(at.move(0, 1, 0)).is(Blocks.SNOW)) level.setBlock(at.immutable(), AIR, QUIET);
            }
        }
        return n;
    }

    private static boolean own(List<int[]> planted, int x, int y, int z) {
        for (int[] t : planted) if (Math.abs(t[0] - x) <= CROWN && Math.abs(t[1] - z) <= CROWN && y >= t[2]) return true;
        return false;
    }

    /** For /tc volcano: null while nothing is changed near by. */
    public static String about() {
        if (changed.isEmpty() && jobs.isEmpty()) return null;
        return String.format(Locale.ROOT, "Warnings in the land: %d chunks changed, %d waiting, %,d blocks so far, worst tick %.2f ms", changed.size(), jobs.size(), blocks, worst);
    }
}
