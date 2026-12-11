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

import de.bluecolored.bluemap.core.storage.compression.Compression;
import de.bluecolored.bluemap.core.world.Chunk;
import de.bluecolored.bluemap.core.world.bta.nbt.BtaCompound;
import de.bluecolored.bluemap.core.world.bta.nbt.BtaNbtReader;
import de.bluecolored.bluemap.core.world.mca.ChunkLoader;
import lombok.RequiredArgsConstructor;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Loads chunks of BTA's chunk format. Only chunk version 3 exists in the BTA versions this supports.
 */
@RequiredArgsConstructor
public class BtaChunkLoader implements ChunkLoader<Chunk> {

    private static final int SUPPORTED_CHUNK_VERSION = 3;

    private final BtaRegistry registry;
    private final BtaDimensionType dimensionType;
    /** Whether loaded chunks carry their {@link BtaChunk#getRenderFingerprint() render fingerprint}. */
    private final boolean withRenderFingerprint;

    @Override
    public Chunk load(byte[] data, int offset, int length, Compression compression) throws IOException {
        BtaCompound root;
        try (InputStream in = compression.decompress(new ByteArrayInputStream(data, offset, length))) {
            root = BtaNbtReader.read(in);
        }

        BtaCompound level = root.getCompound("Level");
        if (level == null) throw new IOException("BTA chunk has no 'Level' compound");

        int version = level.getInt("Version", -1);
        if (version != SUPPORTED_CHUNK_VERSION)
            throw new IOException("Unsupported BTA chunk version " + version + " (expected " + SUPPORTED_CHUNK_VERSION + ")");

        return new BtaChunk(registry, dimensionType, level, withRenderFingerprint);
    }

    @Override
    public Chunk emptyChunk() {
        return Chunk.EMPTY_CHUNK;
    }

    @Override
    public Chunk erroredChunk() {
        return Chunk.ERRORED_CHUNK;
    }

}
