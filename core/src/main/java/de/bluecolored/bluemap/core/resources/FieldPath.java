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
package de.bluecolored.bluemap.core.resources;

import de.bluecolored.bluemap.core.world.bta.nbt.BtaCompound;
import org.jetbrains.annotations.Nullable;

/**
 * A parsed path into a block entity's saved data: its segments, either a plain key or {@code List[Name=Value]} (see
 * {@link BtaBlockEntityRules}). Parsed once when the rules load, as {@link #read} runs for every block with a rule.
 */
final class FieldPath {

    private record Segment(String key, @Nullable String selectName, @Nullable String selectValue) {}

    private final String[] raw;
    private final Segment[] segments;

    private FieldPath(String[] raw) {
        this.raw = raw;
        this.segments = new Segment[raw.length];
        for (int i = 0; i < raw.length; i++) {
            String segment = raw[i];
            int bracket = segment.indexOf('[');
            if (bracket < 0) {
                segments[i] = new Segment(segment, null, null);
                continue;
            }
            String[] select = segment.substring(bracket + 1, segment.length() - 1).split("=", 2);
            segments[i] = new Segment(segment.substring(0, bracket), select[0], select.length == 2 ? select[1] : null);
        }
    }

    /** Splits the path at its dots (not those inside {@code [...]}). */
    static FieldPath parse(String path) {
        return new FieldPath(path.split("\\.(?![^\\[]*\\])"));
    }

    /** The first segment as written. */
    String first() {
        return raw[0];
    }

    /** The last segment as written. */
    String last() {
        return raw[raw.length - 1];
    }

    /** The saved value at the path as text, or null. */
    @Nullable String read(BtaCompound compound) {
        Object current = compound;
        for (Segment segment : segments) {
            if (!(current instanceof BtaCompound c)) return null;
            if (segment.selectName() == null) {
                current = c.get(segment.key());
                continue;
            }
            current = null;
            for (BtaCompound element : c.getCompoundList(segment.key())) {
                Object v = element.get(segment.selectName());
                if (v != null && segment.selectValue() != null && segment.selectValue().equals(text(v))) {
                    current = element;
                    break;
                }
            }
        }
        return current == null ? null : text(current);
    }

    private static @Nullable String text(Object value) {
        if (value instanceof Byte || value instanceof Short || value instanceof Integer || value instanceof Long)
            return Long.toString(((Number) value).longValue());
        if (value instanceof String s) return s;
        return null;
    }

}
