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

import de.bluecolored.bluemap.core.util.Key;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * What decides a world's colour maps, as BTA's {@code Colorizer} does: season, world type, dimension and whether it's a retro world.
 *
 * @param season    the current season as a colour map file name (BTA's season id with '.' as '_', e.g.
 *                  {@code overworld_summer}), or null if the world has none
 * @param worldType {@code hell} or {@code winter} for those overworld types (their own colour maps), else null
 * @param dimension the dimension's name ({@code overworld}, {@code nether}, {@code drift})
 * @param retro     retro world types: water isn't coloured by climate
 */
public record BtaColorContext(@Nullable String season, @Nullable String worldType, String dimension, boolean retro) {

    /** Without the live world (e.g. the CLI): the dimension's colour map, no season. */
    public static BtaColorContext of(Key dimension) {
        return new BtaColorContext(null, null, dimension.getValue(), false);
    }

    /**
     * Colour map files to try, best first: the season's (if any), then the base map BTA would pick (world type,
     * dimension, default).
     */
    public List<String> colorMapFiles() {
        List<String> files = new ArrayList<>(4);
        if (season != null) files.add(season);
        if (worldType != null) files.add(worldType);
        files.add(dimension);
        files.add("default");
        return files;
    }

    /** The fingerprint stored in the plugin state (which colour context a map was rendered with). */
    public String fingerprint() {
        return (season == null ? "-" : season) + "/" + (worldType == null ? "-" : worldType) + "/" + dimension + (retro ? "/retro" : "");
    }

}
