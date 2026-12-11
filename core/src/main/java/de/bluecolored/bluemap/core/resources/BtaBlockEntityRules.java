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
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import de.bluecolored.bluemap.core.resources.adapter.ResourcesGson;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.ResourcePack;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.blockstate.Variant;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.model.Model;
import de.bluecolored.bluemap.core.util.Caches;
import de.bluecolored.bluemap.core.util.Key;
import de.bluecolored.bluemap.core.util.math.MatrixM4f;
import de.bluecolored.bluemap.core.world.BlockState;
import de.bluecolored.bluemap.core.world.block.BlockAccess;
import de.bluecolored.bluemap.core.world.bta.nbt.BtaCompound;
import org.jetbrains.annotations.Nullable;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Blocks whose look depends on their tile entity's saved data ({@code btaBlockEntities.json},
 * written by the client export). For each field a rule names, the saved value becomes a block state property, which
 * the block's (multipart) blockstate picks its models by. Values the export didn't record, and blocks without saved
 * data, get the field's default.
 * <pre>
 * "minecraft:block/statue_stone_lower": {
 *   "fields": [{"property": "pose", "path": "Pose", "default": "0", "values": ["0", "1", ...]}]
 * }
 * </pre>
 * {@code path}: keys separated by dots; {@code Key[Name=Value]} picks the first compound in the list {@code Key} whose
 * {@code Name} is {@code Value}. Whole numbers read as decimal text, strings as they are.
 */
public class BtaBlockEntityRules {

    private static final Gson GSON = new Gson();

    private final Map<Key, Rule> rules = new ConcurrentHashMap<>();

