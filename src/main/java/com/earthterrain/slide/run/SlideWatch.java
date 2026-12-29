package com.earthterrain.slide.run;

import com.earthterrain.gen.core.RegionSource;
import com.earthterrain.quake.core.Quake;
import com.earthterrain.slide.SlideRate;
import com.earthterrain.slide.core.Slides;
import com.earthterrain.slide.core.Slope;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Which slope near a player comes down (G4.3.4): those that held an hour ago and don't hold with the water now in the ground, or that a quake
 * shakes loose. So somebody who walks into land that has long been wet sets nothing off. Plain Java, one thread.
 */
public final class SlideWatch {
    /** Blocks to each side of a player in which slopes are watched. */
    public static final int RADIUS = 176;

    public final Slides slides;
    public final GroundWater water = new GroundWater();
    private final int cell;

    public SlideWatch(RegionSource land) {
        slides = new Slides(land);
        cell = land.settings().cellSize();
    }

    /** mm in the ground of a cell, as {@link Slope} counts it. */
    private double mm(double x, double z, SlideRate rate, boolean before) {
        double extra = water.extra(x, z, before);
        return slope(x, z).usual() + (Double.isNaN(extra) ? before ? 1e6 : 0 : extra * rate.water);
    }

    private Slope slope(double x, double z) {
        return slides.slope((int) Math.floor(x / cell), (int) Math.floor(z / cell));
    }

    /** Slides round a place that the water of the last hour sets off, largest first. */
    public List<Slides.Slide> byWater(int x, int z, SlideRate rate) {
        if (rate == SlideRate.NEVER) return List.of();
        List<Slides.Slide> all = new ArrayList<>(slides.byWater(x - RADIUS, z - RADIUS, x + RADIUS, z + RADIUS, (bx, bz) -> mm(bx, bz, rate, false)));
        all.removeIf(s -> s.cells().stream().allMatch(c -> c.slope().fails(mm((c.i() + 0.5) * cell, (c.j() + 0.5) * cell, rate, true), 0)));
        all.sort(LARGEST);
        return all;
    }

    /** Slides round a place that a quake sets off with the water now in the ground, largest first. */
    public List<Slides.Slide> byQuake(int x, int z, SlideRate rate, Quake quake) {
        if (rate == SlideRate.NEVER) return List.of();
        List<Slides.Slide> all = new ArrayList<>(slides.byQuake(x - RADIUS, z - RADIUS, x + RADIUS, z + RADIUS, (bx, bz) -> mm(bx, bz, rate, false), quake));
        all.sort(LARGEST);
        return all;
    }

    private static final Comparator<Slides.Slide> LARGEST = Comparator.comparingDouble(Slides.Slide::volume).reversed();

    /** An unstable cell: its middle, what lies there and how likely it slides. */
    public record Spot(int x, int z, Slope slope) {}

    /** Unstable ground round a place, worst first. */
    public List<Spot> spots(int x, int z, int radius, double risk) {
        List<Spot> out = new ArrayList<>();
        for (int j = Math.floorDiv(z - radius, cell); j <= Math.floorDiv(z + radius, cell); j++) for (int i = Math.floorDiv(x - radius, cell); i <= Math.floorDiv(x + radius, cell); i++) {
            Slope s = slides.slope(i, j);
            if (s.kind() != Slope.Kind.NONE && s.risk() >= risk) out.add(new Spot(i * cell + cell / 2, j * cell + cell / 2, s));
        }
        out.sort(Comparator.comparingDouble((Spot s) -> -s.slope.risk()).thenComparingInt(Spot::x).thenComparingInt(Spot::z));
        return out;
    }

    /** For tests in the game: the slide that so much water on top of the usual sets off nearest to a place, or null. Without {@code mm} the least that sets one off. */
    public Slides.Slide nearest(int x, int z, int radius, double mm) {
        double more = mm;
        if (Double.isNaN(mm)) {
            more = spots(x, z, radius, 0).stream().mapToDouble(s -> s.slope.rainToFail()).min().orElse(Double.POSITIVE_INFINITY) * 1.15 + 20;
            if (Double.isInfinite(more)) return null;
        }
        double extra = more;
        return slides.byWater(x - radius, z - radius, x + radius, z + radius, (bx, bz) -> slope(bx, bz).usual() + extra).stream()
                .min(Comparator.comparingDouble(s -> Math.hypot(s.x() - x, s.z() - z))).orElse(null);
    }
}
