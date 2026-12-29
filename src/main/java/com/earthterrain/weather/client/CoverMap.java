package com.earthterrain.weather.client;

import com.earthterrain.weather.core.CoverGrid;
import com.mojang.blaze3d.platform.GlStateManager;
import java.nio.FloatBuffer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

/**
 * What lies under a roof, round the player, for passes that change only what the sky lights ({@link CloudShadows}). A texture of
 * {@link CoverGrid}'s heights that wraps around: the block column (x, z) is texel (x mod 256, z mod 256).
 */
final class CoverMap {
    /** How far down a tree or a lake is looked through. */
    private static final int DEEP = 48;
    private static final CoverGrid GRID = new CoverGrid();
    private static final FloatBuffer UPLOAD = BufferUtils.createFloatBuffer(256);
    private static final BlockPos.MutableBlockPos POS = new BlockPos.MutableBlockPos();
    private static int texture;
    private static ClientLevel level;

    private CoverMap() {}

    /** Every client tick while something needs the map. */
    static void tick(ClientLevel now, Vec3 eye) {
        if (now != level) {
            level = now;
            GRID.reset();
        }
        GRID.update((int) Math.floor(eye.x) >> 4, (int) Math.floor(eye.z) >> 4, WORLD, 12, 3);
    }

    private static final CoverGrid.World WORLD = new CoverGrid.World() {
        @Override
        public boolean loaded(int x, int z) {
            return level.getChunkSource().hasChunk(x, z);
        }

        @Override
        public void read(int x, int z, float[] to) {
            LevelChunk c = level.getChunk(x, z);
            for (int k = 0; k < 256; k++) to[k] = height(c, k & 15, k >> 4);
        }
    };

    /**
     * The top of the highest block light can't pass, not simply the game's height map: under leaves, glass and water the sun counts, or
     * the ground under every tree would stay bright in a cloud's shadow. Snow lies on what it covers.
     */
    private static float height(LevelChunk c, int x, int z) {
        int top = c.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
        int low = Math.max(level.getMinBuildHeight(), top - DEEP);
        for (int y = top; y >= low; y--) {
            BlockState s = c.getBlockState(POS.set(x, y, z));
            if (s.canOcclude() && !(s.getBlock() instanceof SnowLayerBlock)) return y + 1;
        }
        return CoverGrid.OPEN;
    }

    /** The texture, with what changed since the last frame. */
    static int texture() {
        if (texture == 0) {
            texture = GlStateManager._genTexture();
            GlStateManager._bindTexture(texture);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
            VolumetricClouds.plainUnpack();
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_R32F, CoverGrid.SIZE, CoverGrid.SIZE, 0, GL11.GL_RED, GL11.GL_FLOAT, (FloatBuffer) null);
        }
        boolean bound = false;
        for (int s = 0; s < CoverGrid.CHUNKS * CoverGrid.CHUNKS; s++) {
            float[] h = GRID.takeChanged(s);
            if (h == null) continue;
            if (!bound) {
                GlStateManager._bindTexture(texture);
                VolumetricClouds.plainUnpack();
                bound = true;
            }
            UPLOAD.clear();
            UPLOAD.put(h).flip();
            GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, s % CoverGrid.CHUNKS * 16, s / CoverGrid.CHUNKS * 16, 16, 16, GL11.GL_RED, GL11.GL_FLOAT, UPLOAD);
        }
        return texture;
    }
}
