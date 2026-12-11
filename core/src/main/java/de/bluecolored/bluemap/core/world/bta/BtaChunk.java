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

import de.bluecolored.bluemap.core.world.BlockState;
import de.bluecolored.bluemap.core.world.Chunk;
import de.bluecolored.bluemap.core.world.LightData;
import de.bluecolored.bluemap.core.world.bta.nbt.BtaCompound;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

/**
 * A chunk in BTA's format (chunk version 3): 16x16 columns split into 16-block-tall sections, each storing
 * 16-bit block ids, one metadata byte per block and sky/block light nibbles, all indexed {@code y*256 + z*16 + x}.
 * BTA leaves out arrays that are all zero (light included), so a missing array means zero, as in BTA's own reader.
 */
public class BtaChunk implements Chunk {

    private static final int SECTION_SIZE = 16 * 16 * 16;

    private final BtaRegistry registry;
    private final BtaDimensionType dimensionType;
    private final boolean hasBlocks;
    private final @Nullable Section[] sections; // index = section y - minSectionY
    private final int minSectionY;
    private final int renderFingerprint;
    // Climate per column (index x * 16 + z, as BTA), null if missing
    private final double @Nullable [] temperature, humidity;
    // Saved tile entity data by position (see BtaBlockEntityRules), null if none
    private final @Nullable Map<Long, BtaCompound> tileEntities;

    BtaChunk(BtaRegistry registry, BtaDimensionType dimensionType, BtaCompound level, boolean withRenderFingerprint) {
        this.registry = registry;
        this.dimensionType = dimensionType;

        this.minSectionY = dimensionType.getMinY() >> 4;
        int maxSectionY = (dimensionType.getMinY() + dimensionType.getHeight() - 1) >> 4;
        this.sections = new Section[maxSectionY - minSectionY + 1];

        boolean anyBlocks = false;
        for (BtaCompound sectionTag : level.getCompoundList("Sections")) {
            int index = sectionTag.getInt("yPos", Integer.MIN_VALUE) - minSectionY;
            if (index < 0 || index >= sections.length) continue;
            Section section = Section.of(
                    arrayOrNull(sectionTag.getShortArray("Blocks")),
                    arrayOrNull(sectionTag.getByteArray("Data"), SECTION_SIZE),
                    arrayOrNull(sectionTag.getByteArray("SkyLight"), SECTION_SIZE / 2),
                    arrayOrNull(sectionTag.getByteArray("BlockLight"), SECTION_SIZE / 2)
            );
            anyBlocks |= section.hasBlocks();
            sections[index] = section;
        }
        this.hasBlocks = anyBlocks;
        this.renderFingerprint = withRenderFingerprint ? BtaRenderFingerprint.compute(level) : 0;
        this.temperature = climateOrNull(level.getDoubleArray("TemperatureMap"));
        this.humidity = climateOrNull(level.getDoubleArray("HumidityMap"));
        Map<Long, BtaCompound> tileEntities = null;
        for (BtaCompound te : level.getCompoundList("TileEntities")) {
            if (!te.contains("x") || !te.contains("y") || !te.contains("z")) continue;
            if (tileEntities == null) tileEntities = new HashMap<>();
            tileEntities.put(position(te.getInt("x", 0), te.getInt("y", 0), te.getInt("z", 0)), te);
        }
        this.tileEntities = tileEntities;
    }

    private static long position(int x, int y, int z) {
        return ((long) x & 0x3FFFFFF) << 38 | ((long) z & 0x3FFFFFF) << 12 | ((long) y & 0xFFF);
    }

    @Override
    public @Nullable BtaCompound getBtaBlockEntity(int x, int y, int z) {
        return tileEntities == null ? null : tileEntities.get(position(x, y, z));
    }

    private static double @Nullable [] climateOrNull(double @Nullable [] values) {
        return values != null && values.length == 256 ? values : null;
    }

    /** The column's temperature (0-1) as BTA saved it; 0.5 if the chunk has none. */
    public double getTemperature(int x, int z) {
        return climate(temperature, x, z);
    }

    /** The column's humidity (0-1) as BTA saved it; 0.5 if the chunk has none. */
    public double getHumidity(int x, int z) {
        return climate(humidity, x, z);
    }

    private static double climate(double @Nullable [] values, int x, int z) {
        if (values == null) return 0.5;
        double value = values[(x & 0xF) * 16 + (z & 0xF)];
        return Double.isFinite(value) ? value : 0.5; // BTA fills them in lazily (unset: -infinity)
    }

    /**
     * See {@link BtaRenderFingerprint}. Hashing every array of the chunk is costly and only the fingerprint listing
     * needs it, so it is only computed for chunks loaded with {@code withRenderFingerprint} (0 otherwise).
     */
    public int getRenderFingerprint() {
        return renderFingerprint;
    }

    /**
     * Every saved chunk with blocks counts as generated, even if BTA hasn't populated (decorated) it yet:
     * its terrain is complete, and BTA can leave unpopulated chunks inside explored areas, so skipping them
     * would leave holes in the map.
     */
    @Override
    public boolean isGenerated() {
        return hasBlocks;
    }

    /**
     * Always true: a missing light array is BTA's encoding of "all zero" (e.g. no sky light anywhere in the nether),
     * not missing data.
     */
    @Override
    public boolean hasLightData() {
        return true;
    }