    public void load(Path file) throws IOException {
        JsonObject root;
        try (BufferedReader reader = Files.newBufferedReader(file)) {
            root = GSON.fromJson(reader, JsonObject.class);
        }
        if (root == null) return;
        for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
            // higher priority packs are loaded first
            rules.computeIfAbsent(Key.parse(entry.getKey()), k -> Rule.parse(entry.getValue().getAsJsonObject()));
        }
    }

    public boolean isEmpty() {
        return rules.isEmpty();
    }

    /** The state to pick the block's model with: {@code state} with the rule's properties added, if a rule applies. */
    public BlockState resolve(BlockAccess block, BlockState state) {
        if (rules.isEmpty()) return state;
        Rule rule = rules.get(state.getId());
        if (rule == null || rule.fields.length == 0) return state;
        return rule.resolve(block.getBtaTileEntity(), state);
    }

    /**
     * A saved field; {@code paths}: one path, or several ({@code "A+B"} in the file) whose values are joined with
     * {@code /} (e.g. a block id and its data); a later part that is missing counts as 0.
     */
    record Field(String property, FieldPath[] paths, String defaultValue, Set<String> values) {

        @Nullable String read(BtaCompound tileEntity) {
            String first = Rule.value(tileEntity, paths[0]);
            if (first == null || paths.length == 1) return first;
            StringBuilder value = new StringBuilder(first);
            for (int i = 1; i < paths.length; i++) {
                String part = Rule.value(tileEntity, paths[i]);
                value.append('/').append(part == null ? "0" : part);
            }
            return value.toString();
        }

        /** The value to use: the saved one if recorded, else (joined values) the first part with the others 0, else the default. */
        String pick(@Nullable String value) {
            if (value == null) return defaultValue;
            if (values.contains(value)) return value;
            int slash = value.indexOf('/');
            if (slash > 0) {
                String zeros = value.substring(0, slash) + "/0".repeat(paths.length - 1);
                if (values.contains(zeros)) return zeros;
            }
            return defaultValue;
        }
    }

    /** Adds the models the block's saved data attaches (see {@link Attachment}, {@link TextAttachment}). */
    public void addAttachments(BlockAccess block, BlockState resolvedState, ResourcePack pack, Consumer<Variant> out) {
        if (rules.isEmpty()) return;
        Rule rule = rules.get(resolvedState.getId());
        if (rule == null || (rule.attachments.length == 0 && rule.texts.length == 0 && rule.pixels.length == 0)) return;
        BtaCompound tileEntity = block.getBtaTileEntity();
        if (tileEntity == null) return;
        for (Attachment attachment : rule.attachments) {
            Variant variant = attachment.variant(tileEntity, resolvedState);
            if (variant != null) out.accept(variant);
        }
        for (TextAttachment text : rule.texts) {
            Variant variant = text.variant(tileEntity, resolvedState, pack);
            if (variant != null) out.accept(variant);
        }
        for (PixelsAttachment pixels : rule.pixels) {
            Variant variant = pixels.variant(tileEntity, resolvedState, pack);
            if (variant != null) out.accept(variant);
        }
    }

    /** Textures the rules draw with (pixel images use a plain white one): kept when the pack's textures are filtered. */
    public Set<Key> getUsedTextures() {
        Set<Key> used = new HashSet<>();
        for (Rule rule : rules.values()) for (PixelsAttachment p : rule.pixels) used.add(p.texture);
        return used;
    }

    /** A model built at render time (text, pixels), prepared like the pack's models. */
    static Variant dynamicVariant(JsonArray quads, ResourcePack pack) {
        JsonObject modelJson = new JsonObject();
        modelJson.add("textures", new JsonObject());
        modelJson.addProperty("ambientocclusion", false);
        modelJson.add("quads", quads);
        Model model = ResourcesGson.INSTANCE.fromJson(modelJson, Model.class);
        model.optimize(pack.getTextures());
        model.applyParent(pack.getModels());
        model.calculateProperties(pack.getTextures());
        ResourcePath<Model> path = new ResourcePath<>("bluemap-bta", "dynamic");
        path.setResource(model);
        return new Variant(path, 0, 0, 0);
    }

    /**
     * A pixel image saved with the block (a flag's pattern: {@code bits} per pixel, packed low bits first), drawn on
     * the surfaces of its look: each surface is a recorded quad with texture coordinates 0-1 over the image; pixels
     * are drawn as coloured quads just in front of it (runs of equal pixels in a row joined). Palette index 0 draws
     * nothing; index i takes the item in slot i-1 of {@code paletteList}: if it is {@code paletteItem}, the colour is
     * {@code colors[<its damage>]}, else nothing. Surfaces by the value at {@code switchPath} (the flag's mirroring).
     */
    static final class PixelsAttachment {
        final FieldPath path, paletteList, switchPath;
        final String slotKey, idKey, damageKey, switchDefault;
        final int width, height, bits, paletteItem;
        final int[] colors;
        final Key texture;
        final Map<String, List<double[][]>> surfaces;
        // one model per distinct value; few repeat, so the cache is small and forgets what isn't drawn for a while
        // (thousands of distinct signs or flags would otherwise hold a model each)
        private final Cache<String, Variant> cache =
                Caches.with().maximumSize(256).expireAfterAccess(2, TimeUnit.MINUTES).build();

        PixelsAttachment(JsonObject json) {
            path = splitPath(json.get("path").getAsString());
            width = json.get("width").getAsInt();
            height = json.get("height").getAsInt();
            bits = json.get("bits").getAsInt();
            // checked here, when the pack loads: a bad value would otherwise throw (or allocate a huge palette) while
            // rendering
            if (bits != 1 && bits != 2 && bits != 4 && bits != 8)
                throw new IllegalArgumentException("pixels: bits must be 1, 2, 4 or 8, not " + bits);
            if (width <= 0 || height <= 0 || width > 256 || height > 256)
                throw new IllegalArgumentException("pixels: width and height must be 1-256, not " + width + "x" + height);
            paletteList = splitPath(json.get("paletteList").getAsString());
            slotKey = json.get("paletteSlotKey").getAsString();
            idKey = json.get("paletteIdKey").getAsString();
            damageKey = json.get("paletteDamageKey").getAsString();
            paletteItem = json.get("paletteItem").getAsInt();
            colors = TextAttachment.hexColors(json.getAsJsonArray("colors"));
            texture = Key.parse(json.get("texture").getAsString());
            switchPath = splitPath(json.get("switchPath").getAsString());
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

        @Nullable Variant variant(BtaCompound tileEntity, BlockState state, ResourcePack pack) {
            Object raw = tileEntity.get(path.last());
            if (!(raw instanceof byte[] packed)) return null;
            int perByte = 8 / bits, mask = (1 << bits) - 1;
            if (packed.length * perByte < width * height) return null;
            int[] palette = new int[1 << bits];
            Arrays.fill(palette, -1);
            for (BtaCompound item : tileEntity.getCompoundList(paletteList.first())) {
                int slot = item.getInt(slotKey, -1);
                if (slot < 0 || slot + 1 >= palette.length) continue;
                if (item.getInt(idKey, -1) != paletteItem) continue;
                palette[slot + 1] = colors[item.getInt(damageKey, 0) & 15];
            }
            String switchValue = Rule.value(tileEntity, switchPath);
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
            JsonArray quads = new JsonArray();
            for (double[][] face : faces) addFace(quads, face, pixels, palette);
            Variant variant = quads.isEmpty() ? null : dynamicVariant(quads, pack);
            if (variant != null) cache.put(key, variant);
            return variant;
        }

        private void addFace(JsonArray quads, double[][] c, int[] pixels, int[] palette) {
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
            for (int k = 0; k < 3; k++) o[k] += n[k] / len * 0.002;
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; ) {
                    int index = pixels[y * width + x];
                    int end = x + 1;
                    while (end < width && pixels[y * width + end] == index) end++;
                    if (index > 0 && palette[index] >= 0) {
                        double u0 = (double) x / width, u1 = (double) end / width, v0 = (double) y / height, v1 = (double) (y + 1) / height;
                        JsonArray vertices = new JsonArray();
                        for (int corner = 0; corner < 4; corner++) {
                            // the same corner of the pixel run as the surface's corner (keeps the facing)
                            double cu = c[corner][3] > 0.5 ? u1 : u0, cv = c[corner][4] > 0.5 ? v1 : v0;
                            JsonArray v = new JsonArray();
                            for (int k = 0; k < 3; k++) v.add((float) ((o[k] + cu * du[k] + cv * dv[k]) * 16));
                            v.add(0f);
                            v.add(0f);
                            vertices.add(v);
                        }
                        JsonObject quad = new JsonObject();
                        quad.add("vertices", vertices);
                        quad.addProperty("texture", texture.getFormatted());
                        quad.addProperty("color", String.format("#%06x", palette[index] & 0xFFFFFF));
                        quads.add(quad);
                    }
                    x = end;
                }
            }
        }

        /** The quads for the first surface of the default switch value; package-private for the tests. */
        void addFaceForTest(JsonArray quads, int[] pixels, int[] palette) {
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

    /**
     * Saved text drawn on the block (sign text): each line laid out with BTA's font and rules ({@link BtaFont}),
     * centred, and placed by the line's map from font units to block units (row-major 3x3: x, y, translation per
     * output coordinate), the first of {@code transforms} whose {@code when} matches. The colour is
     * {@code colors[<saved colour index>]}, or {@code glowColors[..]} (and full light) when the glow key is set.
     * Built as a model per distinct text and placement, kept in a small cache.
     */
    static final class TextAttachment {
        final String[] lines;
        final FieldPath colorPath, glowPath;
        final int[] colors, glowColors;
        final boolean glowOutline;
        final List<Map<String, Set<String>>> whens;
        final List<double[][]> lineMaps;
        // one model per distinct value; few repeat, so the cache is small and forgets what isn't drawn for a while
        // (thousands of distinct signs or flags would otherwise hold a model each)
        private final Cache<String, Variant> cache =
                Caches.with().maximumSize(256).expireAfterAccess(2, TimeUnit.MINUTES).build();

        TextAttachment(String[] lines, FieldPath colorPath, FieldPath glowPath, int[] colors, int[] glowColors, boolean glowOutline,
                       List<Map<String, Set<String>>> whens, List<double[][]> lineMaps) {
            this.glowOutline = glowOutline;
            this.lines = lines;
            this.colorPath = colorPath;
            this.glowPath = glowPath;
            this.colors = colors;
            this.glowColors = glowColors;
            this.whens = whens;
            this.lineMaps = lineMaps;
        }

        @Nullable Variant variant(BtaCompound tileEntity, BlockState state, ResourcePack pack) {
            BtaFont font = pack.getBtaFont();
            if (!font.isLoaded()) return null;
            String[] text = new String[lines.length];
            boolean any = false;
            for (int i = 0; i < lines.length; i++) {
                text[i] = tileEntity.getString(lines[i]);
                if (text[i] == null) text[i] = "";
                any |= !text[i].isEmpty();
            }
            if (!any) return null;
            int transform = Attachment.match(whens, state);
            if (transform < 0) return null;
            String colorValue = Rule.value(tileEntity, colorPath);
            int colorIndex = 15;
            try {
                if (colorValue != null) colorIndex = Integer.parseInt(colorValue) & 15;
            } catch (NumberFormatException ignored) {}
            String glowValue = Rule.value(tileEntity, glowPath);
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
            JsonArray quads = new JsonArray();
            int[][] mesh = {{0, 1}, {1, 1}, {1, 0}, {0, 0}};
            for (int line = 0; line < text.length && line < maps.length; line++) {
                double[] m = maps[line];
                if (m == null || text[line].isEmpty()) continue;
                int startX = -(font.width(text[line]) / 2);
                // the text's front: the side its quads face (corners (0,1) (1,1) (1,0) wind around it)
                double[] ex = {m[0], m[3], m[6]}, ey = {m[1], m[4], m[7]};
                double[] n = {ey[1] * ex[2] - ey[2] * ex[1], ey[2] * ex[0] - ey[0] * ex[2], ey[0] * ex[1] - ey[1] * ex[0]};
                double nl = Math.sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]);
                for (BtaFont.Glyph g : font.layout(text[line], startX, rgb, outline)) {
                    BtaFont.Outline o = g.outline();
                    if (o != null && nl > 0) {
                        // behind the glyph, in a quarter of its colour (BTA's font shader)
                        JsonArray vertices = new JsonArray();
                        for (int[] corner : mesh) {
                            double y = o.y()[corner[1]], x = o.x()[corner[0]] + g.shift(y);
                            JsonArray v = new JsonArray();
                            for (int k = 0; k < 3; k++) v.add((float) ((m[k * 3] * x + m[k * 3 + 1] * y + m[k * 3 + 2] - n[k] / nl * 0.0005) * 16));
                            v.add((float) o.u()[corner[0]]);
                            v.add((float) o.v()[corner[1]]);
                            vertices.add(v);
                        }
                        int quarter = (g.rgb() >> 2) & 0x3F3F3F;
                        JsonObject quad = new JsonObject();
                        quad.add("vertices", vertices);
                        quad.addProperty("texture", o.page().getFormatted());
                        quad.addProperty("color", String.format("#%06x", quarter));
                        if (glow) quad.addProperty("light", 15);
                        quads.add(quad);
                    }
                    JsonArray vertices = new JsonArray();
                    for (int[] corner : mesh) {
                        double y = g.y()[corner[1]], x = g.x()[corner[0]] + g.shift(y);
                        JsonArray v = new JsonArray();
                        for (int k = 0; k < 3; k++) v.add((float) ((m[k * 3] * x + m[k * 3 + 1] * y + m[k * 3 + 2]) * 16));
                        v.add((float) g.u()[corner[0]]);
                        v.add((float) g.v()[corner[1]]);
                        vertices.add(v);
                    }
                    JsonObject quad = new JsonObject();
                    quad.add("vertices", vertices);
                    quad.addProperty("texture", g.page().getFormatted());
                    quad.addProperty("color", String.format("#%06x", g.rgb() & 0xFFFFFF));
                    if (glow) quad.addProperty("light", 15);
                    quads.add(quad);
                }
            }
            if (quads.isEmpty()) return null;
            return dynamicVariant(quads, pack);
        }

        static TextAttachment parse(JsonObject json) {
            JsonArray linesJson = json.getAsJsonArray("lines");
            String[] lines = new String[linesJson.size()];
            for (int i = 0; i < lines.length; i++) lines[i] = linesJson.get(i).getAsString();
            List<Map<String, Set<String>>> whens = new ArrayList<>();
            List<double[][]> maps = new ArrayList<>();
            for (JsonElement element : json.getAsJsonArray("transforms")) {
                JsonObject t = element.getAsJsonObject();
                whens.add(Attachment.parseWhen(t.getAsJsonObject("when")));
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
            return new TextAttachment(lines, splitPath(json.get("colorPath").getAsString()), splitPath(json.get("glowPath").getAsString()),
                    hexColors(json.getAsJsonArray("colors")), hexColors(json.getAsJsonArray("glowColors")),
                    json.has("glowOutline") && json.get("glowOutline").getAsBoolean(), whens, maps);
        }

        private static int[] hexColors(JsonArray array) {
            int[] out = new int[16];
            for (int i = 0; i < 16 && i < array.size(); i++) out[i] = Integer.parseInt(array.get(i).getAsString().substring(1), 16);
            return out;
        }
    }

    /**
     * A model placed by a transform, picked by saved data: e.g. the item a statue holds, at its hand. The model is
     * {@code models[<value at path>/<value at variantPath>]} or else {@code models[<value at path>]}; the transform
     * is the first of {@code transforms} whose {@code when} matches the block's (resolved) properties ({@code a|b}:
     * either). {@code matrix}: 4x4, row-major, block units.
     */
    static final class Attachment {
        final FieldPath path, variantPath;
        final Map<String, ResourcePath<Model>> models;
        final List<Map<String, Set<String>>> whens;
        final List<MatrixM4f> matrices;
        private final Map<String, Variant> variants = new ConcurrentHashMap<>();

        Attachment(FieldPath path, @Nullable FieldPath variantPath, Map<String, ResourcePath<Model>> models,
                   List<Map<String, Set<String>>> whens, List<MatrixM4f> matrices) {
            this.path = path;
            this.variantPath = variantPath;
            this.models = models;
            this.whens = whens;
            this.matrices = matrices;
        }

        @Nullable Variant variant(BtaCompound tileEntity, BlockState state) {
            String value = Rule.value(tileEntity, path);
            if (value == null) return null;
            String key = value;
            if (variantPath != null) {
                String sub = Rule.value(tileEntity, variantPath);
                if (sub != null && models.containsKey(value + "/" + sub)) key = value + "/" + sub;
            }
            if (!models.containsKey(key)) return null;
            int transform = match(whens, state);
            if (transform < 0) return null;
            int t = transform;
            String modelKey = key;
            return variants.computeIfAbsent(modelKey + "@" + t, k -> new Variant(models.get(modelKey), matrices.get(t)));
        }

        /** The first {@code when} the state's properties match, or -1. */
        static int match(List<Map<String, Set<String>>> whens, BlockState state) {
            for (int i = 0; i < whens.size(); i++) {
                boolean match = true;
                for (Map.Entry<String, Set<String>> condition : whens.get(i).entrySet()) {
                    String actual = state.getProperties().get(condition.getKey());
                    if (actual == null || !condition.getValue().contains(actual)) {
                        match = false;
                        break;
                    }
                }
                if (match) return i;
            }
            return -1;
        }

        static Map<String, Set<String>> parseWhen(JsonObject json) {
            Map<String, Set<String>> when = new HashMap<>();
            for (Map.Entry<String, JsonElement> c : json.entrySet())
                when.put(c.getKey(), Set.of(c.getValue().getAsString().split("\\|")));
            return when;
        }

        static Attachment parse(JsonObject json) {
            Map<String, ResourcePath<Model>> models = new HashMap<>();
            for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("models").entrySet())
                models.put(e.getKey(), new ResourcePath<>(e.getValue().getAsString()));
            List<Map<String, Set<String>>> whens = new ArrayList<>();
            List<MatrixM4f> matrices = new ArrayList<>();
            for (JsonElement element : json.getAsJsonArray("transforms")) {
                JsonObject t = element.getAsJsonObject();
                Map<String, Set<String>> when = parseWhen(t.getAsJsonObject("when"));
                JsonArray m = t.getAsJsonArray("matrix");
                float[] f = new float[16];
                for (int i = 0; i < 16; i++) f[i] = m.get(i).getAsFloat();
                whens.add(when);
                matrices.add(new MatrixM4f().set(f[0], f[1], f[2], f[3], f[4], f[5], f[6], f[7], f[8], f[9], f[10], f[11],
                        f[12], f[13], f[14], f[15]));
            }
            return new Attachment(splitPath(json.get("path").getAsString()),
                    json.has("variantPath") ? splitPath(json.get("variantPath").getAsString()) : null, models, whens, matrices);
        }
    }

    static FieldPath splitPath(String path) {
        return new FieldPath(path.split("\\.(?![^\\[]*\\])"));
    }

    /**
     * A parsed path into saved data: its segments, either a plain key or {@code List[Name=Value]} (see the class
     * comment). Parsed once when the rules load, as {@link Rule#value} runs for every block with a rule.
     */
    static final class FieldPath {
        private record Segment(String key, @Nullable String selectName, @Nullable String selectValue) {}

        private final String[] raw;
        private final Segment[] segments;

        FieldPath(String[] raw) {
            this.raw = raw;
            this.segments = new Segment[raw.length];
            for (int i = 0; i < raw.length; i++) {
                String segment = raw[i];
                int bracket = segment.indexOf('[');
                if (bracket < 0) {
                    segments[i] = new Segment(segment, null, null);
                    continue;
                }
                String[] select = segment.substring(bracket + 1, segment.length() - 1).split("=", 2);
                segments[i] = new Segment(segment.substring(0, bracket), select[0], select.length == 2 ? select[1] : null);
            }
        }

        /** The first segment as written. */
        String first() {
            return raw[0];
        }

        /** The last segment as written. */
        String last() {
            return raw[raw.length - 1];
        }
    }

    public static final class Rule {

        private final Field[] fields;
        private final Attachment[] attachments;
        private final TextAttachment[] texts;
        private final PixelsAttachment[] pixels;
        private final Map<ResolvedKey, BlockState> states = new ConcurrentHashMap<>();

        /** The state the rule was applied to and the values picked for its fields. */
        private record ResolvedKey(BlockState state, List<String> values) {}

        Rule(Field[] fields, Attachment[] attachments, TextAttachment[] texts, PixelsAttachment[] pixels) {
            this.fields = fields;
            this.attachments = attachments;
            this.texts = texts;
            this.pixels = pixels;
        }

        BlockState resolve(@Nullable BtaCompound tileEntity, BlockState state) {
            String[] values = new String[fields.length];
            for (int i = 0; i < fields.length; i++) {
                String value = tileEntity == null ? null : fields[i].read(tileEntity);
                values[i] = fields[i].pick(value);
            }
            return states.computeIfAbsent(new ResolvedKey(state, Arrays.asList(values)), k -> {
                Map<String, String> properties = new HashMap<>(state.getProperties());
                for (int i = 0; i < fields.length; i++) properties.put(fields[i].property(), values[i]);
                return new BlockState(state.getId(), properties);
            });
        }

        /** The saved value at a path as text, or null. */
        static @Nullable String value(BtaCompound compound, FieldPath path) {
            Object current = compound;
            for (FieldPath.Segment segment : path.segments) {
                if (!(current instanceof BtaCompound c)) return null;
                if (segment.selectName() == null) {
                    current = c.get(segment.key());
                    continue;
                }
                current = null;
                for (BtaCompound element : c.getCompoundList(segment.key())) {
                    Object v = element.get(segment.selectName());
                    if (v != null && segment.selectValue() != null && segment.selectValue().equals(text(v))) {
                        current = element;
                        break;
                    }
                }
            }
            return current == null ? null : text(current);
        }

        private static @Nullable String text(Object value) {
            if (value instanceof Byte || value instanceof Short || value instanceof Integer || value instanceof Long)
                return Long.toString(((Number) value).longValue());
            if (value instanceof String s) return s;
            return null;
        }

        static Rule parse(JsonObject json) {
            JsonArray fieldsJson = json.has("fields") ? json.getAsJsonArray("fields") : new JsonArray();
            List<Field> fields = new ArrayList<>();
            for (JsonElement element : fieldsJson) {
                JsonObject f = element.getAsJsonObject();
                Set<String> values = new HashSet<>();
                for (JsonElement v : f.getAsJsonArray("values")) values.add(v.getAsString());
                String[] parts = f.get("path").getAsString().split("\\+");
                FieldPath[] paths = new FieldPath[parts.length];
                for (int p = 0; p < parts.length; p++) paths[p] = splitPath(parts[p]);
                fields.add(new Field(f.get("property").getAsString(), paths,
                        f.get("default").getAsString(), values));
            }
            List<Attachment> attachments = new ArrayList<>();
            List<TextAttachment> texts = new ArrayList<>();
            List<PixelsAttachment> pixels = new ArrayList<>();
            if (json.has("attachments")) {
                for (JsonElement element : json.getAsJsonArray("attachments")) {
                    JsonObject a = element.getAsJsonObject();
                    String type = a.has("type") ? a.get("type").getAsString() : "model";
                    switch (type) {
                        case "text" -> texts.add(TextAttachment.parse(a));
                        case "pixels" -> pixels.add(new PixelsAttachment(a));
                        case "model" -> attachments.add(Attachment.parse(a));
                        default -> {} // a newer kind: ignored
                    }
                }
            }
            return new Rule(fields.toArray(Field[]::new), attachments.toArray(Attachment[]::new), texts.toArray(TextAttachment[]::new),
                    pixels.toArray(PixelsAttachment[]::new));
        }

    }

}
