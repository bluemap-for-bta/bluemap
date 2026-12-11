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
package de.bluecolored.bluemap.core.map.hires.block.color;

import de.bluecolored.bluemap.core.resources.pack.PackVersion;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.ResourcePack;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.texture.ColorMap;
import de.bluecolored.bluemap.core.util.Key;
import de.bluecolored.bluemap.core.util.math.Color;
import de.bluecolored.bluemap.core.world.bta.BtaColorContext;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Colour map choice by season, world type and dimension, as BTA's Colorizer. */
public class BtaColorizerCalculatorTest {

    private static ColorMap uniform(int rgb) {
        int[] map = new int[65536];
        Arrays.fill(map, rgb);
        return new ColorMap(map);
    }

    private static int rgb(ColorMap map) {
        Color c = map.getColor(0.5, 0.5, new Color(), new Color());
        return Math.round(c.r * 255) << 16 | Math.round(c.g * 255) << 8 | Math.round(c.b * 255);
    }

    @Test
    public void picksSeasonThenWorldTypeThenDimensionThenDefault() {
        ResourcePack pack = new ResourcePack(new PackVersion(0, 0));
        pack.getColormaps().put(Key.minecraft("colormap/grass/default"), uniform(0x000001));
        pack.getColormaps().put(Key.minecraft("colormap/grass/nether"), uniform(0x000002));
        pack.getColormaps().put(Key.minecraft("colormap/grass/winter"), uniform(0x000003));
        pack.getColormaps().put(Key.minecraft("colormap/grass/overworld_summer"), uniform(0x000004));
        BtaColorizerCalculator grass = new BtaColorizerCalculator(pack, "grass", null);

        assertEquals(4, rgb(grass.colorMap(new BtaColorContext("overworld_summer", null, "overworld", false))));
        assertEquals(1, rgb(grass.colorMap(new BtaColorContext("overworld_fall", null, "overworld", false))));
        assertEquals(3, rgb(grass.colorMap(new BtaColorContext("overworld_winter", "winter", "overworld", false))));
        assertEquals(2, rgb(grass.colorMap(BtaColorContext.of(Key.minecraft("nether")))));
        assertNull(new BtaColorizerCalculator(pack, "oak", null).colorMap(BtaColorContext.of(Key.minecraft("overworld"))));
    }

    @Test
    public void colorMapFilesAndId() {
        BtaColorContext season = new BtaColorContext("overworld_spring", "hell", "overworld", true);
        assertEquals(List.of("overworld_spring", "hell", "overworld", "default"), season.colorMapFiles());
        assertEquals("overworld_spring/hell/overworld/retro", season.fingerprint());
        assertEquals(List.of("drift", "default"), BtaColorContext.of(Key.minecraft("drift")).colorMapFiles());
    }

}
