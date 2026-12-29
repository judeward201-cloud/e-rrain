package com.earthterrain.weather.client;

import com.earthterrain.EarthTerrain;
import com.mojang.blaze3d.platform.GlStateManager;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL33;

/** A full-screen shader of the volumetric clouds. Plain OpenGL, because the game's own shaders can't read 3D textures. */
public final class CloudProgram {
    /** Where the shaders' text comes from. */
    interface Files {
        InputStream open(String file) throws IOException;
    }

    /** The game's resources. The test tool WeatherView, which runs without the game, has its own. */
    static Files files = f -> Minecraft.getInstance().getResourceManager().open(ResourceLocation.fromNamespaceAndPath(EarthTerrain.MODID, f));
    private final int id;
    private final Map<String, Integer> places = new HashMap<>();
    private int units;

    /** @throws IOException if the shader is missing or the driver refuses it */
    CloudProgram(String name) throws IOException {
        this("clouds/screen", "clouds/" + name);
    }

    /** @param inputs the vertex shader's inputs, in the order of the vertex format */
    public CloudProgram(String vertex, String name, String... inputs) throws IOException {
        int v = compile(GL20.GL_VERTEX_SHADER, vertex + ".vsh"), f;
        try {
            f = compile(GL20.GL_FRAGMENT_SHADER, name + ".fsh");
        } catch (IOException e) {
            GL20.glDeleteShader(v);
            throw e;
        }
        id = GL20.glCreateProgram();
        GL20.glAttachShader(id, v);
        GL20.glAttachShader(id, f);
        for (int i = 0; i < inputs.length; i++) GL20.glBindAttribLocation(id, i, inputs[i]);
        GL20.glLinkProgram(id);
        GL20.glDeleteShader(v);
        GL20.glDeleteShader(f);
        if (GL20.glGetProgrami(id, GL20.GL_LINK_STATUS) == 0) {
            String log = GL20.glGetProgramInfoLog(id);
            GL20.glDeleteProgram(id);
            throw new IOException("cloud shader " + name + ": " + log);
        }
    }

    private static int compile(int type, String file) throws IOException {
        String source;
        try (var in = files.open("shaders/" + file)) {
            source = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        int s = GL20.glCreateShader(type);
        GL20.glShaderSource(s, source);
        GL20.glCompileShader(s);
        if (GL20.glGetShaderi(s, GL20.GL_COMPILE_STATUS) == 0) {
            String log = GL20.glGetShaderInfoLog(s);
            GL20.glDeleteShader(s);
            throw new IOException("cloud shader " + file + ": " + log);
        }
        return s;
    }

    void delete() {
        GL20.glDeleteProgram(id);
    }

    /** Starts using the program; uniforms and textures are set after this. */
    public CloudProgram use() {
        GL20.glUseProgram(id);
        units = 0;
        return this;
    }

    private int at(String name) {
        return places.computeIfAbsent(name, n -> GL20.glGetUniformLocation(id, n));
    }

    public CloudProgram set(String name, int v) {
        GL20.glUniform1i(at(name), v);
        return this;
    }

    /** One to four numbers. */
    public CloudProgram set(String name, float... v) {
        switch (v.length) {
            case 1 -> GL20.glUniform1f(at(name), v[0]);
            case 2 -> GL20.glUniform2f(at(name), v[0], v[1]);
            case 3 -> GL20.glUniform3f(at(name), v[0], v[1], v[2]);
            default -> GL20.glUniform4f(at(name), v[0], v[1], v[2], v[3]);
        }
        return this;
    }

    public CloudProgram set(String name, Matrix4f m) {
        GL20.glUniformMatrix4fv(at(name), false, m.get(new float[16]));
        return this;
    }

    public CloudProgram texture(String name, int texture) {
        GlStateManager._activeTexture(GL13.GL_TEXTURE0 + units);
        GlStateManager._bindTexture(texture);
        return unit(name);
    }

    public CloudProgram texture3D(String name, int texture) {
        GlStateManager._activeTexture(GL13.GL_TEXTURE0 + units);
        GL11.glBindTexture(GL12.GL_TEXTURE_3D, texture);
        return unit(name);
    }

    private CloudProgram unit(String name) {
        // A sampler left behind by another mod would override how our textures are read.
        GL33.glBindSampler(units, 0);
        GL20.glUniform1i(at(name), units++);
        return this;
    }

    void draw() {
        GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
        GlStateManager._activeTexture(GL13.GL_TEXTURE0);
    }
}
