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
 *  "chars": {"65": [advance, x0, x1, y0, y1, u0, u1, v0, v1, page, ox0, ox1, oy0, oy1, ou0, ou1, ov0, ov1], "32": [advance], ...}}
 * </pre>
 * Glyph rectangles are relative to the pen (font units, y down), texture coordinates 0-16. The outline values (the
 * last eight) are optional.
 */
public class BtaFont {

    private static final Gson GSON = new Gson();
    private static final String CODES = "0123456789abcdefklmnopr+-";
    /** How far after {@code §<} the closing {@code >} of a colour code may be. */
    private static final int COLOR_CODE_REACH = 8;
    /** How many {@code §+} can be open at once. */
    private static final int MAX_STYLE_DEPTH = 15;

    private final List<Key> pages = new ArrayList<>();
    private @Nullable Key outlinePage;
    /** A plain white texture, for underlines and strikethroughs. */
    private @Nullable Key white;
    private final int[] chatColors = new int[16];
    private final Map<Character, FontChar> chars = new HashMap<>();
    private char[] drawable = new char[0]; // the characters scrambled text can show, see load
    private boolean loaded;

    /** A character of the exported font: how far it moves the pen, and what it draws (nothing for a space). */
    private record FontChar(double advance, @Nullable Shape shape) {

        /** The glyph's rectangle (relative to the pen) and texture coordinates on a page, and its outline if exported. */
        record Shape(double x0, double x1, double y0, double y1, double u0, double u1, double v0, double v1, int page,
                     @Nullable OutlineShape outline) {}

        /** The outline's rectangle (relative to the pen) and texture coordinates on the outline page. */
        record OutlineShape(double x0, double x1, double y0, double y1, double u0, double u1, double v0, double v1) {}

        static FontChar parse(JsonArray a) {
            double advance = a.get(0).getAsDouble();
            if (a.size() < 10) return new FontChar(advance, null);
            OutlineShape outline = a.size() < 18 ? null : new OutlineShape(d(a, 10), d(a, 11), d(a, 12), d(a, 13),
                    d(a, 14), d(a, 15), d(a, 16), d(a, 17));
            return new FontChar(advance, new Shape(d(a, 1), d(a, 2), d(a, 3), d(a, 4), d(a, 5), d(a, 6), d(a, 7), d(a, 8),
                    (int) d(a, 9), outline));
        }

