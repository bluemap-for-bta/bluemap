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
package de.bluecolored.bluemap.core.world.bta;

import com.github.benmanes.caffeine.cache.Cache;
import de.bluecolored.bluemap.core.world.Chunk;
import de.bluecolored.bluemap.core.world.ChunkConsumer;
import de.bluecolored.bluemap.core.world.Region;

import java.io.IOException;

/**
 * Wraps a BTA region so that listing its chunks reports a {@link BtaRenderFingerprint} instead of the save
 * timestamp. Region update tasks compare these values with the ones stored at the last render, so a chunk BTA
 * re-saved without visible changes no longer triggers a re-render.
 * <p>
 * The fingerprint is only recomputed (by reading the chunk) when the chunk's timestamp changed; otherwise it comes
 * from the world's cache. Loading chunks for rendering is passed through unchanged.
 */
class BtaRenderFingerprintRegion implements Region<Chunk> {

    private final Region<Chunk> delegate;

    /** chunk position -> (save timestamp << 32 | fingerprint) */
    private final Cache<Long, Long> fingerprintCache;

    BtaRenderFingerprintRegion(Region<Chunk> delegate, Cache<Long, Long> fingerprintCache) {
        this.delegate = delegate;
        this.fingerprintCache = fingerprintCache;
    }

    @Override
    public Chunk loadChunk(int chunkX, int chunkZ) throws IOException {
        return delegate.loadChunk(chunkX, chunkZ);
    }

    @Override
    public void iterateAllChunks(ChunkConsumer<Chunk> consumer) throws IOException {
        if (!(consumer instanceof ChunkConsumer.ListOnly<Chunk> listOnly)) {
            delegate.iterateAllChunks(consumer);
            return;
        }

        IOException[] failure = new IOException[1];
        delegate.iterateAllChunks((ChunkConsumer.ListOnly<Chunk>) (x, z, timestamp) -> {
            if (failure[0] != null) return;
            try {
                listOnly.accept(x, z, fingerprint(x, z, timestamp));
            } catch (IOException ex) {
                failure[0] = ex;
            }
        });
        if (failure[0] != null) throw failure[0];
    }

    private int fingerprint(int x, int z, int timestamp) throws IOException {
        long key = (long) x << 32 | (z & 0xFFFFFFFFL);
        Long cached = fingerprintCache.getIfPresent(key);
        if (cached != null && (int) (cached >>> 32) == timestamp) return cached.intValue();

        // unreadable or empty: fall back to the timestamp, so a later successful read still counts as a change. A read
        // can also fail while the server is writing the region file (a half-written chunk); then the chunk counts as
        // changed instead of failing the whole region's update
        Chunk chunk;
        try {
            chunk = delegate.loadChunk(x, z);
        } catch (IOException ex) {
            return timestamp;
        }
        if (!(chunk instanceof BtaChunk btaChunk)) return timestamp;

        int fingerprint = btaChunk.getRenderFingerprint();
        fingerprintCache.put(key, (long) timestamp << 32 | (fingerprint & 0xFFFFFFFFL));
        return fingerprint;
    }

    @Override
    public long fingerprint() throws IOException {
        return delegate.fingerprint();
    }

    @Override
    public Chunk emptyChunk() {
        return delegate.emptyChunk();
    }

    @Override
    public boolean exists() {
        return delegate.exists();
    }

}
