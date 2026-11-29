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

import de.bluecolored.bluemap.core.resources.pack.PackVersion;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.ResourcePack;
import de.bluecolored.bluemap.core.util.Key;
import de.bluecolored.bluemap.core.world.BlockState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** BlueMap for BTA: blocks with a look of their own in retro worlds ({@code <id>.retro} in the pack). */
class BtaRetroStateTest {

    @Test
    void retroWorldsUseTheRetroExport(@TempDir Path root) throws Exception {
        Path blockstates = Files.createDirectories(root.resolve("assets/minecraft/blockstates/block"));
        String variants = "{\"variants\":{\"\":{\"model\":\"minecraft:block/stone\"}}}";
        Files.writeString(blockstates.resolve("leaves_oak.json"), variants);
        Files.writeString(blockstates.resolve("leaves_oak.retro.json"), variants);
        Files.writeString(blockstates.resolve("stone.json"), variants);

        ResourcePack pack = new ResourcePack(new PackVersion(0, 0));
        pack.loadResources(List.of(root));

        BlockState leaves = new BlockState(Key.minecraft("block/leaves_oak"), Map.of("meta", "3"));
        BlockState retro = pack.getBtaRetroState(leaves);
        assertEquals(Key.minecraft("block/leaves_oak.retro"), retro.getId());
        assertEquals(Map.of("meta", "3"), retro.getProperties());
        assertNotNull(pack.getBlockState(retro));

        // blocks without a retro look stay as they are
        BlockState stone = new BlockState(Key.minecraft("block/stone"), Map.of("meta", "0"));
        assertSame(stone, pack.getBtaRetroState(stone));
    }

}
