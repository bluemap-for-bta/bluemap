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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BtaFontTest {

    private static BtaFont font(Path dir) throws Exception {
        Path file = dir.resolve("btaFont.json");
        String chat = "\"#000000\",\"#ff0000\"" + ",\"#ffffff\"".repeat(14);
        Files.writeString(file, "{\"pages\": [\"bluemap-bta:block/te/font/0\"], \"chatColors\": [" + chat + "], \"chars\": {" +
                "\"65\": [5.5, 0, 2.5, 0, 4, 1, 1.5, 4, 5, 0, -1, 3.5, -1, 5, 0, 1, 0, 1], \"32\": [4], " +
                "\"66\": [3, 0, 1, 0, 4, 2, 2.5, 4, 5, 0]}, " +
                "\"outlinePage\": \"bluemap-bta:block/te/font/outline\", \"white\": \"bluemap-bta:block/te/white\"}");
        BtaFont font = new BtaFont();
        font.load(file);
        return font;
    }

    @Test
    void widthSkipsCodesAndRoundsUp(@TempDir Path dir) throws Exception {
        BtaFont font = font(dir);
        assertEquals(11, font.width("AA"));
        assertEquals(15, font.width("A§1A §<ff00ff>"), "5.5 + 5.5 + 4, codes not counted");
        assertEquals(11, font.width("§lAA"), "bold isn't counted in the width (as BTA)");
    }

    @Test
    void layoutAppliesColoursBoldAndReset(@TempDir Path dir) throws Exception {
        BtaFont font = font(dir);
        List<BtaFont.Glyph> glyphs = font.layout("A§1A§rA", -8, 0x020202);
        assertEquals(3, glyphs.size());
        assertEquals(0x020202, glyphs.get(0).rgb());
        assertEquals(0xff0000, glyphs.get(1).rgb());
        assertEquals(0x020202, glyphs.get(2).rgb());
        assertEquals(-8 + 5.5, glyphs.get(1).x()[0], 1e-9);
        List<BtaFont.Glyph> bold = font.layout("§lAA", 0, 0);
        assertEquals(4, bold.size(), "bold glyphs are drawn twice");
        assertEquals(6.5, bold.get(2).x()[0], 1e-9, "bold adds 1 to the advance");
        List<BtaFont.Glyph> hex = font.layout("§<00ff00>A", 0, 0);
        assertEquals(0x00ff00, hex.get(0).rgb());
    }

    @Test
    void outlineFromGlowOrCodeUntilReset(@TempDir Path dir) throws Exception {
        BtaFont font = font(dir);
        List<BtaFont.Glyph> glowing = font.layout("A§rA", 0, 0xffffff, true);
        assertEquals(-1, glowing.get(0).outline().x()[0], 1e-9, "outline is 1 font unit larger");
        assertEquals(null, glowing.get(1).outline(), "§r clears the outline");
        assertEquals(null, font.layout("A", 0, 0).get(0).outline());
        assertEquals(5.5 - 1, font.layout("A§pA", 0, 0).get(1).outline().x()[0], 1e-9);
        assertEquals(3, font.getPages().size(), "the outline and white textures count as font textures");
    }

    @Test
    void italicUnderlineStrikethrough(@TempDir Path dir) throws Exception {
        BtaFont font = font(dir);
        // glyph A: x 0..2.5, y 0..4, so its shader quad is 5 x 8 (+3)
        BtaFont.Glyph italic = font.layout("§oA", 0, 0).get(0);
        assertEquals(1 - 2.0 / 11, italic.shift(0), 1e-9, "top of the glyph leans right");
        assertEquals(1 - 2 * 5.0 / 11, italic.shift(4), 1e-9);
        assertEquals(0, font.layout("A", 0, 0).get(0).shift(0), 1e-9);
        List<BtaFont.Glyph> under = font.layout("§nA", 0, 0x123456);
        assertEquals(2, under.size());
        assertEquals(4, under.get(1).y()[0], 1e-9, "underline starts at the glyph's bottom");
        assertEquals(5, under.get(1).y()[1], 1e-9);
        assertEquals(-1, under.get(1).x()[0], 1e-9);
        assertEquals(7, under.get(1).x()[1], 1e-9, "across the shader quad: x - 1 to x + 5 + 2");
        assertEquals(0x123456, under.get(1).rgb());
        List<BtaFont.Glyph> strike = font.layout("§mA", 0, 0);
        assertEquals(1, strike.get(1).y()[0], 1e-9, "the unit above the glyph's middle (8 / 4 = 2)");
        assertEquals(2, strike.get(1).y()[1], 1e-9);
        assertEquals(1, font.layout("§m§rA", 0, 0).size(), "§r ends it");
    }

    @Test
    void scrambledTextIsFrozen(@TempDir Path dir) throws Exception {
        BtaFont font = font(dir);
        List<BtaFont.Glyph> a = font.layout("§kAA B", 0, 0), b = font.layout("§kAA B", 0, 0);
        assertEquals(3, a.size(), "spaces stay spaces");
        for (int i = 0; i < a.size(); i++) assertEquals(a.get(i).u()[0], b.get(i).u()[0], 1e-9, "same line, same scramble");
        // advances: A rounds 5.5 up to 6, so the second glyph's pen is at 6 (its glyph starts at x0 = 0)
        assertEquals(6, a.get(1).x()[0], 1e-9);
        assertEquals(6 + 6 + 4, a.get(2).x()[0], 1e-9);
    }

    @Test
    void widthAndLayoutAgreeOnWhatACodeIs(@TempDir Path dir) throws Exception {
        BtaFont font = font(dir);
        // a colour code without its closing '>' nearby isn't one: both draw the text (the glyphs that exist)
        String farClose = "A§<123456789012>A";
        assertEquals(font.width(farClose), (int) Math.ceil(layoutWidth(font.layout(farClose, 0, 0))));
        assertEquals(11, font.width("§<ff>AA"), "a short colour code is skipped");
        assertEquals(2, font.layout("§<ff00ff>AA", 0, 0).size());
    }

    private static double layoutWidth(List<BtaFont.Glyph> glyphs) {
        BtaFont.Glyph last = glyphs.get(glyphs.size() - 1);
        return last.x()[0] + 5.5; // the pen of the last 'A' plus its advance (its glyph starts at x0 = 0)
    }

    @Test
    void scrambledTextWithoutDrawableGlyphsKeepsItsCharacters(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("btaFont.json");
        // only a glyph far beyond BTA's 32767 scramble range: nothing to scramble with
        Files.writeString(file, "{\"pages\": [\"bluemap-bta:block/te/font/0\"], \"chatColors\": [\"#000000\"], \"chars\": {" +
                "\"40000\": [5, 0, 2.5, 0, 4, 1, 1.5, 4, 5, 0]}}");
        BtaFont font = new BtaFont();
        font.load(file);
        assertEquals(1, font.layout("§k\u9c40", 0, 0).size());
    }

}
