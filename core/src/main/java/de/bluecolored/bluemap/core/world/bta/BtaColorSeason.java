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

import de.bluecolored.bluemap.core.util.Key;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * BlueMap for BTA: what decides a world's colour maps, as BTA's {@code Colorizer} does.
 *
 * @param season    the current season as a colour map file name (BTA's season id with '.' as '_', e.g.
 *                  {@code overworld_summer}), or null if the world has none
 * @param worldType {@code hell} or {@code winter} for those overworld types (their own colour maps), else null
 * @param dimension the dimension's name ({@code overworld}, {@code nether}, {@code drift})
 * @param retro     retro world types: water isn't coloured by climate
 */
public record BtaColorSeason(@Nullable String season, @Nullable String worldType, String dimension, boolean retro) {

    /** Without the live world (e.g. the CLI): the dimension's colour map, no season. */
    public static BtaColorSeason of(Key dimension) {
        return new BtaColorSeason(null, null, dimension.getValue(), false);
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

    /** A short form for the plugin state (which season a map was rendered with). */
    public String id() {
        return (season == null ? "-" : season) + "/" + (worldType == null ? "-" : worldType) + "/" + dimension + (retro ? "/retro" : "");
    }

}
