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
package de.bluecolored.bluemap.core.world.bta;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/** The area BTA generates around the world spawn in every dimension (the "explored" map listing). */
public class BtaSpawnAreaTest {

    @Test
    public void areaMatchesWhatBtaGenerates() {
        // test world: spawn -29, -50; BTA saved exactly chunks x -15..9, z -16..8 in each unvisited dimension
        BtaSpawnArea area = BtaSpawnArea.around(-29, -50);
        assertTrue(area.contains(-15, -16));
        assertTrue(area.contains(9, 8));
        assertFalse(area.contains(-16, 0));
        assertFalse(area.contains(0, -17));
        assertFalse(area.contains(11, 0));
        assertFalse(area.contains(0, 10));
    }

    @Test
    public void regionIsInsideOnlyIfAllItsChunksAre() {
        BtaSpawnArea area = new BtaSpawnArea(-40, 40, -40, 40);
        assertTrue(area.containsRegion(0, 0)); // chunks 0..31
        assertTrue(area.containsRegion(-1, -1)); // chunks -32..-1
        assertFalse(area.containsRegion(1, 0)); // chunks 32..63
        assertFalse(BtaSpawnArea.around(0, 0).containsRegion(0, 0));
    }

    @Test
    public void spawnIsReadFromLevelDat(@TempDir Path world) throws IOException {
        try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(Files.newOutputStream(world.resolve("level.dat"))))) {
            out.writeByte(10); out.writeUTF(""); // root compound
            out.writeByte(10); out.writeUTF("Data");
            out.writeByte(8); out.writeUTF("LevelName"); out.writeUTF("world");
            out.writeByte(3); out.writeUTF("SpawnX"); out.writeInt(-29);
            out.writeByte(3); out.writeUTF("SpawnY"); out.writeInt(129);
            out.writeByte(3); out.writeUTF("SpawnZ"); out.writeInt(-50);
            out.writeByte(0); // end Data
            out.writeByte(0); // end root
        }
        assertEquals(BtaSpawnArea.around(-29, -50), BtaSpawnArea.of(world));
    }

    @Test
    public void unreadableLevelDatGivesNull(@TempDir Path world) throws IOException {
        assertNull(BtaSpawnArea.of(world));
        Files.write(world.resolve("level.dat"), new byte[0]);
        assertNull(BtaSpawnArea.of(world));
    }

}
