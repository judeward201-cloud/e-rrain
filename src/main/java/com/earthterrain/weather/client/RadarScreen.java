package com.earthterrain.weather.client;

import com.earthterrain.weather.RadarPayloads;
import com.earthterrain.weather.core.Forecast;
import com.earthterrain.weather.core.Radar;
import com.mojang.blaze3d.platform.NativeImage;
import java.util.List;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FastColor;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * The weather station's screen: a live radar of the simulated weather around the station (rain, snow and hail by
 * intensity, cloud, coastlines, lows and fronts) beside the station's readings. While open it asks the server for a
 * new picture every 2 s. The mouse wheel over the map and the + and - keys change the range too. It does not pause the game, so in singleplayer the weather keeps running underneath.
 */
public final class RadarScreen extends Screen {
    private static final int PX = 3, MAP = Radar.SIZE * PX, PANEL_W = MAP + 200, PANEL_H = MAP + 36;
    private static final int REFRESH_TICKS = 40, RETRY_TICKS = 5;
    private static final ResourceLocation PICTURE = ResourceLocation.fromNamespaceAndPath("earth_terrain", "radar_picture");

    private final BlockPos pos;
    private RadarPayloads.Data data;
    private long receivedAt = Util.getMillis();
    /** The range asked for; {@link #data} may still show the one before. */
    private int range, ticks;
    /** The map without lines and letters, and the radar it was made from. */
    private DynamicTexture picture;
    private Radar pictured;
    private double wheel;
    private Button zoom, page;
    /** The right side shows the forecast instead of the readings. */
    private boolean forecast;

    private RadarScreen(RadarPayloads.Data data) {
        super(Component.translatable("screen.earth_terrain.weather_station"));
        this.pos = data.pos();
        this.data = data;
        this.range = data.range();
    }

    /** Network entry: opens the screen, or refreshes it if it shows the same station. */
    public static void receive(RadarPayloads.Data d) {
        Minecraft mc = Minecraft.getInstance();
        if (d.open()) mc.setScreen(new RadarScreen(d));
        else if (mc.screen instanceof RadarScreen rs && rs.pos.equals(d.pos())) rs.update(d);
    }

    private void update(RadarPayloads.Data d) {
        data = d; // not its range: after two quick changes the answer to the first one would undo the second
        receivedAt = Util.getMillis();
    }

    private Component zoomLabel() {
        return Component.literal("Range: " + Radar.RANGES[range] / 1000 + " km");
    }

    /** The button names the page it opens. */
    private Component pageLabel() {
        return Component.literal(forecast ? "Now" : "Forecast");
    }

