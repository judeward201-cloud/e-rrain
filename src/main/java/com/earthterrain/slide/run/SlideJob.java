package com.earthterrain.slide.run;

import com.earthterrain.EarthTerrain;
import com.earthterrain.slide.BuildDamage;
import com.earthterrain.slide.SlideConfig;
import com.earthterrain.slide.core.SlidePlan;
import com.earthterrain.slide.core.Slides;
import com.earthterrain.slide.core.Slope;
import com.earthterrain.slide.write.SlideWriter;
import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * One landslide in the game (G4.3.4): the ground round it is looked at and its run worked out, then the slope cracks and small stones fall, then it
 * comes down, and hurts who is in its way. Saved with the world: before it breaks off it starts over with its signs where it was, later the
 * ground settles where it was going to lie. Server thread.
 */
final class SlideJob {
    private static final ResourceKey<DamageType> HURTS = ResourceKey.create(Registries.DAMAGE_TYPE, ResourceLocation.fromNamespaceAndPath(EarthTerrain.MODID, "landslide"));
    /** Ticks between two pictures of the film, two blows, two roars. */
    private static final int FRAME = (int) (SlidePlan.FRAME * 20), BLOW = 5, ROAR = 25;
    /** Blocks from the slide in which players are warned; a slide with nobody within the second one waits. */
    private static final int WARNED = 64, NEAR = 400;
    /** Slides of fewer blocks than this are not worth it: a build or a river takes up most of the slope. */
    private static final int LEAST = 150;

    Slides.Slide slide;
    private final Landslides owner;
    private final SlideBlocks blocks;
    private final Random random = new Random();
    private int signs;
    private SlideScan scan;
    private CompletableFuture<SlidePlan> planning;
    private SlidePlan plan;
    private SlideWriter writer;
    /** Upper rim of the slope, where it cracks: columns, in the order they open. */
    private List<int[]> rim;
    private int opened, age;
    private boolean warned, over;

    SlideJob(Landslides owner, Slides.Slide slide, int signs) {
        this.owner = owner;
        this.slide = slide;
        this.signs = signs;
        blocks = new SlideBlocks(owner.level(), slide.wet());
    }

    boolean over() {
        return over;
    }

    /** Whether it only waits for land to be loaded. */
    boolean waits() {
        return writer != null && writer.waits();
    }

    /** Returns the blocks changed. */
    int tick(ServerLevel level, int budget, long until) {
        age++;
        if (writer != null) return run(level, budget, until);
        if (plan == null) {
            prepare();
            return 0;
        }
        if (age % 10 == 0) signs(level);
        return blocks.changed();
    }

    private void prepare() {
        if (planning == null) {
            if (scan == null) scan = new SlideScan(slide, SlideConfig.builds() == BuildDamage.OFF);
            if (!scan.step(blocks)) return;
            slide = scan.clear(slide);
            if (slide == null) {
                over = true;
                return;
            }
            planning = owner.plan(slide, scan);
            scan = null;
        }
        if (!planning.isDone()) return;
        plan = planning.join(); // an error goes to the caller, who gives this slide up
        planning = null;
        if (plan.broke < LEAST) {
            over = true;
            return;
        }
        rim = new ArrayList<>();
        double dx = 0, dz = 0;
        for (Slides.Cell c : slide.cells()) {
            dx += c.slope().downX();
            dz += c.slope().downZ();
        }
        for (int c = 0; c < plan.source.length; c++) {
            if (!plan.source[c]) continue;
            int i = c % plan.w, j = c / plan.w;
            // Uphill of it lies ground that stays.
            boolean edge = up(i, j, dx > 0 ? -1 : 1, 0) && Math.abs(dx) > 0.4 * Math.abs(dz) || up(i, j, 0, dz > 0 ? -1 : 1) && Math.abs(dz) > 0.4 * Math.abs(dx);
            if (edge && random.nextInt(4) > 0) rim.add(new int[] {plan.x0 + i * plan.cell + random.nextInt(plan.cell), plan.z0 + j * plan.cell + random.nextInt(plan.cell)});
        }
        java.util.Collections.shuffle(rim, random);
    }

    private boolean up(int i, int j, int di, int dj) {
        int a = i + di, b = j + dj;
        return a < 0 || b < 0 || a >= plan.w || b >= plan.h || !plan.source[b * plan.w + a];
    }

