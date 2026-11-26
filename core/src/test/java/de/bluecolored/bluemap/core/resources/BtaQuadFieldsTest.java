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

import de.bluecolored.bluemap.core.resources.adapter.ResourcesGson;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.model.Quad;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** BlueMap for BTA: raw-face quad fields survive the models' Gson (which maps field names to snake_case). */
class BtaQuadFieldsTest {

    @Test
    void btaQuadFieldsAreRead() {
        Quad quad = ResourcesGson.INSTANCE.fromJson("""
                {"vertices": [[0,0,0,0,0],[0,16,0,0,16],[16,16,0,16,16],[16,0,0,16,0]], "texture": "minecraft:block/stone",
                 "color": "#ff0000", "colorizer": "grass", "climate": [0.5, 0.25], "hideIfOccupied": [1, 0, -2]}
                """, Quad.class);
        assertArrayEquals(new int[] {1, 0, -2}, quad.getHideIfOccupied());
        assertEquals("#ff0000", quad.getColor());
        assertEquals("grass", quad.getColorizer());
        assertArrayEquals(new float[] {0.5f, 0.25f}, quad.getClimate());
    }

}
