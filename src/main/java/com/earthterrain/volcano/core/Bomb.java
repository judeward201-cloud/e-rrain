package com.earthterrain.volcano.core;

import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.Simplex;
import com.earthterrain.gen.core.Volcanoes.Volcano;
import java.util.ArrayList;
import java.util.List;

/**
 * A volcanic bomb (G4.1.1.10): glowing rock thrown in an arc. Where it is follows from its throw alone, so the server says once how it was thrown and
 * the players' games draw it. {@code start}: game time; speeds in blocks a second; {@code size}: radius of the rock in blocks.
 */
public record Bomb(int id, long start, double x, double y, double z, float vx, float vy, float vz, float size) {
    /** Blocks a second, every second; seconds after which one is given up. */
    public static final double G = 12, LASTS = 45;
    static final double SMALLEST = 0.5, BIGGEST = 1.9;
    /** Force of a burst of {@link Fountain} from which it throws bombs at full strength; for the runny lava of shields, out of which gas comes easily. */
    static final double HARD = 0.76, SHIELD = 0.955;

    public double x(double t) {
        return x + vx * t;
    }

    public double y(double t) {
        return y + vy * t - G / 2 * t * t;
    }

    public double z(double t) {
        return z + vz * t;
    }

    /** Seconds since the throw; before it negative. */
    public double time(double ticks) {
        return (ticks - start) / 20;
    }

    /** Blocks around the strike in which one is hurt. */
    public double reach() {
        return 3 + 2.5 * size;
    }

    /** Damage at a distance from the strike: deadly close by. */
    public double harm(double far) {
        return far >= reach() ? 0 : Math.min(20, 26 * size * (1 - far / reach()) + 1);
    }

    /** Thrown so that it comes down at a target, over flat or falling ground. {@code steep}: angle of the throw, steeper if the target needs it. */
    public static Bomb at(int id, long start, double x, double y, double z, double tx, double ty, double tz, double steep, double size) {
        double dx = tx - x, dz = tz - z, d = Math.max(1, Math.hypot(dx, dz)), drop = y - ty;
        double a = Math.min(1.5, Math.max(steep, Math.atan(-drop / d) + 0.3)), cos = Math.cos(a);
        double v = Math.sqrt(G * d * d / (2 * cos * cos * (d * Math.tan(a) + drop)));
        return new Bomb(id, start, x, y, z, (float) (v * cos * dx / d), (float) (v * Math.sin(a)), (float) (v * cos * dz / d), (float) size);
    }

    /**
     * How many bombs a volcano throws in this very tick: with the hardest bursts of its fountain, the more the harder. The weaker the eruption has become, the fewer bursts
     * are hard enough. Shields seldom and few.
     */
    public static int due(long key, long tick, boolean shield, double strength) {
        if (strength <= 0 || Fountain.since(key, tick) != 6) return 0;
        double needs = shield ? SHIELD : HARD, over = (Fountain.force(key, Fountain.burst(key, tick)) * (0.6 + 0.4 * strength) - needs) / (1 - needs);
        return over < 0 ? 0 : shield ? 1 + (int) (2 * over) : 2 + (int) (7 * strength * over);
    }

    /** {@code n} bombs from the crater, most to near places and a few far, less far when the eruption is weaker. {@code y}: of the vent; {@code id}: of the first. */
    public static List<Bomb> salvo(Volcano v, double y, long seed, int n, double strength, int id, long now) {
        List<Bomb> out = new ArrayList<>();
        for (int k = 0; k < n; k++) {
            long s = Simplex.mix(seed + 101 * k);
            double u = EruptionClock.random(s, 0), a = 2 * Math.PI * EruptionClock.random(s, 1);
            double d = v.shield() ? v.crater() * 0.4 + 220 * u * u : v.crater() + (0.4 + 0.6 * strength) * (Math.min(1.35 * v.radius(), 1400) - v.crater()) * u * u * u;
            double size = Grid.lerp(SMALLEST, BIGGEST, Math.pow(EruptionClock.random(s, 2), 1.7)), steep = 0.95 + 0.35 * EruptionClock.random(s, 3);
            out.add(at(id + k, now + 4L * k, v.x(), y + 1, v.z(), v.x() + Math.cos(a) * d, ground(v, d), v.z() + Math.sin(a) * d, steep, size));
        }
        return out;
    }

    /** About where the ground is at a distance from a volcano's middle, for land that is not loaded. */
    public static double ground(Volcano v, double r) {
        return 63 + Math.max(0, v.base() + Math.max(0, v.profile(Math.min(r, v.radius()))));
    }
}
