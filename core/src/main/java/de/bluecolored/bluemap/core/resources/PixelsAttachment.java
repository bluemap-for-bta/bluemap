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
package de.bluecolored.bluemap.core.resources;

import com.github.benmanes.caffeine.cache.Cache;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.ResourcePack;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.blockstate.Variant;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.model.Quad;
import de.bluecolored.bluemap.core.util.Key;
import de.bluecolored.bluemap.core.world.BlockState;
import de.bluecolored.bluemap.core.world.bta.nbt.BtaCompound;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A pixel image saved with the block (a flag's pattern: {@code bits} per pixel, packed low bits first), drawn on
 * the surfaces of its look: each surface is a recorded quad with texture coordinates 0-1 over the image; pixels
 * are drawn as coloured quads just in front of it (runs of equal pixels in a row joined). Palette index 0 draws
 * nothing; index i takes the item in slot i-1 of {@code paletteList}: if it is {@code paletteItem}, the colour is
 * {@code colors[<its damage>]}, else nothing. Surfaces by the value at {@code switchPath} (the flag's mirroring).
 */
final class PixelsAttachment {

    /** How far the pixels lie in front of the surface (block units). */
    private static final double FRONT_OFFSET = 0.002;

    final FieldPath path, paletteList, switchPath;
    final String slotKey, idKey, damageKey, switchDefault;
    final int width, height, bits, paletteItem;
    final int[] colors;
    final Key texture;
    final Map<String, List<double[][]>> surfaces;
    private final Cache<String, Variant> cache = DynamicModels.newCache();

    PixelsAttachment(JsonObject json) {
        path = FieldPath.parse(json.get("path").getAsString());
        width = json.get("width").getAsInt();
        height = json.get("height").getAsInt();
        bits = json.get("bits").getAsInt();
        // checked here, when the pack loads: a bad value would otherwise throw (or allocate a huge palette) while
        // rendering
        if (bits != 1 && bits != 2 && bits != 4 && bits != 8)
            throw new IllegalArgumentException("pixels: bits must be 1, 2, 4 or 8, not " + bits);
        if (width <= 0 || height <= 0 || width > 256 || height > 256)
            throw new IllegalArgumentException("pixels: width and height must be 1-256, not " + width + "x" + height);
        paletteList = FieldPath.parse(json.get("paletteList").getAsString());
        slotKey = json.get("paletteSlotKey").getAsString();
        idKey = json.get("paletteIdKey").getAsString();
        damageKey = json.get("paletteDamageKey").getAsString();
        paletteItem = json.get("paletteItem").getAsInt();
        colors = TextAttachment.hexColors(json.getAsJsonArray("colors"));
        texture = Key.parse(json.get("texture").getAsString());
        switchPath = FieldPath.parse(json.get("switchPath").getAsString());
        switchDefault = json.get("switchDefault").getAsString();
        surfaces = new HashMap<>();
        for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("surfaces").entrySet()) {
            List<double[][]> list = new ArrayList<>();
            for (JsonElement s : e.getValue().getAsJsonArray()) {
                JsonArray corners = s.getAsJsonObject().getAsJsonArray("corners");
                double[][] c = new double[4][5];
                for (int i = 0; i < 4; i++) for (int k = 0; k < 5; k++) c[i][k] = corners.get(i).getAsJsonArray().get(k).getAsDouble();
                list.add(c);
            }
            surfaces.put(e.getKey(), list);
        }
    }

    @Nullable Variant variant(BtaCompound blockEntity, BlockState state, ResourcePack pack) {
        Object raw = blockEntity.get(path.last());
        if (!(raw instanceof byte[] packed)) return null;
        int perByte = 8 / bits, mask = (1 << bits) - 1;
        if (packed.length * perByte < width * height) return null;
        int[] palette = readPalette(blockEntity);
        String switchValue = switchPath.read(blockEntity);
        if (switchValue == null) switchValue = switchDefault;
        // a meta value that looks different (a flag on a wall) has surfaces of its own: "<meta>|<switch>"
        String surfaceKey = state.getProperties().getOrDefault("meta", "0") + "|" + switchValue;
        List<double[][]> faces = surfaces.get(surfaceKey);
        if (faces == null) faces = surfaces.get(surfaceKey = switchValue);
        if (faces == null) return null;
        // the whole pattern is part of the key: a hash alone could give two different flags the same picture
        String key = surfaceKey + "|" + Arrays.toString(palette) + "|" + Base64.getEncoder().encodeToString(packed);
        Variant cached = cache.getIfPresent(key);
        if (cached != null) return cached;
        int[] pixels = new int[width * height];
        for (int i = 0; i < pixels.length; i++) pixels[i] = (packed[i / perByte] >> ((i % perByte) * bits)) & mask;
        List<Quad> quads = new ArrayList<>();
        for (double[][] face : faces) addFace(quads, face, pixels, palette);
        Variant variant = quads.isEmpty() ? null : DynamicModels.variant(quads, pack);
        if (variant != null) cache.put(key, variant);
        return variant;
    }

    /** The colour (rgb) per palette index, -1 for none: index i is slot i-1 of the saved palette list. */
    private int[] readPalette(BtaCompound blockEntity) {
        int[] palette = new int[1 << bits];
        Arrays.fill(palette, -1);
        for (BtaCompound item : blockEntity.getCompoundList(paletteList.first())) {
            int slot = item.getInt(slotKey, -1);
            if (slot < 0 || slot + 1 >= palette.length) continue;
            if (item.getInt(idKey, -1) != paletteItem) continue;
            palette[slot + 1] = colors[item.getInt(damageKey, 0) & 15];
        }
        return palette;
    }

    private void addFace(List<Quad> quads, double[][] c, int[] pixels, int[] palette) {
        // the surface as position = o + u * du + v * dv (an affine map of its texture coordinates)
        double[] o = new double[3], du = new double[3], dv = new double[3];
        double[][] m = {{c[0][3], c[0][4], 1}, {c[1][3], c[1][4], 1}, {c[2][3], c[2][4], 1}};
        for (int k = 0; k < 3; k++) {
            double[] x = solve3(m, new double[] {c[0][k], c[1][k], c[2][k]});
            if (x == null) return;
            du[k] = x[0];
            dv[k] = x[1];
            o[k] = x[2];
        }
        // just in front of the surface (on the side its corners face), so it isn't hidden by it
        double[] e1 = sub(c[1], c[0]), e2 = sub(c[2], c[0]);
        double[] n = {e1[1] * e2[2] - e1[2] * e2[1], e1[2] * e2[0] - e1[0] * e2[2], e1[0] * e2[1] - e1[1] * e2[0]};
        double len = Math.sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]);
        if (len == 0) return;
        for (int k = 0; k < 3; k++) o[k] += n[k] / len * FRONT_OFFSET;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; ) {
                int index = pixels[y * width + x];
                int end = x + 1;
                while (end < width && pixels[y * width + end] == index) end++;
                if (index > 0 && palette[index] >= 0) quads.add(run(c, o, du, dv, x, end, y, palette[index]));
                x = end;
            }
        }
    }

    /** The quad over the pixels {@code x0} to {@code x1} (exclusive) of row {@code y}. */
    private Quad run(double[][] c, double[] o, double[] du, double[] dv, int x0, int x1, int y, int rgb) {
        double u0 = (double) x0 / width, u1 = (double) x1 / width, v0 = (double) y / height, v1 = (double) (y + 1) / height;
        float[][] vertices = new float[4][5];
        for (int corner = 0; corner < 4; corner++) {
            // the same corner of the pixel run as the surface's corner (keeps the facing)
            double cu = c[corner][3] > 0.5 ? u1 : u0, cv = c[corner][4] > 0.5 ? v1 : v0;
            for (int k = 0; k < 3; k++) vertices[corner][k] = (float) ((o[k] + cu * du[k] + cv * dv[k]) * 16);
        }
        return Quad.of(vertices, texture, rgb, 0);
    }

    /** The quads for the first surface of the default switch value; package-private for the tests. */
    void addFaceForTest(List<Quad> quads, int[] pixels, int[] palette) {
        addFace(quads, surfaces.get(switchDefault).get(0), pixels, palette);
    }

    private static double[] sub(double[] a, double[] b) {
        return new double[] {a[0] - b[0], a[1] - b[1], a[2] - b[2]};
    }

    private static double @Nullable [] solve3(double[][] m0, double[] b0) {
        double[][] a = new double[3][4];
        for (int i = 0; i < 3; i++) {
            System.arraycopy(m0[i], 0, a[i], 0, 3);
            a[i][3] = b0[i];
        }
        for (int col = 0; col < 3; col++) {
            int pivot = col;
            for (int r = col + 1; r < 3; r++) if (Math.abs(a[r][col]) > Math.abs(a[pivot][col])) pivot = r;
            if (Math.abs(a[pivot][col]) < 1e-12) return null;
            double[] t = a[col]; a[col] = a[pivot]; a[pivot] = t;
            for (int r = 0; r < 3; r++) {
                if (r == col) continue;
                double f = a[r][col] / a[col][col];
                for (int k = col; k < 4; k++) a[r][k] -= f * a[col][k];
            }
        }
        return new double[] {a[0][3] / a[0][0], a[1][3] / a[1][1], a[2][3] / a[2][2]};
    }

}
