package com.earthterrain.compat.sable;

import com.earthterrain.EarthTerrain;
import com.earthterrain.weather.WeatherConfig;
import com.earthterrain.weather.WeatherManager;
import com.earthterrain.weather.core.SurfaceWeather;
import com.earthterrain.weather.core.WindExposure;
import com.earthterrain.weather.core.WindForce;
import dev.ryanhcode.sable.api.physics.force.ForceGroup;
import dev.ryanhcode.sable.api.physics.force.ForceGroups;
import dev.ryanhcode.sable.api.physics.force.QueuedForceGroup;
import dev.ryanhcode.sable.api.physics.mass.MassData;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.neoforge.event.ForgeSablePrePhysicsTickEvent;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.joml.Vector3d;

/**
 * The simulated wind pushes Sable ships (Create Aeronautics airships and planes), G2.6.2. Before each physics step every
 * ship gets a drag force toward the wind at eight parts of its bounding box, scaled by how exposed each part is, parked or
 * flying. Only forces are applied, through Sable's public API: collisions, friction and mass stay Sable's business.
 * Loaded only when the Sable mod is present.
 */
public final class SableWind {
    private SableWind() {}

    /** Parts per ship: 2 × 2 × 2 of its bounding box, each at the middle of its octant. */
    private static final int PARTS = 8;
    /** Exposure is looked at again after this many game ticks. */
    private static final int RECHECK_TICKS = 20;
    /** A parked, still ship is left alone (so it can go to sleep) while the wind could speed it up by less than this, blocks/s². */
    private static final double PARKED_MIN_PUSH = 1.0;
    private static final double STILL = 0.05;

    private static final DeferredRegister<ForceGroup> GROUPS = DeferredRegister.create(ForceGroups.REGISTRY_KEY, EarthTerrain.MODID);
    private static final DeferredHolder<ForceGroup, ForceGroup> WIND = GROUPS.register("wind", () -> new ForceGroup(
            Component.translatable("force_group.earth_terrain.wind"),
            Component.translatable("force_group.earth_terrain.wind.description"), 0x9FD8E8, true));

    private static final class Ship {
        final double[] exposure = new double[PARTS];
        long checked = Long.MIN_VALUE;
        boolean grounded;
        SurfaceWeather.Wind wind;
    }

    private static final Map<UUID, Ship> SHIPS = new HashMap<>();

