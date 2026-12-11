/*
 * This file is part of BlueMap for BTA, an unofficial fork of BlueMap, licensed under the MIT License (MIT).
 *
 * Copyright (c) 2026 BlueMap for BTA contributors
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
 * THE SOFTWARE.
 */
package de.bluecolored.bluemap.core.resources.pack.resourcepack.model;

import de.bluecolored.bluemap.core.resources.ResourcePath;
import de.bluecolored.bluemap.core.resources.pack.ResourcePool;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.ResourcePack;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.texture.Texture;
import de.bluecolored.bluemap.core.util.Direction;
import de.bluecolored.bluemap.core.util.Key;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.jetbrains.annotations.Nullable;

/**
 * A raw face of a model, given by its four corners instead of an axis-aligned box.
 * <p>
 * BTA's block renderers draw arbitrary quads (tilted torches, sloped rails, offset plants), which the box-based
 * {@link Element}s can't express exactly. The client mod records those quads and stores them in a model's
 * {@code "quads"} list:
 * <pre>
 * { "vertices": [[x, y, z, u, v], ×4], "texture": "#0", "cullface": "down", "tintindex": 0, "light": 0 }
 * </pre>
 * Positions are in model units (0–16 = one block), UVs in texture units (0–16). The corners are in drawing order;
 * the face is visible from the side where they run counter-clockwise (right-hand normal), like an element face.
 * {@code cullface}, {@code tintindex} and {@code light} work like the element/face properties of the same name.
 */
@SuppressWarnings({"FieldMayBeFinal", "FieldCanBeLocal", "unused"})
@NoArgsConstructor(access = AccessLevel.PRIVATE)
@Getter
public class Quad {

    private static final TextureVariable DEFAULT_TEXTURE = new TextureVariable(ResourcePack.MISSING_TEXTURE);

    private float[][] vertices = new float[0][];
    private TextureVariable texture = DEFAULT_TEXTURE;
    private @Nullable Direction cullface;
    private int tintindex = -1;
    private int light = 0;
    /** Colour multiplied onto the texture ({@code #rrggbb}, e.g. sign text), or null for white. */
    private @Nullable String color;
    private transient float colorR = 1, colorG = 1, colorB = 1;
    /**
     * Coloured from this colour map ({@code minecraft:colormap/<colorizer>/...}) at the fixed
     * {@code climate} (temperature, humidity; default 1.0, 0.7) in the world's current season, e.g. a held grass item.
     */
    private @Nullable String colorizer;
    private float @Nullable [] climate;
    // A see-through preview of a block at this offset (model space, blocks): drawn only while that space is empty
    private int @Nullable [] hideIfOccupied;

    /** Unit normal (right-hand rule over the first three corners); computed by {@link #optimize}. */
    private transient float nx, ny, nz;
    /** The block side the normal points to most; decides which neighbor lights the face. */
    private transient Direction facing = Direction.UP;

    private Quad(Quad copyFrom) {
        this.vertices = copyFrom.vertices;
        this.texture = copyFrom.texture.copy();
        this.cullface = copyFrom.cullface;
        this.tintindex = copyFrom.tintindex;
        this.light = copyFrom.light;
        this.color = copyFrom.color;
        this.colorizer = copyFrom.colorizer;
        this.climate = copyFrom.climate;
        this.hideIfOccupied = copyFrom.hideIfOccupied;
        this.colorR = copyFrom.colorR;
        this.colorG = copyFrom.colorG;
        this.colorB = copyFrom.colorB;
        this.nx = copyFrom.nx;
        this.ny = copyFrom.ny;
        this.nz = copyFrom.nz;
        this.facing = copyFrom.facing;
    }

    /**
     * A quad built in code (saved text and pixel images drawn at render time) instead of read from a model file:
     * {@code vertices} as in the file ({@code [x, y, z, u, v]} per corner), the texture, the colour multiplied onto it
     * ({@code 0xrrggbb}) and the light it emits.
     */
    public static Quad of(float[][] vertices, Key texture, int rgb, int light) {
        Quad quad = new Quad();
        quad.vertices = vertices;
        quad.texture = new TextureVariable(new ResourcePath<>(texture.getFormatted()));
        quad.light = light;
        quad.colorR = (rgb >> 16 & 0xFF) / 255f;
        quad.colorG = (rgb >> 8 & 0xFF) / 255f;
        quad.colorB = (rgb & 0xFF) / 255f;
        return quad;
    }

    public Quad copy() {
        return new Quad(this);
    }

    /** True if the quad has four corners with position and UV each. */
    public boolean isValid() {
        if (vertices == null || vertices.length != 4) return false;
        for (float[] v : vertices) if (v == null || v.length < 5) return false;
        return true;
    }

    public void optimize(ResourcePool<Texture> texturePool) {
        this.texture.optimize(texturePool);
        if (color != null && color.length() == 7 && color.charAt(0) == '#') {
            try {
                int rgb = Integer.parseInt(color.substring(1), 16);
                colorR = (rgb >> 16 & 0xFF) / 255f;
                colorG = (rgb >> 8 & 0xFF) / 255f;
                colorB = (rgb & 0xFF) / 255f;
            } catch (NumberFormatException ignored) {}
        }
        if (!isValid()) return;

        float[] a = vertices[0], b = vertices[1], c = vertices[2];
        float e1x = b[0] - a[0], e1y = b[1] - a[1], e1z = b[2] - a[2];
        float e2x = c[0] - a[0], e2y = c[1] - a[1], e2z = c[2] - a[2];
        float x = e1y * e2z - e1z * e2y, y = e1z * e2x - e1x * e2z, z = e1x * e2y - e1y * e2x;
        float length = (float) Math.sqrt(x * x + y * y + z * z);
        if (length > 0) {
            nx = x / length;
            ny = y / length;
            nz = z / length;
        }

        float ax = Math.abs(nx), ay = Math.abs(ny), az = Math.abs(nz);
        if (ay >= ax && ay >= az) facing = ny >= 0 ? Direction.UP : Direction.DOWN;
        else if (ax >= az) facing = nx >= 0 ? Direction.EAST : Direction.WEST;
        else facing = nz >= 0 ? Direction.SOUTH : Direction.NORTH;
    }

    /** True if this quad covers the whole side of the block cube in the given direction. */
    public boolean coversFullSide(Direction side) {
        if (!isValid()) return false;
        int axis = switch (side) { case EAST, WEST -> 0; case UP, DOWN -> 1; default -> 2; };
        float plane = switch (side) { case EAST, UP, SOUTH -> 16f; default -> 0f; };
        int u = (axis + 1) % 3, v = (axis + 2) % 3;
        float minU = Float.MAX_VALUE, maxU = -Float.MAX_VALUE, minV = Float.MAX_VALUE, maxV = -Float.MAX_VALUE;
        for (float[] vertex : vertices) {
            if (Math.abs(vertex[axis] - plane) > 0.001f) return false;
            minU = Math.min(minU, vertex[u]);
            maxU = Math.max(maxU, vertex[u]);
            minV = Math.min(minV, vertex[v]);
            maxV = Math.max(maxV, vertex[v]);
        }
        return minU <= 0.001f && maxU >= 15.999f && minV <= 0.001f && maxV >= 15.999f;
    }

}
