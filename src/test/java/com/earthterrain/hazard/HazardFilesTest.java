package com.earthterrain.hazard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.hazard.core.Hazard;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** The files the hazards need, and what hail does to the game's own crops. */
class HazardFilesTest {
    @BeforeAll
    static void start() {
        // As in HeadlessChunks: without the game's logging, which would write into the repository.
        if (System.getProperty("log4j2.loggerContextFactory") == null)
            System.setProperty("log4j2.loggerContextFactory", "org.apache.logging.log4j.simple.SimpleLoggerContextFactory");
        PrintStream out = System.out, err = System.err;
        if (net.neoforged.fml.loading.LoadingModList.get() == null)
            net.neoforged.fml.loading.LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        System.setOut(out);
        System.setErr(err);
    }

    private static JsonObject json(String path) throws java.io.IOException {
        try (var in = HazardFilesTest.class.getResourceAsStream(path)) {
            assertNotNull(in, path);
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    @Test
    void textsSoundsAndDamageAreThere() throws java.io.IOException {
        JsonObject en = json("/assets/earth_terrain/lang/en_us.json");
        for (Hazard h : Hazard.values()) {
            assertTrue(en.has(h.warningKey()), h.warningKey());
            assertTrue(en.has("earth_terrain.configuration." + (h == Hazard.BLIZZARD ? "blizzards" : h.name().toLowerCase(java.util.Locale.ROOT))));
        }
        assertTrue(en.has("death.attack." + json("/data/earth_terrain/damage_type/hail.json").get("message_id").getAsString()));
        JsonObject hail = json("/assets/earth_terrain/sounds.json").getAsJsonObject("hail");
        assertTrue(en.has(hail.get("subtitle").getAsString()));
        for (var s : hail.getAsJsonArray("sounds"))
            assertNotNull(HazardFilesTest.class.getResource("/assets/earth_terrain/sounds/" + s.getAsString().split(":")[1] + ".ogg"), s.toString());
        assertNotNull(HazardFilesTest.class.getResource("/assets/earth_terrain/textures/particle/hailstone.png"));
    }

    @Test
    void hailSetsCropsBack() {
        BlockState wheat = ((CropBlock) Blocks.WHEAT).getStateForAge(7), beet = ((CropBlock) Blocks.BEETROOTS).getStateForAge(3);
        assertEquals(6, ((CropBlock) Blocks.WHEAT).getAge(Hail.younger(wheat, 0.1, 0)));
        assertEquals(4, ((CropBlock) Blocks.WHEAT).getAge(Hail.younger(wheat, 1, 0.99)));
        assertEquals(0, ((CropBlock) Blocks.BEETROOTS).getAge(Hail.younger(beet, 1, 0.99)));
        BlockState stem = Blocks.MELON_STEM.defaultBlockState();
        assertEquals(6, Hail.younger(stem.setValue(StemBlock.AGE, 7), 0.1, 0).getValue(StemBlock.AGE));
        assertSame(stem, Hail.younger(stem, 1, 0.99), "a seedling stays");
    }
}