    public static void register(IEventBus modBus) {
        GROUPS.register(modBus);
        NeoForge.EVENT_BUS.addListener(SableWind::prePhysics);
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent e) -> SHIPS.clear());
        EarthTerrain.LOGGER.info("Sable found: the simulated wind pushes ships");
    }

    private static void prePhysics(ForgeSablePrePhysicsTickEvent event) {
        ServerLevel level = event.getPhysicsSystem().getLevel();
        if (level.dimension() != Level.OVERWORLD || !WeatherConfig.shipWind()) return;
        WeatherManager weather = WeatherManager.get();
        SurfaceWeather.Snapshots snap = weather == null ? null : weather.snapshot();
        if (snap == null) return;
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) return;
        long now = level.getGameTime();
        for (ServerSubLevel ship : container.getAllSubLevels()) {
            if (!ship.isRemoved()) push(level, snap, ship, now, event.getTimeStep());
        }
        if (SHIPS.size() > 32 && now % 1200 == 0) SHIPS.values().removeIf(s -> now - s.checked > 1200);
    }

    private static void push(ServerLevel level, SurfaceWeather.Snapshots snap, ServerSubLevel ship, long now, double dt) {
        MassData mass = ship.getMassTracker();
        if (mass == null || mass.isInvalid() || !(mass.getMass() > 0)) return;
        BoundingBox3dc box = ship.boundingBox();
        double sx = box.maxX() - box.minX(), sy = box.maxY() - box.minY(), sz = box.maxZ() - box.minZ();
        if (!(sx > 0 && sy > 0 && sz > 0)) return;

        Ship s = SHIPS.computeIfAbsent(ship.getUniqueId(), id -> new Ship());
        if (s.checked == Long.MIN_VALUE || now - s.checked >= RECHECK_TICKS || now < s.checked) {
            s.checked = now;
            s.wind = snap.windAt((box.minX() + box.maxX()) / 2, (box.minY() + box.maxY()) / 2, (box.minZ() + box.maxZ()) / 2);
            if (s.wind != null) look(level, s, box, sx, sy, sz);
        }
        if (s.wind == null) return;

        Vector3d v = ship.latestLinearVelocity;
        double time = now / 20.0, gusts = WeatherConfig.shipGusts(), factor = WeatherConfig.shipForce();
        double shipPhase = (ship.getUniqueId().hashCode() & 1023) / 163.0, partMass = mass.getMass() / PARTS;
        double[] impulse = new double[PARTS];
        double rx0 = s.wind.u(), rz0 = s.wind.v(), total = 0;
        double[] rx = new double[PARTS], rz = new double[PARTS];
        for (int i = 0; i < PARTS; i++) {
            if (s.exposure[i] <= 0) continue;
            double g = 1 + gusts * (WindForce.gust(time, shipPhase + 0.4 * i, s.wind.roughness()) - 1);
            rx[i] = rx0 * g - v.x;
            rz[i] = rz0 * g - v.z;
            double speed = Math.hypot(rx[i], rz[i]);
            if (speed < 1e-3) continue;
            double area = WindForce.area(sx, sy, sz, rx[i] / speed, rz[i] / speed) / PARTS;
            impulse[i] = WindForce.impulse(speed, area, partMass, s.exposure[i], factor, dt) / speed;
            total += impulse[i] * speed;
        }
        // Light breezes must not make a parked ship creep or keep it awake.
        if (s.grounded && v.lengthSquared() < STILL * STILL && total / dt < PARKED_MIN_PUSH * mass.getMass()) return;

        QueuedForceGroup group = ship.getOrCreateQueuedForceGroup(WIND.get());
        Vector3d point = new Vector3d(), push = new Vector3d();
        for (int i = 0; i < PARTS; i++) {
            if (impulse[i] == 0) continue;
            part(i, box, sx, sy, sz, point);
            push.set(rx[i] * impulse[i], 0, rz[i] * impulse[i]);
            // Sable takes forces in the ship's own coordinates.
            group.applyAndRecordPointForce(ship.logicalPose().transformPositionInverse(point), ship.logicalPose().transformNormalInverse(push));
        }
    }

    private static Vector3d part(int i, BoundingBox3dc box, double sx, double sy, double sz, Vector3d out) {
        return out.set(box.minX() + sx * ((i & 1) == 0 ? 0.25 : 0.75), box.minY() + sy * ((i & 2) == 0 ? 0.25 : 0.75),
                box.minZ() + sz * ((i & 4) == 0 ? 0.25 : 0.75));
    }

    /** Looks at the ground around the ship: how exposed each part is, and whether it stands on something. */
    private static void look(ServerLevel level, Ship s, BoundingBox3dc box, double sx, double sy, double sz) {
        WorldGround ground = new WorldGround(level);
        double speed = Math.hypot(s.wind.u(), s.wind.v());
        double dx = speed < 1e-6 ? 1 : s.wind.u() / speed, dz = speed < 1e-6 ? 0 : s.wind.v() / speed;
        double shelter = WeatherConfig.shipShelter();
        Vector3d p = new Vector3d();
        for (int i = 0; i < PARTS; i++) {
            part(i, box, sx, sy, sz, p);
            s.exposure[i] = 1 - shelter * (1 - WindExposure.at(ground, p.x, p.y, p.z, dx, dz));
        }
        s.grounded = false;
        int y = (int) Math.floor(box.minY() - 0.3);
        for (int a = 0; a <= 4 && !s.grounded; a++) for (int b = 0; b <= 4 && !s.grounded; b++) {
            s.grounded = ground.solid((int) Math.floor(box.minX() + sx * a / 4), y, (int) Math.floor(box.minZ() + sz * b / 4));
        }
    }

    /** Blocks of the world itself; a ship's own blocks live elsewhere in Sable's storage, so it never shelters itself. */
    private static final class WorldGround implements WindExposure.Ground {
        private final ServerLevel level;
        private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

        WorldGround(ServerLevel level) {
            this.level = level;
        }

        @Override
        public boolean solid(int x, int y, int z) {
            LevelChunk c = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            return c != null && c.getBlockState(pos.set(x, y, z)).blocksMotion();
        }

        @Override
        public int top(int x, int z) {
            LevelChunk c = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            return c == null ? Integer.MIN_VALUE / 2 : c.getHeight(Heightmap.Types.MOTION_BLOCKING, x & 15, z & 15);
        }
    }
}
