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
package de.bluecolored.bluemap.core.map.hires.block.color;

import de.bluecolored.bluemap.core.resources.pack.resourcepack.ResourcePack;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.texture.ColorMap;
import de.bluecolored.bluemap.core.util.Key;
import de.bluecolored.bluemap.core.util.math.Color;
import de.bluecolored.bluemap.core.world.BlockState;
import de.bluecolored.bluemap.core.world.block.Block;
import de.bluecolored.bluemap.core.world.block.BlockAccess;
import de.bluecolored.bluemap.core.world.block.ExtendedBlock;
import de.bluecolored.bluemap.core.world.bta.BtaChunk;
import de.bluecolored.bluemap.core.world.bta.BtaColorSeason;
import de.bluecolored.bluemap.core.world.bta.BtaWorld;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * BlueMap for BTA: colours a block like BTA's colorizer blocks ({@code blockColors.json} value
 * {@code @bta:<colorizer>[/<noise>]}): the colour map of the world's current season (see {@link BtaColorSeason}),
 * looked up at the block column's saved temperature and humidity. No blending between columns (BTA doesn't).
 * <ul>
 * <li>{@code /tallgrass}: BTA's per-block climate offset for tall grass ({@code BlockColorTallGrass}).</li>
 * <li>{@code /fall_leaves}: BTA's per-block green offset for oak leaves in autumn ({@code BlockColorLeavesOak}),
 * at its mid-season strength (the map snaps to seasons).</li>
 * </ul>
 * The noise is BTA's own, provided by the server ({@link #setNoise}); without it there is no offset.
 */
public class BtaColorizerCalculator implements BlockColorCalculator {

    public static final String PREFIX = "bta:";
    private static final String WATER = "water";
    private static final String FALL = "overworld_fall";
    private static final Color FALLBACK = new Color().set(0xff52952f, true);

    private final ResourcePack resourcePack;
    private final String colorizer;
    private final @Nullable String noise;
    private final Map<BtaColorSeason, ColorMap> colorMaps = new ConcurrentHashMap<>();
    private static final ColorMap NONE = new ColorMap(new int[0]);

    /** Parses {@code bta:<colorizer>[/<noise>]}. */
    public static BlockColorCalculatorFactory factory(String value) {
        String spec = value.substring(PREFIX.length());
        int slash = spec.indexOf('/');
        String colorizer = slash < 0 ? spec : spec.substring(0, slash);
        String noise = slash < 0 ? null : spec.substring(slash + 1);
        return resourcePack -> new BtaColorizerCalculator(resourcePack, colorizer, noise);
    }

    public BtaColorizerCalculator(ResourcePack resourcePack, String colorizer, @Nullable String noise) {
        this.resourcePack = resourcePack;
        this.colorizer = colorizer;
        this.noise = noise;
    }

    @Override
    public Color getBlockColor(BlockAccess blockAccess, BlockState blockState, Color target) {
        Block block = unwrap(blockAccess);
        BtaColorSeason season = block != null && block.getWorld() instanceof BtaWorld world ? world.getColorSeason() : null;
        if (season == null) season = BtaColorSeason.of(Key.minecraft("overworld"));

        if (colorizer.equals(WATER) && season.retro()) return target.set(0xFFFFFFFF, true); // BTA: no climate colour

        int x = blockAccess.getX(), y = blockAccess.getY(), z = blockAccess.getZ();
        double temperature = 0.5, humidity = 0.5;
        if (block != null && block.getChunk() instanceof BtaChunk chunk) {
            temperature = chunk.getTemperature(x, z);
            humidity = chunk.getHumidity(x, z);
        }

        Noise perlin = noiseSource;
        if ("tallgrass".equals(noise) && perlin != null) {
            long l = x * 3129871L + z * 6129781L + y;
            l = l * l * 42317861L + l * 11L;
            int xo = (int) (x + (l >> 14 & 31L));
            int yo = (int) (y + (l >> 19 & 31L));
            int zo = (int) (z + (l >> 24 & 31L));
            temperature += (float) perlin.getValue(xo / 32.0, yo / 32.0, z / 32.0) / 2.5F;
            humidity += (float) perlin.getValue(x / 32.0, yo / 32.0, zo / 32.0) / 2.5F;
        }

        ColorMap map = colorMap(season);
        if (map == null) return target.set(FALLBACK);
        map.getColor(temperature, humidity, FALLBACK, target);

        if ("fall_leaves".equals(noise) && perlin != null && FALL.equals(season.season())) {
            float green = target.g;
            float offset = (float) perlin.getValue(x / 10.0, y / 10.0, z / 10.0) * 0.5F; // intensity 1 mid-season
            if (green + offset > 0.8F) offset = 0.8F - green;
            if (green + offset < 0.0F) offset = -green;
            target.g = ((int) ((green + offset) * 255.0F) & 0xFF) / 255f;
        }
        return target;
    }

    /**
     * The colour map's colour at a fixed climate in the block's world's current season (BTA colours items such as
     * grass and leaves this way: temperature 1.0, humidity 0.7, no noise).
     */
    public Color getColorAt(BlockAccess blockAccess, double temperature, double humidity, Color target) {
        Block block = unwrap(blockAccess);
        BtaColorSeason season = block != null && block.getWorld() instanceof BtaWorld world ? world.getColorSeason() : null;
        if (season == null) season = BtaColorSeason.of(Key.minecraft("overworld"));
        if (colorizer.equals(WATER) && season.retro()) return target.set(0xFFFFFFFF, true);
        ColorMap map = colorMap(season);
        if (map == null) return target.set(FALLBACK);
        map.getColor(temperature, humidity, FALLBACK, target);
        return target;
    }

    @Nullable ColorMap colorMap(BtaColorSeason season) {
        ColorMap map = colorMaps.computeIfAbsent(season, s -> {
            for (String file : s.colorMapFiles()) {
                ColorMap found = resourcePack.getColormaps().get(Key.minecraft("colormap/" + colorizer + "/" + file));
                if (found != null) return found;
            }
            return NONE;
        });
        return map == NONE ? null : map;
    }

    private static @Nullable Block unwrap(BlockAccess block) {
        while (block instanceof ExtendedBlock extended) block = extended.getBlockAccess();
        return block instanceof Block b ? b : null;
    }

    /** BTA's colour noise ({@code ImprovedPerlinNoise} with seed 0), provided by the server; must be thread-safe. */
    @FunctionalInterface
    public interface Noise {
        double getValue(double x, double y, double z);
    }

    private static volatile @Nullable Noise noiseSource;

    /** Sets BTA's colour noise (null: no per-block offsets). */
    public static void setNoise(@Nullable Noise noise) {
        noiseSource = noise;
    }

}
