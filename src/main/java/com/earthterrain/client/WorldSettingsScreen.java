package com.earthterrain.client;

import com.earthterrain.EarthTerrain;
import com.earthterrain.gen.chunk.ClimateBiomeSource;
import com.earthterrain.gen.chunk.TerrainChunkGenerator;
import com.earthterrain.gen.core.GenPresets;
import com.earthterrain.gen.core.GenSettings;
import com.earthterrain.gen.core.MapPreview;
import com.mojang.blaze3d.platform.NativeImage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationContext;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterPresetEditorsEvent;

/**
 * "Customize" screen of the E-rrain world type: sliders for every {@link GenSettings} value (in pages),
 * the spec's presets, and a pan/zoom map preview built in the background by {@link MapPreview}.
 */
public final class WorldSettingsScreen extends Screen {
    public static final ResourceKey<WorldPreset> PRESET =
            ResourceKey.create(Registries.WORLD_PRESET, ResourceLocation.fromNamespaceAndPath(EarthTerrain.MODID, "earth"));

    @EventBusSubscriber(modid = EarthTerrain.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class Registration {
        @SubscribeEvent
        static void register(RegisterPresetEditorsEvent e) {
            e.register(PRESET, WorldSettingsScreen::new);
        }
    }

    private static final String CUSTOM = "Custom";
    private static String lastPage = GenPresets.PAGES.get(0);
    private static String lastLayer = "height";

    private final CreateWorldScreen parent;
    private final long seed;
    private final boolean randomSeed;
    private GenSettings settings;
    private final PreviewTiles preview = new PreviewTiles();
    private final Map<String, ResourceLocation> textures = new HashMap<>();
    private int seenVersion = -1;
    private long changedAt = 0;
    private boolean pending = true;

    private final MapView view = new MapView();
    private int mapX, mapY, mapSize;

    public WorldSettingsScreen(CreateWorldScreen parent, WorldCreationContext ctx) {
        super(Component.translatable(WorldSettingsTexts.TITLE));
        this.parent = parent;
        ChunkGenerator g = ctx.selectedDimensions().overworld();
        settings = g instanceof TerrainChunkGenerator t ? t.settings() : GenSettings.DEFAULT;
        String seedText = parent.getUiState().getSeed();
        var parsed = WorldOptions.parseSeed(seedText);
        randomSeed = parsed.isEmpty();
        seed = parsed.orElse(ctx.options().seed());
    }

    @Override
    protected void init() {
        int left = 8, sw = Math.min(200, width / 2 - 16);
        mapX = left + sw + 12;
        mapY = 54;
        mapSize = Math.max(64, Math.min(width - mapX - 8, height - mapY - 56));
        view.place(mapX, mapY, mapSize);

        String current = GenPresets.match(settings);
        List<String> presetNames = new ArrayList<>(GenPresets.PRESETS.keySet());
        presetNames.add(CUSTOM);
        addRenderableWidget(CycleButton.<String>builder(v -> Component.translatable(v.equals(CUSTOM) ? WorldSettingsTexts.CUSTOM : WorldSettingsTexts.preset(v)))
                .withValues(presetNames).withInitialValue(current == null ? CUSTOM : current)
                .create(left, 20, sw, 20, Component.translatable(WorldSettingsTexts.PRESET), (b, v) -> {
                    if (!v.equals(CUSTOM)) setSettings(GenPresets.preset(v));
                }));
        addRenderableWidget(CycleButton.<String>builder(v -> Component.translatable(WorldSettingsTexts.page(v)))
                .withValues(GenPresets.PAGES).withInitialValue(lastPage)
                .create(mapX, 20, Math.min(140, mapSize), 20, Component.translatable(WorldSettingsTexts.PAGE), (b, v) -> {
                    lastPage = v;
                    rebuildWidgets();
                }));

        int y = mapY, step = Math.max(21, Math.min(22, (height - mapY - 30) / 8));
        for (GenPresets.Slider s : GenPresets.SLIDERS) {
            if (!s.page().equals(lastPage)) continue;
            addRenderableWidget(new SettingSlider(left, y, sw, 20, s));
            y += step;
        }

        int by = mapY + mapSize + 4, half = (mapSize - 4) / 2;
        addRenderableWidget(CycleButton.<String>builder(v -> Component.translatable(WorldSettingsTexts.layer(v)))
                .withValues(MapPreview.LAYERS).withInitialValue(lastLayer)
                .create(mapX, by, half, 20, Component.translatable(WorldSettingsTexts.MAP), (b, v) -> lastLayer = v));
        addRenderableWidget(Button.builder(Component.translatable(WorldSettingsTexts.RESET_VIEW), b -> view.reset())
                .bounds(mapX + half + 4, by, half, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> apply())
                .bounds(mapX, by + 24, half, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose())
                .bounds(mapX + half + 4, by + 24, half, 20).build());
    }

    private void setSettings(GenSettings s) {
        if (s.equals(settings)) return;
        settings = s;
        changedAt = System.currentTimeMillis();
        pending = true;
        rebuildWidgets();
    }

    private void apply() {
        GenSettings s = settings;
        parent.getUiState().updateDimensions((reg, dims) -> {
            ChunkGenerator old = dims.overworld();
            BiomeSource biomes = old instanceof TerrainChunkGenerator t ? t.getBiomeSource() : new ClimateBiomeSource(
                    reg.lookupOrThrow(Registries.BIOME));
            return dims.replaceOverworldGenerator(reg, new TerrainChunkGenerator(biomes, s));
        });
        onClose();
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public void removed() {
        preview.close();
        releaseTextures();
    }

    private void releaseTextures() {
        for (ResourceLocation rl : textures.values()) Minecraft.getInstance().getTextureManager().release(rl);
        textures.clear();
    }

    @Override
    public void tick() {
        // wait 300 ms after the last slider move, so dragging doesn't queue a region per step
        if (pending && System.currentTimeMillis() - changedAt > 300) {
            pending = false;
            releaseTextures();
            preview.configure(seed, settings);
        }
        if (!pending) requestVisible();
    }

    private void requestVisible() {
        preview.want(false, view.tiles(MapView.COARSE_TILE, MapView.MAX_COARSE * MapView.MAX_COARSE));
        preview.want(true, showFine() ? view.tiles(settings.regionSize(), 4) : List.of());
    }

    /** Finer maps once the coarse ones would look blocky (about 2 screen pixels per coarse cell). */
    private boolean showFine() {
        return view.scale() < 40;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        g.drawCenteredString(font, title, width / 2, 6, 0xFFFFFF);
        g.fill(mapX - 1, mapY - 1, mapX + mapSize + 1, mapY + mapSize + 1, 0xFF808080);
        g.fill(mapX, mapY, mapX + mapSize, mapY + mapSize, 0xFF101018);
        g.enableScissor(mapX, mapY, mapX + mapSize, mapY + mapSize);
        drawTiles(g, false, MapView.COARSE_TILE);
        if (showFine()) drawTiles(g, true, settings.regionSize());
        // spawn marker at 0,0
        int sx = view.screenX(0), sz = view.screenY(0);
        g.fill(sx - 2, sz, sx + 3, sz + 1, 0xFFFF2020);
        g.fill(sx, sz - 2, sx + 1, sz + 3, 0xFFFF2020);
        g.disableScissor();

        g.drawString(font, Component.translatable(randomSeed ? WorldSettingsTexts.SEED_RANDOM : WorldSettingsTexts.SEED,
                Long.toString(seed)), mapX, mapY - 10, 0xA0A0A0);
        Component status = pending || preview.working() ? Component.translatable(WorldSettingsTexts.GENERATING)
                : Component.translatable(WorldSettingsTexts.ACROSS, String.format("%,d", Math.round(mapSize * view.scale())));
        g.drawString(font, status, mapX + 2, mapY + mapSize - 10, 0xFFFFFF);
        if (view.contains(mouseX, mouseY)) {
            g.drawString(font, Component.translatable(WorldSettingsTexts.POSITION, Long.toString(Math.round(view.worldX(mouseX))),
                    Long.toString(Math.round(view.worldZ(mouseY)))), mapX + 2, mapY + 2, 0xFFFFFF);
        }
    }

    private void drawTiles(GuiGraphics g, boolean fine, int size) {
        for (int[] r : view.tiles(size, 36)) {
            MapPreview.Tile t = preview.tile(fine, r[0], r[1]);
            if (t == null) continue;
            int x = view.screenX(t.x0()), z = view.screenY(t.z0());
            int x2 = view.screenX(t.x0() + t.size()), z2 = view.screenY(t.z0() + t.size());
            g.blit(texture(t), x, z, x2 - x, z2 - z, 0, 0, t.px(), t.px(), t.px(), t.px());
        }
    }

    private ResourceLocation texture(MapPreview.Tile t) {
        String key = (t.fine() ? "f" : "c") + "_" + t.rx() + "_" + t.rz() + "_" + lastLayer;
        return textures.computeIfAbsent(key, k -> {
            int[] argb = t.layers().get(lastLayer);
            NativeImage img = new NativeImage(t.px(), t.px(), false);
            for (int j = 0; j < t.px(); j++) {
                for (int i = 0; i < t.px(); i++) {
                    int c = argb[j * t.px() + i];
                    // ARGB -> ABGR
                    img.setPixelRGBA(i, j, 0xFF000000 | (c & 0xFF) << 16 | (c & 0xFF00) | (c >> 16 & 0xFF));
                }
            }
            ResourceLocation rl = ResourceLocation.fromNamespaceAndPath(EarthTerrain.MODID,
                    "preview/" + k.replace('-', 'm') + "_" + System.identityHashCode(t));
            Minecraft.getInstance().getTextureManager().register(rl, new DynamicTexture(img));
            return rl;
        });
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (draggingMap) {
            view.pan(dx, dy);
            return true;
        }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    private boolean draggingMap;

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        draggingMap = view.contains(mx, my);
        if (draggingMap) return true;
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        draggingMap = false;
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (view.contains(mx, my) && sy != 0) {
            view.zoom(mx, my, sy > 0);
            return true;
        }
        return super.mouseScrolled(mx, my, sx, sy);
    }

    private final class SettingSlider extends AbstractSliderButton {
        private final GenPresets.Slider spec;

        SettingSlider(int x, int y, int w, int h, GenPresets.Slider spec) {
            super(x, y, w, h, Component.empty(), 0);
            this.spec = spec;
            this.value = toSlider(settings.toMap().get(spec.key()));
            updateMessage();
        }

        private double toSlider(double v) {
            if (spec.options() != null) {
                for (int i = 0; i < spec.options().length; i++) if (spec.options()[i] == v) return i / (spec.options().length - 1.0);
                return 0;
            }
            return (v - spec.min()) / (spec.max() - spec.min());
        }

        private double fromSlider() {
            if (spec.options() != null) return spec.options()[(int) Math.round(value * (spec.options().length - 1))];
            return spec.snap(spec.min() + value * (spec.max() - spec.min()));
        }

        @Override
        protected void updateMessage() {
            double v = fromSlider();
            String words = WorldSettingsTexts.value(spec, v);
            setMessage(CommonComponents.optionNameValue(Component.translatable(WorldSettingsTexts.slider(spec)),
                    words == null ? Component.literal(spec.format(v)) : Component.translatable(words)));
        }

        @Override
        protected void applyValue() {
            GenSettings s = GenPresets.with(settings, spec.key(), fromSlider());
            if (s.equals(settings)) return;
            settings = s;
            changedAt = System.currentTimeMillis();
            pending = true;
            // keep the preset label in step without rebuilding (that would drop the slider being dragged)
            for (var w : children()) {
                if (w instanceof CycleButton<?> cb && cb.getX() == 8 && cb.getY() == 20) {
                    @SuppressWarnings("unchecked") CycleButton<String> p = (CycleButton<String>) cb;
                    String m = GenPresets.match(settings);
                    p.setValue(m == null ? CUSTOM : m);
                }
            }
        }
    }
}
