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
import java.util.Random;
import java.util.stream.Collectors;

/**
 * The game's font for text on the map ({@code btaFont.json}, written by the client export), and
 * BTA's text layout: {@code §} codes ({@code 0-9a-f} chat colours, {@code §<rrggbb>} colours, {@code l} bold,
 * {@code p} outline, {@code o} italic, {@code n} underline, {@code m} strikethrough, {@code r} reset, {@code +}/{@code -}
 * push/pop, {@code k} scrambled: frozen, the same line always scrambles the same way), advances, and the line width as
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
    /** How far after {@code §<} the closing {@code >} of a colour code may be. */
    private static final int COLOR_CODE_REACH = 8;

    private final List<Key> pages = new ArrayList<>();
    private @Nullable Key outlinePage;
    /** A plain white texture, for underlines and strikethroughs. */
    private @Nullable Key white;
    private final int[] chatColors = new int[16];
    private final Map<Character, double[]> glyphs = new HashMap<>();
    private char[] drawable = new char[0]; // the characters scrambled text can show, see load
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
        if (root.has("white")) white = Key.parse(root.get("white").getAsString());
        JsonArray colors = root.getAsJsonArray("chatColors");
        for (int i = 0; i < 16 && i < colors.size(); i++) chatColors[i] = Integer.parseInt(colors.get(i).getAsString().substring(1), 16);
        for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("chars").entrySet()) {
            JsonArray a = e.getValue().getAsJsonArray();
            double[] g = new double[a.size()];
            for (int i = 0; i < g.length; i++) g[i] = a.get(i).getAsDouble();
            glyphs.put((char) Integer.parseInt(e.getKey()), g);
        }
        // BTA picks scrambled characters from the first 32767 codes that have a glyph
        drawable = glyphs.entrySet().stream()
                .filter(e -> e.getValue().length >= 10 && e.getKey() < 32767)
                .map(Map.Entry::getKey).sorted()
                .map(String::valueOf).collect(Collectors.joining()).toCharArray();
        loaded = true;
    }

    public boolean isLoaded() {
        return loaded;
    }

    /** The font's textures (pages and the outline texture). */
    public List<Key> getPages() {
        List<Key> all = new ArrayList<>(pages);
        if (outlinePage != null) all.add(outlinePage);
        if (white != null) all.add(white);
        return all;
    }

    /** A glyph quad: corners in font units (pen at 0), texture coordinates (0-16), page texture, colour. */
    public record Glyph(double[] x, double[] y, double[] u, double[] v, Key page, int rgb, @Nullable Outline outline,
                        double @Nullable [] slant) {

        Glyph(double[] x, double[] y, double[] u, double[] v, Key page, int rgb, @Nullable Outline outline) {
            this(x, y, u, v, page, rgb, outline, null);
        }

        /**
         * Italic (BTA's font vertex shader): the glyph's shader quad (top {@code slant[0]}, height {@code slant[1]}
         * + 3) leans by +1 font unit at its top to -1 at its bottom; 0 if not italic.
         */
        public double shift(double y) {
            return slant == null ? 0 : 1 - 2 * (y - slant[0] + 1) / (slant[1] + 3);
        }
    }

    /** A glyph's outline (BTA's {@code §p} / glowing sign text): quad, texture coordinates on {@code page}. */
    public record Outline(double[] x, double[] y, double[] u, double[] v, Key page) {}

    /** The index of the {@code >} closing the {@code §<rrggbb>} code that starts at {@code start}, or -1 if it isn't one. */
    private static int findColorEnd(String line, int start) {
        int limit = Math.min(line.length(), start + 2 + COLOR_CODE_REACH);
        for (int j = start + 2; j < limit; j++) {
            if (line.charAt(j) == '>') return j;
        }
        return -1;
    }

    /** BTA's width of a line ({@code ceil} of the advances, codes skipped, bold not counted). */
    public int width(String line) {
        double width = 0;
        int length = line.length();
        for (int i = 0; i < length; i++) {
            char c = line.charAt(i);
            if (c == '§' && i + 1 < length) {
                char next = line.charAt(i + 1);
                if (next == '<') {
                    int end = findColorEnd(line, i);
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

    /** {@link #layout(String, double, int, boolean)} without an outline; a shorthand for the tests. */
    List<Glyph> layout(String line, double startX, int baseRgb) {
        return layout(line, startX, baseRgb, false);
    }

    /**
     * Lays out a line from pen x {@code startX} (BTA's {@code renderStringInternal}); {@code baseRgb}: the text colour,
     * {@code baseOutline}: the line starts outlined (glowing sign text with Fancy text outlines).
     */
    public List<Glyph> layout(String line, double startX, int baseRgb, boolean baseOutline) {
        List<Glyph> out = new ArrayList<>();
        double x = startX;
        int rgb = baseRgb;
        boolean bold = false, outlined = baseOutline, italic = false, underline = false, strike = false, obfuscated = false;
        int[] stackRgb = new int[16];
        boolean[] stackBold = new boolean[16], stackOutline = new boolean[16], stackItalic = new boolean[16],
                stackUnderline = new boolean[16], stackStrike = new boolean[16], stackObfuscated = new boolean[16];
        // scrambled text (§k) is frozen: the same line always scrambles the same way
        Random random = new Random(line.hashCode());
        int stack = 0;
        int length = line.length();
        for (int i = 0; i < length; i++) {
            char c = line.charAt(i);
            if (c == '§' && i + 1 < length) {
                char next = line.charAt(i + 1);
                if (next == '<') {
                    int end = findColorEnd(line, i);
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
                        else if (next == 'o') italic = true;
                        else if (next == 'n') underline = true;
                        else if (next == 'm') strike = true;
                        else if (next == 'k') obfuscated = true;
                        else if (next == 'r') { // BTA: back to the base colour, no styles
                            rgb = baseRgb;
                            bold = outlined = italic = underline = strike = obfuscated = false;
                        } else if (next == '+' && stack < stackRgb.length - 1) {
                            stackRgb[stack] = rgb;
                            stackBold[stack] = bold;
                            stackOutline[stack] = outlined;
                            stackItalic[stack] = italic;
                            stackUnderline[stack] = underline;
                            stackStrike[stack] = strike;
                            stackObfuscated[stack] = obfuscated;
                            stack++;
                        } else if (next == '-' && stack > 0) {
                            stack--;
                            rgb = stackRgb[stack];
                            bold = stackBold[stack];
                            outlined = stackOutline[stack];
                            italic = stackItalic[stack];
                            underline = stackUnderline[stack];
                            strike = stackStrike[stack];
                            obfuscated = stackObfuscated[stack];
                        }
                        i++;
                        continue;
                    }
                }
            }
            double[] g = glyphs.get(c);
            if (g == null) continue; // not in the exported font (BTA would use its unicode fallback)
            double advance = g[0];
            if (obfuscated && c != ' ' && g.length >= 10) {
                // BTA: a random character the font can draw, any width, in the place of this one (its width rounded up)
                advance = Math.ceil(g[0]);
                g = glyphs.get(obfuscatedChar(random, c));
            }
            if (g.length >= 10 && (int) g[9] < pages.size()) {
                // BTA's shader quad is twice the glyph, 1 unit more to the left/top and 2 to the right/bottom
                double quadW = 2 * (g[2] - g[1]), quadH = 2 * (g[4] - g[3]);
                double[] slant = italic ? new double[] {g[3], quadH} : null;
                Outline outline = outlined && g.length >= 18 && outlinePage != null
                        ? new Outline(new double[] {x + g[10], x + g[11] + (bold ? 0.5 : 0)}, new double[] {g[12], g[13]},
                                new double[] {g[14], g[15]}, new double[] {g[16], g[17]}, outlinePage)
                        : null;
                out.add(new Glyph(new double[] {x + g[1], x + g[2]}, new double[] {g[3], g[4]},
                        new double[] {g[5], g[6]}, new double[] {g[7], g[8]}, pages.get((int) g[9]), rgb, outline, slant));
                if (bold) { // BTA's font shader smears bold glyphs one texel to the right
                    out.add(new Glyph(new double[] {x + g[1] + 0.5, x + g[2] + 0.5}, new double[] {g[3], g[4]},
                            new double[] {g[5], g[6]}, new double[] {g[7], g[8]}, pages.get((int) g[9]), rgb, null, slant));
                }
                if (white != null) {
                    double[] across = {x + g[1] - 1, x + g[1] + quadW + 2};
                    double[] full = {0, 16};
                    // underline: a unit below the glyph; strikethrough: the unit above its middle (BTA's font shader)
                    if (underline) out.add(new Glyph(across, new double[] {g[4], g[4] + 1}, full, full, white, rgb, null, slant));
                    if (strike) out.add(new Glyph(across, new double[] {g[3] + quadH / 4 - 1, g[3] + quadH / 4}, full, full, white, rgb, null, slant));
                }
            }
            x += advance + (bold ? 1 : 0);
        }
        return out;
    }

    /** A random character with a glyph (BTA picks from the first 32767 codes); {@code fallback} if the font has none. */
    private char obfuscatedChar(Random random, char fallback) {
        return drawable.length == 0 ? fallback : drawable[random.nextInt(drawable.length)];
    }

    public @Nullable double[] glyph(char c) {
        return glyphs.get(c);
    }

}
