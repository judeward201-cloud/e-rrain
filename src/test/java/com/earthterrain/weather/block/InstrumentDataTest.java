package com.earthterrain.weather.block;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.gen.chunk.HeadlessChunks;
import com.earthterrain.weather.core.Instruments.Kind;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.JarURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import net.minecraft.advancements.Advancement;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.ShapedRecipe;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** G5.3.3 the weather instruments' recipes, recipe book unlocks and drops: all six load, and no vanilla recipe takes the same grid. */
class InstrumentDataTest {
    private static final String OURS = "earth_terrain:";
    private static final Map<String, CraftingRecipe> RECIPES = new TreeMap<>();
    private static RegistryOps<JsonElement> ops;

    @BeforeAll
    static void load() throws IOException {
        HeadlessChunks.boot();
        ops = VanillaRegistries.createLookup().createSerializationContext(JsonOps.INSTANCE);
        for (Kind k : Kind.values()) {
            JsonObject json = ours("recipe/" + name(k));
            assertEquals(OURS + name(k), json.getAsJsonObject("result").get("id").getAsString());
            RECIPES.put(name(k), (CraftingRecipe) Recipe.CODEC.parse(ops, standIns(json)).getOrThrow());
        }
    }

    @Test
    void eachInstrumentHasAnUnlockForItsRecipe() throws IOException {
        for (Kind k : Kind.values()) {
            JsonObject json = ours("advancement/recipes/redstone/" + name(k));
            assertEquals("[\"" + OURS + name(k) + "\"]", json.getAsJsonObject("rewards").getAsJsonArray("recipes").toString());
            assertTrue(json.toString().contains("{\"recipe\":\"" + OURS + name(k) + "\"}"), "unlocked by another recipe: " + k);
            Advancement.CODEC.parse(ops, standIns(json)).getOrThrow();
        }
    }

    @Test
    void eachInstrumentDropsItself() throws IOException {
        for (Kind k : Kind.values()) {
            JsonObject json = ours("loot_table/blocks/" + name(k));
            assertEquals("minecraft:block", json.get("type").getAsString());
            JsonObject pool = json.getAsJsonArray("pools").get(0).getAsJsonObject();
            assertEquals(OURS + name(k), pool.getAsJsonArray("entries").get(0).getAsJsonObject().get("name").getAsString());
            assertEquals("[{\"condition\":\"minecraft:survives_explosion\"}]", pool.getAsJsonArray("conditions").toString());
        }
    }

    @Test
    void noOtherRecipeTakesTheSameGrid() throws IOException {
        Map<String, JsonObject> vanilla = vanillaRecipes();
        assertTrue(vanilla.size() > 1000, "only " + vanilla.size() + " vanilla recipes found");
        bindItemTags(vanilla);
        Map<String, CraftingRecipe> others = new HashMap<>(RECIPES);
        vanilla.forEach((id, json) -> {
            if (Recipe.CODEC.parse(ops, json).getOrThrow() instanceof CraftingRecipe r) others.put(id, r);
        });
        assertTrue(others.size() > 700, "only " + others.size() + " crafting recipes");

        for (var e : RECIPES.entrySet()) {
            ShapedRecipe r = (ShapedRecipe) e.getValue();
            // Each item an ingredient allows is tried once, the others going round with it.
            int most = r.getIngredients().stream().mapToInt(i -> i.getItems().length).max().orElseThrow();
            for (int n = 0; n < most; n++) {
                List<ItemStack> grid = new ArrayList<>();
                for (Ingredient i : r.getIngredients()) grid.add(i.isEmpty() ? ItemStack.EMPTY : i.getItems()[n % i.getItems().length]);
                CraftingInput in = CraftingInput.of(r.getWidth(), r.getHeight(), grid);
                assertTrue(r.matches(in, null), e.getKey() + " doesn't take its own grid");
                others.forEach((id, o) -> assertFalse(o != r && o.matches(in, null), e.getKey() + " has the same grid as " + id));
            }
        }
    }

    private static String name(Kind k) {
        return k.name().toLowerCase(Locale.ROOT);
    }

    private static JsonObject ours(String path) throws IOException {
        try (InputStream s = InstrumentDataTest.class.getResourceAsStream("/data/earth_terrain/" + path + ".json")) {
            assertTrue(s != null, "no " + path);
            return read(s);
        }
    }

