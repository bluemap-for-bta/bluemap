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

import de.bluecolored.bluemap.core.resources.pack.resourcepack.ResourcePack;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.blockstate.Variant;
import de.bluecolored.bluemap.core.util.math.VectorM3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * BlueMap for BTA: variant {@code y} rotations at any angle (signs and statues turn in 22.5 degree steps). The client
 * exporter assumes x' = x cos y - z sin y, z' = x sin y + z cos y around the block centre (clockwise seen from
 * above, as 90 degree steps in Minecraft).
 */
class BtaVariantRotationTest {

    @Test
    void anyAngleTurnsAroundTheBlockCentre() {
        for (float y : new float[] {22.5f, 90f, 157.5f, 270f, 337.5f}) {
            Variant variant = new Variant(ResourcePack.MISSING_BLOCK_MODEL, 0, y, 0);
            double x = 0.9 - 0.5, z = 0.2 - 0.5, r = Math.toRadians(y);
            VectorM3f p = new VectorM3f(0.9f, 0.3f, 0.2f).transform(variant.getTransformMatrix());
            assertEquals(x * Math.cos(r) - z * Math.sin(r) + 0.5, p.x, 1e-5, "x at " + y);
            assertEquals(0.3, p.y, 1e-5, "y at " + y);
            assertEquals(x * Math.sin(r) + z * Math.cos(r) + 0.5, p.z, 1e-5, "z at " + y);
        }
    }

    @Test
    void ninetyDegreesTurnsEastToSouth() {
        Variant variant = new Variant(ResourcePack.MISSING_BLOCK_MODEL, 0, 90, 0);
        VectorM3f east = new VectorM3f(1, 0.5f, 0.5f).transform(variant.getTransformMatrix());
        assertEquals(0.5, east.x, 1e-5);
        assertEquals(1, east.z, 1e-5);
    }

}
