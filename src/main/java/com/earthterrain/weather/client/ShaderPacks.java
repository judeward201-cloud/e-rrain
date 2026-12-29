package com.earthterrain.weather.client;

import com.earthterrain.EarthTerrain;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.neoforged.fml.ModList;

/** Asks Iris whether a shader pack is on. {@link PackClouds} then has the pack light our clouds. */
public final class ShaderPacks {
    private static MethodHandle inUse;

    static {
        if (ModList.get().isLoaded("iris")) {
            try {
                Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                MethodHandles.Lookup l = MethodHandles.publicLookup();
                Object iris = l.findStatic(api, "getInstance", MethodType.methodType(api)).invoke();
                inUse = l.findVirtual(api, "isShaderPackInUse", MethodType.methodType(boolean.class)).bindTo(iris);
            } catch (Throwable t) {
                EarthTerrain.LOGGER.warn("Could not reach the Iris API: {}", t.toString());
            }
        }
    }

    private ShaderPacks() {}

    public static boolean inUse() {
        if (inUse == null) return false;
        try {
            return (boolean) inUse.invokeExact();
        } catch (Throwable t) {
            inUse = null;
            return false;
        }
    }
}
