package com.earthterrain.gen.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Work arrays of one region while it is made (G5.2.11): every erosion pass needs the same ones, and new ones each time were a large part of the
 * memory a region makes. An array comes out empty, as a new one would; whoever took it gives it back when nobody reads it any more, or keeps it.
 * Belongs to one thread.
 */
final class Scratch {
    private final int size;
    private final List<float[]> floats = new ArrayList<>();
    private final List<double[]> doubles = new ArrayList<>();
    private final List<int[]> ints = new ArrayList<>();
    private final List<boolean[]> flags = new ArrayList<>();
    /** Free for {@link Drainage}'s queue, whatever is in it. */
    Drainage.MinHeap heap;

    /** @param size length of every array */
    Scratch(int size) {
        this.size = size;
    }

    float[] floats() {
        if (floats.isEmpty()) return new float[size];
        float[] a = floats.removeLast();
        Arrays.fill(a, 0);
        return a;
    }

    double[] doubles() {
        if (doubles.isEmpty()) return new double[size];
        double[] a = doubles.removeLast();
        Arrays.fill(a, 0);
        return a;
    }

    int[] ints() {
        if (ints.isEmpty()) return new int[size];
        int[] a = ints.removeLast();
        Arrays.fill(a, 0);
        return a;
    }

    boolean[] flags() {
        if (flags.isEmpty()) return new boolean[size];
        boolean[] a = flags.removeLast();
        Arrays.fill(a, false);
        return a;
    }

    void give(float[]... a) {
        for (float[] x : a) if (x != null) floats.add(x);
    }

    void give(double[]... a) {
        for (double[] x : a) if (x != null) doubles.add(x);
    }

    void give(int[]... a) {
        for (int[] x : a) if (x != null) ints.add(x);
    }

    void give(boolean[]... a) {
        for (boolean[] x : a) if (x != null) flags.add(x);
    }

    /** A drainage nobody reads any more. */
    void give(Drainage d) {
        give(d.filled);
        give(d.receiver, d.order.length == size ? d.order : null);
        give(d.recvDist);
    }
}
