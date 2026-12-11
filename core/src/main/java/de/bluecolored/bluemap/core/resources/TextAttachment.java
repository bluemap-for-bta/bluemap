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
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Saved text drawn on the block (sign text): each line laid out with BTA's font and rules ({@link BtaFont}),
 * centred, and placed by the line's map from font units to block units (row-major 3x3: x, y, translation per
 * output coordinate), the first of {@code transforms} whose {@code when} matches. The colour is
 * {@code colors[<saved colour index>]}, or {@code glowColors[..]} (and full light) when the glow key is set.
 * Built as a model per distinct text and placement, kept in a small cache.
 */
final class TextAttachment {

    /** The corners of a glyph quad, in the order its texture coordinates are given. */
    private static final int[][] MESH = {{0, 1}, {1, 1}, {1, 0}, {0, 0}};
    /** How far an outline lies behind its glyph (block units). */
    private static final double OUTLINE_DEPTH = 0.0005;
    private static final int GLOW_LIGHT = 15;
    private static final double[] NO_OFFSET = new double[3];

    final String[] lines;
    final FieldPath colorPath, glowPath;
    final int[] colors, glowColors;
    final boolean glowOutline;
    final List<Map<String, Set<String>>> conditions;
    final List<double[][]> lineMaps;
    private final Cache<String, Variant> cache = DynamicModels.newCache();

    TextAttachment(String[] lines, FieldPath colorPath, FieldPath glowPath, int[] colors, int[] glowColors, boolean glowOutline,
                   List<Map<String, Set<String>>> conditions, List<double[][]> lineMaps) {
        this.glowOutline = glowOutline;
        this.lines = lines;
        this.colorPath = colorPath;
        this.glowPath = glowPath;
        this.colors = colors;
        this.glowColors = glowColors;
        this.conditions = conditions;
        this.lineMaps = lineMaps;
    }

    @Nullable Variant variant(BtaCompound blockEntity, BlockState state, ResourcePack pack) {
        BtaFont font = pack.getBtaFont();
        if (!font.isLoaded()) return null;
        String[] text = new String[lines.length];
        boolean any = false;
        for (int i = 0; i < lines.length; i++) {
            text[i] = blockEntity.getString(lines[i]);
            if (text[i] == null) text[i] = "";
            any |= !text[i].isEmpty();
        }
        if (!any) return null;
        int transform = StateConditions.firstMatch(conditions, state);
        if (transform < 0) return null;
        String colorValue = colorPath.read(blockEntity);
        int colorIndex = 15;
        try {
            if (colorValue != null) colorIndex = Integer.parseInt(colorValue) & 15;
        } catch (NumberFormatException ignored) {}
        String glowValue = glowPath.read(blockEntity);
        boolean glow = glowValue != null && !glowValue.equals("0");
        int rgb = (glow ? glowColors : colors)[colorIndex];
        String key = transform + "|" + rgb + "|" + glow + "|" + String.join("\n", text);
        Variant cached = cache.getIfPresent(key);
        if (cached != null) return cached;
        Variant variant = build(text, lineMaps.get(transform), rgb, glow, glow && glowOutline, pack);
        if (variant != null) cache.put(key, variant);
        return variant;
    }

    private static @Nullable Variant build(String[] text, double[][] maps, int rgb, boolean glow, boolean outline, ResourcePack pack) {
        BtaFont font = pack.getBtaFont();
        int light = glow ? GLOW_LIGHT : 0;
        List<Quad> quads = new ArrayList<>();
        for (int line = 0; line < text.length && line < maps.length; line++) {
            double[] m = maps[line];
            if (m == null || text[line].isEmpty()) continue;
            int startX = -(font.width(text[line]) / 2);
            double[] behind = outlineOffset(m);
            for (BtaFont.Glyph g : font.layout(text[line], startX, rgb, outline)) {
                BtaFont.Outline o = g.outline();
                if (o != null && behind != null) {
                    // behind the glyph, in a quarter of its colour (BTA's font shader)
                    quads.add(quad(m, behind, g, o.x(), o.y(), o.u(), o.v(), o.page(), (g.rgb() >> 2) & 0x3F3F3F, light));
                }
                quads.add(quad(m, NO_OFFSET, g, g.x(), g.y(), g.u(), g.v(), g.page(), g.rgb(), light));
            }
        }
        if (quads.isEmpty()) return null;
        return DynamicModels.variant(quads, pack);
    }

