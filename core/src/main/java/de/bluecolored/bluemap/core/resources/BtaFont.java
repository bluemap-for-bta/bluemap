/*
 * This file is part of BlueMap, licensed under the MIT License (MIT).
 *
 * Copyright (c) Blue (Lukas Rieger) <https://bluecolored.de>
 * Copyright (c) contributors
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

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import de.bluecolored.bluemap.core.util.Key;
import org.jetbrains.annotations.Nullable;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * BlueMap for BTA: the game's font for text on the map ({@code btaFont.json}, written by the client export), and
 * BTA's text layout: {@code §} codes ({@code 0-9a-f} chat colours, {@code §<rrggbb>} colours, {@code l} bold,
 * {@code p} outline, {@code r} reset, {@code +}/{@code -} push/pop; the other styles are drawn plain), advances, and the line width as
 * BTA rounds it.
 * <pre>
 * {"pages": ["bluemap-bta:block/te/font/0", ...], "chatColors": ["#ffffff", ...],
 *  "chars": {"65": [advance, x0, x1, y0, y1, u0, u1, v0, v1, page], "32": [advance], ...}}
 * </pre>
 * Glyph rectangles are relative to the pen (font units, y down), texture coordinates 0-16.
 */
public class BtaFont {

    private static final Gson GSON = new Gson();
    private static final String CODES = "0123456789abcdefklmnopr+-";

    private final List<Key> pages = new ArrayList<>();
    private @Nullable Key outlinePage;
    private final int[] chatColors = new int[16];
    private final Map<Character, double[]> glyphs = new HashMap<>();
    private boolean loaded;

