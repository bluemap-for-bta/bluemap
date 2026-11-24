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

import de.bluecolored.bluemap.core.world.BlockState;
import de.bluecolored.bluemap.core.world.Chunk;
import de.bluecolored.bluemap.core.world.LightData;
import de.bluecolored.bluemap.core.world.bta.nbt.BtaCompound;
import org.jetbrains.annotations.Nullable;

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
    // BlueMap for BTA colours: climate per column (index x * 16 + z, as BTA), null if missing
    private final double @Nullable [] temperature, humidity;
    // BlueMap for BTA block entities: saved tile entity data by position (see BtaBlockEntityRules), null if none
    private final java.util.@Nullable Map<Long, BtaCompound> tileEntities;

    BtaChunk(BtaRegistry registry, BtaDimensionType dimensionType, BtaCompound level) {
        this.registry = registry;
        this.dimensionType = dimensionType;

        this.minSectionY = dimensionType.getMinY() >> 4;
        int maxSectionY = (dimensionType.getMinY() + dimensionType.getHeight() - 1) >> 4;
        this.sections = new Section[maxSectionY - minSectionY + 1];

        boolean anyBlocks = false;
        for (BtaCompound sectionTag : level.getCompoundList("Sections")) {
            int index = sectionTag.getInt("yPos", Integer.MIN_VALUE) - minSectionY;
            if (index < 0 || index >= sections.length) continue;
            Section section = new Section(
                    arrayOrNull(sectionTag.getShortArray("Blocks")),
                    arrayOrNull(sectionTag.getByteArray("Data"), SECTION_SIZE),
                    arrayOrNull(sectionTag.getByteArray("SkyLight"), SECTION_SIZE / 2),
                    arrayOrNull(sectionTag.getByteArray("BlockLight"), SECTION_SIZE / 2)
            );
            anyBlocks |= section.blocks != null;
            sections[index] = section;
        }
        this.hasBlocks = anyBlocks;
        this.renderFingerprint = BtaRenderFingerprint.of(level);
        this.temperature = climateOrNull(level.getDoubleArray("TemperatureMap"));
        this.humidity = climateOrNull(level.getDoubleArray("HumidityMap"));
        java.util.Map<Long, BtaCompound> tileEntities = null;
        for (BtaCompound te : level.getCompoundList("TileEntities")) {
            if (!te.contains("x") || !te.contains("y") || !te.contains("z")) continue;
            if (tileEntities == null) tileEntities = new java.util.HashMap<>();
            tileEntities.put(position(te.getInt("x", 0), te.getInt("y", 0), te.getInt("z", 0)), te);
        }
        this.tileEntities = tileEntities;
    }

    private static long position(int x, int y, int z) {
        return ((long) x & 0x3FFFFFF) << 38 | ((long) z & 0x3FFFFFF) << 12 | ((long) y & 0xFFF);
    }

    @Override
    public @Nullable BtaCompound getBtaTileEntity(int x, int y, int z) {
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
     * See {@link BtaRenderFingerprint}.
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
        if (section == null || section.blocks == null) return BlockState.AIR;
        int index = index(x, y, z);
        int id = section.blocks[index] & 0xFFFF;
        int meta = section.data == null ? 0 : section.data[index] & 0xFF;
        return registry.getBlockState(id, meta);
    }

    @Override
    public LightData getLightData(int x, int y, int z, LightData target) {
        Section section = getSection(y);
        // outside the saved sections (BTA normally saves all of them) only open sky is plausible
        if (section == null) return target.set(dimensionType.hasSkylight() ? 15 : 0, 0);
        int index = index(x, y, z);
        int skyLight = section.skyLight == null ? 0 : nibble(section.skyLight, index);
        int blockLight = section.blockLight == null ? 0 : nibble(section.blockLight, index);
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

    private static class Section {
        private final short @Nullable [] blocks;
        private final byte @Nullable [] data;
        private final byte @Nullable [] skyLight;
        private final byte @Nullable [] blockLight;

        private Section(short @Nullable [] blocks, byte @Nullable [] data, byte @Nullable [] skyLight, byte @Nullable [] blockLight) {
            this.blocks = blocks;
            this.data = data;
            this.skyLight = skyLight;
            this.blockLight = blockLight;
        }
    }

}
