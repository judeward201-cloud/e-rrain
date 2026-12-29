package com.earthterrain.volcano.run;

import com.earthterrain.EarthTerrain;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Volcanic ash, earth_terrain:ash: layers like snow, to shovel away, that light and warmth do not melt. */
public final class AshBlock extends SnowLayerBlock {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(EarthTerrain.MODID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(EarthTerrain.MODID);
    public static final DeferredBlock<AshBlock> BLOCK = BLOCKS.register("ash", () -> new AshBlock(BlockBehaviour.Properties.of()
            .mapColor(MapColor.COLOR_GRAY).replaceable().forceSolidOff().strength(0.2f).sound(SoundType.SAND)
            .isViewBlocking((s, l, p) -> s.getValue(LAYERS) >= MAX_HEIGHT).pushReaction(PushReaction.DESTROY)));
    private static final DeferredItem<BlockItem> ITEM = ITEMS.registerSimpleBlockItem("ash", BLOCK, new Item.Properties());

    private AshBlock(Properties p) {
        super(p);
    }

    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        modBus.addListener((BuildCreativeModeTabContentsEvent e) -> {
            if (e.getTabKey() == CreativeModeTabs.NATURAL_BLOCKS) e.accept(ITEM);
        });
    }

    public static BlockState of(int layers) {
        return BLOCK.get().defaultBlockState().setValue(LAYERS, layers);
    }

    @Override
    protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {}
}
