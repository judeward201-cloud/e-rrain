package com.earthterrain;

import com.earthterrain.debug.TcCommands;
import com.earthterrain.gen.chunk.ClimateBiomeSource;
import com.earthterrain.gen.chunk.TerrainChunkGenerator;
import com.earthterrain.gen.region.RegionManager;
import com.earthterrain.weather.WeatherCommands;
import com.earthterrain.weather.WeatherManager;
import com.earthterrain.weather.WeatherSync;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.slf4j.Logger;

// The value here must match the modId in META-INF/neoforge.mods.toml (set from mod_id in gradle.properties).
@Mod(EarthTerrain.MODID)
public class EarthTerrain {
    public static final String MODID = "earth_terrain";
    public static final Logger LOGGER = LogUtils.getLogger();

    private static final DeferredRegister<MapCodec<? extends ChunkGenerator>> CHUNK_GENERATORS =
            DeferredRegister.create(Registries.CHUNK_GENERATOR, MODID);
    private static final DeferredRegister<MapCodec<? extends BiomeSource>> BIOME_SOURCES =
            DeferredRegister.create(Registries.BIOME_SOURCE, MODID);

    private static final DeferredRegister<net.minecraft.world.level.levelgen.feature.Feature<?>> FEATURES =
            DeferredRegister.create(Registries.FEATURE, MODID);

    static {
        FEATURES.register("climate_freeze", com.earthterrain.gen.feature.ClimateFreezeFeature::new);
        FEATURES.register("rocks", com.earthterrain.gen.feature.RocksFeature::new);
        CHUNK_GENERATORS.register("terrain", () -> TerrainChunkGenerator.CODEC);
        BIOME_SOURCES.register("climate", () -> ClimateBiomeSource.CODEC);
    }

