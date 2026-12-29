package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.BiomeId;
import com.earthterrain.gen.core.Biomes;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * Checks a sampled biome grid against vault/Reference/Biomes/biome-rules.json (G1.4.8.1): distance between far-apart
 * biomes (rule 2 of "How to check biomes"), patch size and islands (4), transition widths (5), shares of land (6).
 */
public final class BiomeRules {
    public static final Path FILE = Path.of("vault/Reference/Biomes/biome-rules.json");
    /** Shares are only checked on scans at least this wide (rule 6). */
    static final int SHARE_MIN_EXTENT = 20000;

    /** Samples row by row, {@code step} blocks apart from (x0, z0). {@code water}: river, lake or sea at the sample. */
    public record Grid(BiomeId[] b, int[] y, boolean[] water, int w, int x0, int z0, int step) {
        int h() { return b.length / w; }
        String at(int k) { return "(" + (x0 + k % w * step) + "," + (z0 + k / w * step) + ") y" + y[k]; }
    }

    /** One broken rule: number of places (connected groups of samples), samples in them, and the worst one. */
    public record Hit(boolean error, String rule, int places, int samples, String example) {
        @Override public String toString() {
            return (error ? "error " : "warn  ") + rule + "  places " + places + " samples " + samples + "  e.g. " + example;
        }
    }

    private final JsonObject json;

    public BiomeRules(JsonObject json) { this.json = json; }

    public static BiomeRules load() throws IOException {
        return new BiomeRules(JsonParser.parseString(Files.readString(FILE)).getAsJsonObject());
    }

    public List<Hit> check(Grid g) {
        List<Hit> out = new ArrayList<>(separation(g));
        out.addAll(patches(g));
        out.addAll(transitions(g));
        out.addAll(shares(g));
        return out;
    }

    /** Rule 2: warn below the game distance, error below half of it. */
    List<Hit> separation(Grid g) {
        List<Hit> out = new ArrayList<>();
        for (var e : rules("min_separation_blocks")) {
            String[] p = e.getKey().split("\\|");
            int min = e.getValue().getAsJsonObject().get("game").getAsInt();
            near(g, "2 distance " + e.getKey() + " < " + min, biomes(p[0]), biomes(p[1]), min, min / 2, Integer.MAX_VALUE, out);
        }
        return out;
    }

    /** Rule 5: {@code from} and {@code to} biomes closer than game_min (middle belt too narrow), and belts too wide. */
    List<Hit> transitions(Grid g) {
        List<Hit> out = new ArrayList<>();
        int lowland = json.getAsJsonObject("transition_width_blocks").get("lowland_max_y").getAsInt();
        for (var e : rules("transition_width_blocks")) {
            if (!e.getValue().isJsonObject()) continue;
            JsonObject r = e.getValue().getAsJsonObject();
            if (r.has("game_min")) {
                int min = r.get("game_min").getAsInt();
                near(g, "5 transition " + e.getKey() + " < " + min, biomes(r.get("from")), biomes(r.get("to")), min, 0,
                        e.getKey().endsWith("_lowland") ? lowland : Integer.MAX_VALUE, out);
            } else {
                int max = r.get(r.has("game_max") ? "game_max" : "game_floodplain_max").getAsInt();
                Set<BiomeId> belt = biomes(r.get("belt"));
                int[] col = columns(g, k -> g.water[k]);
                int cells = max / g.step + 1, h = g.h(); // a sample this far from water is past the belt for certain
                double[] over = new double[g.b.length];
                Arrays.fill(over, -1);
                for (int k = 0; k < over.length; k++) {
                    int i = k % g.w, j = k / g.w;
                    if (!belt.contains(g.b[k]) || i < cells || j < cells || i >= g.w - cells || j >= h - cells) continue;
                    if (nearest(g, col, k, cells * g.step) < 0) over[k] = 0;
                }
                places(g, "5 belt " + e.getKey() + " > " + max + " from water", over, 0, k -> "", out);
            }
        }
        return out;
    }

