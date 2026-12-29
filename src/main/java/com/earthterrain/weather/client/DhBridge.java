package com.earthterrain.weather.client;

import com.earthterrain.EarthTerrain;
import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.enums.config.EDhApiDepthDirection;
import com.seibel.distanthorizons.api.enums.config.EDhApiDepthRange;
import com.seibel.distanthorizons.api.interfaces.render.IDhApiRenderProxy;
import com.seibel.distanthorizons.api.methods.events.DhApiEventRegister;
import com.seibel.distanthorizons.api.methods.events.abstractEvents.DhApiBeforeRenderEvent;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiCancelableEventParam;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiRenderParam;
import com.seibel.distanthorizons.api.objects.DhApiResult;
import com.seibel.distanthorizons.api.objects.math.DhApiMat4f;

/**
 * Distant Horizons draws its far terrain without writing the game's depth buffer, so clouds would show through far
 * mountains. Its own depth texture and projection let the cloud shader do that test itself.
 */
final class DhBridge {
    private static boolean registered, broken, hidden;
    /** Projection terms: clip-space depth = a + b / distance. */
    private static float a, b;
    private static int texture;
    private static long checked;


    private DhBridge() {}

    static void hideClouds(boolean hide) {
        if (broken || hide == hidden || DhApi.Delayed.configs == null) return;
        try {
            var clouds = DhApi.Delayed.configs.graphics().genericRendering().cloudRenderingEnabled();
            if (hide) clouds.setValue(false, EarthTerrain.MODID);
            else clouds.clearValue();
            hidden = hide;
        } catch (Throwable t) {
            fail(t);
        }
    }

    /** Fills in the depth terms as the cloud shaders want them (see clouds.fsh); the last is 0 when there is nothing to read. */
    static void read(float[] out) {
        out[3] = 0;
        IDhApiRenderProxy proxy = DhApi.Delayed.renderProxy;
        if (broken || proxy == null) return;
        try {
            if (!registered) {
                registered = true;
                DhApiEventRegister.on(DhApiBeforeRenderEvent.class, new Listener());
            }
            long now = System.currentTimeMillis();
            if (now - checked > 50) { // the texture changes when the window is resized
                checked = now;
                DhApiResult<Integer> r = proxy.getDhDepthTextureGlId();
                texture = r.success && r.payload != null ? r.payload : 0;
            }
            if (texture <= 0 || b == 0) return;
            out[0] = a;
            out[1] = b;
            out[2] = proxy.getDepthRange() == EDhApiDepthRange.ZERO_TO_POS_ONE ? 1 : 0;
            out[3] = proxy.getDepthDirection() == EDhApiDepthDirection.REVERSE_Z ? 2 : 1;
        } catch (Throwable t) {
            out[3] = 0;
            fail(t);
        }
    }

    static int texture() {
        return texture;
    }

    private static void fail(Throwable t) {
        broken = true;
        EarthTerrain.LOGGER.warn("Clouds: this version of Distant Horizons doesn't offer what they need; far mountains won't cover clouds", t);
    }

    private static final class Listener extends DhApiBeforeRenderEvent {
        @Override
        public void beforeRender(DhApiCancelableEventParam<DhApiRenderParam> e) {
            DhApiMat4f m = e.value.dhProjectionMatrix;
            // View bobbing is mixed into this matrix, so a and b are not simply two of its cells: its third row is a times
            // its fourth plus b. Reading the cells made far clouds flicker against the mountains while walking.
            a = (m.m20 * m.m30 + m.m21 * m.m31 + m.m22 * m.m32) / (m.m30 * m.m30 + m.m31 * m.m31 + m.m32 * m.m32);
            b = m.m23 - a * m.m33;
        }
    }
}
