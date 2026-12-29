package com.earthterrain.weather.client;

import com.earthterrain.EarthTerrain;
import com.earthterrain.weather.core.BlownFlakes;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/** A leaf, or a streak of snow or sand, that the gusts carry over the ground. It rises before a step and ends at a wall. Made by {@link Wind} only. */
final class BlownParticle extends TextureSheetParticle {
    enum Kind { LEAF, SNOW, SAND }

    private static final float[] QUAD = new float[20];
    private final Kind kind;
    private final float seen, phase;
    private double fall;

    BlownParticle(ClientLevel level, double x, double y, double z, Kind kind, int colour) {
        super(level, x, y, z);
        this.kind = kind;
        boolean leaf = kind == Kind.LEAF;
        gravity = 0;
        hasPhysics = false;
        setColor((colour >> 16 & 255) / 255f, (colour >> 8 & 255) / 255f, (colour & 255) / 255f);
        quadSize = leaf ? 0.07f + 0.05f * random.nextFloat() : 0.03f + 0.05f * random.nextFloat();
        lifetime = leaf ? 60 + random.nextInt(60) : 18 + random.nextInt(16);
        seen = leaf ? 1 : 0.35f + 0.25f * random.nextFloat();
        phase = random.nextFloat() * 6.28f;
        roll = oRoll = phase;
        alpha = leaf ? 1 : 0;
        TextureAtlas atlas = (TextureAtlas) Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_PARTICLES);
        setSprite(atlas.getSprite(ResourceLocation.fromNamespaceAndPath(EarthTerrain.MODID, leaf ? "blown_leaf" : "soft_dot")));
    }

    @Override
    public void tick() {
        xo = x;
        yo = y;
        zo = z;
        oRoll = roll;
        if (age++ >= lifetime) {
            remove();
            return;
        }
        double gust = Wind.gusts().at(x, z, 1, 1), blows = Math.hypot(Wind.windX(), Wind.windZ()) * gust;
        int here = ground(x, z);
        boolean lies = kind == Kind.LEAF && y < here + 0.1;
        // Near the ground the wind is weaker; a leaf that lies there waits for the next gust.
        double share = kind != Kind.LEAF ? 0.6 : lies ? (blows > 9 ? 0.4 : 0) : 0.7;
        double want = share * gust / 20;
        xd += 0.25 * (Wind.windX() * want - xd);
        zd += 0.25 * (Wind.windZ() * want - zd);
        double nx = x + xd, nz = z + zd;
        int ahead = Math.max(ground(nx, nz), ground(nx + 3 * xd, nz + 3 * zd));
        double hover = kind == Kind.LEAF ? 0.03 : 0.1 + 0.08 * Math.sin(phase + age * 0.4);
        if (ahead > y + 1.6) {
            remove(); // a wall
            return;
        }
        double ny;
        if (kind == Kind.LEAF) {
            fall = Math.max(-0.09, fall - 0.01);
            if (lies && blows > 9 && random.nextInt(8) == 0) fall = 0.06 + 0.08 * random.nextFloat();
            ny = Math.max(ahead + hover, y + fall + 0.03 * Math.sin(phase + age * 0.3));
            if (ny > y + 0.3) ny = y + 0.3;
            roll += lies ? 0.02f : 0.18f * Mth.sin(phase + age * 0.13f);
        } else ny = y + Math.max(-0.12, Math.min(0.3, ahead + hover - y));
        float in = Math.min(1, age / 5f), left = (lifetime - age) / (kind == Kind.LEAF ? 12f : 8f);
        alpha = seen * Math.min(1, Math.min(kind == Kind.LEAF ? 1 : in, left));
        setPos(nx, ny, nz);
    }

    private int ground(double x, double z) {
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING, Mth.floor(x), Mth.floor(z));
    }

    @Override
    public void render(VertexConsumer buffer, Camera camera, float partial) {
        if (kind == Kind.LEAF) {
            super.render(buffer, camera, partial);
            return;
        }
        Vec3 eye = camera.getPosition();
        double px = Mth.lerp(partial, xo, x) - eye.x, py = Mth.lerp(partial, yo, y) - eye.y, pz = Mth.lerp(partial, zo, z) - eye.z;
        if (px * px + py * py + pz * pz < 0.5) return;
        BlownFlakes.streak(QUAD, 0, px, py, pz, xd * 2.5, (y - yo) * 2.5, zd * 2.5, quadSize);
        int light = getLightColor(partial);
        for (int c = 0; c < 20; c += 5) buffer.addVertex(QUAD[c], QUAD[c + 1], QUAD[c + 2])
                .setUv(Mth.lerp(QUAD[c + 3], getU0(), getU1()), Mth.lerp(QUAD[c + 4], getV0(), getV1())).setColor(rCol, gCol, bCol, alpha).setLight(light);
    }

    @Override
    public ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
    }
}
