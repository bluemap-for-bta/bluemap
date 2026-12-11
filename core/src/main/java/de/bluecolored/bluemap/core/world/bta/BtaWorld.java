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

import com.flowpowered.math.vector.Vector2i;
import de.bluecolored.bluemap.core.logger.Logger;
import de.bluecolored.bluemap.core.resources.pack.datapack.DataPack;
import de.bluecolored.bluemap.core.util.Grid;
import de.bluecolored.bluemap.core.util.Key;
import de.bluecolored.bluemap.core.util.WatchService;
import de.bluecolored.bluemap.core.world.*;
import de.bluecolored.bluemap.core.world.block.Block;
import de.bluecolored.bluemap.core.world.block.BlockAccess;
import de.bluecolored.bluemap.core.world.block.ExtendedBlock;
import de.bluecolored.bluemap.core.world.mca.ChunkGrid;
import de.bluecolored.bluemap.core.world.mca.region.RegionType;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.ToString;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Collection;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * One dimension of a BTA world. Dimensions live in {@code <world>/dimensions/<numeric id>/region} as McRegion
 * ({@code .mcr}) files; the numeric id and height come from the {@link BtaRegistry}.
 */
@Getter
@ToString
public class BtaWorld implements World {

    public static final Key DIMENSION_OVERWORLD = new Key(Key.MINECRAFT_NAMESPACE, "overworld");
    public static final Key DIMENSION_NETHER = new Key(Key.MINECRAFT_NAMESPACE, "nether");
    public static final Key DIMENSION_DRIFT = new Key(Key.MINECRAFT_NAMESPACE, "drift");

    private final String id;
    private final Path worldFolder;
    private final Key dimension;
    private final BtaRegistry registry;
    private final BtaDimensionType dimensionType;
    private final Path dimensionFolder;

    @ToString.Exclude
    private final ChunkGrid<Chunk> chunkGrid;

    /** Which colour maps the BTA colours use (set by the server from the live world); see {@link BtaColorContext}. */
    private volatile BtaColorContext colorContext;

    // render fingerprints of chunks, see BtaRenderFingerprintRegion
    @Getter(AccessLevel.NONE)
    private final BtaFingerprintStore fingerprintStore;
    // the only loader that computes them: they are read nowhere else, and the grid's chunks are cached
    @Getter(AccessLevel.NONE)
    private final BtaChunkLoader fingerprintLoader;

    private BtaWorld(Path worldFolder, Key dimension, BtaRegistry registry, BtaRegistry.DimensionInfo dimensionInfo) {
        this.id = World.id(worldFolder, dimension);
        this.worldFolder = worldFolder;
        this.dimension = dimension;
        this.registry = registry;
        this.dimensionType = new BtaDimensionType(dimensionInfo);
        this.dimensionFolder = worldFolder.resolve("dimensions").resolve(Integer.toString(dimensionInfo.getId()));
        this.chunkGrid = new ChunkGrid<>(new BtaChunkLoader(registry, dimensionType, false), dimensionFolder.resolve("region"));
        this.fingerprintLoader = new BtaChunkLoader(registry, dimensionType, true);
        this.colorContext = BtaColorContext.of(dimension);
        this.fingerprintStore = new BtaFingerprintStore(id);
    }

    /** Where chunk fingerprints are kept between restarts ({@code <data>/bta-fingerprints}); null: memory only. */
    public static void setFingerprintFolder(@Nullable Path folder) {
        BtaFingerprintStore.setRoot(folder);
    }

    /**
     * The BTA world a block is in, or null (other worlds). Looks through wrappers such as the block neighborhood
     * the renderers work with.
     */
    public static @Nullable BtaWorld of(BlockAccess block) {
        while (block instanceof ExtendedBlock extended) block = extended.getBlockAccess();
        return block instanceof Block b && b.getWorld() instanceof BtaWorld world ? world : null;
    }

    public void setColorContext(BtaColorContext colorContext) {
        this.colorContext = colorContext;
    }

    @Override
    public Grid getChunkGrid() {
        return chunkGrid.getChunkGrid();
    }

