package com.earthterrain.weather.client;

import com.earthterrain.EarthTerrain;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.joml.Quaternionf;

/** What a raindrop leaves: a ring that widens on water, or a drop that runs down a wall. It lies flat on its surface. Made by {@link NearRain} only. */
final class RainMark extends TextureSheetParticle {
    private final Quaternionf turn;
    private final Direction wall; // toward the wall; null for a ring
    private final float size, seen;

    private RainMark(ClientLevel level, double x, double y, double z, Direction wall, String sprite, float size, float seen, int life) {
        super(level, x, y, z);
        this.wall = wall;
        this.size = size;
        this.seen = seen;
        turn = wall == null ? new Quaternionf().rotationX(-Mth.HALF_PI) : new Quaternionf().rotationY((float) Math.atan2(-wall.getStepX(), -wall.getStepZ()));
        gravity = 0;
        hasPhysics = false;
        lifetime = life;
        alpha = 0;
        TextureAtlas atlas = (TextureAtlas) Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_PARTICLES);
        setSprite(atlas.getSprite(ResourceLocation.fromNamespaceAndPath(EarthTerrain.MODID, sprite)));
    }

    static RainMark ring(ClientLevel level, double x, double y, double z, double flowX, double flowZ) {
        float r = level.random.nextFloat();
        RainMark m = new RainMark(level, x, y, z, null, "ripple", 0.1f + 0.14f * r, 0.6f, 9 + (int) (6 * r));
        m.xd = flowX * 0.04;
        m.zd = flowZ * 0.04;
        return m;
    }

    static RainMark drop(ClientLevel level, double x, double y, double z, Direction wall) {
        float r = level.random.nextFloat();
        RainMark m = new RainMark(level, x, y, z, wall, "wall_drop", 0.12f + 0.14f * r, 0.45f, 24 + (int) (30 * r));
        m.yd = -0.02 - 0.05 * r;
        return m;
    }

    @Override
    public void tick() {
        xo = x;
        yo = y;
        zo = z;
        if (age++ >= lifetime) {
            remove();
            return;
        }
        // Drops stop and go.
        double ny = y + (wall != null && (age + lifetime) % 13 < 4 ? yd * 0.15 : yd);
        if (wall != null && Mth.floor(ny - size) != Mth.floor(y - size)
                && !NearRain.wet(level, BlockPos.containing(x, ny - size, z).relative(wall), wall.getOpposite())) {
            remove();
            return;
        }
        setPos(x + xd, ny, z + zd);
        float left = 1 - age / (float) lifetime;
        alpha = seen * (wall == null ? left : Math.min(1, Math.min(age / 4f, left * 3)));
    }

    @Override
    public float getQuadSize(float partial) {
        return wall != null ? size : size * (0.15f + 0.85f * Mth.sqrt(Math.min(1, (age + partial) / lifetime)));
    }

    @Override
    public void render(VertexConsumer buffer, Camera camera, float partial) {
        renderRotatedQuad(buffer, camera, turn, partial);
    }

    @Override
    public ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
    }
}
