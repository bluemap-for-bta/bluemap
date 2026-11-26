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

import de.bluecolored.bluemap.core.util.Key;
import de.bluecolored.bluemap.core.world.BlockState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** BlueMap for BTA: partial corner shading (occlusionStrength in blockProperties.json). */
public class BtaOcclusionStrengthTest {

    @Test
    public void strengthFromConfigOrOccluding(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("blockProperties.json");
        Files.writeString(file, "{\"minecraft:block/leaves_oak\": {\"occluding\": true, \"occlusionStrength\": 0.8}," +
                "\"minecraft:block/stone\": {\"occluding\": true}, \"minecraft:block/glass\": {\"occluding\": false}}");
        BlockPropertiesConfig config = new BlockPropertiesConfig();
        config.load(file);
        assertEquals(0.8f, strength(config, "minecraft:block/leaves_oak"), 1e-6);
        assertEquals(1f, strength(config, "minecraft:block/stone"), 1e-6);
        assertEquals(0f, strength(config, "minecraft:block/glass"), 1e-6);
    }

    private static float strength(BlockPropertiesConfig config, String id) {
        return config.getBlockProperties(new BlockState(Key.parse(id), Map.of("meta", "0"))).getOcclusionStrength();
    }

}
