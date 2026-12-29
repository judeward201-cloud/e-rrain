package com.earthterrain.weather.block;

import com.earthterrain.EarthTerrain;
import com.earthterrain.weather.core.Instruments.Kind;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Registers the weather instruments: earth_terrain:barometer, anemometer, thermometer, rain_gauge, weather_station, storm_siren. */
public final class WeatherBlocks {
    private WeatherBlocks() {}

    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(EarthTerrain.MODID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(EarthTerrain.MODID);
    public static final DeferredRegister<net.minecraft.sounds.SoundEvent> SOUNDS =
            DeferredRegister.create(net.minecraft.core.registries.Registries.SOUND_EVENT, EarthTerrain.MODID);
    /** One 6 s wail of the storm siren (tools/sounds/siren.py). */
    public static final net.neoforged.neoforge.registries.DeferredHolder<net.minecraft.sounds.SoundEvent, net.minecraft.sounds.SoundEvent> SIREN_SOUND =
            SOUNDS.register("storm_siren", () -> net.minecraft.sounds.SoundEvent.createVariableRangeEvent(
                    net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(EarthTerrain.MODID, "storm_siren")));
    public static final Map<Kind, DeferredBlock<InstrumentBlock>> INSTRUMENTS = new EnumMap<>(Kind.class);
    public static final Map<Kind, DeferredItem<BlockItem>> INSTRUMENT_ITEMS = new EnumMap<>(Kind.class);

    static {
        for (Kind k : Kind.values()) {
            String name = k.name().toLowerCase(Locale.ROOT);
            VoxelShape shape = shape(k);
            DeferredBlock<InstrumentBlock> b = BLOCKS.register(name, () -> new InstrumentBlock(k, shape,
                    BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(1.5f).sound(SoundType.COPPER).noOcclusion()));
            INSTRUMENTS.put(k, b);
            INSTRUMENT_ITEMS.put(k, ITEMS.registerSimpleBlockItem(name, b, new Item.Properties()));
        }
    }

    /** Collision/selection boxes, matching the models (pixels). */
    static VoxelShape shape(Kind k) {
        return switch (k) {
            case BAROMETER -> Block.box(3, 0, 3, 13, 16, 13);
            case THERMOMETER -> Block.box(4, 0, 4, 12, 16, 12);
            case ANEMOMETER -> Block.box(1, 0, 1, 15, 15, 15);
            case RAIN_GAUGE -> Block.box(5, 0, 5, 11, 10, 11);
            case STORM_SIREN -> Block.box(3, 0, 2, 13, 14, 13);
            case WEATHER_STATION -> Block.box(0, 0, 0, 16, 16, 16);
        };
    }

    public static void register(IEventBus modBus) {
        SOUNDS.register(modBus);
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        modBus.addListener(WeatherBlocks::tabs);
    }

    private static void tabs(BuildCreativeModeTabContentsEvent e) {
        if (e.getTabKey() == CreativeModeTabs.REDSTONE_BLOCKS || e.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS) {
            for (DeferredItem<BlockItem> i : INSTRUMENT_ITEMS.values()) e.accept(i);
        }
    }
}
