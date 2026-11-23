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

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import de.bluecolored.bluemap.core.util.Key;
import de.bluecolored.bluemap.core.world.BlockState;
import lombok.Getter;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The block and dimension tables of one BTA installation, read from the {@code bta-registry.json} that the
 * BlueMap for BTA registry-export module writes (format version 1, see that module's FORMAT.md).
 * BTA saves don't record which numeric id belongs to which block, so chunks can only be decoded with this table.
 */
public class BtaRegistry {

    public static final int FORMAT_VERSION = 1;
    public static final int META_VALUES = 256;

    /** Where the server-side mod writes the file, relative to the server folder (the world folder's parent). */
    private static final Path DEFAULT_LOCATION = Path.of("config", "bluemap-bta", "bta-registry.json");

    private static final Map<Path, CacheEntry> CACHE = new ConcurrentHashMap<>();

    @Getter private final Path source;
    @Getter private final String gameVersion;
    /** Mod id to version, as the server's mod loader reported them (includes "minecraft" = the BTA version). */
    @Getter private final Map<String, String> mods;
    private final BlockInfo[] blocksById;
    private final Map<Key, DimensionInfo> dimensions;

    private final BlockState[][] blockStates;

    private BtaRegistry(Path source, String gameVersion, Map<String, String> mods, BlockInfo[] blocksById, Map<Key, DimensionInfo> dimensions) {
        this.source = source;
        this.gameVersion = gameVersion;
        this.mods = mods;
        this.blocksById = blocksById;
        this.dimensions = dimensions;
        this.blockStates = new BlockState[blocksById.length][];
    }

    /**
     * Returns the block state for a numeric block id and metadata value, as BlueMap sees it:
     * BTA's namespaced block id with a {@code meta} property. Id 0 is air; ids missing from the registry are
     * {@link BlockState#MISSING}.
     */
    public BlockState getBlockState(int id, int meta) {
        if (id == 0) return BlockState.AIR;
        if (id < 0 || id >= blocksById.length) return BlockState.MISSING;

        BlockState[] states = blockStates[id];
        if (states == null) {
            BlockInfo block = blocksById[id];
            if (block == null) return BlockState.MISSING;
            states = new BlockState[META_VALUES];
            blockStates[id] = states;
        }

        BlockState state = states[meta];
        if (state == null) {
            state = new BlockState(blocksById[id].getKey(), Map.of("meta", Integer.toString(meta)));
            states[meta] = state;
        }
        return state;
    }

    public @Nullable BlockInfo getBlock(int id) {
        if (id < 0 || id >= blocksById.length) return null;
        return blocksById[id];
    }

    public Collection<BlockInfo> getBlocks() {
        List<BlockInfo> blocks = new ArrayList<>();
        for (BlockInfo block : blocksById) if (block != null) blocks.add(block);
        return blocks;
    }

    public @Nullable DimensionInfo getDimension(Key dimension) {
        return dimensions.get(dimension);
    }

    public Collection<DimensionInfo> getDimensions() {
        return dimensions.values();
    }

    /**
     * Resolves which registry file a world uses: the explicit path if given, otherwise the location the
     * server-side mod writes to, next to the world folder.
     */
    public static Path resolvePath(Path worldFolder, @Nullable Path explicitPath) {
        if (explicitPath != null) return explicitPath;
        Path serverFolder = worldFolder.toAbsolutePath().normalize().getParent();
        if (serverFolder == null) serverFolder = worldFolder.toAbsolutePath().normalize();
        return serverFolder.resolve(DEFAULT_LOCATION);
    }

    /**
     * Loads the registry file, reusing an already loaded instance while the file is unchanged.
     */
    public static BtaRegistry load(Path file) throws IOException {
        Path key = file.toAbsolutePath().normalize();
        if (!Files.isRegularFile(key)) throw new IOException(
                "BTA registry file not found: " + key + "\n" +
                "It is written by the BlueMap for BTA mod when the BTA server starts. " +
                "Start the server once with the mod installed, or set 'bta-registry' in the map config to its location."
        );

        FileTime modified = Files.getLastModifiedTime(key);
        CacheEntry cached = CACHE.get(key);
        if (cached != null && cached.modified.equals(modified)) return cached.registry;

        BtaRegistry registry;
        try (Reader reader = Files.newBufferedReader(key, StandardCharsets.UTF_8)) {
            registry = parse(key, JsonParser.parseReader(reader).getAsJsonObject());
        } catch (RuntimeException ex) {
            throw new IOException("Failed to parse BTA registry file " + key + ": " + ex, ex);
        }

        CACHE.put(key, new CacheEntry(modified, registry));
        return registry;
    }

    private static BtaRegistry parse(Path source, JsonObject root) throws IOException {
        int format = root.get("format").getAsInt();
        if (format != FORMAT_VERSION)
            throw new IOException("Unsupported BTA registry format " + format + " (expected " + FORMAT_VERSION + ") in " + source);

        String gameVersion = root.getAsJsonObject("game").get("version").getAsString();

        Map<String, String> mods = new LinkedHashMap<>();
        if (root.has("mods")) {
            for (JsonElement element : root.getAsJsonArray("mods")) {
                JsonObject json = element.getAsJsonObject();
                mods.put(json.get("id").getAsString(), json.get("version").getAsString());
            }
        }

        List<BlockInfo> blocks = new ArrayList<>();
        int maxId = 0;
        for (JsonElement element : root.getAsJsonArray("blocks")) {
            JsonObject json = element.getAsJsonObject();
            BlockInfo block = new BlockInfo(
                    json.get("id").getAsInt(),
                    new Key(json.get("key").getAsString()),
                    json.get("solid").getAsBoolean(),
                    json.get("translucent").getAsBoolean(),
                    json.get("lightBlock").getAsInt(),
                    json.get("lightEmission").getAsInt(),
                    parseMapColors(json.getAsJsonObject("mapColor"))
            );
            blocks.add(block);
            maxId = Math.max(maxId, block.getId());
        }
        BlockInfo[] blocksById = new BlockInfo[maxId + 1];
        for (BlockInfo block : blocks) blocksById[block.getId()] = block;

        Map<Key, DimensionInfo> dimensions = new LinkedHashMap<>();
        for (JsonElement element : root.getAsJsonArray("dimensions")) {
            JsonObject json = element.getAsJsonObject();
            JsonObject world = json.has("world") ? json.getAsJsonObject("world") : null;
            if (world == null) continue; // dimension wasn't loaded when the file was written, so its height is unknown
            DimensionInfo dimension = new DimensionInfo(
                    json.get("id").getAsInt(),
                    new Key(Key.MINECRAFT_NAMESPACE, json.get("languageKey").getAsString()),
                    json.get("worldScale").getAsDouble(),
                    world.get("worldType").getAsString(),
                    world.get("minY").getAsInt(),
                    world.get("maxY").getAsInt(),
                    world.get("oceanY").getAsInt(),
                    world.get("hasCeiling").getAsBoolean(),
                    world.get("hasFloor").getAsBoolean()
            );
            dimensions.put(dimension.getKey(), dimension);
        }

        return new BtaRegistry(source, gameVersion, Collections.unmodifiableMap(mods), blocksById, Collections.unmodifiableMap(dimensions));
    }

    /** Returns 256 colours (ARGB, 0 = no colour) indexed by metadata. */
    private static int[] parseMapColors(JsonObject json) {
        int[] colors = new int[META_VALUES];
        Arrays.fill(colors, parseColor(json.get("default")));
        JsonObject byMeta = json.getAsJsonObject("byMeta");
        if (byMeta != null) {
            for (Map.Entry<String, JsonElement> entry : byMeta.entrySet()) {
                int meta = Integer.parseInt(entry.getKey());
                if (meta >= 0 && meta < META_VALUES) colors[meta] = parseColor(entry.getValue());
            }
        }
        return colors;
    }

    private static int parseColor(@Nullable JsonElement element) {
        if (element == null || element.isJsonNull()) return 0;
        return 0xFF000000 | Integer.parseInt(element.getAsString().substring(1), 16);
    }

    @Getter
    public static class BlockInfo {
        private final int id;
        private final Key key;
        private final boolean solid;
        private final boolean translucent;
        private final int lightBlock;
        private final int lightEmission;
        @Getter(lombok.AccessLevel.NONE) private final int[] mapColors;

        private BlockInfo(int id, Key key, boolean solid, boolean translucent, int lightBlock, int lightEmission, int[] mapColors) {
            this.id = id;
            this.key = key;
            this.solid = solid;
            this.translucent = translucent;
            this.lightBlock = lightBlock;
            this.lightEmission = lightEmission;
            this.mapColors = mapColors;
        }

        /** BTA's map colour for this metadata value as ARGB, or 0 if BTA doesn't draw the block on maps. */
        public int getMapColor(int meta) {
            return mapColors[meta & 0xFF];
        }
    }

    @Getter
    public static class DimensionInfo {
        private final int id;
        private final Key key;
        private final double worldScale;
        private final String worldType;
        private final int minY, maxY;
        private final int oceanY;
        private final boolean hasCeiling, hasFloor;

        private DimensionInfo(int id, Key key, double worldScale, String worldType, int minY, int maxY, int oceanY, boolean hasCeiling, boolean hasFloor) {
            this.id = id;
            this.key = key;
            this.worldScale = worldScale;
            this.worldType = worldType;
            this.minY = minY;
            this.maxY = maxY;
            this.oceanY = oceanY;
            this.hasCeiling = hasCeiling;
            this.hasFloor = hasFloor;
        }
    }

    private static class CacheEntry {
        private final FileTime modified;
        private final BtaRegistry registry;

        private CacheEntry(FileTime modified, BtaRegistry registry) {
            this.modified = modified;
            this.registry = registry;
        }
    }

}