    /** Loads the font unless one is loaded already (higher priority packs come first). */
    public synchronized void load(Path file) throws IOException {
        if (loaded) return;
        JsonObject root;
        try (BufferedReader reader = Files.newBufferedReader(file)) {
            root = GSON.fromJson(reader, JsonObject.class);
        }
        if (root == null) return;
        for (JsonElement page : root.getAsJsonArray("pages")) pages.add(Key.parse(page.getAsString()));
        if (root.has("outlinePage")) outlinePage = Key.parse(root.get("outlinePage").getAsString());
        JsonArray colors = root.getAsJsonArray("chatColors");
        for (int i = 0; i < 16 && i < colors.size(); i++) chatColors[i] = Integer.parseInt(colors.get(i).getAsString().substring(1), 16);
        for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("chars").entrySet()) {
            JsonArray a = e.getValue().getAsJsonArray();
            double[] g = new double[a.size()];
            for (int i = 0; i < g.length; i++) g[i] = a.get(i).getAsDouble();
            glyphs.put((char) Integer.parseInt(e.getKey()), g);
        }
        loaded = true;
    }

    public boolean isLoaded() {
        return loaded;
    }

    /** The font's textures (pages and the outline texture). */
    public List<Key> getPages() {
        if (outlinePage == null) return pages;
        List<Key> all = new ArrayList<>(pages);
        all.add(outlinePage);
        return all;
    }

    /** A glyph quad: corners in font units (pen at 0), texture coordinates (0-16), page texture, colour, light. */
    public record Glyph(double[] x, double[] y, double[] u, double[] v, Key page, int rgb, @Nullable Outline outline) {}

    /** A glyph's outline (BTA's {@code §p} / glowing sign text): quad, texture coordinates on {@code page}. */
    public record Outline(double[] x, double[] y, double[] u, double[] v, Key page) {}

    /** BTA's width of a line ({@code ceil} of the advances, codes skipped, bold not counted). */
    public int width(String line) {
        double width = 0;
        int length = line.length();
        for (int i = 0; i < length; i++) {
            char c = line.charAt(i);
            if (c == '§' && i + 1 < length) {
                char next = line.charAt(i + 1);
                if (next == '<') {
                    int end = line.indexOf('>', i + 2);
                    if (end >= 0) {
                        i = end;
                        continue;
                    }
                } else if (CODES.indexOf(next) >= 0) {
                    i++;
                    continue;
                }
            }
            double[] g = glyphs.get(c);
            if (g != null) width += g[0];
        }
        return (int) Math.ceil(width);
    }

    /** Lays out a line from pen x {@code startX} (BTA's {@code renderStringInternal}); {@code baseRgb}: the text colour. */
    public List<Glyph> layout(String line, double startX, int baseRgb) {
        return layout(line, startX, baseRgb, false);
    }

    /** As above; {@code baseOutline}: the line starts outlined (glowing sign text with Fancy text outlines). */
    public List<Glyph> layout(String line, double startX, int baseRgb, boolean baseOutline) {
        List<Glyph> out = new ArrayList<>();
        double x = startX;
        int rgb = baseRgb;
        boolean bold = false, outlined = baseOutline;
        int[] stackRgb = new int[16];
        boolean[] stackBold = new boolean[16], stackOutline = new boolean[16];
        int stack = 0;
        int length = line.length();
        for (int i = 0; i < length; i++) {
            char c = line.charAt(i);
            if (c == '§' && i + 1 < length) {
                char next = line.charAt(i + 1);
                if (next == '<') {
                    int end = -1;
                    for (int j = i + 2; j < Math.min(length, i + 2 + Math.min(length - 2, 8)); j++) {
                        if (line.charAt(j) == '>') {
                            end = j;
                            break;
                        }
                    }
                    if (end >= 0) {
                        try {
                            long value = Long.parseLong(line.substring(i + 2, end), 16);
                            rgb = (int) (value & 0xFFFFFF);
                        } catch (NumberFormatException e) {
                            rgb = 0xFFFFFF;
                        }
                        i = end;
                        continue;
                    }
                } else {
                    int code = CODES.indexOf(next);
                    if (code >= 0) {
                        if (code < 16) rgb = chatColors[code];
                        else if (next == 'l') bold = true;
                        else if (next == 'p') outlined = true;
                        else if (next == 'r') { // BTA: back to the base colour, no styles
                            rgb = baseRgb;
                            bold = false;
                            outlined = false;
                        } else if (next == '+' && stack < stackRgb.length - 1) {
                            stackRgb[stack] = rgb;
                            stackBold[stack] = bold;
                            stackOutline[stack] = outlined;
                            stack++;
                        } else if (next == '-' && stack > 0) {
                            stack--;
                            rgb = stackRgb[stack];
                            bold = stackBold[stack];
                            outlined = stackOutline[stack];
                        }
                        i++;
                        continue;
                    }
                }
            }
            double[] g = glyphs.get(c);
            if (g == null) continue; // not in the exported font (BTA would use its unicode fallback)
            if (g.length >= 10 && (int) g[9] < pages.size()) {
                Outline outline = outlined && g.length >= 18 && outlinePage != null
                        ? new Outline(new double[] {x + g[10], x + g[11] + (bold ? 0.5 : 0)}, new double[] {g[12], g[13]},
                                new double[] {g[14], g[15]}, new double[] {g[16], g[17]}, outlinePage)
                        : null;
                out.add(new Glyph(new double[] {x + g[1], x + g[2]}, new double[] {g[3], g[4]},
                        new double[] {g[5], g[6]}, new double[] {g[7], g[8]}, pages.get((int) g[9]), rgb, outline));
                if (bold) { // BTA's font shader smears bold glyphs one texel to the right
                    out.add(new Glyph(new double[] {x + g[1] + 0.5, x + g[2] + 0.5}, new double[] {g[3], g[4]},
                            new double[] {g[5], g[6]}, new double[] {g[7], g[8]}, pages.get((int) g[9]), rgb, null));
                }
            }
            x += g[0] + (bold ? 1 : 0);
        }
        return out;
    }

    public @Nullable double[] glyph(char c) {
        return glyphs.get(c);
    }

}