    public EarthTerrain(IEventBus modEventBus, ModContainer modContainer) {
        CHUNK_GENERATORS.register(modEventBus);
        FEATURES.register(modEventBus);
        BIOME_SOURCES.register(modEventBus);
        modEventBus.addListener(this::registerPayloads);
        modContainer.registerConfig(net.neoforged.fml.config.ModConfig.Type.SERVER, com.earthterrain.weather.WeatherConfig.SPEC);
        com.earthterrain.weather.block.WeatherBlocks.register(modEventBus);
        com.earthterrain.weather.BuriedPlants.register(modEventBus);
        com.earthterrain.weather.ClearedSnow.register(modEventBus);
        com.earthterrain.placed.PlayerBlocks.register(modEventBus, NeoForge.EVENT_BUS);
        com.earthterrain.flood.write.FloodWaterBlock.register(modEventBus);
        com.earthterrain.flood.run.Floods.register(NeoForge.EVENT_BUS);
        com.earthterrain.volcano.run.Volcanism.register(modEventBus, NeoForge.EVENT_BUS);
        com.earthterrain.quake.run.Quaking.register(NeoForge.EVENT_BUS);
        modContainer.registerConfig(net.neoforged.fml.config.ModConfig.Type.SERVER, com.earthterrain.quake.run.QuakeConfig.SPEC, com.earthterrain.quake.run.QuakeConfig.FILE);
        modContainer.registerConfig(net.neoforged.fml.config.ModConfig.Type.SERVER, com.earthterrain.flood.FloodConfig.SPEC, com.earthterrain.flood.FloodConfig.FILE);
        com.earthterrain.hazard.HazardSounds.register(modEventBus);
        com.earthterrain.hazard.Hazards.register(NeoForge.EVENT_BUS);
        modContainer.registerConfig(net.neoforged.fml.config.ModConfig.Type.SERVER, com.earthterrain.hazard.HazardConfig.SPEC, com.earthterrain.hazard.HazardConfig.FILE);
        com.earthterrain.slide.run.SlideSounds.register(modEventBus);
        com.earthterrain.slide.run.Landslides.register(NeoForge.EVENT_BUS);
        com.earthterrain.quake.run.Quaking.listen(com.earthterrain.slide.run.Landslides::quake);
        modContainer.registerConfig(net.neoforged.fml.config.ModConfig.Type.SERVER, com.earthterrain.slide.SlideConfig.SPEC, com.earthterrain.slide.SlideConfig.FILE);
        com.earthterrain.compat.dh.DhConfig.updateOldFile(net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get().resolve(MODID + "-common.toml"));
        modContainer.registerConfig(net.neoforged.fml.config.ModConfig.Type.COMMON, com.earthterrain.compat.dh.DhConfig.SPEC);
        // Only touch the bridge's classes when Sable is there (they use its types).
        if (net.neoforged.fml.ModList.get().isLoaded("sable")) com.earthterrain.compat.sable.SableWind.register(modEventBus);
        NeoForge.EVENT_BUS.addListener(this::serverAboutToStart);
        NeoForge.EVENT_BUS.addListener(this::serverStopped);
        NeoForge.EVENT_BUS.addListener(this::levelSave);
        NeoForge.EVENT_BUS.addListener(this::registerCommands);
        NeoForge.EVENT_BUS.addListener(this::serverTick);
        NeoForge.EVENT_BUS.addListener(this::playerLoggedIn);
        com.earthterrain.weather.GameWeather.register(NeoForge.EVENT_BUS);
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.level.ChunkEvent.Load e) -> {
            if (e.getLevel() instanceof net.minecraft.server.level.ServerLevel l) com.earthterrain.weather.SeasonalSurface.chunkLoaded(l, e.getChunk().getPos());
        });
    }

    private void serverAboutToStart(ServerAboutToStartEvent event) {
        // Far terrain for Distant Horizons (G5.6.1); its classes are only touched when DH is there.
        if (net.neoforged.fml.ModList.get().isLoaded("distanthorizons")) com.earthterrain.compat.dh.DhTerrain.register();
        RegionManager.setSeed(event.getServer().getWorldData().worldGenOptions().seed(),
                event.getServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("earth_terrain").resolve("regions"));
        WeatherManager.start(event.getServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)
                .resolve("earth_terrain").resolve("weather.dat"));
    }

    private void registerPayloads(RegisterPayloadHandlersEvent event) {
        event.registrar("1").optional().playToClient(WeatherSync.TYPE, WeatherSync.CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> com.earthterrain.weather.client.ClientWeather.receive(payload)));
        event.registrar("1").optional().playToClient(com.earthterrain.hazard.HailSync.TYPE, com.earthterrain.hazard.HailSync.CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> com.earthterrain.hazard.client.HailClient.receive(payload.power())));
        event.registrar("1").optional().playToClient(com.earthterrain.hazard.BlizzardSync.TYPE, com.earthterrain.hazard.BlizzardSync.CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> com.earthterrain.hazard.client.BlizzardClient.receive(payload)));
        event.registrar("1").optional().playToClient(com.earthterrain.weather.CloudSync.TYPE, com.earthterrain.weather.CloudSync.CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> com.earthterrain.weather.client.CloudLayer.receive(payload.field())));
        event.registrar("1").optional().playToClient(com.earthterrain.weather.FoliageSync.TYPE, com.earthterrain.weather.FoliageSync.CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> com.earthterrain.weather.client.SeasonColours.receive(payload.patch())));
        event.registrar("1").optional().playToClient(com.earthterrain.weather.RadarPayloads.Data.TYPE,
                com.earthterrain.weather.RadarPayloads.Data.CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> com.earthterrain.weather.client.RadarScreen.receive(payload)));
        event.registrar("1").optional().playToClient(com.earthterrain.volcano.run.VolcanoSync.TYPE, com.earthterrain.volcano.run.VolcanoSync.CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> com.earthterrain.volcano.client.ClientVolcanoes.receive(payload)));
        event.registrar("1").optional().playToClient(com.earthterrain.volcano.run.BombSync.TYPE, com.earthterrain.volcano.run.BombSync.CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> com.earthterrain.volcano.client.ClientBombs.receive(payload)));
        event.registrar("1").optional().playToClient(com.earthterrain.volcano.run.FlowSync.TYPE, com.earthterrain.volcano.run.FlowSync.CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> com.earthterrain.volcano.client.FlowCloud.receive(payload)));
        event.registrar("1").optional().playToClient(com.earthterrain.volcano.run.SteamSync.TYPE, com.earthterrain.volcano.run.SteamSync.CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> com.earthterrain.volcano.client.SteamCloud.receive(payload)));
        event.registrar("1").optional().playToClient(com.earthterrain.quake.run.QuakeSync.TYPE, com.earthterrain.quake.run.QuakeSync.CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> com.earthterrain.quake.client.ClientQuakes.receive(payload)));
        event.registrar("1").optional().playToServer(com.earthterrain.weather.RadarPayloads.Request.TYPE,
                com.earthterrain.weather.RadarPayloads.Request.CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof net.minecraft.server.level.ServerPlayer sp) com.earthterrain.weather.RadarServer.handle(payload, sp);
                }));
    }

    private void serverStopped(ServerStoppedEvent event) {
        WeatherManager.stop();
        com.earthterrain.gen.underground.CaveRivers.stop();
        RegionManager.clear();
        com.earthterrain.compat.dh.DhStatus.set(null);
    }

    /** Tells whoever can change it which far terrain Distant Horizons shows (G5.6.5): the singleplayer owner and operators. */
    private void playerLoggedIn(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent event) {
        com.earthterrain.compat.dh.DhStatus dh = com.earthterrain.compat.dh.DhStatus.current();
        if (dh == null || !(event.getEntity() instanceof ServerPlayer p)) return;
        if (!p.hasPermissions(2) && !p.server.isSingleplayerOwner(p.getGameProfile())) return;
        p.sendSystemMessage(net.minecraft.network.chat.Component.literal(dh.message).withStyle(
                dh == com.earthterrain.compat.dh.DhStatus.E_RRAIN ? net.minecraft.ChatFormatting.GRAY : net.minecraft.ChatFormatting.YELLOW));
    }

    private void levelSave(net.neoforged.neoforge.event.level.LevelEvent.Save event) {
        WeatherManager w = WeatherManager.get();
        if (w != null && event.getLevel() instanceof ServerLevel level && level.dimension() == Level.OVERWORLD) w.save();
    }

    private void registerCommands(RegisterCommandsEvent event) {
        TcCommands.register(event.getDispatcher());
        WeatherCommands.register(event.getDispatcher());
    }

    /** Region prefetch: the player's region, its 8 neighbours, and the region 60 s ahead of fast movers. */
    private void serverTick(ServerTickEvent.Post event) {
        WeatherManager w = WeatherManager.get();
        if (w != null) w.tick(event.getServer());
        if (event.getServer().getTickCount() % 20 != 0) return;
        String bad = RegionManager.mismatch;
        if (bad != null) {
            RegionManager.mismatch = null;
            event.getServer().getPlayerList().broadcastSystemMessage(net.minecraft.network.chat.Component.literal(
                    "E-rrain: a saved region does not match this world and was not loaded; a fresh copy is used instead (seams possible). " + bad), false);
        }
        ServerLevel level = event.getServer().getLevel(Level.OVERWORLD);
        if (level == null || !(level.getChunkSource().getGenerator() instanceof TerrainChunkGenerator g)) return;
        RegionManager rm = RegionManager.get(g.settings());
        if (rm == null) return;
        int rb = rm.regionBlocks();
        double[] xz = new double[level.players().size() * 2];
        int pi = 0;
        for (ServerPlayer p : level.players()) { xz[pi++] = p.getX(); xz[pi++] = p.getZ(); }
        com.earthterrain.gen.region.RegionJobs.setPlayers(xz);
        for (ServerPlayer p : level.players()) {
            int rx = Math.floorDiv(p.getBlockX(), rb), rz = Math.floorDiv(p.getBlockZ(), rb);
            for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) rm.request(rx + dx, rz + dz);
            // Ahead of fast movers at 20, 60 and 120 s, so the region is built before chunks need it (G5.2.3).
            for (int s : new int[]{20, 60, 120}) {
                Vec3 ahead = p.position().add(p.getDeltaMovement().scale(20 * s));
                rm.request(Math.floorDiv((int) Math.floor(ahead.x), rb), Math.floorDiv((int) Math.floor(ahead.z), rb));
            }
        }
    }
}
