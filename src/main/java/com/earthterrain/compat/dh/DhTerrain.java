package com.earthterrain.compat.dh;

import com.earthterrain.EarthTerrain;
import com.earthterrain.gen.chunk.TerrainChunkGenerator;
import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.interfaces.world.IDhApiLevelWrapper;
import com.seibel.distanthorizons.api.methods.events.DhApiEventRegister;
import com.seibel.distanthorizons.api.methods.events.abstractEvents.DhApiLevelLoadEvent;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiEventParam;
import com.seibel.distanthorizons.api.objects.DhApiResult;
import net.minecraft.server.level.ServerLevel;

/**
 * Distant Horizons far terrain (G5.6.1): for each E-rrain level DH loads on the server, hands DH our own generator,
 * which fills its LODs straight from the region maps ({@link DhGenerator}). With
 * {@link FarTerrain#DISTANT_HORIZONS} it leaves DH alone, so DH runs the real chunk generator (slower, exact). Only loaded when DH is installed.
 */
public final class DhTerrain {
    private static boolean registered;

    private DhTerrain() {}

    public static synchronized void register() {
        if (registered) return;
        registered = true;
        try {
            DhApiEventRegister.on(DhApiLevelLoadEvent.class, new DhApiLevelLoadEvent() {
                @Override
                public void onLevelLoad(DhApiEventParam<EventParam> event) {
                    attach(event.value.levelWrapper);
                }
            });
        } catch (Throwable t) {
            EarthTerrain.LOGGER.warn("E-rrain: could not listen to Distant Horizons levels; far terrain uses DH's own generation", t);
        }
    }

    static void attach(IDhApiLevelWrapper level) {
        try {
            if (!(level.getWrappedMcObject() instanceof ServerLevel sl)) return; // a client of a remote server
            if (!(sl.getChunkSource().getGenerator() instanceof TerrainChunkGenerator gen)) return;
            DhStatus status = DhStatus.DISTANT_HORIZONS;
            if (DhConfig.farTerrain() == FarTerrain.E_RRAIN) {
                DhApiResult<Void> r = DhApi.worldGenOverrides.registerWorldGeneratorOverride(level, new DhGenerator(level, gen, sl));
                status = r == null || r.success ? DhStatus.E_RRAIN : DhStatus.FAILED;
                if (status == DhStatus.FAILED) EarthTerrain.LOGGER.warn("E-rrain: Distant Horizons refused the far-terrain generator (see its own log lines)");
            }
            DhStatus.set(status);
            EarthTerrain.LOGGER.info("E-rrain: {}: {}", sl.dimension().location(), status.message);
        } catch (Throwable t) {
            EarthTerrain.LOGGER.warn("E-rrain: far terrain for Distant Horizons not set up", t);
            DhStatus.set(DhStatus.FAILED);
        }
    }
}
