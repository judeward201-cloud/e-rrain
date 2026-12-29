package com.earthterrain.volcano.run;

import com.earthterrain.EarthTerrain;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * The hot lava of an eruption, earth_terrain:molten_rock (G4.1.1.8): looks like lava and burns like it, but is a block that stays where it is; only
 * {@link Lavas} moves it on and lets it cool. So it cannot run away, fill caves or set the land on fire. It is too dense to sink into.
 * Left alone without an eruption (its record lost, or placed by hand) it turns to rock by itself; at water at once.
 */
public final class MoltenRock extends Block {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(EarthTerrain.MODID);
    public static final DeferredBlock<MoltenRock> BLOCK = BLOCKS.register("molten_rock", () -> new MoltenRock(BlockBehaviour.Properties.of()
            .mapColor(MapColor.FIRE).strength(50, 100).requiresCorrectToolForDrops().lightLevel(s -> 15).sound(SoundType.BASALT).noLootTable().randomTicks()
            .isValidSpawn((s, l, p, t) -> t.fireImmune()).emissiveRendering((s, l, p) -> true).pushReaction(PushReaction.BLOCK)));
    /** Those on it stand a little in it, so it burns them. */
    private static final VoxelShape FIRM = Block.box(0, 0, 0, 16, 14, 16);
    private static final MapCodec<MoltenRock> CODEC = simpleCodec(MoltenRock::new);

    private MoltenRock(Properties p) {
        super(p);
    }

    static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
    }

    @Override
    protected MapCodec<MoltenRock> codec() {
        return CODEC;
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return FIRM;
    }

    @Override
    protected void entityInside(BlockState state, Level level, BlockPos pos, Entity entity) {
        entity.lavaHurt();
    }

    @Override
    public PathType getBlockPathType(BlockState state, BlockGetter level, BlockPos pos, Mob mob) {
        return PathType.LAVA;
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction way, BlockState other, LevelAccessor level, BlockPos pos, BlockPos otherPos) {
        if (!other.getFluidState().is(FluidTags.WATER)) return state;
        level.levelEvent(1501, pos, 0); // hiss and steam
        return Blocks.BASALT.defaultBlockState();
    }

    @Override
    protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (!Lavas.runs(pos)) level.setBlockAndUpdate(pos, Blocks.BASALT.defaultBlockState());
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (!level.getBlockState(pos.above()).isAir()) return;
        double x = pos.getX() + random.nextDouble(), z = pos.getZ() + random.nextDouble();
        if (random.nextInt(60) == 0) level.addParticle(ParticleTypes.LAVA, x, pos.getY() + 1, z, 0, 0, 0);
        if (random.nextInt(40) == 0) level.addParticle(ParticleTypes.LARGE_SMOKE, x, pos.getY() + 1.1, z, 0, 0.03, 0);
        if (random.nextInt(300) == 0) level.playLocalSound(x, pos.getY() + 1, z, SoundEvents.LAVA_AMBIENT, SoundSource.BLOCKS, 0.2f + random.nextFloat() * 0.2f, 0.7f + random.nextFloat() * 0.15f, false);
    }
}
