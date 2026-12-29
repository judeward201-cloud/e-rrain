package com.earthterrain.volcano.run;

import com.earthterrain.EarthTerrain;
import com.earthterrain.flood.watch.Sky;
import com.earthterrain.gen.chunk.ColumnSampler;
import com.earthterrain.gen.core.BiomeId;
import com.earthterrain.gen.region.RegionManager;
import com.earthterrain.slide.SlideConfig;
import com.earthterrain.slide.run.SlideBlocks;
import com.earthterrain.slide.run.SlideSounds;
import com.earthterrain.volcano.core.MudFlow;
import com.earthterrain.volcano.core.PyroFlow;
import com.earthterrain.volcano.core.StreamPlan;
import com.earthterrain.volcano.run.SavedMud.Mud;
import com.earthterrain.volcano.run.SavedMud.Rain;
import com.earthterrain.weather.WeatherManager;
import com.earthterrain.weather.core.SurfaceWeather;
import com.mojang.serialization.Codec;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import org.joml.Vector3f;

/**
 * Mudflows from volcanoes (lahars) in the running world. Once an hour of the game the rain and the melted snow over the ash of each hot flow are added up; when
 * enough of it fell within six hours a quarter of the ash comes down the valleys as mud. A hot flow that melts enough snow and ice sets one off at once. Its way
 * is worked out on a background thread ({@link MudFlow}); then the server only looks up when it comes where: real mud rises and sinks in loaded chunks under a
 * budget, in others what it leaves is laid when they load. What each chunk has got is kept with it ({@link MudGround}), so a restart goes on where it was.
 */
public final class Mudflows {
    /** Blocks changed a tick at most, columns looked at, and nanoseconds after which it stops earlier. */
    private static final int CHANGES = 1500, COLUMNS = 4096, TIME = 4_000_000;
    /** Ticks between two looks at a chunk with mud in it, two rounds of harm, and two of noise and splashes. */
    private static final int EVERY = 5, HARM = 10, SHOW = 10;
    /** Ticks from the way being known to its start; quarter seconds before the mud in which its coming is felt; ticks after a hot flow broke out until its melted snow comes down. */
    private static final int AHEAD = 200, FELT = 25 * MudFlow.PER_SECOND, MELTS = 600;
    /** Blocks to the way in which players are warned and see the water turn grey, and hear and see the mud. */
    private static final int WARNED = 64, SEEN = 200;
    /** Cubic blocks of mud under which none sets out; days between two from the same ash; places of a hot flow looked at for snow and ice. */
    private static final double LEAST = 400, APART = 0.5;
    private static final int LOOKS = 200;
    /** mm of water that a hot flow melts out of a glacier. */
    private static final double GLACIER = 200;
    /** Blocks between the ground the way was worked out over and the real one, from which it is a hole or a pit and left alone. */
    private static final int HOLE = 6;

