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

import de.bluecolored.bluemap.core.logger.Logger;
import de.bluecolored.bluenbt.BlueNBT;
import de.bluecolored.bluenbt.NBTName;
import org.jetbrains.annotations.Nullable;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.GZIPInputStream;

/**
 * The chunks BTA generates around the world spawn whenever the server starts: {@link #RADIUS} blocks around the spawn
 * point in {@code level.dat}, in every dimension the server allows (they all use that point). Chunks outside it were
 * generated because someone went there, or because the spawn point moved.
 */
record BtaSpawnArea(int minChunkX, int maxChunkX, int minChunkZ, int maxChunkZ) {

    /** {@code MinecraftServer.initWorld} prepares the chunks from 196 blocks before to 196 blocks after the spawn. */
    static final int RADIUS = 196;
    private static final int REGION_CHUNKS = 32;
    private static final BlueNBT BLUE_NBT = new BlueNBT();

    static BtaSpawnArea around(int spawnX, int spawnZ) {
        return new BtaSpawnArea((spawnX - RADIUS) >> 4, (spawnX + RADIUS) >> 4, (spawnZ - RADIUS) >> 4, (spawnZ + RADIUS) >> 4);
    }

    /** The spawn area of the world, from its {@code level.dat}; null if the file can't be read. */
    static @Nullable BtaSpawnArea of(Path worldFolder) {
        Path file = worldFolder.resolve("level.dat");
        try (InputStream in = new GZIPInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
            LevelFile level = BLUE_NBT.read(in, LevelFile.class);
            if (level == null || level.data == null) throw new IOException("no Data compound");
            return around(level.data.spawnX, level.data.spawnZ);
        } catch (IOException | RuntimeException ex) { // e.g. read while BTA rewrites it: the caller tries again later
            Logger.global.logDebug("Failed to read the spawn point from " + file + ": " + ex);
            return null;
        }
    }

    boolean contains(int chunkX, int chunkZ) {
        return chunkX >= minChunkX && chunkX <= maxChunkX && chunkZ >= minChunkZ && chunkZ <= maxChunkZ;
    }

    /** True if every chunk of the region is in the area. */
    boolean containsRegion(int regionX, int regionZ) {
        int chunkX = regionX * REGION_CHUNKS, chunkZ = regionZ * REGION_CHUNKS;
        return contains(chunkX, chunkZ) && contains(chunkX + REGION_CHUNKS - 1, chunkZ + REGION_CHUNKS - 1);
    }

    @SuppressWarnings("unused")
    private static class LevelFile {
        @NBTName("Data") private @Nullable LevelData data;
    }

    @SuppressWarnings("unused")
    private static class LevelData {
        @NBTName("SpawnX") private int spawnX;
        @NBTName("SpawnZ") private int spawnZ;
    }

}
