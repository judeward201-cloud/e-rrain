package com.earthterrain.client;

import com.earthterrain.EarthTerrain;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWNativeWin32;
import org.lwjgl.system.Platform;
import org.lwjgl.system.windows.User32;

/**
 * Background mode for the automated test clients (tools/testenv): with {@code -Dearth_terrain.background=true} the
 * game window hands focus back to whatever the user was doing when it opens, sits behind other windows, and never
 * captures the mouse, so agents can test while the user keeps using the computer. Off (no effect at all) without the
 * flag, which only the test instances {@code moddev-t<N>} set.
 */
@Mod(value = EarthTerrain.MODID, dist = Dist.CLIENT)
public final class BackgroundClient {
    public static final boolean ENABLED = Boolean.getBoolean("earth_terrain.background");

    /** Ticks left in which a focused window is pushed back again (covers the window being re-shown at start-up). */
    private static int pushBackTicks = 200;

    public BackgroundClient(IEventBus modBus) {
        if (!ENABLED) return;
        EarthTerrain.LOGGER.info("Background client mode: no focus stealing, no mouse capture");
        // Runs on the main thread at the first frame, during the loading screen.
        Minecraft.getInstance().execute(BackgroundClient::pushBack);
        NeoForge.EVENT_BUS.addListener(BackgroundClient::tick);
    }

    private static void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.mouseHandler.isMouseGrabbed()) mc.mouseHandler.releaseMouse();
        if (pushBackTicks > 0) {
            pushBackTicks--;
            if (mc.isWindowActive()) pushBack();
        }
    }

    /** Takes focus away from the game window without minimizing it (a minimized window renders nothing). */
    private static void pushBack() {
        long window = Minecraft.getInstance().getWindow().getWindow();
        GLFW.glfwSetWindowAttrib(window, GLFW.GLFW_FOCUS_ON_SHOW, GLFW.GLFW_FALSE);
        if (GLFW.glfwGetWindowAttrib(window, GLFW.GLFW_FOCUSED) == GLFW.GLFW_TRUE) {
            // Hiding the active window makes Windows activate the window below it; showing again does not activate.
            GLFW.glfwHideWindow(window);
            GLFW.glfwShowWindow(window);
        }
        if (Platform.get() == Platform.WINDOWS) {
            long hwnd = GLFWNativeWin32.glfwGetWin32Window(window);
            User32.SetWindowPos(hwnd, User32.HWND_BOTTOM, 0, 0, 0, 0,
                    User32.SWP_NOMOVE | User32.SWP_NOSIZE | User32.SWP_NOACTIVATE);
        }
    }
}