    private static final ResourceKey<DamageType> HURTS = ResourceKey.create(Registries.DAMAGE_TYPE, ResourceLocation.fromNamespaceAndPath(EarthTerrain.MODID, "mudflow"));
    private static final DustParticleOptions GREY = new DustParticleOptions(new Vector3f(0.42f, 0.38f, 0.33f), 3);
    private static final DeferredRegister<AttachmentType<?>> TYPES = DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, EarthTerrain.MODID);
    private static final Supplier<AttachmentType<MudGround>> GROUND = TYPES.register("volcano_mud", () -> AttachmentType.builder(() -> new MudGround())
            .serialize(Codec.BYTE_BUFFER.xmap(MudGround::fromBytes, MudGround::toBytes)).build());

    /** The ash of a hot flow, and the share of it that lies on glaciers. */
    private record Slopes(MudFlow.Ash ash, double ice) {}

    private static final class Running {
        Mud mud;
        /** Null: not asked for yet, as its hot flow is not known yet. */
        CompletableFuture<MudFlow> way;
        SlideBlocks blocks;
        boolean placed;
        final Set<Long> work = new HashSet<>();
        final Set<UUID> warned = new HashSet<>();

        Running(Mud mud) {
            this.mud = mud;
        }

        MudFlow known() {
            return way != null && way.isDone() && !way.isCompletedExceptionally() ? way.join() : null;
        }

        long time(long now) {
            return Math.floorDiv(now - mud.start(), 20L / MudFlow.PER_SECOND);
        }

        boolean felt(long now) {
            return known() != null && mud.start() != SavedFlows.SOON && time(now) > -FELT && time(now) <= known().over();
        }
    }

    /** Oldest first: a chunk is done with one before the next. */
    private static final List<Running> running = new ArrayList<>();
    private static final Map<Long, CompletableFuture<Slopes>> slopes = new HashMap<>();
    private static final LongSet loaded = new LongOpenHashSet();
    private static final Random random = new Random();
    /** The land that background work may go on for. */
    private static volatile RegionManager world;
    private static boolean read;
    private static double hour = Double.NaN, millis, worst;

    private Mudflows() {}

    static void register(IEventBus modBus, IEventBus game) {
        TYPES.register(modBus);
        game.addListener((ChunkEvent.Load e) -> {
            if (!(e.getLevel() instanceof ServerLevel l) || l.dimension() != Level.OVERWORLD || !(e.getChunk() instanceof LevelChunk)) return;
            long k = e.getChunk().getPos().toLong();
            loaded.add(k);
            for (Running r : running) if (r.placed) add(r, k);
        });
        game.addListener((ChunkEvent.Unload e) -> {
            if (!(e.getLevel() instanceof ServerLevel l) || l.dimension() != Level.OVERWORLD) return;
            long k = e.getChunk().getPos().toLong();
            loaded.remove(k);
            for (Running r : running) r.work.remove(k);
        });
        game.addListener((ServerTickEvent.Post e) -> tick(e.getServer().overworld()));
        game.addListener((ServerStoppedEvent e) -> {
            running.clear();
            slopes.clear();
            loaded.clear();
            world = null;
            read = false;
            hour = Double.NaN;
        });
    }

    private static void add(Running r, long chunk) {
        MudFlow.Chunk hit = r.known().chunks().get(chunk);
        if (hit == null) return;
        r.work.add(chunk);
        // Asked for now, so its streams are known when the mud comes.
        if (world != null && hit.mud()) Beds.get(world, chunk);
    }

    private static void tick(ServerLevel level) {
        if (level == null) return;
        RegionManager rm = Volcanism.land(level);
        if (rm == null) return;
        world = rm;
        SavedMud saved = SavedMud.of(level);
        if (!read) {
            read = true;
            for (Mud m : saved.all) running.add(new Running(m));
        }
        long t0 = System.nanoTime(), now = level.getGameTime();
        if (now % 20 == 3) look(level, rm, saved, now);
        if (running.isEmpty()) return;
        write(level, rm, now, t0 + TIME);
        if (now % HARM == 0) for (Running r : running) if (r.felt(now) && now >= r.mud.start()) harm(level, r, now);
        if (now % SHOW == 0) for (Running r : running) if (r.felt(now)) show(level, r, r.time(now));
        double ms = (System.nanoTime() - t0) / 1e6;
        millis += (ms - millis) * 0.02;
        worst = Math.max(worst * 0.999, ms);
    }

    // ---- what sets them off ----

    /** Once a second: hot flows that are new or gone, ways that are known by now, and once an hour of the game the rain. */
    private static void look(ServerLevel level, RegionManager rm, SavedMud saved, long now) {
        Map<Long, SavedFlows.Flow> flows = new LinkedHashMap<>();
        Map<Long, PyroFlow> ways = new HashMap<>();
        Flows.each((f, w) -> {
            flows.put(f.id(), f);
            ways.put(f.id(), w);
        });
        // Its hot flow is forgotten after 40 days, and its mud with it: what is laid stays.
        Set<Long> still = new HashSet<>();
        for (SavedFlows.Flow f : SavedFlows.of(level).all) still.add(f.id());
        if (saved.rain.keySet().retainAll(still) | saved.all.removeIf(m -> !still.contains(m.flow()))) saved.setDirty();
        slopes.keySet().retainAll(still);
        running.removeIf(r -> !still.contains(r.mud.flow()) || r.way != null && r.way.isCompletedExceptionally()); // tried again at the next start
        for (long id : flows.keySet()) slopes.computeIfAbsent(id, k -> CompletableFuture.supplyAsync(() -> slopes(rm, ways.get(id)), Util.backgroundExecutor()));

        for (Running r : running) {
            Slopes s = known(r.mud.flow());
            if (s == null) continue;
            if (r.way == null) {
                r.way = new CompletableFuture<>();
                double much = MudFlow.volume(s.ash, r.mud.before(), r.mud.water(), 1);
                Util.backgroundExecutor().execute(() -> go(rm, r, s.ash, much, new FlowLand(rm), System.nanoTime()));
            }
            if (r.known() == null || r.placed) continue;
            if (r.mud.start() == SavedFlows.SOON) {
                SavedFlows.Flow f = flows.get(r.mud.flow());
                // Water a hot flow has melted comes after it, not before.
                long start = Math.max(now + AHEAD, f == null ? 0 : f.start() + MELTS);
                Mud old = r.mud;
                r.mud = new Mud(old.id(), old.flow(), old.before(), old.water(), start);
                saved.all.replaceAll(m -> m.id() == old.id() ? r.mud : m);
                saved.setDirty();
            }
            r.placed = true;
            r.blocks = new SlideBlocks(level, MudBlocks::of);
            for (long c : loaded) add(r, c);
        }

        if (SlideConfig.mudflows().water <= 0) return;
        WeatherManager w = WeatherManager.get();
        if (w == null || w.stepping()) return;
        for (SavedFlows.Flow f : flows.values()) {
            Slopes s = known(f.id());
            Rain rain = saved.rain.computeIfAbsent(f.id(), k -> new Rain());
            if (s == null || rain.melted || now < f.start()) continue;
            rain.melted = true;
            saved.setDirty();
            if (now - f.start() > 2400) continue; // went down long ago, unseen
            double water = melted(w, ways.get(f.id()), s);
            if (water >= MudFlow.needs(s.ash, SlideConfig.mudflows().water)) begin(level, saved, f, s, rain, water);
        }
        if (WeatherManager.frozen(level) || !level.tickRateManager().runsNormally()) return;
        double day = w.day(level);
        if (day - hour < 1 / 24.0 && day >= hour) return;
        hour = day;
        Sky.Reading sky = new Sky.Reading();
        for (SavedFlows.Flow f : flows.values()) {
            Slopes s = known(f.id());
            if (s == null || now < f.start()) continue;
            Rain rain = saved.rain.computeIfAbsent(f.id(), k -> new Rain());
            boolean seen = Boolean.TRUE.equals(w.withBackground(f.x(), f.z(), g -> {
                if (g == null || g.cellAt(f.x(), f.z()) < 0) return false;
                Sky.of(g).read(f.x(), f.z(), sky);
                return true;
            }));
            if (!seen) continue;
            rain.see(day, sky.rain, sky.snow, sky.temp);
            saved.setDirty();
            if (day - rain.last >= APART && rain.water() >= MudFlow.needs(s.ash, SlideConfig.mudflows().water)) begin(level, saved, f, s, rain, rain.water());
        }
    }

    private static Slopes known(long flow) {
        CompletableFuture<Slopes> s = slopes.get(flow);
        return s == null || !s.isDone() || s.isCompletedExceptionally() ? null : s.join();
    }

    private static Slopes slopes(RegionManager rm, PyroFlow way) {
        try {
            MudFlow.Ash ash = MudFlow.ash(way);
            ColumnSampler sampler = new ColumnSampler(rm);
            ColumnSampler.Column c = new ColumnSampler.Column();
            int every = Math.max(1, ash.washed().length / LOOKS), looked = 0, ice = 0;
            // The hot flow has come over it, so its land is there.
            for (int k = 0; k < ash.washed().length; k += every, looked++) {
                sampler.sample((int) (ash.washed()[k] >> 32) * PyroFlow.CELL + 2, (int) ash.washed()[k] * PyroFlow.CELL + 2, c);
                if (c.biome == BiomeId.FROZEN_PEAKS) ice++;
            }
            return new Slopes(ash, looked == 0 ? 0 : ice / (double) looked);
        } catch (RuntimeException e) {
            EarthTerrain.LOGGER.error("Ash of a pyroclastic flow not known, no mudflows from it", e);
            throw e;
        }
    }

    /** mm of water that a hot flow has melted on the slopes: the snow on them as the weather has it, and glacier ice. */
    private static double melted(WeatherManager w, PyroFlow way, Slopes s) {
        SurfaceWeather.Snapshots snap = w.snapshot();
        double snow = 0;
        int n = 0;
        long[] cells = s.ash.washed();
        for (int k = 0; snap != null && k < cells.length; k += Math.max(1, cells.length / LOOKS)) {
            int i = (int) (cells[k] >> 32), j = (int) cells[k];
            PyroFlow.Chunk c = way.chunks().get(PyroFlow.key(i >> 2, j >> 2));
            SurfaceWeather.Column at = snap.at(i * PyroFlow.CELL + 2, c == null ? 100 : c.ground[(j & 3) * 4 + (i & 3)], j * PyroFlow.CELL + 2);
            if (at == null) continue;
            snow += at.snowCm();
            n++;
        }
        return (n == 0 ? 0 : snow / n) + s.ice * GLACIER;
    }

    private static boolean begin(ServerLevel level, SavedMud saved, SavedFlows.Flow f, Slopes s, Rain rain, double water) {
        double share = water / MudFlow.needs(s.ash, SlideConfig.mudflows().water > 0 ? SlideConfig.mudflows().water : 1);
        if (MudFlow.volume(s.ash, rain.taken, share, 1) < LEAST) return false;
        Mud m = new Mud(saved.next++, f.id(), rain.taken++, share, SavedFlows.SOON);
        rain.last = Double.isNaN(rain.day) ? Double.NEGATIVE_INFINITY : rain.day;
        java.util.Arrays.fill(rain.hours, 0);
        saved.all.add(m);
        saved.setDirty();
        running.add(new Running(m));
        EarthTerrain.LOGGER.info("Mudflow from the volcano at {} {}: {} mm of water, number {} from this ash", f.x(), f.z(), Math.round(water), rain.taken);
        return true;
    }

    /** Works out a way, coming back later while its land is being made. */
    private static void go(RegionManager rm, Running r, MudFlow.Ash ash, double much, FlowLand land, long since) {
        if (world != rm) return;
        try {
            MudFlow f = MudFlow.of(ash, much, land);
            if (f == null) {
                CompletableFuture.delayedExecutor(500, TimeUnit.MILLISECONDS, Util.backgroundExecutor()).execute(() -> go(rm, r, ash, much, land, since));
                return;
            }
            EarthTerrain.LOGGER.info("Mudflow of {} blocks: way of {} blocks known after {} ms, {} chunks, {} s", Math.round(f.volume()), Math.round(f.length()), (System.nanoTime() - since) / 1_000_000,
                    f.chunks().size(), f.over() / MudFlow.PER_SECOND);
            r.way.complete(f);
        } catch (Throwable t) {
            EarthTerrain.LOGGER.error("Mudflow given up", t);
            r.way.completeExceptionally(t);
        }
    }

    // ---- the mud ----

    private static void write(ServerLevel level, RegionManager rm, long now, long stop) {
        int left = CHANGES, columns = COLUMNS;
        for (int k = 0; k < running.size(); k++) {
            Running r = running.get(k);
            if (!r.placed) break; // after a restart: its mud comes before that of later ones
            long time = r.time(now);
            if (r.work.isEmpty() || time < 0) continue;
            boolean over = time > r.known().over();
            // A copy: changing blocks can load a chunk at once, which adds to the work.
            for (long at : List.copyOf(r.work)) {
                if (left <= 0 || columns <= 0 || System.nanoTime() > stop) return;
                if (!over && Math.floorMod(now + at * 7 + (at >> 32), EVERY) != 0 || Flows.comes(at) || earlier(k, at)) continue;
                int cx = ChunkPos.getX(at), cz = ChunkPos.getZ(at);
                LevelChunk c = level.getChunkSource().getChunkNow(cx, cz);
                if (c == null || !Flows.surrounded(level, cx, cz)) continue;
                MudFlow.Chunk hit = r.known().chunks().get(at);
                StreamPlan plan = null;
                if (hit.mud() && (plan = Beds.get(rm, at)) == null) continue;
                MudGround g = c.getData(GROUND.get());
                if (g.done >= r.mud.id()) {
                    r.work.remove(at);
                    continue;
                }
                if (g.now != r.mud.id()) g.begin(r.mud.id());
                columns -= 256;
                boolean all = true;
                if (!g.washed) {
                    wash(level, c, hit);
                    g.washed = true;
                }
                for (int cell = 0; cell < 16; cell++) {
                    if (hit.from[cell] < 0) continue;
                    if (time < hit.from[cell] || left <= 0) {
                        all = false;
                        continue;
                    }
                    if ((g.filled >> cell & 1) == 0) {
                        g.filled |= 1 << cell;
                        left -= Buryings.mud(level, c, plan, cell, r.known().volume() > 4000, now - r.mud.start());
                    }
                    for (int n = 0; n < 16; n++) all &= column(r.blocks, g, hit, cell, (cx << 4) + cell % 4 * 4 + n % 4, (cz << 4) + cell / 4 * 4 + n / 4, time);
                    left -= r.blocks.changed();
                }
                c.setUnsaved(true);
                if (!all) continue;
                g.end();
                r.work.remove(at);
            }
        }
    }

    private static boolean earlier(int k, long chunk) {
        for (int i = 0; i < k; i++) if (running.get(i).work.contains(chunk)) return true;
        return false;
    }

    /** Brings one column to where it is to be at this time. Whether it is done. */
    private static boolean column(SlideBlocks blocks, MudGround g, MudFlow.Chunk hit, int cell, int x, int z, long time) {
        int c = (z & 15) << 4 | x & 15;
        if (g.ground[c] == MudGround.SPARED) return true;
        if (g.ground[c] == MudGround.UNSEEN) {
            SlideBlocks.Look l = blocks.look(x, z);
            int water = l != null && l.water() && !l.built() ? blocks.water(x, z) : MudGround.SPARED;
            if (water >= hit.top[cell] - MudFlow.MOST - HOLE && water < hit.top[cell]) {
                // A river too wide to be filled: the mud runs over it, and it carries off what would have stayed.
                blocks.sweep(x, z, false);
                g.ground[c] = g.top[c] = (short) water;
            } else if (l == null || blocks.spared(x, z) || l.top() >= hit.top[cell] || l.top() < hit.top[cell] - MudFlow.MOST - HOLE) {
                g.ground[c] = MudGround.SPARED;
                return true;
            } else {
                blocks.sweep(x, z, hit.speed[cell] >= 5);
                g.ground[c] = g.top[c] = (short) l.top();
            }
        }
        boolean end = time >= hit.from[cell] + hit.lasts[cell], river = end && blocks.water(x, z, g.ground[c]);
        int want = river ? g.ground[c] : hit.height(cell, g.ground[c], time);
        if (want > g.top[c]) blocks.fill(x, z, want);
        else if (want < g.top[c]) blocks.cut(x, z, want);
        g.top[c] = (short) want;
        if (!end) return false;
        if (river) {
            g.ground[c] = MudGround.SPARED;
            return true;
        }
        if (hit.leaves[cell] == 0) {
            blocks.churn(x, z);
        } else {
            // Stones and trunks it has carried along.
            long h = Mth.getSeed(x, 5, z) >>> 16;
            if (h % 211 == 0) blocks.fill(x, z, want + 1);
            else if (h % 67 == 0) blocks.trunk(x, z, (hit.way[cell] & 3) < 2);
        }
        g.ground[c] = MudGround.SPARED; // done
        return true;
    }

    /** Rain has taken a layer of ash off the slopes it came from. */
    private static void wash(ServerLevel level, LevelChunk c, MudFlow.Chunk hit) {
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int k = 0; k < 256; k++) {
            if ((hit.washed >> (k >> 6) * 4 + (k & 15) / 4 & 1) == 0) continue;
            int x = c.getPos().getMinBlockX() + (k & 15), z = c.getPos().getMinBlockZ() + (k >> 4);
            BlockState s = level.getBlockState(at.set(x, level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1, z));
            if (!s.is(AshBlock.BLOCK)) continue;
            int layers = s.getValue(AshBlock.LAYERS);
            level.setBlock(at.immutable(), layers > 1 ? AshBlock.of(layers - 1) : Blocks.AIR.defaultBlockState(), net.minecraft.world.level.block.Block.UPDATE_CLIENTS | net.minecraft.world.level.block.Block.UPDATE_KNOWN_SHAPE);
        }
    }

    // ---- for those who are there ----

    /** Whoever stands in it is carried along on top of it and hurt, the more the faster and deeper it is. */
    private static void harm(ServerLevel level, Running r, long now) {
        long time = r.time(now);
        List<LivingEntity> in = new ArrayList<>();
        for (Entity e : level.getAllEntities()) if (e instanceof LivingEntity l && l.isAlive() && !l.isSpectator() && r.known().chunks().containsKey(l.chunkPosition().toLong())) in.add(l);
        DamageSource source = null;
        for (LivingEntity e : in) {
            MudFlow.Chunk c = r.known().chunks().get(e.chunkPosition().toLong());
            int cell = (e.getBlockZ() >> 2 & 3) * 4 + (e.getBlockX() >> 2 & 3), k = (e.getBlockZ() & 15) << 4 | e.getBlockX() & 15;
            if (c.from[cell] < 0 || time < c.from[cell] || time > c.from[cell] + c.lasts[cell]) continue;
            LevelChunk chunk = level.getChunkSource().getChunkNow(e.chunkPosition().x, e.chunkPosition().z);
            MudGround g = chunk == null ? null : chunk.getExistingDataOrNull(GROUND.get());
            if (g == null || g.now != r.mud.id() || g.ground[k] == MudGround.UNSEEN || g.ground[k] == MudGround.SPARED) continue;
            int deep = g.top[k] - g.ground[k], top = g.top[k] + 1;
            if (deep < 1 || e.getY() > top + 0.6 || e.getY() < g.ground[k] - 0.5) continue;
            if (source == null) source = level.damageSources().source(HURTS);
            e.hurt(source, (float) Mth.clamp(0.3 * c.speed[cell] * Math.min(deep, 2), 1, 6));
            if (e instanceof ServerPlayer p && p.isCreative() && p.getAbilities().flying) continue;
            if (e.getY() < top && level.noCollision(e, e.getBoundingBox().move(0, top - e.getY(), 0))) e.teleportTo(e.getX(), top, e.getZ());
            double push = Math.min(0.6, c.speed[cell] / 15.0), a = c.way[cell] * Math.PI / 4;
            e.setDeltaMovement(e.getDeltaMovement().scale(0.5).add(Math.cos(a) * push, 0.1, Math.sin(a) * push));
            e.hurtMarked = true;
        }
    }

    /** Before it comes the valley rumbles and its water turns grey; then it roars and throws mud up. */
    private static void show(ServerLevel level, Running r, long time) {
        for (ServerPlayer p : level.players()) {
            List<MudFlow.Place> soon = new ArrayList<>(), here = new ArrayList<>();
            MudFlow.Place near = null;
            double best = Double.MAX_VALUE;
            for (MudFlow.Place at : r.known().places()) {
                double d = Math.hypot(p.getX() - at.x(), p.getZ() - at.z());
                long in = at.from() - time;
                if (d > SEEN || in > FELT || in < -10 * MudFlow.PER_SECOND) continue;
                (in > 0 ? soon : here).add(at);
                if (d < best) { best = d; near = at; }
            }
            if (near == null) continue;
            long in = near.from() - time;
            if (in > 0 && best < WARNED && SlideConfig.warning() && r.warned.add(p.getUUID()))
                p.sendSystemMessage(Component.translatable("message.earth_terrain.mudflow.warning").withStyle(ChatFormatting.YELLOW));
            // It rumbles where it is felt first, and louder the nearer it comes.
            if (level.getGameTime() % (SHOW * 4) == 0) level.playSeededSound(null, near.x(), near.y(), near.z(), SlideSounds.ROAR, SoundSource.BLOCKS,
                    in > 0 ? 1 + 3 * (1 - in / (float) FELT) : 5, in > 0 ? 0.55f : 0.7f + 0.2f * random.nextFloat(), random.nextLong());
            for (int n = 0; n < 8 && !soon.isEmpty(); n++) {
                MudFlow.Place at = soon.get(random.nextInt(soon.size()));
                int x = at.x() + random.nextInt(13) - 6, z = at.z() + random.nextInt(13) - 6;
                if (!level.hasChunk(x >> 4, z >> 4)) continue;
                int y = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
                if (level.getFluidState(new BlockPos(x, y - 1, z)).is(FluidTags.WATER)) send(level, p, GREY, new Vec3(x + 0.5, y + 0.05, z + 0.5), 6, 1.2, 0.05, 0);
            }
            for (int n = 0; n < 6 && !here.isEmpty(); n++) {
                MudFlow.Place at = here.get(random.nextInt(here.size()));
                int x = at.x() + random.nextInt(9) - 4, z = at.z() + random.nextInt(9) - 4;
                if (!level.hasChunk(x >> 4, z >> 4)) continue;
                Vec3 to = new Vec3(x + 0.5, level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) + 0.6, z + 0.5);
                send(level, p, new BlockParticleOption(ParticleTypes.BLOCK, MudBlocks.of(random.nextInt(64))), to, 14, 1.4, 0.5, 0.25);
                if (n < 2) send(level, p, GREY, to.add(0, 0.7, 0), 3, 1.5, 0.6, 0);
            }
        }
    }

    private static void send(ServerLevel level, ServerPlayer p, ParticleOptions what, Vec3 at, int count, double wide, double high, double speed) {
        level.sendParticles(p, what, true, at.x, at.y, at.z, count, wide, high, wide, speed);
    }

    // ---- for /tc volcano ----

    /** Sends one down from the ash of the nearest hot flow, as if just enough rain had fallen. */
    static String start(ServerLevel level, double x, double z) {
        SavedFlows.Flow[] best = {null};
        long now = level.getGameTime();
        Flows.each((f, w) -> {
            if (now >= f.start() && (best[0] == null || Math.hypot(f.x() - x, f.z() - z) < Math.hypot(best[0].x() - x, best[0].z() - z))) best[0] = f;
        });
        SavedFlows.Flow f = best[0];
        if (f == null) return "No fresh ash: send a pyroclastic flow down first (/tc volcano start flow) and wait until it has come.";
        Slopes s = known(f.id());
        if (s == null) return "The ash of the last pyroclastic flow is still being measured, or something went wrong with it (see the log). Try again in some seconds.";
        SavedMud saved = SavedMud.of(level);
        Rain rain = saved.rain.computeIfAbsent(f.id(), k -> new Rain());
        rain.melted = true;
        double needs = MudFlow.needs(s.ash, SlideConfig.mudflows().water > 0 ? SlideConfig.mudflows().water : 1);
        if (!begin(level, saved, f, s, rain, needs)) return "Too little ash is left on the slopes of the volcano at " + f.x() + " " + f.z() + ".";
        return String.format(Locale.ROOT, "A mudflow comes down from the volcano at %d %d about ten seconds after its way is worked out (/tc volcano then says where it runs).", f.x(), f.z());
    }

    /** What is known of them, or null without any ash. */
    public static String about() {
        if (slopes.isEmpty()) return null;
        StringBuilder s = new StringBuilder(String.format(Locale.ROOT, "Mudflows: %d; %.2f ms a tick lately, worst %.1f", running.size(), millis, worst));
        for (Map.Entry<Long, CompletableFuture<Slopes>> e : slopes.entrySet()) {
            Slopes a = known(e.getKey());
            Rain rain = world == null || saved() == null ? null : saved().rain.get(e.getKey());
            if (a != null && rain != null) s.append(String.format(Locale.ROOT, "\n ash of flow %d: %,.0f blocks on slopes, %.1f of %.1f mm of water in six hours, %d mudflows so far", e.getKey(),
                    a.ash.ash() * Math.pow(1 - MudFlow.SHARE, rain.taken), rain.water(), MudFlow.needs(a.ash, Math.max(0.1, SlideConfig.mudflows().water)), rain.taken));
        }
        for (Running r : running) {
            MudFlow f = r.known();
            if (f == null || r.work.isEmpty() && !f.places().isEmpty() && r.mud.start() == SavedFlows.SOON) continue;
            MudFlow.Place a = f.places().isEmpty() ? null : f.places().get(0), b = null;
            for (MudFlow.Place p : f.places()) if (b == null || p.from() > b.from()) b = p;
            if (a != null) s.append(String.format(Locale.ROOT, "\n %d: %,.0f blocks, %.0f blocks long, passes %d %d %d, ends at %d %d %d after %d s; %d loaded chunks to do", r.mud.id(), f.volume(), f.length(),
                    a.x(), a.y(), a.z(), b.x(), b.y(), b.z(), b.from() / MudFlow.PER_SECOND, r.work.size()));
        }
        return s.toString();
    }

    private static SavedMud saved() {
        var server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        return server == null ? null : SavedMud.of(server.overworld());
    }
}
