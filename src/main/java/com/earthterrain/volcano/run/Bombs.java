package com.earthterrain.volcano.run;

import com.earthterrain.gen.core.Simplex;
import com.earthterrain.gen.core.Volcanoes.Volcano;
import com.earthterrain.volcano.core.Bomb;
import com.earthterrain.volcano.core.BombStrike;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Volcanic bombs in the running world (G4.1.1.10). The server throws them, follows each arc through the blocks that are loaded, never loading any, and says
 * where they strike; the pits are dug under a budget. They are not saved: those in the air at a stop are gone.
 */
public final class Bombs {
    /** Blocks changed a tick at most, and nanoseconds after which it stops earlier; bombs in the air at most. */
    private static final int CHANGES = 200, TIME = 3_000_000, MOST = 200;
    /** Ticks an erupting volcano is remembered after it was last seen near a player. */
    private static final int FORGET = 100;

    private record Vent(Volcano volcano, int y, double strength, long seen) {}

    private static final Map<Long, Vent> vents = new HashMap<>();
    private static final Map<Bomb, Volcano> flying = new HashMap<>();
    private static final ArrayDeque<BombStrike> strikes = new ArrayDeque<>();
    private static int next, struck;
    private static double worst;

    private Bombs() {}

    static void register(IEventBus game) {
        game.addListener((ServerTickEvent.Post e) -> tick(e.getServer().overworld()));
        game.addListener((ServerStoppedEvent e) -> {
            vents.clear();
            flying.clear();
            strikes.clear();
            next = struck = 0;
            worst = 0;
        });
    }

    /** A volcano near a player erupts, with its vent at y. */
    static void erupts(ServerLevel level, Volcano v, int y, double strength) {
        vents.put(v.key(), new Vent(v, y, strength, level.getGameTime()));
    }

    /** Throws some at once. */
    static void salvo(ServerLevel level, Volcano v, int y, int n, double strength) {
        long now = level.getGameTime();
        fly(level, v, Bomb.salvo(v, y, Simplex.mix(v.key() ^ now), n, strength, next, now));
        next += n;
    }

    /** Throws one that comes down at a place; seconds it takes. */
    static double at(ServerLevel level, Volcano v, int y, Vec3 to) {
        Bomb b = Bomb.at(next++, level.getGameTime(), v.x(), y + 1, v.z(), to.x, to.y, to.z, 1.05, 1.4);
        fly(level, v, List.of(b));
        return Math.hypot(to.x - v.x(), to.z - v.z()) / Math.max(1e-3, Math.hypot(b.vx(), b.vz()));
    }

    private static void fly(ServerLevel level, Volcano v, List<Bomb> all) {
        if (flying.size() + all.size() > MOST) return;
        for (Bomb b : all) flying.put(b, v);
        send(level, v, new BombSync(all, List.of()));
    }

    private static void send(ServerLevel level, Volcano v, BombSync what) {
        for (ServerPlayer p : level.players()) if (Math.hypot(p.getX() - v.x(), p.getZ() - v.z()) <= Volcanism.REACH) PacketDistributor.sendToPlayer(p, what);
    }

    private static void tick(ServerLevel level) {
        if (level == null || vents.isEmpty() && flying.isEmpty() && strikes.isEmpty()) return;
        long t0 = System.nanoTime(), now = level.getGameTime();
        vents.values().removeIf(v -> now - v.seen > FORGET || now < v.seen);
        for (Vent v : List.copyOf(vents.values())) {
            int n = Bomb.due(v.volcano.key(), now, v.volcano.shield(), v.strength);
            if (n > 0) salvo(level, v.volcano, v.y, n, v.strength);
        }
        Map<Volcano, List<BombSync.Hit>> hits = new HashMap<>();
        // Hurting somebody may run other mods' code, which may throw bombs: so a copy.
        for (Map.Entry<Bomb, Volcano> e : List.copyOf(flying.entrySet())) {
            Bomb b = e.getKey();
            BombSync.Hit h = move(level, b, e.getValue(), now);
            if (h == null) continue;
            flying.remove(b);
            hits.computeIfAbsent(e.getValue(), k -> new ArrayList<>()).add(h);
        }
        hits.forEach((v, h) -> send(level, v, new BombSync(List.of(), h)));
        int left = CHANGES;
        BombBlocks blocks = new BombBlocks(level);
        while (left > 0 && !strikes.isEmpty() && System.nanoTime() - t0 < TIME) {
            // Few at a time, to look at the clock between them.
            left -= Math.max(1, strikes.peek().lay(blocks, Math.min(left, 20)));
            if (strikes.peek().done()) strikes.poll();
        }
        worst = Math.max(worst * 0.999, (System.nanoTime() - t0) / 1e6);
    }