    private static JsonObject read(InputStream s) {
        return JsonParser.parseReader(new InputStreamReader(s, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    /** The mod's own items aren't registered in a unit test: items no recipe uses stand in for them. */
    private static JsonObject standIns(JsonObject json) {
        String[] unused = {"bedrock", "barrier", "light", "structure_void", "command_block", "jigsaw"};
        String s = json.toString();
        for (Kind k : Kind.values())
            for (String field : new String[] {"id", "item", "items"})
                s = s.replace("\"" + field + "\":\"" + OURS + name(k) + "\"", "\"" + field + "\":\"minecraft:" + unused[k.ordinal()] + "\"");
        return JsonParser.parseString(s).getAsJsonObject();
    }

    /** Vanilla's recipes, and NeoForge's versions of them where it has its own. */
    private static Map<String, JsonObject> vanillaRecipes() throws IOException {
        Map<String, JsonObject> out = new TreeMap<>();
        Set<String> seen = new LinkedHashSet<>();
        for (String known : new String[] {"compass", "stone_button"}) {
            for (URL u : Collections.list(InstrumentDataTest.class.getClassLoader().getResources("data/minecraft/recipe/" + known + ".json"))) {
                JarURLConnection c = (JarURLConnection) u.openConnection();
                c.setUseCaches(false);
                try (JarFile jar = c.getJarFile()) {
                    if (!seen.add(jar.getName())) continue;
                    for (JarEntry f : Collections.list(jar.entries())) {
                        if (!f.getName().startsWith("data/minecraft/recipe/") || !f.getName().endsWith(".json")) continue;
                        try (InputStream s = jar.getInputStream(f)) {
                            out.put(f.getName().substring(22) + " in jar " + seen.size(), plain(read(s)).getAsJsonObject());
                        }
                    }
                }
            }
        }
        return out;
    }

    /** NeoForge's "these but not those" ingredients aren't registered here: all of "these" instead, which only makes the check stricter. */
    private static JsonElement plain(JsonElement e) {
        if (e.isJsonArray()) {
            for (int i = 0; i < e.getAsJsonArray().size(); i++) e.getAsJsonArray().set(i, plain(e.getAsJsonArray().get(i)));
        } else if (e.isJsonObject()) {
            JsonObject o = e.getAsJsonObject();
            if (o.has("type") && o.get("type").getAsString().equals("neoforge:difference")) return plain(o.get("base"));
            for (String k : List.copyOf(o.keySet())) o.add(k, plain(o.get(k)));
        }
        return e;
    }

    /** Binds the item tags that the recipes name, which a server does from the data packs. */
    private static void bindItemTags(Map<String, JsonObject> vanilla) throws IOException {
        Set<String> names = new LinkedHashSet<>();
        for (JsonObject o : vanilla.values()) tags(o, names);
        for (Kind k : Kind.values()) {
            Set<String> own = new LinkedHashSet<>();
            tags(ours("recipe/" + name(k)), own);
            for (String t : own) assertFalse(items(t).isEmpty(), "no items in tag " + t + " of " + k);
            names.addAll(own);
        }
        Map<TagKey<Item>, List<Holder<Item>>> all = new HashMap<>();
        for (String t : names) all.put(TagKey.create(Registries.ITEM, ResourceLocation.parse(t)), new ArrayList<>(items(t)));
        BuiltInRegistries.ITEM.bindTags(all);
    }

    private static void tags(JsonElement e, Set<String> out) {
        if (e.isJsonArray()) e.getAsJsonArray().forEach(x -> tags(x, out));
        if (!e.isJsonObject()) return;
        for (var f : e.getAsJsonObject().entrySet()) {
            if (f.getKey().equals("tag") && f.getValue().isJsonPrimitive()) out.add(f.getValue().getAsString());
            else tags(f.getValue(), out);
        }
    }

    private static Set<Holder<Item>> items(String tag) throws IOException {
        Set<Holder<Item>> out = new LinkedHashSet<>();
        ResourceLocation id = ResourceLocation.parse(tag);
        for (URL u : Collections.list(InstrumentDataTest.class.getClassLoader().getResources("data/" + id.getNamespace() + "/tags/item/" + id.getPath() + ".json"))) {
            try (InputStream s = u.openStream()) {
                for (JsonElement e : read(s).getAsJsonArray("values")) {
                    String v = e.isJsonObject() ? e.getAsJsonObject().get("id").getAsString() : e.getAsString();
                    if (v.startsWith("#")) out.addAll(items(v.substring(1)));
                    else BuiltInRegistries.ITEM.getHolder(ResourceLocation.parse(v)).ifPresent(out::add);
                }
            }
        }
        return out;
    }
}
