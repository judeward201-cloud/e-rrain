package com.earthterrain.flood.write;

import com.earthterrain.EarthTerrain;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.neoforged.neoforge.fluids.BaseFlowingFluid;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Flood water: looks and swims like water, but never flows, spreads or dries up by itself; only the {@link FloodWriter} moves it.
 * Being a block of its own is what tells it from a pond or a player's water. A bucket takes ordinary water out of it.
 */
public final class FloodWaterBlock extends LiquidBlock {
    private static final DeferredRegister<Fluid> FLUIDS = DeferredRegister.create(Registries.FLUID, EarthTerrain.MODID);
    private static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(Registries.BLOCK, EarthTerrain.MODID);

    public static final Supplier<Still> STILL = FLUIDS.register("flood_water", () -> new Still(fluid()));
    public static final Supplier<Shallow> SHALLOW = FLUIDS.register("shallow_flood_water", () -> new Shallow(fluid()));
    public static final Supplier<FloodWaterBlock> BLOCK = BLOCKS.register("flood_water", () -> new FloodWaterBlock(STILL.get(),
            BlockBehaviour.Properties.ofFullCopy(Blocks.WATER)));

    private FloodWaterBlock(BaseFlowingFluid fluid, Properties properties) {
        super(fluid, properties);
    }

    public static void register(IEventBus modBus) {
        FLUIDS.register(modBus);
        BLOCKS.register(modBus);
    }

    private static BaseFlowingFluid.Properties fluid() {
        // Vanilla's own fluid type: with another one, Entity.isInWater() and the eyes' water checks answer no.
        return new BaseFlowingFluid.Properties(() -> NeoForgeMod.WATER_TYPE.value(), STILL, SHALLOW).bucket(() -> Items.WATER_BUCKET).block(BLOCK).explosionResistance(100);
    }

    /** Water of this height, 1 to 8 eighths of a block. */
    static BlockState of(int eighths) {
        return BLOCK.get().defaultBlockState().setValue(LEVEL, 8 - eighths);
    }

    /** Its height in eighths. */
    static int eighths(BlockState s) {
        return s.getFluidState().getAmount();
    }

    /** Water beside or under flood water draws no face against it, or a river under a flood keeps a second surface. */
    @Override
    public boolean shouldHideAdjacentFluidFace(BlockState state, Direction face, FluidState adjacent) {
        return adjacent.is(FluidTags.WATER);
    }

    /** Whether the fluid {@code mine} hides the face {@code other} turns to it: its own kind, or flood water against water. */
    public static boolean sameBody(FluidState mine, FluidState other) {
        return mine.getType().isSame(other.getType())
                || (other.getType() instanceof Still || other.getType() instanceof Shallow) && mine.is(FluidTags.WATER);
    }

    // The writer decides where the water goes: no ticks, no spreading, and no other fluid pushes it away.

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {}

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, BlockPos from, boolean moving) {}

    @Override
    protected BlockState updateShape(BlockState state, Direction side, BlockState other, LevelAccessor level, BlockPos pos, BlockPos otherPos) {
        return state;
    }

    public static final class Still extends BaseFlowingFluid.Source {
        Still(Properties p) {
            super(p);
        }

        @Override
        public void tick(Level level, BlockPos pos, FluidState state) {}

        @Override
        protected boolean canBeReplacedWith(FluidState state, BlockGetter level, BlockPos pos, Fluid by, Direction from) {
            return false;
        }
    }

    public static final class Shallow extends BaseFlowingFluid.Flowing {
        Shallow(Properties p) {
            super(p);
        }

        @Override
        public void tick(Level level, BlockPos pos, FluidState state) {}

        @Override
        protected boolean canBeReplacedWith(FluidState state, BlockGetter level, BlockPos pos, Fluid by, Direction from) {
            return false;
        }
    }
}