    /** Twice a second while the slope still holds: cracks open along its upper rim, stones roll, it creaks, more and more. */
    private void signs(ServerLevel level) {
        // Nobody near, or the slope itself not loaded: it holds as long.
        if (level.players().stream().noneMatch(p -> Math.hypot(p.getX() - slide.x(), p.getZ() - slide.z()) < NEAR)) return;
        for (Slides.Cell c : slide.cells()) if (!blocks.ready(c.i() * slide.cellSize() >> 4, c.j() * slide.cellSize() >> 4)) return;
        if (!warned && SlideConfig.warning()) {
            for (ServerPlayer p : level.players()) if (near(p, WARNED)) p.sendSystemMessage(Component.translatable("message.earth_terrain.landslide.warning").withStyle(ChatFormatting.YELLOW));
        }
        warned = true;
        int left = Math.max(1, signs / 10);
        for (int n = (rim.size() - opened + left - 1) / left; n > 0 && opened < rim.size(); n--) {
            int[] at = rim.get(opened++);
            if (!blocks.ready(at[0] >> 4, at[1] >> 4) || blocks.spared(at[0], at[1])) continue;
            blocks.churn(at[0], at[1]);
        }
        boolean soon = signs < 200;
        for (int n = soon ? 6 : 2; n > 0; n--) {
            int c = random.nextInt(plan.source.length);
            for (int k = 0; k < 40 && !plan.source[c]; k++) c = random.nextInt(plan.source.length);
            int x = plan.x0 + c % plan.w * plan.cell, z = plan.z0 + c / plan.w * plan.cell;
            if (!plan.source[c] || !blocks.ready(x >> 4, z >> 4)) continue;
            Vec3 at = new Vec3(x + 0.5, blocks.top(x, z) + 1.3, z + 0.5);
            send(level, new BlockParticleOption(ParticleTypes.BLOCK, blocks.sample(random.nextInt(64))), at, 12, 0.5, 0.2, 0.15);
            if (n == 1) level.playSound(null, at.x, at.y, at.z, random.nextInt(3) == 0 ? SoundEvents.POINTED_DRIPSTONE_LAND : SoundEvents.GRAVEL_BREAK, SoundSource.BLOCKS, soon ? 3 : 1.8f, 0.5f + 0.3f * random.nextFloat());
            if (soon && n == 2) level.playSound(null, at.x, at.y, at.z, SlideSounds.ROAR.get(), SoundSource.BLOCKS, 1.5f, 0.6f);
        }
        signs -= 10;
        if (signs > 0) return;
        writer = new SlideWriter(plan, blocks);
        plan = null;
        rim = null;
        age = 0;
    }

    private boolean near(ServerPlayer p, int far) {
        return p.getX() > plan.x0 - far && p.getZ() > plan.z0 - far && p.getX() < plan.x0 + plan.w * plan.cell + far && p.getZ() < plan.z0 + plan.h * plan.cell + far;
    }

    private int run(ServerLevel level, int budget, long until) {
        if (writer.waits() && age % 40 != 0) return 0;
        if (writer.moving() && age % FRAME == 1) {
            writer.next();
            show(level);
        }
        if (writer.moving() && age % BLOW == 0) hurt(level);
        int done = 0;
        do {
            int n = writer.tick(budget - done, 32);
            done += n;
            if (n == 0 && (writer.left() == 0 || writer.stuck())) break;
        } while (done < budget && System.nanoTime() < until && !writer.over());
        over = writer.over();
        return done;
    }

    /** Dust and flying earth where it moves, and the roar. */
    private void show(ServerLevel level) {
        List<int[]> at = writer.moving(random, 14);
        for (int i = 0; i < at.size(); i++) {
            int x = at.get(i)[0], z = at.get(i)[1];
            if (!blocks.ready(x >> 4, z >> 4)) continue;
            Vec3 p = new Vec3(x + 1, blocks.top(x, z) + 1.5, z + 1);
            int speed = SlidePlan.speed(writer.motion(x, z));
            send(level, new BlockParticleOption(ParticleTypes.BLOCK, blocks.sample(i * 7)), p, 10 + speed, 1.2, 0.6, 0.3);
            if (i % 2 == 0) send(level, new DustParticleOptions(new Vector3f(0.45f, 0.37f, 0.28f), 4), p.add(0, 1, 0), slide.wet() > 0.7 ? 2 : 8, 2, 1.5, 0);
            if (i == 0 && age % ROAR < FRAME) {
                level.playSound(null, p.x, p.y, p.z, SlideSounds.ROAR.get(), SoundSource.BLOCKS, 5, 0.75f + 0.2f * random.nextFloat());
            } else if (i == 1) {
                level.playSound(null, p.x, p.y, p.z, SoundEvents.GRAVEL_BREAK, SoundSource.BLOCKS, 3, 0.5f);
            }
        }
    }