    /** Rule 4: small patches (warn and error size per kind) and islands of a zonal biome two or more classes off. */
    List<Hit> patches(Grid g) {
        JsonObject ps = json.getAsJsonObject("patch_size"), zonal = ps.getAsJsonObject("zonal"), belt = ps.getAsJsonObject("azonal_or_belt");
        Set<BiomeId> zonalSet = biomes(zonal.get("biomes")), beltSet = biomes(belt.get("biomes"));
        Map<String, int[]> count = new TreeMap<>(); // places, samples, smallest
        Map<String, String> ex = new HashMap<>();
        boolean[] seen = new boolean[g.b.length];
        for (int s = 0; s < seen.length; s++) {
            BiomeId b = g.b[s];
            boolean z = zonalSet.contains(b);
            if (seen[s] || !z && !beltSet.contains(b)) continue;
            int[] around = new int[BiomeId.values().length];
            boolean[] edge = new boolean[1];
            int size = flood(g, s, seen, k -> g.b[k] == b, around, edge).size();
            if (edge[0]) continue; // goes on outside the scan
            int land = 0, other = 0;
            boolean island = z;
            for (BiomeId n : BiomeId.values()) {
                if (around[n.ordinal()] == 0) continue;
                if (Biomes.isLand(n)) land += around[n.ordinal()]; else other += around[n.ordinal()];
                int[] a = Biomes.climateClass(b), c = Biomes.climateClass(n);
                if (Biomes.isLand(n) && (a == null || c == null || Math.abs(a[0] - c[0]) < 2 && Math.abs(a[1] - c[1]) < 2)) island = false;
            }
            if (other > land) continue; // an islet or a strip along the shore, not a stray
            JsonObject r = z ? zonal : belt;
            double cells = size * (double) g.step * g.step / 1024;
            String key = island ? "error 4 island " + b
                    : cells < r.get("error_below_cells").getAsInt() ? "error 4 patch " + b + " < " + r.get("error_below_cells") + " cells"
                    : cells < r.get("warn_below_cells").getAsInt() ? "warn  4 patch " + b + " < " + r.get("warn_below_cells") + " cells" : null;
            if (key == null) continue;
            int[] c = count.computeIfAbsent(key, q -> new int[]{0, 0, Integer.MAX_VALUE});
            c[0]++;
            c[1] += size;
            if (size < c[2]) { c[2] = size; ex.put(key, g.at(s) + " cells " + Math.round(cells)); }
        }
        List<Hit> out = new ArrayList<>();
        count.forEach((k, c) -> out.add(new Hit(k.startsWith("error"), k.substring(6), c[0], c[1], ex.get(k))));
        return out;
    }

    /** Rule 6: shares of land samples. */
    List<Hit> shares(Grid g) {
        List<Hit> out = new ArrayList<>();
        if (Math.min(g.w - 1, g.h() - 1) * g.step < SHARE_MIN_EXTENT) return out;
        shareTable(g).forEach((name, s) -> {
            if (s[0] < s[1] || s[0] > s[2]) out.add(new Hit(false, "6 share " + name, 1, (int) s[3],
                    String.format(Locale.ROOT, "%.1f%% of land, target %.0f-%.0f%%", s[0], s[1], s[2])));
        });
        return out;
    }

    /** Per share group: percent of land, target low, target high, samples. */
    Map<String, double[]> shareTable(Grid g) {
        JsonObject ps = json.getAsJsonObject("patch_size"), groups = ps.getAsJsonObject("share_groups");
        // Land here is everything but water and the sea: peaks and shores are land too.
        int land = 0;
        int[] n = new int[BiomeId.values().length];
        for (BiomeId b : g.b) { n[b.ordinal()]++; if (!b.isOcean() && b != BiomeId.RIVER && b != BiomeId.FROZEN_RIVER) land++; }
        Map<String, double[]> out = new LinkedHashMap<>();
        for (var e : ps.getAsJsonObject("share_targets_land_pct").entrySet()) {
            if (e.getKey().startsWith("_")) continue;
            int sum = 0;
            for (BiomeId b : biomes(groups.get(e.getKey()))) sum += n[b.ordinal()];
            JsonArray t = e.getValue().getAsJsonArray();
            out.put(e.getKey(), new double[]{100.0 * sum / Math.max(1, land), t.get(0).getAsDouble(), t.get(1).getAsDouble(), sum});
        }
        return out;
    }

    // ---- helpers

    private interface At { boolean test(int k); }
    private interface Note { String of(int k); }

    /** Samples of {@code from} with {@code to} closer than {@code min} blocks, as places; error closer than {@code err}. */
    private void near(Grid g, String rule, Set<BiomeId> from, Set<BiomeId> to, int min, int err, int maxY, List<Hit> out) {
        int[] col = columns(g, k -> to.contains(g.b[k]) && g.y[k] <= maxY), other = new int[g.b.length];
        double[] gap = new double[g.b.length];
        Arrays.fill(gap, -1);
        for (int k = 0; k < gap.length; k++) {
            if (!from.contains(g.b[k]) || g.y[k] > maxY) continue;
            int o = nearest(g, col, k, min + g.step);
            if (o < 0) continue;
            // Two samples side by side have nothing between them: the room between is one step less.
            double d = Math.hypot(k % g.w - o % g.w, k / g.w - o / g.w) * g.step - g.step;
            if (d < min) { gap[k] = Math.max(0, d); other[k] = o; }
        }
        places(g, rule, gap, err, k -> " " + g.b[k] + " gap " + Math.round(gap[k]) + " to " + g.b[other[k]] + " " + g.at(other[k]), out);
    }

