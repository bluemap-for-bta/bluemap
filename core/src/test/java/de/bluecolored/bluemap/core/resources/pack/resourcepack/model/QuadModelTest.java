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
package de.bluecolored.bluemap.core.resources.pack.resourcepack.model;

import de.bluecolored.bluemap.core.resources.adapter.ResourcesGson;
import de.bluecolored.bluemap.core.resources.pack.ResourcePool;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.texture.Texture;
import de.bluecolored.bluemap.core.util.Direction;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** BlueMap for BTA: the raw-face ("quads") model type. */
public class QuadModelTest {

    private static Model parse(String json) {
        Model model = ResourcesGson.INSTANCE.fromJson(json, Model.class);
        model.optimize(new ResourcePool<Texture>());
        return model;
    }

    @Test
    public void parsesQuadAndComputesFacing() {
        Model model = parse("""
                {"textures": {"0": "minecraft:block/stone"},
                 "quads": [{"vertices": [[0,16,16,0,16],[16,16,16,16,16],[16,16,0,16,0],[0,16,0,0,0]],
                            "texture": "#0", "cullface": "up", "tintindex": 0, "light": 7}]}
                """);
        Quad quad = model.getQuads()[0];
        assertTrue(quad.isValid());
        assertEquals(Direction.UP, quad.getFacing());
        assertEquals(1f, quad.getNy(), 1e-6);
        assertEquals(Direction.UP, quad.getCullface());
        assertEquals(0, quad.getTintindex());
        assertEquals(7, quad.getLight());
        assertTrue(quad.coversFullSide(Direction.UP));
        assertFalse(quad.coversFullSide(Direction.DOWN));
    }

    @Test
    public void partialAndTiltedQuadsDontCoverASide() {
        Model model = parse("""
                {"quads": [
                  {"vertices": [[0,16,8,0,8],[16,16,8,16,8],[16,16,0,16,0],[0,16,0,0,0]]},
                  {"vertices": [[0,0,0,0,16],[16,16,0,16,16],[16,16,16,16,0],[0,0,16,0,0]]}
                ]}
                """);
        assertFalse(model.getQuads()[0].coversFullSide(Direction.UP));
        for (Direction dir : Direction.values()) assertFalse(model.getQuads()[1].coversFullSide(dir));
    }

    @Test
    public void invalidQuadIsSkipped() {
        Model model = parse("{\"quads\": [{\"vertices\": [[0,0,0,0,0],[1,1,1,1,1]]}]}");
        assertFalse(model.getQuads()[0].isValid());
    }

    @Test
    public void childInheritsParentQuads() {
        Model parent = parse("{\"quads\": [{\"vertices\": [[0,16,16,0,16],[16,16,16,16,16],[16,16,0,16,0],[0,16,0,0,0]]}]}");
        ResourcePool<Model> models = new ResourcePool<>();
        models.put(de.bluecolored.bluemap.core.util.Key.parse("test:block/parent"), parent);
        Model child = ResourcesGson.INSTANCE.fromJson("{\"parent\": \"test:block/parent\"}", Model.class);
        child.applyParent(models);
        assertNotNull(child.getQuads());
        assertEquals(1, child.getQuads().length);
        assertNotSame(parent.getQuads()[0], child.getQuads()[0]);
    }

}
