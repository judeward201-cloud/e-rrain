package com.earthterrain.weather.block;

import com.earthterrain.weather.WeatherManager;
import com.earthterrain.weather.core.Instruments;
import com.earthterrain.weather.core.Instruments.Kind;
import com.earthterrain.weather.core.Instruments.Reading;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A weather instrument: re-reads the local weather every 2 s, outputs it as a redstone signal (all sides) and prints
 * the reading when used. Facing only orients the model.
 */
public class InstrumentBlock extends HorizontalDirectionalBlock {
    public static final IntegerProperty POWER = BlockStateProperties.POWER;
    private static final int INTERVAL = 40;
    /** The siren wails on every SIREN_EVERY-th update: its sound is 6 s = 3 updates long. */
    private static final int SIREN_EVERY = 3;
    private final Kind kind;
    private final VoxelShape shape;

    public InstrumentBlock(Kind kind, VoxelShape shape, BlockBehaviour.Properties props) {
        super(props);
        this.kind = kind;
        this.shape = shape;
        registerDefaultState(stateDefinition.any().setValue(POWER, 0).setValue(FACING, Direction.NORTH));
    }

    public Kind kind() {
        return kind;
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return simpleCodec(p -> new InstrumentBlock(kind, shape, p));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
        b.add(POWER, FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(FACING, ctx.getHorizontalDirection().getOpposite());
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return shape;
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        if (!old.is(this)) level.scheduleTick(pos, this, 1);
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        WeatherManager m = WeatherManager.get();
        if (m != null && m.stepping()) { // don't stall the server tick on the weather thread; try again shortly
            level.scheduleTick(pos, this, 5);
            return;
        }
        level.scheduleTick(pos, this, INTERVAL);
        Reading r = m == null ? null : m.reading(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        int power = r == null ? 0 : Instruments.signal(kind, r);
        // One 6 s wail every third update (6 s), so wails never overlap.
        if (kind == Kind.STORM_SIREN && power > 0 && level.getGameTime() / INTERVAL % SIREN_EVERY == 0) {
            level.playSound(null, pos, WeatherBlocks.SIREN_SOUND.get(), SoundSource.BLOCKS, 4f, 1f);
        }
        if (power != state.getValue(POWER)) {
            level.setBlock(pos, state.setValue(POWER, power), Block.UPDATE_ALL);
        }
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        WeatherManager m = WeatherManager.get();
        if (m != null && m.stepping()) { // never wait for the weather thread on the server tick
            player.displayClientMessage(Component.literal("The weather is updating; try again in a moment."), true);
            return InteractionResult.CONSUME;
        }
        // The weather station opens its radar screen; the plain instruments print their reading.
        if (kind == Kind.WEATHER_STATION && player instanceof net.minecraft.server.level.ServerPlayer sp
                && com.earthterrain.weather.RadarServer.send(sp, pos, 0, true)) {
            return InteractionResult.CONSUME;
        }
        Reading r = m == null ? null : m.reading(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        player.displayClientMessage(Component.literal(r == null
                ? "No weather here (needs an E-rrain world; starts 2 s after a player joins)."
                : Instruments.describe(kind, r)), false);
        return InteractionResult.CONSUME;
    }

    @Override
    protected boolean isSignalSource(BlockState state) {
        return true;
    }

    @Override
    protected int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction dir) {
        return state.getValue(POWER);
    }

    @Override
    protected boolean hasAnalogOutputSignal(BlockState state) {
        return true;
    }

    @Override
    protected int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos) {
        return state.getValue(POWER);
    }
}
