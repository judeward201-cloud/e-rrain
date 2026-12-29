package com.earthterrain.hazard;

import com.earthterrain.EarthTerrain;
import com.earthterrain.hazard.core.HailRules;
import com.earthterrain.hazard.core.Hazard;
import com.earthterrain.hazard.core.StormPower;
import com.earthterrain.placed.PlayerBlocks;
import com.earthterrain.placed.core.PlacedBlocks.Origin;
import com.earthterrain.weather.GameWeather;
import com.earthterrain.weather.core.SurfaceWeather;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.network.PacketDistributor;

/** Hail in our overworld (G2.5.1): where the simulation lets it fall, near players only. Server thread. */
final class Hail {
    private static final ResourceKey<DamageType> DAMAGE = ResourceKey.create(Registries.DAMAGE_TYPE, ResourceLocation.fromNamespaceAndPath(EarthTerrain.MODID, "hail"));
    /** Ticks between two looks at the weather over the players, and between two rounds of hurting. */
    private static final int LOOK = 20, HURT = 40;
    private static final int TEST_REACH = 128;

    private record Spot(ServerPlayer player, int x, int z, double power) {}

    /** /tc hazard hail: hail without a storm round a place. */
    private record Test(int x, int z, double power, long until) {}

    private final List<Spot> spots = new ArrayList<>();
    private final Map<UUID, Float> told = new HashMap<>();
    private Test test;
    long hits, nanos, ticks;

    /** How hard it hails on this place, 0 to 1, whatever is above it. */
    double power(ServerLevel level, int x, int y, int z) {
        Test t = test;
        if (t != null && Math.hypot(x - t.x, z - t.z) <= TEST_REACH) return t.power;
        SurfaceWeather.Storm s = GameWeather.hailAt(level, new BlockPos(x, y, z));
        return s == null ? 0 : StormPower.hail(s.instability(), s.precip());
    }

    void test(ServerLevel level, BlockPos at, double power, int ticks) {
        test = power <= 0 ? null : new Test(at.getX(), at.getZ(), power, level.getGameTime() + ticks);
    }

    void tick(ServerLevel level) {
        long time = level.getGameTime();
        if (test != null && (time >= test.until || time < test.until - 72000)) test = null;
        boolean on = HazardConfig.on(Hazard.HAIL);
        if (level.getServer().getTickCount() % LOOK == 0) look(level, on);
        if (spots.isEmpty() || !on) return;
        long t0 = System.nanoTime();
        RandomSource r = level.random;
        for (int i = 0; i < spots.size(); i++) {
            Spot s = spots.get(i);
            double n = HailRules.hits(s.power);
            for (int k = (int) n + (r.nextDouble() < n - (int) n ? 1 : 0); k > 0; k--) {
                int dx = r.nextInt(2 * HailRules.RADIUS + 1) - HailRules.RADIUS, dz = r.nextInt(2 * HailRules.RADIUS + 1) - HailRules.RADIUS;
                if (dx * dx + dz * dz <= HailRules.RADIUS * HailRules.RADIUS && first(i, s.x + dx, s.z + dz)) hit(level, s.x + dx, s.z + dz, r);
            }
        }
        if (level.getServer().getTickCount() % HURT == 0) hurt(level, r);
        nanos += System.nanoTime() - t0;
        ticks++;
    }

    private void look(ServerLevel level, boolean on) {
        spots.clear();
        told.keySet().removeIf(id -> level.getPlayerByUUID(id) == null);
        for (ServerPlayer p : level.players()) {
            BlockPos at = p.blockPosition();
            double power = on ? power(level, at.getX(), at.getY(), at.getZ()) : 0;
            if (power > 0) spots.add(new Spot(p, at.getX(), at.getZ(), power));
            Float before = power > 0 ? told.put(p.getUUID(), (float) power) : told.remove(p.getUUID());
            if (power > 0 || before != null) PacketDistributor.sendToPlayer(p, new HailSync((float) power));
        }
    }

    /** Players close together share their circles, so their fields are not hit twice as often. */
    private boolean first(int i, int x, int z) {
        for (int k = 0; k < i; k++) {
            long dx = x - spots.get(k).x, dz = z - spots.get(k).z;
            if (dx * dx + dz * dz <= HailRules.RADIUS * HailRules.RADIUS) return false;
        }
        return true;
    }

    /** One hailstone that matters: on the topmost block of a column. */
    private void hit(ServerLevel level, int x, int z, RandomSource r) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        if (chunk == null) return;
        BlockPos pos = new BlockPos(x, chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15), z);
        BlockState s = chunk.getBlockState(pos);
        boolean crop = s.getBlock() instanceof CropBlock || s.getBlock() instanceof StemBlock, leaf = s.getBlock() instanceof LeavesBlock;
        boolean glass = !crop && !leaf && (s.is(Tags.Blocks.GLASS_BLOCKS) || s.is(Tags.Blocks.GLASS_PANES)) && !s.is(Tags.Blocks.GLASS_BLOCKS_TINTED);
        if (!crop && !leaf && !glass) return;
        double power = power(level, x, pos.getY(), z), roll = r.nextDouble();
        if (power <= 0) return;
        hits++;
        if (crop) {
            BlockState back = younger(s, power, roll);
            if (back != s) level.setBlock(pos, back, 2);
        } else if (leaf ? HailRules.takesLeaf(roll) && !planted(level, pos, s)
                : HailRules.breaksGlass(power, roll) && HazardConfig.damageBuilds()) level.destroyBlock(pos, false);
    }

    /** The crop some stages younger, or the same state if it is a seedling already. */
    static BlockState younger(BlockState s, double power, double roll) {
        if (s.getBlock() instanceof CropBlock c) {
            int age = c.getAge(s), to = HailRules.age(age, power, roll);
            return to == age ? s : c.getStateForAge(to);
        }
        int age = s.getValue(StemBlock.AGE), to = HailRules.age(age, power, roll);
        return to == age ? s : s.setValue(StemBlock.AGE, to);
    }

    /** Leaves somebody put there. In old worlds that is not known, but such leaves never decay, and those of most trees do. */
    private static boolean planted(ServerLevel level, BlockPos pos, BlockState s) {
        Origin o = PlayerBlocks.origin(level, pos);
        return o == Origin.PLAYER || o == Origin.UNKNOWN && s.getValue(LeavesBlock.PERSISTENT);
    }

    private void hurt(ServerLevel level, RandomSource r) {
        Set<LivingEntity> seen = new HashSet<>();
        DamageSource hail = level.damageSources().source(DAMAGE);
        for (Spot s : spots) {
            if (s.player.serverLevel() != level) continue;
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(s.player.blockPosition()).inflate(HailRules.RADIUS, 32, HailRules.RADIUS)))
                if (seen.add(e)) hurt(level, e, hail, r);
        }
    }

    private void hurt(ServerLevel level, LivingEntity e, DamageSource hail, RandomSource r) {
        if (e instanceof ArmorStand || !e.isAlive()) return;
        int x = e.getBlockX(), z = e.getBlockZ();
        double head = e.getBoundingBox().maxY;
        double power = power(level, x, e.getBlockY(), z);
        if (r.nextDouble() >= HailRules.hurtChance(power) || level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) > head) return;
        float d = HailRules.damage(power, e.getHealth(), e.getMaxHealth());
        if (d > 0) e.hurt(hail, d);
    }

    void clear() {
        spots.clear();
        told.clear();
        test = null;
    }
}
