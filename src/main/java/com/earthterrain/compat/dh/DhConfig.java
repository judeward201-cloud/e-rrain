package com.earthterrain.compat.dh;

import com.earthterrain.EarthTerrain;
import net.neoforged.neoforge.common.ModConfigSpec;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Distant Horizons settings (config/earth_terrain-common.toml, section "distant_horizons"). */
public final class DhConfig {
    public static final ModConfigSpec SPEC;
    private static final ModConfigSpec.EnumValue<FarTerrain> FAR_TERRAIN;
    private static final ModConfigSpec.BooleanValue TREES;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.push(DhOldConfig.SECTION);
        FAR_TERRAIN = b.comment("Who makes the far terrain that Distant Horizons shows. Applies when a world loads.",
                        "E_RRAIN: E-rrain, straight from its maps (fast; surface, water, snow and tree colour).",
                        "DISTANT_HORIZONS: Distant Horizons itself, by generating real chunks (exact, but very slow). If no far terrain",
                        "shows up then, set limitIfServerUnhealthy = false and chunkGeneratorMode = SURFACE in DistantHorizons.toml.",
                        "Far terrain that was already made stays as it is.")
                .defineEnum(DhOldConfig.KEY, FarTerrain.E_RRAIN);
        TREES = b.comment("E_RRAIN only: show forests as a layer of leaves (their colour from afar).").define("trees", true);
        b.pop();
        SPEC = b.build();
    }

    private DhConfig() {}

    /** Rewrites a config file from before {@code far_terrain}; call before the config is registered, which would drop the old keys. */
    public static void updateOldFile(Path file) {
        try {
            if (!Files.isRegularFile(file)) return;
            String old = Files.readString(file), now = DhOldConfig.update(old);
            if (now.equals(old)) return;
            Files.writeString(file, now);
            EarthTerrain.LOGGER.info("E-rrain: {}: the Distant Horizons settings 'enabled' and 'quality' are now one setting, 'far_terrain'", file.getFileName());
        } catch (IOException | RuntimeException e) {
            EarthTerrain.LOGGER.warn("E-rrain: could not update the old Distant Horizons settings in {}", file, e);
        }
    }

    static FarTerrain farTerrain() {
        return SPEC.isLoaded() ? FAR_TERRAIN.get() : FarTerrain.E_RRAIN;
    }

    static boolean trees() {
        return !SPEC.isLoaded() || TREES.get();
    }
}