    /** Groups samples with value >= 0 into connected places; a place is an error if its lowest value is below err. */
    private static void places(Grid g, String rule, double[] v, double err, Note note, List<Hit> out) {
        int[][] n = new int[2][2];
        int[] worst = {-1, -1};
        boolean[] seen = new boolean[v.length];
        for (int s = 0; s < v.length; s++) {
            if (seen[s] || v[s] < 0) continue;
            List<Integer> place = flood(g, s, seen, k -> v[k] >= 0, null, null);
            int low = s;
            for (int k : place) if (v[k] < v[low]) low = k;
            int e = v[low] < err ? 1 : 0;
            n[e][0]++;
            n[e][1] += place.size();
            if (worst[e] < 0 || v[low] < v[worst[e]]) worst[e] = low;
        }
        for (int e = 1; e >= 0; e--) if (n[e][0] > 0) out.add(new Hit(e == 1, rule, n[e][0], n[e][1], g.at(worst[e]) + note.of(worst[e])));
    }

    /** Connected samples from s (8 neighbours: dither specks on a diagonal edge are not patches). */
    private static List<Integer> flood(Grid g, int s, boolean[] seen, At in, int[] around, boolean[] edge) {
        List<Integer> q = new ArrayList<>();
        q.add(s);
        seen[s] = true;
        for (int head = 0; head < q.size(); head++) {
            int k = q.get(head), i = k % g.w, j = k / g.w;
            for (int dj = -1; dj <= 1; dj++) for (int di = -1; di <= 1; di++) {
                if (i + di < 0 || j + dj < 0 || i + di >= g.w || j + dj >= g.h()) { if (edge != null) edge[0] = true; continue; }
                int o = k + dj * g.w + di;
                if (!in.test(o)) { if (around != null) around[g.b[o].ordinal()]++; }
                else if (!seen[o]) { seen[o] = true; q.add(o); }
            }
        }
        return q;
    }

    /** Per sample: rows to the nearest target in the same column (signed), or a huge number. */
    private static int[] columns(Grid g, At target) {
        int n = g.b.length, far = 1 << 20;
        int[] v = new int[n];
        for (int k = 0; k < n; k++) v[k] = target.test(k) ? 0 : k >= g.w && v[k - g.w] > -far ? v[k - g.w] - 1 : -far;
        for (int k = n - g.w - 1; k >= 0; k--) if (v[k + g.w] + 1 < -v[k] && v[k + g.w] >= 0) v[k] = v[k + g.w] + 1;
        return v;
    }

    /** Nearest target within {@code max} blocks of sample k, or -1. */
    private static int nearest(Grid g, int[] col, int k, int max) {
        int r = max / g.step, i = k % g.w, best = -1;
        long bestD = (long) max * max / ((long) g.step * g.step) + 1;
        for (int di = Math.max(-r, -i); di <= r && i + di < g.w; di++) {
            long v = col[k + di], d = di * di + v * v;
            if (d < bestD) { bestD = d; best = k + di + (int) v * g.w; }
        }
        return best;
    }

    private List<Map.Entry<String, JsonElement>> rules(String section) {
        return json.getAsJsonObject(section).entrySet().stream().filter(e -> !e.getKey().startsWith("_")).toList();
    }

    private static Set<BiomeId> biomes(JsonElement names) {
        Set<BiomeId> s = EnumSet.noneOf(BiomeId.class);
        for (JsonElement n : names.getAsJsonArray()) s.addAll(biomes(n.getAsString()));
        return s;
    }

    /** A biome name; a trailing * matches every biome that starts with it. */
    private static Set<BiomeId> biomes(String name) {
        Set<BiomeId> s = EnumSet.noneOf(BiomeId.class);
        for (BiomeId b : BiomeId.values())
            if (name.endsWith("*") ? b.vanillaName().startsWith(name.substring(0, name.length() - 1)) : b.vanillaName().equals(name)) s.add(b);
        if (s.isEmpty()) throw new IllegalArgumentException("unknown biome in " + FILE + ": " + name);
        return s;
    }
}
