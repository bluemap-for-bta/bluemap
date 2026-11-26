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

import static org.junit.jupiter.api.Assertions.*;

/** BlueMap for BTA: fluid groups in blockProperties.json and fluid levels from block metadata. */
public class BtaFluidPropertiesTest {

    @Test
    public void parsesFluidGroup(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("blockProperties.json");
        Files.writeString(file, "{\"minecraft:block/fluid_water_still\": {\"fluid\": \"minecraft:block/fluid_water_flowing\"}}");
        BlockPropertiesConfig config = new BlockPropertiesConfig();
        config.load(file);

        BlockState still = new BlockState(Key.parse("minecraft:block/fluid_water_still"), Map.of("meta", "0"));
        assertEquals("minecraft:block/fluid_water_flowing", config.getBlockProperties(still).getFluid());
        BlockState stone = new BlockState(Key.parse("minecraft:block/stone"), Map.of("meta", "0"));
        assertNull(config.getBlockProperties(stone).getFluid());
    }

    @Test
    public void liquidLevelFallsBackToMeta() {
        assertEquals(3, new BlockState(Key.parse("minecraft:block/fluid_water_flowing"), Map.of("meta", "3")).getLiquidLevel());
        assertEquals(15, new BlockState(Key.parse("minecraft:block/fluid_water_flowing"), Map.of("meta", "40")).getLiquidLevel());
        assertEquals(5, new BlockState(Key.parse("minecraft:water"), Map.of("level", "5")).getLiquidLevel());
    }

}
