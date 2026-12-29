package com.earthterrain.debug;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.storage.LevelResource;

/**
 * /tc structures &lt;radius&gt;: which structures start within {@code radius} blocks and how they sit in the ground
 * (G1.6.4). Runs the generator's own structure step on empty chunks, so no chunk of the world is made and any
 * dimension, vanilla's too, can be counted. It works in the background; the answer is a table per structure and a file
 * with every start.
 */
final class StructureCount {
    private static final int THREADS = 4;

    private StructureCount() {}

    static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("structures").then(Commands.literal("built").then(Commands.argument("chunks", IntegerArgumentType.integer(0, 12))
                .executes(c -> built(c.getSource(), IntegerArgumentType.getInteger(c, "chunks"))))).then(Commands.argument("radius", IntegerArgumentType.integer(16, 20000))
                .executes(c -> run(c.getSource(), IntegerArgumentType.getInteger(c, "radius"))));
    }

    /**
     * One start. {@code low}, {@code high}: the lowest and highest solid ground over its pieces; {@code hang}: how far the
     * worst of its pieces that stay level stands above the ground at one of its corners, {@code bury}: how far below.
     */
    private record Found(String name, ChunkPos chunk, BoundingBox box, int low, int high, int hang, int bury, boolean wet, boolean placeholder) {}

    private static int run(CommandSourceStack src, int radius) {
        ServerLevel level = src.getLevel();
        int cx = SectionPos.blockToSectionCoord(src.getPosition().x), cz = SectionPos.blockToSectionCoord(src.getPosition().z), r = radius >> 4;
        ConcurrentLinkedQueue<Found> found = new ConcurrentLinkedQueue<>();
        AtomicInteger row = new AtomicInteger(-r), tried = new AtomicInteger();
        long t0 = System.nanoTime();
        List<Thread> threads = new ArrayList<>();
        ConcurrentLinkedQueue<Throwable> errors = new ConcurrentLinkedQueue<>();
        for (int i = 0; i < THREADS; i++) {
            Thread t = new Thread(() -> {
                try {
                    for (int z; (z = row.getAndIncrement()) <= r; ) {
                        for (int x = -r; x <= r; x++) if (chunk(level, new ChunkPos(cx + x, cz + z), found)) tried.incrementAndGet();
                    }
                } catch (Throwable e) {
                    errors.add(e);
                }
            }, "structure count " + i);
            t.setDaemon(true);
            t.start();
            threads.add(t);
        }
        Thread end = new Thread(() -> {
            try {
                for (Thread t : threads) t.join();
            } catch (InterruptedException e) {
                return;
            }
            double km2 = (2 * r + 1) * 16 / 1000.0;
            String s = errors.isEmpty() ? report(src, found, km2 * km2, cx, cz) + "\n" + tried + " chunks tried, "
                    + (System.nanoTime() - t0) / 1_000_000 + " ms" : "Structure count failed: " + errors.peek();
            com.earthterrain.EarthTerrain.LOGGER.info("Structures:\n{}", s);
            src.getServer().execute(() -> src.sendSuccess(() -> Component.literal(s), false));
        }, "structure count");
        end.setDaemon(true);
        end.start();
        src.sendSuccess(() -> Component.literal("Counting structures; the answer comes here and in the log."), false);
        return 1;
    }

    private static boolean chunk(ServerLevel level, ChunkPos p, ConcurrentLinkedQueue<Found> out) {
        var state = level.getChunkSource().getGeneratorState();
        ChunkGenerator gen = level.getChunkSource().getGenerator();
        boolean any = false;
        for (var set : state.possibleStructureSets()) any |= set.value().placement().isStructureChunk(state, p.x, p.z);
        if (!any) return false;
        ProtoChunk chunk = new ProtoChunk(p, UpgradeData.EMPTY, level, level.registryAccess().registryOrThrow(Registries.BIOME), null);
        gen.createStructures(level.registryAccess(), state, level.structureManager(), chunk, level.getStructureManager());
        var names = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        for (StructureStart s : chunk.getAllStarts().values()) {
            if (s.isValid()) out.add(look(level, gen, names.getKey(s.getStructure()).toString().replace("minecraft:", ""), s));
        }
        return true;
    }

    /**
     * /tc structures built &lt;chunks&gt;: makes the chunks around and says what is really round each structure that starts
     * there: under its level pieces (share of their footprint with no solid block right below) and, for underground ones,
     * the share of open blocks in a shell 2 blocks outside its pieces.
     */
    private static int built(CommandSourceStack src, int radius) {
        ServerLevel level = src.getLevel();
        int cx = SectionPos.blockToSectionCoord(src.getPosition().x), cz = SectionPos.blockToSectionCoord(src.getPosition().z);
        com.earthterrain.gen.chunk.GenTimes.reset();
        for (int x = -radius; x <= radius; x++) for (int z = -radius; z <= radius; z++) level.getChunk(cx + x, cz + z);
        String times = com.earthterrain.gen.chunk.GenTimes.report();
        var names = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        StringBuilder sb = new StringBuilder("structure\tx y z\tpieces\topen under level pieces\topen round pieces\twater round pieces");
        var at = new net.minecraft.core.BlockPos.MutableBlockPos();
        for (int x = -radius; x <= radius; x++) for (int z = -radius; z <= radius; z++) {
            for (StructureStart s : level.getChunk(cx + x, cz + z).getAllStarts().values()) {
                if (!s.isValid()) continue;
                int under = 0, open = 0, round = 0, air = 0, water = 0;
                for (StructurePiece p : s.getPieces()) {
                    BoundingBox b = p.getBoundingBox(), o = b.inflatedBy(2);
                    boolean flat = !(p instanceof PoolElementStructurePiece e) || e.getElement().getProjection() == StructureTemplatePool.Projection.RIGID;
                    for (int bx = o.minX(); bx <= o.maxX(); bx++) for (int bz = o.minZ(); bz <= o.maxZ(); bz++) {
                        boolean in = b.isInside(bx, b.minY(), bz);
                        if (in && flat) {
                            under++;
                            var st = level.getBlockState(at.set(bx, b.minY() - 1, bz));
                            if (st.isAir() || !st.getFluidState().isEmpty()) open++;
                        }
                        if (in || (bx + bz & 3) != 0) continue;
                        boolean mine = false;
                        for (StructurePiece q : s.getPieces()) mine |= q != p && q.getBoundingBox().isInside(bx, (b.minY() + b.maxY()) >> 1, bz);
                        if (mine) continue;
                        for (int y = b.minY(); y <= b.maxY(); y++) {
                            var st = level.getBlockState(at.set(bx, y, bz));
                            round++;
                            if (st.isAir()) air++;
                            else if (!st.getFluidState().isEmpty()) water++;
                        }
                    }
                }
                BoundingBox b = s.getPieces().get(0).getBoundingBox();
                sb.append(String.format("\n%s\t%d %d %d\t%d\t%.1f%%\t%.1f%%\t%.1f%%", names.getKey(s.getStructure()).toString().replace("minecraft:", ""),
                        b.getCenter().getX(), b.minY(), b.getCenter().getZ(), s.getPieces().size(), 100.0 * open / Math.max(1, under),
                        100.0 * air / Math.max(1, round), 100.0 * water / Math.max(1, round)));
            }
        }
        com.earthterrain.EarthTerrain.LOGGER.info("Structures built:\n{}\n{}", sb, times);
        src.sendSuccess(() -> Component.literal(sb + "\n" + times), false);
        return 1;
    }

    private static Found look(ServerLevel level, ChunkGenerator gen, String name, StructureStart s) {
        var random = level.getChunkSource().randomState();
        int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE, hang = 0, bury = 0;
        boolean wet = false, placeholder = false;
        BoundingBox all = null;
        // Vanilla's heights cost a hundred times ours: of its large mineshafts only some pieces are looked at.
        int step = gen instanceof com.earthterrain.gen.chunk.TerrainChunkGenerator ? 1 : 1 + s.getPieces().size() / 12;
        for (int n = 0; n < s.getPieces().size(); n += step) {
            StructurePiece p = s.getPieces().get(n);
            BoundingBox b = p.getBoundingBox();
            all = all == null ? b : BoundingBox.encapsulatingBoxes(List.of(all, b)).orElse(all);
            boolean pool = p instanceof PoolElementStructurePiece;
            boolean level0 = p instanceof PoolElementStructurePiece e && e.getElement().getProjection() == StructureTemplatePool.Projection.RIGID;
            int floor = b.minY() + (p instanceof PoolElementStructurePiece e ? e.getGroundLevelDelta() : 0);
            // Vanilla's templates wait at 90 (igloos, ruins, wrecks, treasure) or 64 (temples, huts) for the real ground.
            placeholder |= !pool && (b.minY() == 90 || b.minY() == 64);
            int[] xs = {b.minX(), b.maxX(), (b.minX() + b.maxX()) >> 1}, zs = {b.minZ(), b.maxZ(), (b.minZ() + b.maxZ()) >> 1};
            for (int i = 0; i < 5; i++) {
                int x = xs[i == 4 ? 2 : i & 1], z = zs[i == 4 ? 2 : i >> 1];
                int g = gen.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level, random); // first block above the ground
                low = Math.min(low, g);
                high = Math.max(high, g);
                if (i == 4 && gen.getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, level, random) > g) wet = true;
                if (level0 || !pool) {
                    hang = Math.max(hang, floor - g);
                    bury = Math.max(bury, g - floor);
                }
            }
        }
        return new Found(name, s.getChunkPos(), all, low, high, hang, bury, wet, placeholder);
    }

    private static String report(CommandSourceStack src, Iterable<Found> found, double km2, int cx, int cz) {
        Map<String, List<Found>> by = new TreeMap<>();
        for (Found f : found) by.computeIfAbsent(f.name, k -> new ArrayList<>()).add(f);
        StringBuilder sb = new StringBuilder(String.format("%.1f km2. Half of the starts lie under, and nine in ten: 'drop' ground range under the pieces, 'hang' and 'bury' of the worst level piece\n", km2));
        sb.append("structure\tn\tper km2\tlowest y 10/50/90%\tdrop 50/90%\thang 50/90%\tbury 50/90%\tin water\n");
        StringBuilder rows = new StringBuilder("structure\tchunk x\tchunk z\tx\ty\tz\ttop y\tsize x\tsize z\tground low\tground high\thang\tbury\twater\tplaceholder\n");
        by.forEach((name, l) -> {
            boolean ph = l.stream().anyMatch(Found::placeholder);
            sb.append(String.format("%s\t%d\t%.2f\t%s\t%s\t%s\t%s\t%d%%\n", name, l.size(), l.size() / km2,
                    ph ? "ground" : at(l, f -> f.box.minY(), 10, 50, 90), at(l, f -> f.high - f.low, 50, 90),
                    ph ? "-" : at(l, Found::hang, 50, 90), ph ? "-" : at(l, Found::bury, 50, 90),
                    100 * l.stream().filter(Found::wet).count() / l.size()));
            for (Found f : l) rows.append(String.join("\t", name, "" + f.chunk.x, "" + f.chunk.z, "" + f.box.getCenter().getX(), "" + f.box.minY(),
                    "" + f.box.getCenter().getZ(), "" + f.box.maxY(), "" + f.box.getXSpan(), "" + f.box.getZSpan(), "" + f.low, "" + f.high,
                    "" + f.hang, "" + f.bury, "" + f.wet, "" + f.placeholder)).append('\n');
        });
        Path file = src.getServer().getWorldPath(LevelResource.ROOT).resolve("earth_terrain").resolve("structures_" + cx + "_" + cz + ".tsv");
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, rows);
            sb.append("Every start: ").append(file.toAbsolutePath().normalize());
        } catch (IOException e) {
            sb.append("Could not write ").append(file).append(": ").append(e);
        }
        return sb.toString();
    }

    private static String at(List<Found> l, java.util.function.ToIntFunction<Found> f, int... percent) {
        int[] v = l.stream().mapToInt(f).sorted().toArray();
        return Arrays.stream(percent).mapToObj(p -> String.valueOf(v[Math.min(v.length - 1, v.length * p / 100)])).collect(java.util.stream.Collectors.joining("/"));
    }
}
