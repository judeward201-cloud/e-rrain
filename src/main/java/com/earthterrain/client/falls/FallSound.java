package com.earthterrain.client.falls;

import com.earthterrain.EarthTerrain;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.CompletableFuture;
import javax.sound.sampled.AudioFormat;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import org.lwjgl.BufferUtils;

/**
 * The roar of one fall: the game's own wind loop (elytra), lower for bigger falls. That file is stereo, which the game
 * plays without a direction, so it is mixed down to one channel here. The volume, distance included, is set by {@link FallEffects}.
 */
final class FallSound extends AbstractTickableSoundInstance {
    /** Only in sounds.json, not in the registry: the server never plays it. */
    private static final SoundEvent EVENT = SoundEvent.createVariableRangeEvent(
            ResourceLocation.fromNamespaceAndPath(EarthTerrain.MODID, "waterfall"));
    /** Per tick, so nothing jumps when falls are found, change or make room for a louder one. */
    private static final float EASE = 0.02f;

    Falls.Fall fall;
    float target;
    int age;

    FallSound(Falls.Fall fall) {
        super(EVENT, SoundSource.AMBIENT, SoundInstance.createUnseededRandom());
        looping = true;
        delay = 0;
        volume = 0;
        attenuation = Attenuation.NONE;
        pitch = (float) Falls.pitch(fall.strength());
        follow(fall);
        x = fall.x();
        y = fall.y();
        z = fall.z();
    }

    void follow(Falls.Fall f) {
        fall = f;
    }

    float loudness() { return volume; }

    void end() { stop(); }

    @Override
    public boolean canStartSilent() { return true; }

    @Override
    public void tick() {
        volume += Math.max(-EASE, Math.min(EASE, target - volume));
        pitch += 0.05f * ((float) Falls.pitch(fall.strength()) - pitch);
        x += 0.1 * (fall.x() - x);
        y += 0.1 * (fall.y() - y);
        z += 0.1 * (fall.z() - z);
        if (target <= 0 && volume <= 0) stop();
    }

    @Override
    public CompletableFuture<AudioStream> getStream(SoundBufferLibrary buffers, Sound sound, boolean looping) {
        return buffers.getStream(sound.getPath(), looping).thenApply(s -> s.getFormat().getChannels() == 2 ? new Mono(s) : s);
    }

    /** Both channels of a 16-bit stereo stream added up, which also makes this quiet recording louder. */
    record Mono(AudioStream stereo) implements AudioStream {
        @Override
        public AudioFormat getFormat() {
            AudioFormat f = stereo.getFormat();
            return new AudioFormat(f.getSampleRate(), 16, 1, true, f.isBigEndian());
        }

        @Override
        public ByteBuffer read(int size) throws IOException {
            return mix(stereo.read(size * 2));
        }

        static ByteBuffer mix(ByteBuffer in) {
            if (in == null) return null;
            in = in.duplicate().order(ByteOrder.nativeOrder());
            ByteBuffer out = BufferUtils.createByteBuffer(in.remaining() / 4 * 2);
            while (in.remaining() >= 4) out.putShort((short) Math.max(-32768, Math.min(32767, in.getShort() + in.getShort())));
            return out.flip();
        }

        @Override
        public void close() throws IOException { stereo.close(); }
    }
}
