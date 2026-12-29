package com.earthterrain.client.falls;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;

/**
 * A puff of spray: the white puff picture of the game's clouds, thin, growing while it drifts up and fades in and out.
 * Not a registered particle type: only {@link FallEffects} makes them, on the client.
 */
final class MistParticle extends TextureSheetParticle {
    private final float peak, grow;

    MistParticle(ClientLevel level, double x, double y, double z, double xd, double yd, double zd, float strength, float size) {
        super(level, x, y, z);
        this.xd = xd;
        this.yd = yd;
        this.zd = zd;
        friction = 0.97f;
        gravity = 0;
        setSize(0.2f, 0.2f);
        quadSize = size * (0.5f + 1.1f * strength) * (0.7f + 0.6f * random.nextFloat());
        grow = 1 + 0.012f * (0.5f + random.nextFloat());
        lifetime = (int) ((30 + 50 * strength) * (0.7f + 0.6f * random.nextFloat()));
        peak = 0.3f + 0.25f * random.nextFloat();
        alpha = 0;
        roll = oRoll = random.nextInt(4) * (float) (Math.PI / 2);
        TextureAtlas atlas = (TextureAtlas) Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_PARTICLES);
        setSprite(atlas.getSprite(ResourceLocation.withDefaultNamespace("generic_" + (5 + random.nextInt(3)))));
        float shade = 0.93f + 0.07f * random.nextFloat();
        setColor(shade, shade, 1);
    }

    @Override
    public void tick() {
        super.tick();
        quadSize *= grow;
        float t = (float) age / lifetime;
        alpha = peak * Math.min(1, Math.min(t / 0.2f, (1 - t) / 0.5f));
        if (alpha < 0) alpha = 0;
    }

    @Override
    public ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
    }
}