        private static double d(JsonArray a, int index) {
            return a.get(index).getAsDouble();
        }
    }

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
            chars.put((char) Integer.parseInt(e.getKey()), FontChar.parse(e.getValue().getAsJsonArray()));
        }
        // BTA picks scrambled characters from the first 32767 codes that have a glyph
        drawable = chars.entrySet().stream()
                .filter(e -> e.getValue().shape() != null && e.getKey() < 32767)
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

    /** The text style at some point of a line: colour and what is switched on, with the {@code §+} stack. */
    private static final class Style {

        private record Saved(int rgb, boolean bold, boolean outlined, boolean italic, boolean underline, boolean strike,
                             boolean obfuscated) {}

        private final int baseRgb;
        private final Saved[] stack = new Saved[MAX_STYLE_DEPTH];
        private int depth;
        int rgb;
        boolean bold, outlined, italic, underline, strike, obfuscated;

        Style(int baseRgb, boolean baseOutline) {
            this.baseRgb = baseRgb;
            this.rgb = baseRgb;
            this.outlined = baseOutline;
        }

        /** Applies one of the style codes {@code klmnopr+-} (the colours are the caller's). */
        void apply(char code) {
            switch (code) {
                case 'l' -> bold = true;
                case 'p' -> outlined = true;
                case 'o' -> italic = true;
                case 'n' -> underline = true;
                case 'm' -> strike = true;
                case 'k' -> obfuscated = true;
                case 'r' -> { // BTA: back to the base colour, no styles
                    rgb = baseRgb;
                    bold = outlined = italic = underline = strike = obfuscated = false;
                }
                case '+' -> {
                    if (depth < stack.length) stack[depth++] = new Saved(rgb, bold, outlined, italic, underline, strike, obfuscated);
                }
                case '-' -> {
                    if (depth > 0) {
                        Saved s = stack[--depth];
                        rgb = s.rgb();
                        bold = s.bold();
                        outlined = s.outlined();
                        italic = s.italic();
                        underline = s.underline();
                        strike = s.strike();
                        obfuscated = s.obfuscated();
                    }
                }
                default -> {}
            }
        }
    }

    /** The index of the {@code >} closing the {@code §<rrggbb>} code that starts at {@code start}, or -1 if it isn't one. */
    private static int findColorEnd(String line, int start) {
        int limit = Math.min(line.length(), start + 2 + COLOR_CODE_REACH);
        for (int j = start + 2; j < limit; j++) {
            if (line.charAt(j) == '>') return j;
        }
        return -1;
    }

    /** The index of the last character of the {@code §} code that starts at {@code start}, or -1 if there is none. */
    private static int codeEnd(String line, int start) {
        if (line.charAt(start) != '§' || start + 1 >= line.length()) return -1;
        char next = line.charAt(start + 1);
        if (next == '<') return findColorEnd(line, start);
        return CODES.indexOf(next) >= 0 ? start + 1 : -1;
    }

    /** BTA's width of a line ({@code ceil} of the advances, codes skipped, bold not counted). */
    public int width(String line) {
        double width = 0;
        for (int i = 0; i < line.length(); i++) {
            int end = codeEnd(line, i);
            if (end >= 0) {
                i = end;
                continue;
            }
            FontChar c = chars.get(line.charAt(i));
            if (c != null) width += c.advance();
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
        Style style = new Style(baseRgb, baseOutline);
        // scrambled text (§k) is frozen: the same line always scrambles the same way
        Random random = new Random(line.hashCode());
        for (int i = 0; i < line.length(); i++) {
            int end = codeEnd(line, i);
            if (end >= 0) {
                applyCode(line, i, end, style);
                i = end;
                continue;
            }
            char c = line.charAt(i);
            FontChar ch = chars.get(c);
            if (ch == null) continue; // not in the exported font (BTA would use its unicode fallback)
            double advance = ch.advance();
            if (style.obfuscated && c != ' ' && ch.shape() != null) {
                // BTA: a random character the font can draw, any width, in the place of this one (its width rounded up)
                advance = Math.ceil(advance);
                ch = chars.get(obfuscatedChar(random, c));
            }
            if (ch.shape() != null && ch.shape().page() < pages.size()) addGlyphs(out, ch.shape(), x, style);
            x += advance + (style.bold ? 1 : 0);
        }
        return out;
    }

    /** Applies the {@code §} code from {@code start} to {@code end} (see {@link #codeEnd}) to the style. */
    private void applyCode(String line, int start, int end, Style style) {
        char next = line.charAt(start + 1);
        if (next == '<') {
            try {
                style.rgb = (int) (Long.parseLong(line.substring(start + 2, end), 16) & 0xFFFFFF);
            } catch (NumberFormatException e) {
                style.rgb = 0xFFFFFF;
            }
            return;
        }
        int code = CODES.indexOf(next);
        if (code < 16) style.rgb = chatColors[code];
        else style.apply(next);
    }

    /** The quads one character draws at pen {@code x}: the glyph (with its outline), bold smear, underline, strikethrough. */
    private void addGlyphs(List<Glyph> out, FontChar.Shape g, double x, Style style) {
        Key page = pages.get(g.page());
        // BTA's shader quad is twice the glyph, 1 unit more to the left/top and 2 to the right/bottom
        double quadW = 2 * (g.x1() - g.x0()), quadH = 2 * (g.y1() - g.y0());
        double[] slant = style.italic ? new double[] {g.y0(), quadH} : null;
        Outline outline = style.outlined && g.outline() != null && outlinePage != null
                ? new Outline(new double[] {x + g.outline().x0(), x + g.outline().x1() + (style.bold ? 0.5 : 0)},
                        new double[] {g.outline().y0(), g.outline().y1()},
                        new double[] {g.outline().u0(), g.outline().u1()}, new double[] {g.outline().v0(), g.outline().v1()}, outlinePage)
                : null;
        double[] ys = {g.y0(), g.y1()}, us = {g.u0(), g.u1()}, vs = {g.v0(), g.v1()};
        out.add(new Glyph(new double[] {x + g.x0(), x + g.x1()}, ys, us, vs, page, style.rgb, outline, slant));
        if (style.bold) { // BTA's font shader smears bold glyphs one texel to the right
            out.add(new Glyph(new double[] {x + g.x0() + 0.5, x + g.x1() + 0.5}, ys, us, vs, page, style.rgb, null, slant));
        }
        if (white != null) {
            double[] across = {x + g.x0() - 1, x + g.x0() + quadW + 2};
            double[] full = {0, 16};
            // underline: a unit below the glyph; strikethrough: the unit above its middle (BTA's font shader)
            if (style.underline) out.add(new Glyph(across, new double[] {g.y1(), g.y1() + 1}, full, full, white, style.rgb, null, slant));
            if (style.strike) out.add(new Glyph(across, new double[] {g.y0() + quadH / 4 - 1, g.y0() + quadH / 4}, full, full, white, style.rgb, null, slant));
        }
    }

    /** A random character with a glyph (BTA picks from the first 32767 codes); {@code fallback} if the font has none. */
    private char obfuscatedChar(Random random, char fallback) {
        return drawable.length == 0 ? fallback : drawable[random.nextInt(drawable.length)];
    }

}