    /** One tick of its way; where it came down, or null if it flies on. */
    private static BombSync.Hit move(ServerLevel level, Bomb b, Volcano v, long now) {
        double t1 = b.time(now), t0 = Math.max(0, t1 - 0.05);
        if (t1 <= 0) return null;
        double way = Math.sqrt(b.vx() * b.vx() + b.vz() * b.vz() + Math.pow(b.vy() - Bomb.G * t1, 2)) * 0.05;
        int steps = Math.max(1, (int) Math.ceil(way * 2.5));
        for (int k = 1; k <= steps; k++) {
            double t = t0 + (t1 - t0) * k / steps, x = b.x(t), y = b.y(t), z = b.z(t);
            BlockPos at = BlockPos.containing(x, y, z);
            LevelChunk c = level.getChunkSource().getChunkNow(at.getX() >> 4, at.getZ() >> 4);
            boolean falls = b.vy() < Bomb.G * t;
            if (c == null) {
                if (t > Bomb.LASTS || falls && y < Bomb.ground(v, Math.hypot(x - v.x(), z - v.z()))) return new BombSync.Hit(b.id(), now, x, y, z, true);
                continue;
            }
            if (t > Bomb.LASTS || y < level.getMinBuildHeight()) return new BombSync.Hit(b.id(), now, x, y, z, false);
            // On its way up it leaves the vent, whatever stands there.
            if (y >= level.getMaxBuildHeight() || !falls && t < 1) continue;
            BlockState s = c.getBlockState(at);
            if (s.is(net.minecraft.tags.BlockTags.LEAVES)) continue; // straight through
            if (!s.getFluidState().isEmpty() || !s.getCollisionShape(level, at).isEmpty()) return strike(level, b, at, new Vec3(x, y, z), s, now);
        }
        // Somebody in the air in its way.
        Vec3 here = new Vec3(b.x(t1), b.y(t1), b.z(t1));
        for (Entity e : level.getEntities((Entity) null, new AABB(new Vec3(b.x(t0), b.y(t0), b.z(t0)), here).inflate(b.size()), e -> e instanceof LivingEntity && e.isAlive() && !e.isSpectator())) {
            e.hurt(level.damageSources().explosion(null, null), 20);
        }
        return null;
    }

    private static BombSync.Hit strike(ServerLevel level, Bomb b, BlockPos at, Vec3 where, BlockState hit, long now) {
        boolean ground = hit.getFluidState().isEmpty();
        BombSync.Hit h = new BombSync.Hit(b.id(), now, where.x, where.y, where.z, ground);
        // At the edge of the loaded land nothing changes, as that would load the chunks beside it.
        if (!Flows.surrounded(level, at.getX() >> 4, at.getZ() >> 4)) return h;
        struck++;
        // From over the ground, so the block it hit does not shield everybody.
        Vec3 from = where.add(0, 1, 0);
        for (Entity e : level.getEntities((Entity) null, new AABB(where, where).inflate(b.reach()), e -> e.isAlive() && !e.isSpectator() && e instanceof LivingEntity
                && (com.earthterrain.weather.WeatherConfig.destroyBuilds() || !(e instanceof net.minecraft.world.entity.decoration.ArmorStand)))) {
            double a = b.harm(e.getBoundingBox().distanceToSqr(where) <= 0 ? 0 : Math.sqrt(e.getBoundingBox().distanceToSqr(where)));
            double seen = e.getBoundingBox().distanceToSqr(where) < 1 ? 1 : Explosion.getSeenPercent(from, e);
            if (a * seen < 0.5) continue;
            if (!e.hurt(level.damageSources().explosion(null, null), (float) (a * seen))) continue;
            if (ground && a > 8) e.igniteForSeconds(4);
            Vec3 away = e.position().subtract(where).multiply(1, 0, 1).normalize();
            e.push(away.x * 0.04 * a * seen, 0.02 * a * seen, away.z * 0.04 * a * seen);
            e.hurtMarked = true;
        }
        if (ground) strikes.add(new BombStrike(new BombBlocks(level), at.getX(), at.getY(), at.getZ(), b.size(), Simplex.mix(b.id() * 31L + b.start()), BombBlocks.fires(level)));
        return h;
    }

    /** For /tc volcano: what the bombs do and cost, or null without any. */
    public static String about() {
        if (vents.isEmpty() && flying.isEmpty()) return null;
        return String.format(Locale.ROOT, "Bombs: %d in the air, %d came down on loaded land; worst %.1f ms a tick", flying.size(), struck, worst);
    }
}
