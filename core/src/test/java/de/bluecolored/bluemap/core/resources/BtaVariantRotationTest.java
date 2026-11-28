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
import de.bluecolored.bluemap.core.resources.pack.resourcepack.ResourcePack;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.blockstate.BlockState;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.blockstate.Variant;
import de.bluecolored.bluemap.core.util.Key;
import de.bluecolored.bluemap.core.util.math.VectorM3f;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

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

    @Test
    void rotatedYMatchesTheYField() {
        Variant plain = new Variant(ResourcePack.MISSING_BLOCK_MODEL);
        Variant turned = new Variant(ResourcePack.MISSING_BLOCK_MODEL, 0, 67.5f, 0);
        VectorM3f a = new VectorM3f(0.9f, 0.3f, 0.2f).transform(plain.rotatedY(67.5f).getTransformMatrix());
        VectorM3f b = new VectorM3f(0.9f, 0.3f, 0.2f).transform(turned.getTransformMatrix());
        assertEquals(b.x, a.x, 1e-5);
        assertEquals(b.y, a.y, 1e-5);
        assertEquals(b.z, a.z, 1e-5);
        assertSame(plain.rotatedY(67.5f), plain.rotatedY(67.5f), "cached");
        // after the variant's own rotation: 90 then 90 is 180
        VectorM3f c = new VectorM3f(1, 0.5f, 0.5f).transform(
                new Variant(ResourcePack.MISSING_BLOCK_MODEL, 0, 90, 0).rotatedY(90).getTransformMatrix());
        assertEquals(0, c.x, 1e-5);
        assertEquals(0.5, c.z, 1e-5);
    }

    /** {@code btaYRotation} turns every part by meta; the part index finds the same parts as testing them all. */
    @Test
    void blockstateRotationAndPartIndex() {
        StringBuilder parts = new StringBuilder("{\"when\": {}, \"apply\": {\"model\": \"a:base\"}}"); // empty: always
        for (int i = 0; i < 40; i++) {
            parts.append(", {\"when\": {\"plant\": \"").append(i).append("\"}, \"apply\": {\"model\": \"a:plant").append(i).append("\"}}");
        }
        parts.append(", {\"when\": {\"meta\": \"1\", \"plant\": \"3|7\"}, \"apply\": {\"model\": \"a:extra\"}}");
        BlockState blockState = ResourcesGson.INSTANCE.fromJson(
                "{\"btaYRotation\": {\"90.0\": \"1\"}, \"multipart\": [" + parts + "]}", BlockState.class);
        for (int meta = 0; meta < 2; meta++) {
            for (int plant = 0; plant < 42; plant++) {
                Map<String, String> properties = new HashMap<>();
                properties.put("meta", Integer.toString(meta));
                properties.put("plant", Integer.toString(plant));
                var state = new de.bluecolored.bluemap.core.world.BlockState(Key.parse("a:jar"), properties);
                List<String> got = new ArrayList<>();
                List<Float> eastX = new ArrayList<>();
                blockState.forEach(state, 0, 0, 0, v -> {
                    got.add(v.getModel().getFormatted());
                    eastX.add(new VectorM3f(1, 0.5f, 0.5f).transform(v.getTransformMatrix()).x);
                });
                List<String> expected = new ArrayList<>(List.of("a:base"));
                if (plant < 40) expected.add("a:plant" + plant);
                if (meta == 1 && (plant == 3 || plant == 7)) expected.add("a:extra");
                assertEquals(expected, got, "meta " + meta + " plant " + plant);
                for (float x : eastX) assertEquals(meta == 1 ? 0.5f : 1f, x, 1e-5, "rotation at meta " + meta);
            }
        }
    }

}