    /**
     * The offset that puts a quad behind the text's front, the side its quads face (corners (0,1) (1,1) (1,0) wind
     * around it); null if the line's map is flat.
     */
    private static double @Nullable [] outlineOffset(double[] m) {
        double[] ex = {m[0], m[3], m[6]}, ey = {m[1], m[4], m[7]};
        double[] n = {ey[1] * ex[2] - ey[2] * ex[1], ey[2] * ex[0] - ey[0] * ex[2], ey[0] * ex[1] - ey[1] * ex[0]};
        double length = Math.sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]);
        if (length <= 0) return null;
        return new double[] {-n[0] / length * OUTLINE_DEPTH, -n[1] / length * OUTLINE_DEPTH, -n[2] / length * OUTLINE_DEPTH};
    }

    /** One glyph (or outline) rectangle placed by the line's map, leaning as the glyph does if it is italic. */
    private static Quad quad(double[] m, double[] offset, BtaFont.Glyph glyph, double[] xs, double[] ys, double[] us, double[] vs,
                             Key texture, int rgb, int light) {
        float[][] vertices = new float[4][5];
        for (int i = 0; i < 4; i++) {
            int[] corner = MESH[i];
            double y = ys[corner[1]], x = xs[corner[0]] + glyph.shift(y);
            for (int k = 0; k < 3; k++) vertices[i][k] = (float) ((m[k * 3] * x + m[k * 3 + 1] * y + m[k * 3 + 2] + offset[k]) * 16);
            vertices[i][3] = (float) us[corner[0]];
            vertices[i][4] = (float) vs[corner[1]];
        }
        return Quad.of(vertices, texture, rgb, light);
    }

    static TextAttachment parse(JsonObject json) {
        JsonArray linesJson = json.getAsJsonArray("lines");
        String[] lines = new String[linesJson.size()];
        for (int i = 0; i < lines.length; i++) lines[i] = linesJson.get(i).getAsString();
        List<Map<String, Set<String>>> conditions = new ArrayList<>();
        List<double[][]> maps = new ArrayList<>();
        for (JsonElement element : json.getAsJsonArray("transforms")) {
            JsonObject t = element.getAsJsonObject();
            conditions.add(StateConditions.parse(t.getAsJsonObject("when")));
            JsonArray lineMaps = t.getAsJsonArray("lines");
            double[][] m = new double[lineMaps.size()][];
            for (int i = 0; i < m.length; i++) {
                if (lineMaps.get(i).isJsonNull()) continue;
                JsonArray a = lineMaps.get(i).getAsJsonArray();
                m[i] = new double[9];
                for (int k = 0; k < 9; k++) m[i][k] = a.get(k).getAsDouble();
            }
            maps.add(m);
        }
        return new TextAttachment(lines, FieldPath.parse(json.get("colorPath").getAsString()), FieldPath.parse(json.get("glowPath").getAsString()),
                hexColors(json.getAsJsonArray("colors")), hexColors(json.getAsJsonArray("glowColors")),
                json.has("glowOutline") && json.get("glowOutline").getAsBoolean(), conditions, maps);
    }

    /** The 16 colours of a {@code ["#rrggbb", ...]} list. */
    static int[] hexColors(JsonArray array) {
        int[] out = new int[16];
        for (int i = 0; i < 16 && i < array.size(); i++) out[i] = Integer.parseInt(array.get(i).getAsString().substring(1), 16);
        return out;
    }

}
