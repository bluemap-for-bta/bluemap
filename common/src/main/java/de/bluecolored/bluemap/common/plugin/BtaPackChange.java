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
package de.bluecolored.bluemap.common.plugin;

import org.jetbrains.annotations.Nullable;

/**
 * Decides what to do when the client-exported resource pack a map was rendered with (stored in the
 * plugin state) differs from the one loaded now.
 */
public final class BtaPackChange {

    /** The pack id stored while the maps use the generated placeholder colours (no client-exported pack). */
    public static final String PLACEHOLDER_PACK_ID = "none";

    public enum Action {
        /** Nothing to do. */
        NONE,
        /** Nothing stored yet (an old or brand-new map): store the current id, no re-render. */
        RECORD,
        /** The pack changed: store the current id and re-render the whole map. */
        RERENDER
    }

    private BtaPackChange() {}

    /** The id stored for a pack: its file name, or {@link #PLACEHOLDER_PACK_ID}. */
    public static String packId(@Nullable String packFileName) {
        return packFileName == null ? PLACEHOLDER_PACK_ID : packFileName;
    }

    public static Action decide(@Nullable String stored, String current) {
        if (stored == null) return Action.RECORD;
        if (stored.equals(current)) return Action.NONE;
        return Action.RERENDER;
    }

}
