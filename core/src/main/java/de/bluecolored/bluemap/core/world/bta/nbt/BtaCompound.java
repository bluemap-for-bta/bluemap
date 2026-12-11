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
package de.bluecolored.bluemap.core.world.bta.nbt;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Read-only view over a decoded BTA NBT compound.
 */
public class BtaCompound {

    private final Map<String, Object> values;

    private BtaCompound(Map<String, Object> values) {
        this.values = Collections.unmodifiableMap(values);
    }

    /**
     * A compound with a copy of these values (nested compounds as BtaCompound, lists as List). Production compounds
     * come from {@link BtaNbtReader}; this is for building test data.
     */
    public static BtaCompound of(Map<String, Object> values) {
        return new BtaCompound(new LinkedHashMap<>(values));
    }

    /** A compound that takes over the map, which the caller must not use any more (the reader's fresh maps). */
    static BtaCompound adopt(Map<String, Object> values) {
        return new BtaCompound(values);
    }

    public boolean contains(String key) {
        return values.containsKey(key);
    }

    public Set<String> keys() {
        return values.keySet();
    }

    public @Nullable Object get(String key) {
        return values.get(key);
    }

    public int getInt(String key, int def) {
        Object value = values.get(key);
        if (value instanceof Byte || value instanceof Short || value instanceof Integer)
            return ((Number) value).intValue();
        return def;
    }

    public long getLong(String key, long def) {
        Object value = values.get(key);
        if (value instanceof Byte || value instanceof Short || value instanceof Integer || value instanceof Long)
            return ((Number) value).longValue();
        return def;
    }

    public boolean getBoolean(String key, boolean def) {
        Object value = values.get(key);
        if (value instanceof Byte b) return b != 0;
        return def;
    }

    public @Nullable String getString(String key) {
        return values.get(key) instanceof String s ? s : null;
    }

    public @Nullable byte[] getByteArray(String key) {
        return values.get(key) instanceof byte[] a ? a : null;
    }

    public @Nullable short[] getShortArray(String key) {
        return values.get(key) instanceof short[] a ? a : null;
    }

    public @Nullable double[] getDoubleArray(String key) {
        return values.get(key) instanceof double[] a ? a : null;
    }

    public @Nullable long[] getLongArray(String key) {
        return values.get(key) instanceof long[] a ? a : null;
    }

    public @Nullable BtaCompound getCompound(String key) {
        return values.get(key) instanceof BtaCompound c ? c : null;
    }

    public List<BtaCompound> getCompoundList(String key) {
        List<BtaCompound> result = new ArrayList<>();
        for (Object element : getList(key)) {
            if (element instanceof BtaCompound c) result.add(c);
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    public List<Object> getList(String key) {
        if (values.get(key) instanceof List<?> list) return (List<Object>) list;
        return Collections.emptyList();
    }

    @Override
    public String toString() {
        return values.toString();
    }

}
