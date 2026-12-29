package com.earthterrain.volcano.run;

import com.earthterrain.EarthTerrain;
import com.earthterrain.flood.write.FloodWaterBlock;
import com.earthterrain.gen.core.Simplex;
import com.earthterrain.placed.PlayerBlocks;
import com.earthterrain.placed.core.PlacedBlocks.Origin;
import com.earthterrain.volcano.core.Buried;
import com.earthterrain.volcano.core.StreamPlan;
import com.earthterrain.weather.WeatherConfig;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.serialization.Codec;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * Streams that flows and lava bury, and that come back (G4.1.1.16, .18). {@link StreamPlan} says which water, {@link Buried} (kept with each chunk) what stood
 * there and when it opens. Water is only ever filled up to its top, so nothing overflows and nothing in the land's making changes. Server thread.
 */
public final class Buryings {
    /** Blocks changed a tick at most when streams open, and nanoseconds after which it stops earlier; ticks between two looks at the steam. */
    private static final int CHANGES = 400, TIME = 2_000_000, EVERY = 40;
    /** Blocks from which steam is seen, places sent to a player at most, and blocks within which it scalds. */
    private static final int SEEN = 400, MOST = 120, SCALDS = 3;
    /** Blocks round a build that stay as they are with destroyBuilds off. */
    private static final int KEEPS = 2;
    private static final int QUIET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private static final DeferredRegister<AttachmentType<?>> TYPES = DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, EarthTerrain.MODID);
    private static final Supplier<AttachmentType<Buried>> BURIED = TYPES.register("volcano_buried", () -> AttachmentType.builder(() -> new Buried())
            .serialize(Codec.BYTE_BUFFER.xmap(b -> {
                byte[] all = new byte[b.remaining()];
                b.duplicate().get(all);
                try {
                    return Buried.fromBytes(all);
                } catch (RuntimeException e) {
                    EarthTerrain.LOGGER.error("Buried streams of a chunk cannot be read, they stay as they are", e);
                    return new Buried();
                }
            }, c -> ByteBuffer.wrap(c.toBytes())), b -> !b.isEmpty()).build());

    /** Loaded chunks with buried water, and the second at which there is something to do in them. */
    private static final Long2IntOpenHashMap due = new Long2IntOpenHashMap();
    /** Players who were last told of steam. */
    private static final Set<UUID> told = new HashSet<>();
    private static long lastTime = Long.MIN_VALUE;
    private static double millis, worst;

    private Buryings() {}

    static void register(IEventBus modBus, IEventBus game) {
        TYPES.register(modBus);
        game.addListener((ChunkEvent.Load e) -> {
            if (!(e.getLevel() instanceof ServerLevel l) || l.dimension() != Level.OVERWORLD || !(e.getChunk() instanceof LevelChunk c)) return;
            Buried b = c.getExistingDataOrNull(BURIED.get());
            if (b != null && !b.isEmpty()) due.put(c.getPos().toLong(), 0);
        });
        game.addListener((ChunkEvent.Unload e) -> {
            if (e.getLevel() instanceof ServerLevel l && l.dimension() == Level.OVERWORLD) due.remove(e.getChunk().getPos().toLong());
        });
        game.addListener((ServerTickEvent.Post e) -> tick(e.getServer().overworld()));
        game.addListener((ServerStoppedEvent e) -> {
            due.clear();
            told.clear();
            lastTime = Long.MIN_VALUE;
            millis = worst = 0;
            Beds.forget();
        });
    }

    /** A clock in ticks that goes with the day, over nights slept through too, and never back. */
    private static final class Clock extends SavedData {
        private static final Factory<Clock> FACTORY = new Factory<>(Clock::new, (t, r) -> {
            Clock c = new Clock();
            c.ticks = t.getLong("ticks");
            return c;
        });
        long ticks;

        static Clock of(ServerLevel level) {
            return level.getDataStorage().computeIfAbsent(FACTORY, "earth_terrain_buried");
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            tag.putLong("ticks", ticks);
            return tag;
        }
    }

    /** The buried water of a chunk, or null. */
    static Buried of(LevelChunk chunk) {
        return chunk.getExistingDataOrNull(BURIED.get());
    }

    private static int seconds(ServerLevel level) {
        return (int) Math.min(Buried.NEVER - 1, Clock.of(level).ticks / 20);
    }

    private static void tick(ServerLevel level) {
        if (level == null) return;
        long time = level.getDayTime(), gone = lastTime == Long.MIN_VALUE ? 0 : Math.max(0, time - lastTime);
        lastTime = time;
        if (gone > 0) {
            Clock c = Clock.of(level);
            c.ticks += gone;
            c.setDirty();
        }
        if (due.isEmpty() && told.isEmpty()) return;
        long t0 = System.nanoTime();
        int now = seconds(level);
        if (level.getGameTime() % 10 == 0) open(level, now, t0 + TIME);
        if (level.getGameTime() % EVERY == 0) steam(level, now);
        double ms = (System.nanoTime() - t0) / 1e6;
        millis += (ms - millis) * 0.02;
        worst = Math.max(worst * 0.999, ms);
    }

    private static void open(ServerLevel level, int now, long stop) {
        List<Long> ready = new ArrayList<>();
        for (var e : due.long2IntEntrySet()) if (e.getIntValue() <= now) ready.add(e.getLongKey());
        int left = CHANGES;
        for (long k : ready) {
            if (left <= 0 || System.nanoTime() > stop) return;
            LevelChunk c = level.getChunkSource().getChunkNow(ChunkPos.getX(k), ChunkPos.getZ(k));
            // Water that comes back may run over the edge, and hot rock on its way comes first.
            if (c == null || !Flows.surrounded(level, c.getPos().x, c.getPos().z) || Lavas.runs(c.getPos().getWorldPosition()) || Flows.comes(k) || LostTops.waits(k)) continue;
            Buried b = c.getExistingDataOrNull(BURIED.get());
            if (b == null) {
                due.remove(k);
                continue;
            }
            int done = b.sync(c.getPos().x, c.getPos().z, now, left, new WorldBlocks(level), p -> blast(level, c.getPos(), p));
            left -= done;
            c.setUnsaved(true);
            if (b.isEmpty()) due.remove(k);
            else due.put(k, Math.max(now + 1, b.next(now)));
        }
    }

    /** Steam has thrown a pit out. No damage: it is a small one. */
    private static void blast(ServerLevel level, ChunkPos chunk, int c) {
        if (level.random.nextInt(6) != 0) return;
        double x = chunk.getMinBlockX() + (c & 15) + 0.5, z = chunk.getMinBlockZ() + (c >> 4) + 0.5;
        double y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, (int) Math.floor(x), (int) Math.floor(z)) + 0.5;
        level.sendParticles(ParticleTypes.POOF, x, y, z, 12, 0.8, 1, 0.8, 0.2);
        level.playSound(null, x, y, z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 1.5f, 0.6f + 0.2f * level.random.nextFloat());
    }

    // ---- filling ----

    /**
     * A pyroclastic flow fills what it can of the water in one 4 x 4 cell and lays ash on it. Water that would be open again by now is left alone.
     *
     * @param ago ticks since it came
     * @return blocks changed
     */
    static int flow(ServerLevel level, LevelChunk chunk, StreamPlan plan, int cell, int parcels, int ash, long ago) {
        return fill(level, chunk, plan, cell, parcels, ash, ago, Buried.FLOW);
    }

    /** The same for a mudflow, without ash: 14 wide streams if it is large, else 6 wide ones. Mud is soft: they are back after 3 to 10 days. */
    static int mud(ServerLevel level, LevelChunk chunk, StreamPlan plan, int cell, boolean large, long ago) {
        return fill(level, chunk, plan, cell, large ? 60 : StreamPlan.LEAST, 0, ago, Buried.MUD);
    }

    private static int fill(ServerLevel level, LevelChunk chunk, StreamPlan plan, int cell, int parcels, int ash, long ago, int by) {
        if (plan.none() || parcels < StreamPlan.LEAST) return 0;
        int now = seconds(level), since = now - (int) (ago / 20), done = 0;
        Buried b = null;
        AABB lift = null;
        ChunkPos at = chunk.getPos();
        WorldBlocks w = new WorldBlocks(level);
        for (int n = 0; n < 16; n++) {
            int c = (cell / 4 * 4 + n / 4) * 16 + cell % 4 * 4 + n % 4;
            if (!plan.flowFills(c, parcels)) continue;
            boolean mud = by == Buried.MUD;
            int opens = since + (int) ((mud ? Math.min(10, 3 + 0.3 * plan.flowOpens(c)) : plan.flowOpens(c)) * Buried.DAY), x = at.getMinBlockX() + (c & 15), z = at.getMinBlockZ() + (c >> 4);
            if (opens <= now || !w.may(x, plan.bed[c], plan.top[c], z)) continue;
            if (b == null) b = chunk.getData(BURIED.get());
            int d = b.fill(at.x, at.z, c, plan.bed[c], plan.top[c], plan.fall[c], by, since, opens, mud ? 0 : plan.pit(c), since + (int) (plan.blast(c) * Buried.DAY), plan.brook(c), w);
            if (d == 0) continue;
            done += d;
            BlockPos over = new BlockPos(x, plan.top[c] + 1, z);
            BlockState layer = AshBlock.of(Math.max(1, Math.min(2, ash)));
            if (ash > 0 && level.getBlockState(over).isAir() && layer.canSurvive(level, over)) level.setBlock(over, layer, QUIET);
            lift = with(lift, x, plan, c, z);
        }
        if (done > 0) filled(level, chunk, b, lift);
        return done;
    }

    /** Whether lava may harden in a column of water: no build that is spared stands close by. */
    static boolean may(ServerLevel level, StreamPlan plan, int c, int x, int z) {
        return new WorldBlocks(level).may(x, plan.bed[c], plan.top[c], z);
    }

    /** Lava hardens in a column of water, up to its top. False if that is not to be. */
    static boolean lava(ServerLevel level, LevelChunk chunk, StreamPlan plan, int c, long ago) {
        ChunkPos at = chunk.getPos();
        int x = at.getMinBlockX() + (c & 15), z = at.getMinBlockZ() + (c >> 4), since = seconds(level) - (int) (ago / 20);
        WorldBlocks w = new WorldBlocks(level);
        if (plan.none() || !plan.lavaFills(c) || !w.may(x, plan.bed[c], plan.top[c], z)) return false;
        Buried b = chunk.getData(BURIED.get());
        if (b.fill(at.x, at.z, c, plan.bed[c], plan.top[c], plan.fall[c], Buried.LAVA, since, opens(plan, c, since), 0, 0, plan.brook(c), w) == 0) return false;
        if (level.random.nextInt(8) == 0) level.playSound(null, new BlockPos(x, plan.top[c], z), SoundEvents.LAVA_EXTINGUISH, SoundSource.BLOCKS, 0.7f, 0.7f + 0.3f * level.random.nextFloat());
        filled(level, chunk, b, with(null, x, plan, c, z));
        return true;
    }

    /** Lava comes over a column on dry blocks: if that is a buried stream, it opens later. */
    static void over(ServerLevel level, LevelChunk chunk, StreamPlan plan, int c, long ago) {
        Buried b = chunk.getExistingDataOrNull(BURIED.get());
        int since = seconds(level) - (int) (ago / 20);
        if (b != null && b.again(c, Buried.LAVA, since, opens(plan, c, since))) filled(level, chunk, b, null);
    }

    private static int opens(StreamPlan plan, int c, int since) {
        double days = plan.lavaOpens(c);
        return Double.isInfinite(days) ? Buried.NEVER : since + (int) (days * Buried.DAY);
    }

    private static AABB with(AABB old, int x, StreamPlan plan, int c, int z) {
        AABB a = new AABB(x, plan.bed[c] + 1, z, x + 1, plan.top[c] + 1, z + 1);
        return old == null ? a : old.minmax(a);
    }

    private static void filled(ServerLevel level, LevelChunk chunk, Buried b, AABB lift) {
        chunk.setUnsaved(true);
        due.put(chunk.getPos().toLong(), 0);
        if (lift == null) return;
        // Whoever was in the water stands on top of it now.
        for (Entity e : level.getEntities((Entity) null, lift, o -> !o.isSpectator() && !o.noPhysics)) {
            AABB box = e.getBoundingBox();
            if (level.noCollision(e, box.deflate(1e-3))) continue;
            for (int up = 1; up <= 24; up++) {
                double y = Math.floor(e.getY()) + up;
                if (!level.noCollision(e, box.move(0, y - e.getY(), 0))) continue;
                e.teleportTo(e.getX(), y + 0.3, e.getZ()); // over the ash
                break;
            }
        }
    }

    /** The blocks of the level, as {@link Buried} sees them. */
    private static final class WorldBlocks implements Buried.World {
        private final ServerLevel level;
        private final boolean builds = WeatherConfig.destroyBuilds();
        private final BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();

        WorldBlocks(ServerLevel level) {
            this.level = level;
        }

        /** Whether water may be filled there: with builds spared, none of a player stands close by. */
        boolean may(int x, int bed, int top, int z) {
            if (builds) return true;
            for (int i = -KEEPS; i <= KEEPS; i++) for (int j = -KEEPS; j <= KEEPS; j++) for (int y = bed; y <= top + KEEPS; y++) {
                BlockState s = level.getBlockState(at.set(x + i, y, z + j));
                if (s.isAir() || !s.getFluidState().isEmpty()) continue;
                if (LavaBlocks.spared(level, at, s)) return false;
            }
            return true;
        }

        @Override
        public Buried.Kind kind(int x, int y, int z) {
            BlockState s = level.getBlockState(at.set(x, y, z));
            if (s.isAir()) return Buried.Kind.AIR;
            if (s.is(FloodWaterBlock.BLOCK.get())) return Buried.Kind.AIR;
            if (PlayerBlocks.origin(level, at) == Origin.PLAYER) return Buried.Kind.OTHER;
            if (wet(s)) return Buried.Kind.WATER;
            if (s.is(Blocks.TUFF) || s.is(Blocks.GRAVEL) || s.is(Blocks.MUD) || s.is(Blocks.PACKED_MUD) || s.is(Blocks.COARSE_DIRT)) return Buried.Kind.FILL;
            return LavaBlocks.loose(s) ? Buried.Kind.LOOSE : Buried.Kind.OTHER;
        }

        /** Water, ice, or what grows in water. */
        private boolean wet(BlockState s) {
            return s.is(BlockTags.ICE) || s.getFluidState().is(FluidTags.WATER) && !s.is(FloodWaterBlock.BLOCK.get()) && s.getCollisionShape(level, at).isEmpty();
        }

        @Override
        public String water(int x, int y, int z) {
            BlockState s = level.getBlockState(at.set(x, y, z));
            if (!wet(s) || PlayerBlocks.origin(level, at) == Origin.PLAYER) return null;
            // Ice comes back by itself, if it is cold then.
            return BlockStateParser.serialize(s.is(BlockTags.ICE) ? Blocks.WATER.defaultBlockState() : s);
        }

        @Override
        public void put(int x, int y, int z, String water) {
            BlockState s;
            try {
                s = BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK.asLookup(), water, false).blockState();
            } catch (CommandSyntaxException e) {
                s = Blocks.WATER.defaultBlockState(); // a plant of a mod that is gone
            }
            set(x, y, z, s);
        }

        @Override
        public void fill(int x, int y, int z, int by) {
            if (by == Buried.MUD) {
                set(x, y, z, MudBlocks.of(x, y, z));
                return;
            }
            boolean patch = Simplex.hash01(0x46494C4CL + (y >> 1), x >> 1, z >> 1) < 0.25;
            set(x, y, z, (by == Buried.LAVA ? patch ? Blocks.BASALT : Blocks.BLACKSTONE : patch ? Blocks.GRAVEL : Blocks.TUFF).defaultBlockState());
        }

        @Override
        public void clear(int x, int y, int z) {
            set(x, y, z, Blocks.AIR.defaultBlockState());
        }

        private void set(int x, int y, int z, BlockState s) {
            BlockPos p = new BlockPos(x, y, z);
            level.setBlock(p, s, QUIET);
            // Nobody else hears of it, but water that runs has to look whether it still may, and still water beside a gap whether it can.
            for (Direction d : Direction.values()) {
                var f = level.getFluidState(at.setWithOffset(p, d));
                if (f.is(FluidTags.WATER) && level.getBlockState(at).is(Blocks.WATER) && (!f.isSource() || s.isAir())) level.scheduleTick(at.immutable(), f.getType(), f.getType().getTickDelay(level));
            }
        }
    }

    // ---- steam ----

    /** Tells players of the steam round them, and scalds those who stand in it. */
    private static void steam(ServerLevel level, int now) {
        List<int[]> places = new ArrayList<>();
        for (long k : due.keySet()) {
            LevelChunk c = level.getChunkSource().getChunkNow(ChunkPos.getX(k), ChunkPos.getZ(k));
            Buried b = c == null ? null : c.getExistingDataOrNull(BURIED.get());
            if (b == null) continue;
            int x0 = c.getPos().getMinBlockX(), z0 = c.getPos().getMinBlockZ();
            b.steam(now, (at, y, strength) -> places.add(new int[]{x0 + (at & 15), y + 1, z0 + (at >> 4), (int) Math.ceil(strength * 100)}));
        }
        for (ServerPlayer p : level.players()) {
            Comparator<int[]> near = Comparator.comparingDouble(s -> p.distanceToSqr(s[0], s[1], s[2]));
            // Far off every place counts for more: fewer are enough, and always the same.
            List<int[]> list = places.stream().filter(s -> {
                double d = p.distanceToSqr(s[0], s[1], s[2]);
                return d < SEEN * SEEN && (d < 48 * 48 || Simplex.hash01(0x53544DL, s[0] >> 2, s[2] >> 2) < 0.3);
            }).sorted(near).limit(MOST).toList();
            if (!p.isCreative() && !p.isSpectator() && list.stream().anyMatch(s -> s[3] > 30 && Math.abs(p.getX() - s[0] - 0.5) < SCALDS && Math.abs(p.getZ() - s[2] - 0.5) < SCALDS && Math.abs(p.getY() - s[1]) < SCALDS))
                p.hurt(level.damageSources().hotFloor(), 1);
            if (list.isEmpty() ? told.remove(p.getUUID()) : told.add(p.getUUID()) || true) PacketDistributor.sendToPlayer(p, new SteamSync(list));
        }
        told.removeIf(id -> level.getServer().getPlayerList().getPlayer(id) == null);
    }

    /** For /tc volcano: buried streams in the loaded land, or null without any. */
    public static String about(ServerLevel level) {
        if (due.isEmpty()) return null;
        int columns = 0;
        for (long k : due.keySet()) {
            LevelChunk c = level.getChunkSource().getChunkNow(ChunkPos.getX(k), ChunkPos.getZ(k));
            Buried b = c == null ? null : c.getExistingDataOrNull(BURIED.get());
            if (b != null) columns += b.size();
        }
        return String.format(Locale.ROOT, "Buried water: %,d columns in %d loaded chunks; %.2f ms a tick lately, worst %.1f", columns, due.size(), millis, worst);
    }
}