    private static void send(ServerLevel level, ParticleOptions what, Vec3 at, int count, double wide, double high, double speed) {
        for (ServerPlayer p : level.players()) if (p.distanceToSqr(at) < 200 * 200) level.sendParticles(p, what, true, at.x, at.y, at.z, count, wide, high, wide, speed);
    }

    /** Whoever stands in moving mud is swept along and hurt, the more the faster and deeper it is. Who is buried suffocates as in any block. */
    private void hurt(ServerLevel level) {
        AABB box = new AABB(writer.x0 - 2, level.getMinBuildHeight(), writer.z0 - 2, writer.x0 + writer.w * writer.cell + 2, level.getMaxBuildHeight(), writer.z0 + writer.h * writer.cell + 2);
        DamageSource source = null;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, box, e -> e.isAlive() && !e.isSpectator())) {
            int x = e.getBlockX(), z = e.getBlockZ();
            byte motion = writer.motion(x, z);
            int speed = SlidePlan.speed(motion);
            if (speed < 2 || !blocks.ready(x >> 4, z >> 4)) continue;
            double deep = writer.mud(x, z) / 2.0, top = blocks.top(x, z) + 1;
            if (e.getY() > top + 1 || e.getY() < top - deep - 2) continue;
            if (source == null) source = level.damageSources().source(HURTS);
            e.hurt(source, (float) Math.max(1, Math.min(8, 0.3 * speed * Math.min(deep, 2))));
            if (e instanceof ServerPlayer p && (p.isCreative() && p.getAbilities().flying)) continue;
            double push = Math.min(0.9, speed / 20.0);
            e.setDeltaMovement(e.getDeltaMovement().scale(0.5).add(SlidePlan.wayX(motion) * push, 0.12, SlidePlan.wayZ(motion) * push));
            e.hurtMarked = true;
        }
    }

    void write(DataOutput out) throws IOException {
        out.writeInt(slide.cellSize());
        out.writeByte(slide.trigger().ordinal());
        out.writeDouble(slide.wet());
        out.writeInt(slide.cells().size());
        for (Slides.Cell c : slide.cells()) {
            Slope s = c.slope();
            out.writeInt(c.i());
            out.writeInt(c.j());
            out.writeByte(s.kind().ordinal());
            for (double v : new double[] {s.thick(), s.slope(), s.rub(), s.sticks(), s.wet(), s.gather(), s.usual(), s.downX(), s.downZ()}) out.writeDouble(v);
        }
        out.writeInt(signs);
        out.writeBoolean(warned);
        out.writeBoolean(writer != null);
        if (writer != null) writer.write(out);
    }

    static SlideJob read(Landslides owner, DataInput in) throws IOException {
        int size = in.readInt();
        Slides.Trigger trigger = Slides.Trigger.values()[in.readByte()];
        double wet = in.readDouble();
        int n = in.readInt();
        if (n < 1 || n > 10_000) throw new IOException("a slide of " + n + " cells");
        List<Slides.Cell> cells = new ArrayList<>();
        for (int k = 0; k < n; k++) {
            int i = in.readInt(), j = in.readInt();
            Slope.Kind kind = Slope.Kind.values()[in.readByte()];
            double[] v = new double[9];
            for (int q = 0; q < 9; q++) v[q] = in.readDouble();
            cells.add(new Slides.Cell(i, j, new Slope(kind, v[0], v[1], v[2], v[3], v[4], v[5], v[6], v[7], v[8])));
        }
        SlideJob j = new SlideJob(owner, new Slides.Slide(List.copyOf(cells), size, trigger, wet), in.readInt());
        j.warned = in.readBoolean();
        if (in.readBoolean()) j.writer = SlideWriter.read(in, j.blocks);
        return j;
    }

    @Override
    public String toString() {
        String at = String.format("Slide at %d %d (%d cells): ", (int) slide.x(), (int) slide.z(), slide.cells().size());
        if (writer == null) return at + (plan == null ? "worked out" : String.format("cracks, comes down in %d s; %.0f blocks break off, it runs %.0f s", signs / 20, plan.broke, plan.seconds()));
        return at + String.format("%s, %d blocks changed, %d cells to do, %+d blocks of ground", writer.moving() ? "runs" : writer.waits() ? "waits for land that is not loaded" : "settles",
                writer.moved(), writer.left(), writer.balance());
    }
}
