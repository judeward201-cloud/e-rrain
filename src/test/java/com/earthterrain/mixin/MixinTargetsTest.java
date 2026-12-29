package com.earthterrain.mixin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/** A mixin whose target is gone stops the game at start: every target must exist in this version's classes. */
class MixinTargetsTest {
    /** Mixin -> how many calls or fields its injections hit in all. */
    private static final Map<String, Integer> HITS = Map.ofEntries(
            Map.entry("FireBlockMixin", 2), Map.entry("JigsawStructureMixin", 1), Map.entry("LevelMixin", 3),
            Map.entry("MonsterMixin", 1), Map.entry("ServerLevelMixin", 6), Map.entry("WeatherCheckMixin", 2), Map.entry("LightningMixin", 3),
            Map.entry("DaylightDetectorBlockMixin", 1), Map.entry("PhantomSpawnerMixin", 2), Map.entry("MobMixin", 1), Map.entry("WorldGenRegionMixin", 1),
            Map.entry("LevelChunkMixin", 1), Map.entry("BlockItemMixin", 1), Map.entry("PistonBaseBlockMixin", 2), Map.entry("FallingBlockEntityMixin", 2));

    @Test
    void everyTargetExists() throws IOException {
        String config = new String(open("earth_terrain.mixins.json").readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        for (String mixin : HITS.keySet()) {
            assertTrue(config.contains('"' + mixin + '"'), mixin + " is listed in the config");
            ClassNode m = read("com/earthterrain/mixin/" + mixin);
            List<?> classes = (List<?>) values(find(m.invisibleAnnotations, "/Mixin;")).get("value");
            ClassNode target = read(((Type) classes.get(0)).getInternalName());
            int hits = 0;
            for (MethodNode handler : m.methods) {
                for (AnnotationNode a : handler.visibleAnnotations == null ? List.<AnnotationNode>of() : handler.visibleAnnotations) {
                    Map<String, Object> v = values(a);
                    boolean whole = a.desc.endsWith("/WrapMethod;"); // no "at": the method itself
                    if (!whole && !v.containsKey("at")) continue;
                    String name = (String) ((List<?>) v.get("method")).get(0);
                    Object at = v.get("at") instanceof List<?> l ? l.get(0) : v.get("at");
                    int here = hits(target, name, whole ? Map.of("value", "HEAD") : values((AnnotationNode) at));
                    assertTrue(here > 0, mixin + "." + handler.name + " finds its target");
                    hits += here;
                }
            }
            assertEquals(HITS.get(mixin), hits, mixin);
        }
    }

    private static int hits(ClassNode target, String method, Map<String, Object> at) {
        int hits = 0;
        for (MethodNode t : target.methods) {
            if (!(method.contains("(") ? (t.name + t.desc).equals(method) : t.name.equals(method))) continue;
            if (List.of("HEAD", "RETURN", "TAIL").contains(at.get("value"))) { hits++; continue; }
            List<String> found = new ArrayList<>();
            for (AbstractInsnNode i : t.instructions) {
                if (at.get("value").equals("INVOKE") && i instanceof MethodInsnNode c) found.add("L" + c.owner + ";" + c.name + c.desc);
                if (at.get("value").equals("FIELD") && i instanceof FieldInsnNode f && f.getOpcode() == (int) at.get("opcode")) found.add("L" + f.owner + ";" + f.name + ":" + f.desc);
            }
            hits += (int) found.stream().filter(at.get("target")::equals).count();
        }
        return hits;
    }

    private static AnnotationNode find(List<AnnotationNode> all, String end) {
        return all.stream().filter(a -> a.desc.endsWith(end)).findFirst().orElseThrow();
    }

    private static Map<String, Object> values(AnnotationNode a) {
        Map<String, Object> m = new HashMap<>();
        for (int i = 0; a.values != null && i < a.values.size(); i += 2) m.put((String) a.values.get(i), a.values.get(i + 1));
        return m;
    }

    private static InputStream open(String path) {
        InputStream in = MixinTargetsTest.class.getClassLoader().getResourceAsStream(path);
        assertNotNull(in, path);
        return in;
    }

    private static ClassNode read(String name) throws IOException {
        ClassNode n = new ClassNode();
        new ClassReader(open(name + ".class").readAllBytes()).accept(n, ClassReader.SKIP_FRAMES);
        return n;
    }
}
