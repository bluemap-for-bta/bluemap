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
package de.bluecolored.bluemap.common.rendermanager;

import com.flowpowered.math.vector.Vector2i;
import de.bluecolored.bluemap.core.map.BmMap;

import java.util.Collection;
import java.util.List;
import java.util.function.Function;

/**
 * BlueMap for BTA: where players are, so full map updates render the regions around them first. The plugin sets
 * the provider while it is loaded; without one (CLI, nobody online), updates keep upstream's order.
 */
public final class RenderFocus {

    private static volatile Function<BmMap, Collection<Vector2i>> playerRegions;

    private RenderFocus() {}

    /** Sets the function giving the region positions of the online players in a map's world (null to clear). */
    public static void setPlayerRegions(Function<BmMap, Collection<Vector2i>> provider) {
        playerRegions = provider;
    }

    public static Collection<Vector2i> getPlayerRegions(BmMap map) {
        Function<BmMap, Collection<Vector2i>> provider = playerRegions;
        if (provider == null) return List.of();
        try {
            return provider.apply(map);
        } catch (RuntimeException ex) {
            return List.of();
        }
    }

}