    @Override
    protected void init() {
        int left = (width - PANEL_W) / 2, top = (height - PANEL_H) / 2;
        zoom = addRenderableWidget(Button.builder(zoomLabel(), b -> {
            show((range + 1) % Radar.RANGES.length);
        }).bounds(left + MAP + 16, top + PANEL_H - 30, 74, 20).build());
        page = addRenderableWidget(Button.builder(pageLabel(), b -> {
            forecast = !forecast;
            b.setMessage(pageLabel());
        }).bounds(left + MAP + 94, top + PANEL_H - 30, 54, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Close"), b -> onClose())
                .bounds(left + MAP + 152, top + PANEL_H - 30, 38, 20).build());
    }

    private void show(int newRange) {
        if (newRange == range) return;
        range = newRange;
        zoom.setMessage(zoomLabel());
        ticks = 0;
        request();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int mx = (width - PANEL_W) / 2 + 8, my = (height - PANEL_H) / 2 + 28;
        if (!inMap((int) mouseX, (int) mouseY, mx, my)) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        // Touchpads send many small parts of a notch.
        if (wheel * scrollY < 0) wheel = 0;
        wheel += scrollY;
        int notches = (int) wheel;
        wheel -= notches;
        show(Radar.zoomed(range, notches));
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        // By name as well: + is another key on many keyboards.
        String name = GLFW.glfwGetKeyName(key, scan);
        boolean closer = key == GLFW.GLFW_KEY_EQUAL || key == GLFW.GLFW_KEY_KP_ADD || "+".equals(name);
        boolean further = key == GLFW.GLFW_KEY_MINUS || key == GLFW.GLFW_KEY_KP_SUBTRACT || "-".equals(name);
        if (!closer && !further) return super.keyPressed(key, scan, modifiers);
        show(Radar.zoomed(range, closer ? 1 : -1));
        return true;
    }

    /** Makes the map's picture when a new radar came. */
    private void paint(Radar r) {
        if (pictured == r) return;
        if (picture == null) {
            picture = new DynamicTexture(MAP, MAP, false);
            Minecraft.getInstance().getTextureManager().register(PICTURE, picture);
        }
        int[] argb = r.picture(PX);
        NativeImage im = picture.getPixels();
        for (int y = 0; y < MAP; y++) for (int x = 0; x < MAP; x++) im.setPixelRGBA(x, y, FastColor.ABGR32.fromArgb32(argb[y * MAP + x]));
        picture.upload();
        pictured = r;
    }

    @Override
    public void removed() {
        if (picture != null) Minecraft.getInstance().getTextureManager().release(PICTURE);
        picture = null;
        pictured = null;
    }

    private void request() {
        PacketDistributor.sendToServer(new RadarPayloads.Request(pos, range));
    }

    @Override
    public void tick() {
        Player p = Minecraft.getInstance().player;
        if (p == null || p.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > 64) { onClose(); return; }
        // The server does not answer while the weather steps: ask again soon after a change of range.
        if (++ticks % (data.range() == range ? REFRESH_TICKS : RETRY_TICKS) == 0) request();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.renderBackground(g, mouseX, mouseY, partial);
        int left = (width - PANEL_W) / 2, top = (height - PANEL_H) / 2;
        int mx = left + 8, my = top + 28;
        g.fill(left, top, left + PANEL_W, top + PANEL_H, 0xEE101418);
        g.renderOutline(left, top, PANEL_W, PANEL_H, 0xFF5A6470);
        g.drawString(font, "Weather Radar", left + 8, top + 8, 0xFFE0E8F0);
        g.drawString(font, String.format("Station %d, %d", pos.getX(), pos.getZ()), left + 100, top + 8, 0xFF90A0B0);
        drawMap(g, mx, my);
        if (forecast) drawForecast(g, left + MAP + 16, top + 28);
        else drawSide(g, left + MAP + 16, top + 28);
    }

    private void drawMap(GuiGraphics g, int mx, int my) {
        Radar r = data.radar();
        paint(r);
        g.blit(PICTURE, mx, my, 0, 0, MAP, MAP, MAP, MAP);
        double scale = r.scale() / PX; // blocks per screen pixel
        int cx = mx + MAP / 2, cy = my + MAP / 2;
        // Range rings and the sweep.
        for (int ring = 1; ring <= 2; ring++) circle(g, cx, cy, MAP / 2.0 * ring / 3, 0x40B0FFB0, mx, my);
        double ang = (Util.getMillis() % 4000) / 4000.0 * 2 * Math.PI;
        for (int t = 0; t < 12; t++) {
            double a = ang - t * 0.04;
            line(g, cx, cy, cx + Math.cos(a) * MAP / 2, cy + Math.sin(a) * MAP / 2, ((0x60 - t * 5) << 24) | 0x60FF80, 1, mx, my);
        }
        // Fronts and lows.
        for (Radar.Front f : r.lows) {
            if (f.cold() != null) frontLine(g, f.cold(), cx, cy, scale, 0xFF3070FF, mx, my);
            if (f.warm() != null) frontLine(g, f.warm(), cx, cy, scale, 0xFFFF4040, mx, my);
            int lx = (int) (cx + f.x() / scale), ly = (int) (cy + f.z() / scale);
            if (inMap(lx, ly, mx, my)) {
                g.drawString(font, f.tropical() ? "S" : "L", lx - 2, ly - 4, f.tropical() ? 0xFFFF40FF : 0xFFFF5050);
            }
        }
        // Station and player.
        g.fill(cx - 4, cy, cx + 5, cy + 1, 0xFFFFFFFF);
        g.fill(cx, cy - 4, cx + 1, cy + 5, 0xFFFFFFFF);
        Player p = Minecraft.getInstance().player;
        if (p != null) {
            int px = (int) (cx + (p.getX() - r.centreX) / scale), py = (int) (cy + (p.getZ() - r.centreZ) / scale);
            if (inMap(px, py, mx, my)) g.fill(px - 1, py - 1, px + 2, py + 2, 0xFFFFE040);
        }
        g.drawString(font, "N", cx - 2, my + 2, 0xFFE0E8F0);
        g.renderOutline(mx - 1, my - 1, MAP + 2, MAP + 2, 0xFF5A6470);
    }

    private void drawForecast(GuiGraphics g, int x, int y) {
        List<String> lines = data.forecast();
        boolean text = lines.size() < Forecast.LINES; // one line that says why there is no forecast, or none yet
        if (lines.isEmpty()) lines = List.of("Working out the forecast...");
        for (int i = 0; i < lines.size(); i++) {
            boolean heading = !text && i % Forecast.LINES == 0;
            if (heading && i > 0) y += 8;
            for (var line : font.split(Component.literal(lines.get(i)), 176)) {
                g.drawString(font, line, x, y, heading ? 0xFF80C0FF : 0xFFD0D8E0);
                y += 11;
            }
        }
    }

    private void drawSide(GuiGraphics g, int x, int y) {
        for (String s : data.lines()) {
            for (var line : font.split(Component.literal(s), 176)) {
                g.drawString(font, line, x, y, s.startsWith("WARNING") ? 0xFFFF6060 : 0xFFD0D8E0);
                y += 10;
            }
            y += 3;
        }
        long age = (Util.getMillis() - receivedAt) / 1000;
        g.drawString(font, "Updated " + age + " s ago", x, y + 4, 0xFF808890);
        // Legend.
        int ly = y + 20;
        int[] legend = {Radar.colour(40, 1), Radar.colour(110, 1), Radar.colour(170, 1), Radar.colour(240, 1), Radar.colour(150, 2), Radar.colour(200, 5)};
        String[] names = {"light", "", "", "heavy", "snow", "hail"};
        for (int i = 0; i < legend.length; i++) {
            g.fill(x + i * 28, ly, x + i * 28 + 26, ly + 6, legend[i]);
            if (names[i].isEmpty()) continue;
            // "heavy" ends under its swatch so it doesn't run into "snow".
            int tx = i == 3 ? x + i * 28 + 26 - font.width(names[i]) : x + i * 28 + (i >= 4 ? 4 : 0);
            g.drawString(font, names[i], tx, ly + 8, 0xFF808890);
        }
        g.fill(x, ly + 22, x + 20, ly + 24, 0xFF3070FF);
        g.drawString(font, "cold front", x + 24, ly + 19, 0xFF808890);
        g.fill(x + 90, ly + 22, x + 110, ly + 24, 0xFFFF4040);
        g.drawString(font, "warm front", x + 114, ly + 19, 0xFF808890);
    }

    private static boolean inMap(int x, int y, int mx, int my) {
        return x >= mx && y >= my && x < mx + MAP && y < my + MAP;
    }

    private void frontLine(GuiGraphics g, float[] l, int cx, int cy, double scale, int colour, int mx, int my) {
        line(g, cx + l[0] / scale, cy + l[1] / scale, cx + l[2] / scale, cy + l[3] / scale, colour, 2, mx, my);
    }

    private static void line(GuiGraphics g, double x0, double y0, double x1, double y1, int colour, int w, int mx, int my) {
        int steps = (int) Math.max(1, Math.hypot(x1 - x0, y1 - y0));
        for (int s = 0; s <= steps; s++) {
            int x = (int) (x0 + (x1 - x0) * s / steps), y = (int) (y0 + (y1 - y0) * s / steps);
            if (inMap(x, y, mx, my)) g.fill(x, y, x + w, y + w, colour);
        }
    }

    private static void circle(GuiGraphics g, int cx, int cy, double rad, int colour, int mx, int my) {
        int steps = (int) (rad * 6);
        for (int s = 0; s < steps; s++) {
            double a = 2 * Math.PI * s / steps;
            int x = (int) (cx + Math.cos(a) * rad), y = (int) (cy + Math.sin(a) * rad);
            if (inMap(x, y, mx, my)) g.fill(x, y, x + 1, y + 1, colour);
        }
    }
}
