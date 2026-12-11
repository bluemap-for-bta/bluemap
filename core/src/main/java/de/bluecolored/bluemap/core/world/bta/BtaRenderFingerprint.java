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

import de.bluecolored.bluemap.core.world.bta.nbt.BtaCompound;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * A hash of the parts of a BTA chunk that can change what the map shows.
 * <p>
 * BTA rewrites loaded chunks on every autosave, even when nothing in them changed, and each save updates the chunk's
 * timestamp in the region file (plus {@code TicksOnUnload}, the world time). BlueMap normally uses that timestamp to
 * decide which tiles to re-render, so idle areas would be re-rendered on every save. This hash is used in its place
 * (see {@link BtaRenderFingerprintRegion}).
 * <p>
 * Everything in the chunk's {@code Level} compound is hashed except {@link #IGNORED_KEYS}, so data added by BTA
 * updates or mods counts as a change by default: an unknown tag can cause an extra re-render, never a missed one.
 */
public final class BtaRenderFingerprint {

    /**
     * {@code Level} tags that never change the rendered map.
     * <p>
     * <b>Entities:</b> ignored only because the entity render pass is disabled in this fork
     * (see docs/removed-features.md). Remove it from this set when entity rendering is restored, or entity
     * changes won't update the map.
     */
    static final Set<String> IGNORED_KEYS = Set.of(
            "TicksOnUnload", // world time when the chunk was saved; changes on every save
            "TicksList",     // scheduled block updates (pending ticks), not block state
            "Entities"       // see above: not rendered while the entity pass is disabled
    );

    private BtaRenderFingerprint() {}

    public static int compute(BtaCompound level) {
        int hash = 1;
        for (String key : new TreeSet<>(level.keys())) {
            if (IGNORED_KEYS.contains(key)) continue;
            hash = 31 * hash + key.hashCode();
            hash = 31 * hash + hashValue(level.get(key));
        }
        // 0 is what BlueMap stores for chunks it has never seen
        return hash == 0 ? 1 : hash;
    }

    private static int hashValue(Object value) {
        if (value == null) return 0;
        if (value instanceof BtaCompound compound) {
            int hash = 1;
            for (String key : new TreeSet<>(compound.keys())) {
                hash = 31 * hash + key.hashCode();
                hash = 31 * hash + hashValue(compound.get(key));
            }
            return hash;
        }
        if (value instanceof List<?> list) {
            int hash = 1;
            for (Object element : list) hash = 31 * hash + hashValue(element);
            return hash;
        }
        if (value instanceof byte[] array) return Arrays.hashCode(array);
        if (value instanceof short[] array) return Arrays.hashCode(array);
        if (value instanceof int[] array) return Arrays.hashCode(array);
        if (value instanceof long[] array) return Arrays.hashCode(array);
        if (value instanceof double[] array) return Arrays.hashCode(array);
        // numbers and strings have stable hash codes across runs
        return value.hashCode();
    }

}
