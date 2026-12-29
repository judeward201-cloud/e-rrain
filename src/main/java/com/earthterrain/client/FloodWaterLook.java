package com.earthterrain.client;

import com.earthterrain.EarthTerrain;
import com.earthterrain.flood.write.FloodWaterBlock;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

/** Flood water is see-through like water. Textures and the biome's colour come with vanilla's water fluid type (G3.1.3). */
@EventBusSubscriber(modid = EarthTerrain.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
final class FloodWaterLook {
    private FloodWaterLook() {}

    @SubscribeEvent
    static void setup(FMLClientSetupEvent e) {
        e.enqueueWork(() -> {
            ItemBlockRenderTypes.setRenderLayer(FloodWaterBlock.STILL.get(), RenderType.translucent());
            ItemBlockRenderTypes.setRenderLayer(FloodWaterBlock.SHALLOW.get(), RenderType.translucent());
        });
    }
}