    @Override
    public Grid getRegionGrid() {
        return chunkGrid.getRegionGrid();
    }

    @Override
    public Chunk getChunkAtBlock(int x, int z) {
        return getChunk(x >> 4, z >> 4);
    }

    @Override
    public Chunk getChunk(int x, int z) {
        return chunkGrid.getChunk(x, z);
    }

    @Override
    public Region<Chunk> getRegion(int x, int z) {
        Region<Chunk> fingerprintSource = RegionType.loadRegion(fingerprintLoader, dimensionFolder.resolve("region"), x, z);
        return new BtaRenderFingerprintRegion(chunkGrid.getRegion(x, z), fingerprintSource, fingerprintStore, x, z,
                () -> colorContext.fingerprint().hashCode());
    }

    @Override
    public Collection<Vector2i> listRegions() {
        return chunkGrid.listRegions();
    }

    /**
     * True if the dimension has saved chunks outside the area BTA generates around the world spawn at every start (see
     * {@link BtaSpawnArea}): someone has been there. Reads only region file names and headers, and only of the regions
     * not entirely inside the spawn area. False while {@code level.dat} can't be read.
     */
    public boolean hasChunksOutsideSpawnArea() {
        Collection<Vector2i> regions = chunkGrid.listRegions();
        if (regions.isEmpty()) return false;
        BtaSpawnArea spawnArea = BtaSpawnArea.of(worldFolder);
        if (spawnArea == null) return false;
        for (Vector2i region : regions) {
            if (spawnArea.containsRegion(region.getX(), region.getY())) continue;
            boolean[] found = {false};
            try {
                chunkGrid.getRegion(region.getX(), region.getY()).iterateAllChunks((ChunkConsumer.ListOnly<Chunk>)
                        (chunkX, chunkZ, lastModified) -> found[0] |= !spawnArea.contains(chunkX, chunkZ));
            } catch (IOException ex) {
                Logger.global.logDebug("Failed to list the chunks of region " + region + " in " + dimensionFolder + ": " + ex);
            }
            if (found[0]) return true;
        }
        return false;
    }

    @Override
    public WatchService<Vector2i> createRegionWatchService() throws IOException {
        return chunkGrid.createRegionWatchService();
    }

    @Override
    public void preloadRegionChunks(int x, int z, Predicate<Vector2i> chunkFilter) {
        chunkGrid.preloadRegionChunks(x, z, chunkFilter);
    }

    @Override
    public void invalidateChunkCache() {
        chunkGrid.invalidateChunkCache();
    }

    @Override
    public void invalidateChunkCache(int x, int z) {
        chunkGrid.invalidateChunkCache(x, z);
    }

    @Override
    public void iterateEntities(int minX, int minZ, int maxX, int maxZ, Consumer<Entity> entityConsumer) {
        // BTA entities live in chunk NBT; not loaded yet (the entity render pass is disabled). Chunk fingerprints
        // ignore them for that reason, see BtaRenderFingerprint.IGNORED_KEYS.
    }

    /**
     * {@link de.bluecolored.bluemap.core.world.WorldLoader} entry point: uses the registry file in its default
     * location next to the world folder ({@code dimensionType} and {@code dataPack} are unused: BTA's registry file
     * describes its dimensions).
     */
    public static BtaWorld load(Path worldFolder, Key dimension, @Nullable Key dimensionType, DataPack dataPack) throws IOException {
        return load(worldFolder, dimension, null);
    }

    public static BtaWorld load(Path worldFolder, Key dimension, @Nullable Path registryFile) throws IOException {
        BtaRegistry registry = BtaRegistry.load(BtaRegistry.resolvePath(worldFolder, registryFile));
        BtaRegistry.DimensionInfo dimensionInfo = registry.getDimension(dimension);
        if (dimensionInfo == null) throw new IOException(
                "Unknown BTA dimension '" + dimension.getFormatted() + "'. Dimensions in " + registry.getSource() + ": " +
                registry.getDimensions().stream()
                        .map(info -> info.getKey().getFormatted())
                        .collect(Collectors.joining(", "))
        );
        return new BtaWorld(worldFolder, dimension, registry, dimensionInfo);
    }

}
