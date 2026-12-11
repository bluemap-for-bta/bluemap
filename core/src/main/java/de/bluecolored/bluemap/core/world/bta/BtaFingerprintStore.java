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

import com.github.benmanes.caffeine.cache.LoadingCache;
import de.bluecolored.bluemap.core.logger.Logger;
import de.bluecolored.bluemap.core.util.Caches;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;

/**
 * The render fingerprints of a world's chunks ({@link BtaRenderFingerprintRegion}), per region: for each of its 1024
 * chunks the save timestamp it was computed for and the fingerprint. Kept in memory for recently listed regions and in
 * small files ({@code <data>/bta-fingerprints/<world>/r.<x>.<z>.bin}, 8 KB each), so after a restart only chunks BTA
 * saved again since have to be read; without the files every chunk of the world would be read and parsed on the first
 * full update after each start.
 */
final class BtaFingerprintStore {

    private static final int CHUNKS = 1024;
    private static volatile @Nullable Path root;

    private final @Nullable Path folder;
    private final LoadingCache<Long, long[]> regions;

    /** Where the stores keep their files ({@code <data>/bta-fingerprints}); null keeps them in memory only. */
    static void setRoot(@Nullable Path root) {
        BtaFingerprintStore.root = root;
    }

    BtaFingerprintStore(String worldId) {
        Path root = BtaFingerprintStore.root;
        this.folder = root == null ? null : root.resolve(hash(worldId));
        this.regions = Caches.with()
                .maximumSize(256) // 2 MB
                .expireAfterAccess(10, TimeUnit.MINUTES)
                .build(this::read);
    }

    /** The region's entries (index (z & 31) * 32 + (x & 31): timestamp << 32 | fingerprint, 0 for none); callers synchronize on it. */
    long[] region(int regionX, int regionZ) {
        return regions.get(key(regionX, regionZ));
    }

    /**
     * Writes the region's entries to its file (atomically; failures are only logged). Entries that were evicted from the
     * cache meanwhile are not written: a newer array may have been loaded and saved since, and the stale one would
     * overwrite it (the chunks it lacks are just read again).
     */
    synchronized void save(int regionX, int regionZ, long[] entries) {
        if (folder == null || regions.getIfPresent(key(regionX, regionZ)) != entries) return;
        Path file = file(regionX, regionZ);
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        ByteBuffer buffer = ByteBuffer.allocate(CHUNKS * 8).order(ByteOrder.LITTLE_ENDIAN);
        synchronized (entries) {
            for (long entry : entries) buffer.putLong(entry);
        }
        try {
            Files.createDirectories(folder);
            Files.write(tmp, buffer.array());
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException ex) {
            Logger.global.noFloodWarning("bta-fingerprint-save", "Failed to save chunk fingerprints to " + file + ": " + ex);
        }
    }

    static int index(int chunkX, int chunkZ) {
        return (chunkZ & 31) * 32 + (chunkX & 31);
    }

    private long[] read(Long key) {
        long[] entries = new long[CHUNKS];
        if (folder == null) return entries;
        Path file = file((int) (key >> 32), key.intValue());
        try {
            if (!Files.exists(file)) return entries;
            byte[] bytes = Files.readAllBytes(file);
            if (bytes.length != CHUNKS * 8) return entries; // damaged: start over, the chunks are just read again
            ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
            for (int i = 0; i < CHUNKS; i++) entries[i] = buffer.getLong();
        } catch (IOException ex) {
            Logger.global.noFloodWarning("bta-fingerprint-read", "Failed to read chunk fingerprints from " + file + ": " + ex);
        }
        return entries;
    }

    private Path file(int regionX, int regionZ) {
        return folder.resolve("r." + regionX + "." + regionZ + ".bin");
    }

    private static long key(int regionX, int regionZ) {
        return (long) regionX << 32 | (regionZ & 0xFFFFFFFFL);
    }

    private static String hash(String worldId) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(worldId.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 8);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

}
