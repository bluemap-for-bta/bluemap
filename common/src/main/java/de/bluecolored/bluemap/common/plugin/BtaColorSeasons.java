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
package de.bluecolored.bluemap.common.plugin;

import de.bluecolored.bluemap.core.util.Key;
import de.bluecolored.bluemap.core.world.bta.BtaColorSeason;
import org.jetbrains.annotations.Nullable;

import java.util.function.Function;

/**
 * BlueMap for BTA: the live worlds' colour seasons by dimension, provided by the server (which samples them on its
 * main thread). The plugin applies them to the maps' worlds and re-renders a map when its season changes.
 */
public final class BtaColorSeasons {

    private static volatile @Nullable Function<Key, BtaColorSeason> provider;

    private BtaColorSeasons() {}

    /** Sets the function giving a dimension's current colour season, or null if unknown (null to clear). */
    public static void setProvider(@Nullable Function<Key, BtaColorSeason> provider) {
        BtaColorSeasons.provider = provider;
    }

    static @Nullable BtaColorSeason get(Key dimension) {
        Function<Key, BtaColorSeason> p = provider;
        if (p == null) return null;
        try {
            return p.apply(dimension);
        } catch (RuntimeException ex) {
            return null;
        }
    }

}
