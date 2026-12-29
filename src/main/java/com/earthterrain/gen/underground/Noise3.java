package com.earthterrain.gen.underground;

import com.earthterrain.gen.core.Simplex;

/** Seeded 3D gradient noise (immutable, thread-safe), roughly in [-1, 1]. */
final class Noise3 {
    private final byte[] perm = new byte[512];

    Noise3(long seed) {
        int[] p = new int[256];
        for (int i = 0; i < 256; i++) p[i] = i;
        long s = seed;
        for (int i = 255; i > 0; i--) {
            s = Simplex.mix(s + 0x9E3779B97F4A7C15L);
            int j = (int) Long.remainderUnsigned(s, i + 1);
            int t = p[i]; p[i] = p[j]; p[j] = t;
        }
        for (int i = 0; i < 512; i++) perm[i] = (byte) p[i & 255];
    }

    private int p(int i) {
        return perm[i] & 255;
    }

    private static double fade(double t) {
        return t * t * t * (t * (t * 6 - 15) + 10);
    }

    private static double grad(int h, double x, double y, double z) {
        return switch (h & 15) {
            case 0, 12 -> x + y;
            case 1, 14 -> -x + y;
            case 2 -> x - y;
            case 3 -> -x - y;
            case 4 -> x + z;
            case 5 -> -x + z;
            case 6 -> x - z;
            case 7 -> -x - z;
            case 8 -> y + z;
            case 9, 13 -> -y + z;
            case 10 -> y - z;
            default -> -y - z;
        };
    }

    double at(double x, double y, double z) {
        double fx = Math.floor(x), fy = Math.floor(y), fz = Math.floor(z);
        int i = (int) fx & 255, j = (int) fy & 255, k = (int) fz & 255;
        x -= fx; y -= fy; z -= fz;
        double u = fade(x), v = fade(y), w = fade(z);
        int a = p(i) + j, b = p(i + 1) + j;
        int aa = p(a) + k, ab = p(a + 1) + k, ba = p(b) + k, bb = p(b + 1) + k;
        double x00 = lerp(u, grad(p(aa), x, y, z), grad(p(ba), x - 1, y, z));
        double x10 = lerp(u, grad(p(ab), x, y - 1, z), grad(p(bb), x - 1, y - 1, z));
        double x01 = lerp(u, grad(p(aa + 1), x, y, z - 1), grad(p(ba + 1), x - 1, y, z - 1));
        double x11 = lerp(u, grad(p(ab + 1), x, y - 1, z - 1), grad(p(bb + 1), x - 1, y - 1, z - 1));
        return lerp(w, lerp(v, x00, x10), lerp(v, x01, x11));
    }

    private static double lerp(double t, double a, double b) {
        return a + t * (b - a);
    }
}