    @Override
    public BlockState getBlockState(int x, int y, int z) {
        Section section = getSection(y);
        if (section == null || !section.hasBlocks()) return BlockState.AIR;
        int packed = section.packedBlock(index(x, y, z));
        return registry.getBlockState(packed >>> 8, packed & 0xFF);
    }

    @Override
    public LightData getLightData(int x, int y, int z, LightData target) {
        Section section = getSection(y);
        // outside the saved sections (BTA normally saves all of them) only open sky is plausible
        if (section == null) return target.set(dimensionType.hasSkylight() ? 15 : 0, 0);
        int index = index(x, y, z);
        int skyLight = section.skyLight == null ? section.skyLightAll : nibble(section.skyLight, index);
        int blockLight = section.blockLight == null ? section.blockLightAll : nibble(section.blockLight, index);
        return target.set(skyLight, blockLight);
    }

    @Override
    public int getMinY(int x, int z) {
        return dimensionType.getMinY();
    }

    @Override
    public int getMaxY(int x, int z) {
        return dimensionType.getMinY() + dimensionType.getHeight() - 1;
    }

    private @Nullable Section getSection(int y) {
        int index = (y >> 4) - minSectionY;
        if (index < 0 || index >= sections.length) return null;
        return sections[index];
    }

    private static int index(int x, int y, int z) {
        return (y & 0xF) << 8 | (z & 0xF) << 4 | (x & 0xF);
    }

    /** Even indices are stored in the low four bits. */
    private static int nibble(byte[] data, int index) {
        int value = data[index >> 1];
        return (index & 1) == 0 ? value & 0xF : (value >> 4) & 0xF;
    }

    private static short @Nullable [] arrayOrNull(short @Nullable [] array) {
        return array != null && array.length == SECTION_SIZE ? array : null;
    }

    private static byte @Nullable [] arrayOrNull(byte @Nullable [] array, int expectedLength) {
        return array != null && array.length == expectedLength ? array : null;
    }

    /**
     * A 16x16x16 section, stored compactly: BTA saves raw arrays (12 KB of block ids and meta per section), so the
     * block states are kept as a palette with one byte per block when a section has at most 256 different ones (nearly
     * always), and light arrays holding one value throughout (open sky, no block light) as just that value. Chunks are
     * cached while maps render, so this keeps the cache several times smaller.
     */
    static final class Section {
        // block states as (id << 8 | meta): by palette index, or raw when the palette doesn't fit; both null: air
        private final int @Nullable [] palette;
        private final byte @Nullable [] indices;
        private final int @Nullable [] raw;
        private final byte @Nullable [] skyLight, blockLight;
        private final int skyLightAll, blockLightAll;

        private Section(int @Nullable [] palette, byte @Nullable [] indices, int @Nullable [] raw,
                        byte @Nullable [] skyLight, int skyLightAll, byte @Nullable [] blockLight, int blockLightAll) {
            this.palette = palette;
            this.indices = indices;
            this.raw = raw;
            this.skyLight = skyLight;
            this.skyLightAll = skyLightAll;
            this.blockLight = blockLight;
            this.blockLightAll = blockLightAll;
        }

        static Section of(short @Nullable [] blocks, byte @Nullable [] data, byte @Nullable [] skyLight, byte @Nullable [] blockLight) {
            int[] palette = null, raw = null;
            byte[] indices = null;
            if (blocks != null) {
                java.util.Map<Integer, Integer> paletteIndex = new HashMap<>();
                indices = new byte[SECTION_SIZE];
                for (int i = 0; i < SECTION_SIZE; i++) {
                    int state = (blocks[i] & 0xFFFF) << 8 | (data == null ? 0 : data[i] & 0xFF);
                    Integer index = paletteIndex.get(state);
                    if (index == null) {
                        if (paletteIndex.size() == 256) {
                            indices = null;
                            break;
                        }
                        index = paletteIndex.size();
                        paletteIndex.put(state, index);
                    }
                    indices[i] = (byte) (int) index;
                }
                if (indices != null) {
                    palette = new int[paletteIndex.size()];
                    for (Map.Entry<Integer, Integer> e : paletteIndex.entrySet()) palette[e.getValue()] = e.getKey();
                    if (palette.length == 1 && palette[0] == 0) {
                        palette = null; // all air
                        indices = null;
                    }
                } else {
                    raw = new int[SECTION_SIZE];
                    for (int i = 0; i < SECTION_SIZE; i++) raw[i] = (blocks[i] & 0xFFFF) << 8 | (data == null ? 0 : data[i] & 0xFF);
                }
            }
            int skyAll = uniformNibble(skyLight), blockAll = uniformNibble(blockLight);
            return new Section(palette, indices, raw,
                    skyAll >= 0 ? null : skyLight, Math.max(skyAll, 0),
                    blockAll >= 0 ? null : blockLight, Math.max(blockAll, 0));
        }

        /** The value every nibble of the array has (0 for a missing array), or -1 if they differ. */
        static int uniformNibble(byte @Nullable [] array) {
            if (array == null) return 0;
            byte first = array[0];
            if ((first & 0xF) != ((first >> 4) & 0xF)) return -1;
            for (byte b : array) if (b != first) return -1;
            return first & 0xF;
        }

        boolean hasBlocks() {
            return palette != null || raw != null;
        }

        /** The packed block (block state) at the index as (id << 8 | meta). */
        int packedBlock(int index) {
            if (raw != null) return raw[index];
            if (palette == null || indices == null) return 0;
            return palette[indices[index] & 0xFF];
        }
    }

}
