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

import java.io.BufferedInputStream;
import java.io.DataInput;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Minimal reader for the NBT dialect used by Better than Adventure (array tag ids differ from vanilla).
 */
public final class BtaNbtReader {

    private static final int MAX_DEPTH = 512;
    // Far above any real chunk array (4096 entries); guards against huge allocations from corrupt data.
    private static final int MAX_LENGTH = 1 << 20; // chunk arrays hold 4096 entries; a corrupt length must not allocate much

    private static final int TAG_END = 0;
    private static final int TAG_BYTE = 1;
    private static final int TAG_SHORT = 2;
    private static final int TAG_INT = 3;
    private static final int TAG_LONG = 4;
    private static final int TAG_FLOAT = 5;
    private static final int TAG_DOUBLE = 6;
    private static final int TAG_BYTE_ARRAY = 7;
    private static final int TAG_STRING = 8;
    private static final int TAG_LIST = 9;
    private static final int TAG_COMPOUND = 10;
    private static final int TAG_SHORT_ARRAY = 11;
    private static final int TAG_DOUBLE_ARRAY = 12;
    private static final int TAG_LONG_ARRAY = 13;

    private BtaNbtReader() {}

    /**
     * Reads one uncompressed, named root compound from the stream. The root name is discarded.
     */
    public static BtaCompound read(InputStream in) throws IOException {
        if (!(in instanceof BufferedInputStream)) in = new BufferedInputStream(in);
        DataInputStream data = new DataInputStream(in);

        int type = data.readUnsignedByte();
        if (type != TAG_COMPOUND)
            throw new IOException("Root tag must be a compound (id 10), but was id " + type);
        data.readUTF(); // root name

        return readCompound(data, 0);
    }

    private static BtaCompound readCompound(DataInput in, int depth) throws IOException {
        checkDepth(depth);
        Map<String, Object> values = new LinkedHashMap<>();
        int type;
        while ((type = in.readUnsignedByte()) != TAG_END) {
            String name = in.readUTF();
            values.put(name, readPayload(in, type, depth + 1));
        }
        return new BtaCompound(values);
    }

    private static Object readPayload(DataInput in, int type, int depth) throws IOException {
        switch (type) {
            case TAG_BYTE: return in.readByte();
            case TAG_SHORT: return in.readShort();
            case TAG_INT: return in.readInt();
            case TAG_LONG: return in.readLong();
            case TAG_FLOAT: return in.readFloat();
            case TAG_DOUBLE: return in.readDouble();
            case TAG_BYTE_ARRAY: {
                byte[] array = new byte[readLength(in)];
                in.readFully(array);
                return array;
            }
            case TAG_STRING: return in.readUTF();
            case TAG_LIST: return readList(in, depth);
            case TAG_COMPOUND: return readCompound(in, depth);
            // BTA writes the elements of these three array types little-endian (only the length is big-endian)
            case TAG_SHORT_ARRAY: {
                short[] array = new short[readLength(in)];
                readLittleEndian(in, array.length * Short.BYTES).asShortBuffer().get(array);
                return array;
            }
            case TAG_DOUBLE_ARRAY: {
                double[] array = new double[readLength(in)];
                readLittleEndian(in, array.length * Double.BYTES).asDoubleBuffer().get(array);
                return array;
            }
            case TAG_LONG_ARRAY: {
                long[] array = new long[readLength(in)];
                readLittleEndian(in, array.length * Long.BYTES).asLongBuffer().get(array);
                return array;
            }
            default:
                throw new IOException("Unknown BTA NBT tag id: " + type);
        }
    }

    private static List<Object> readList(DataInput in, int depth) throws IOException {
        checkDepth(depth);
        int elementType = in.readUnsignedByte();
        int count = readLength(in);
        if (count > 0 && elementType == TAG_END)
            throw new IOException("Non-empty list with element type 0 (End)");

        List<Object> list = new ArrayList<>(Math.min(count, 1024));
        for (int i = 0; i < count; i++) {
            list.add(readPayload(in, elementType, depth + 1));
        }
        return list;
    }

    private static ByteBuffer readLittleEndian(DataInput in, int byteCount) throws IOException {
        byte[] bytes = new byte[byteCount];
        in.readFully(bytes);
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
    }

    private static int readLength(DataInput in) throws IOException {
        int length = in.readInt();
        if (length < 0) throw new IOException("Negative length in BTA NBT data: " + length);
        if (length > MAX_LENGTH) throw new IOException("Length too large in BTA NBT data: " + length);
        return length;
    }

    private static void checkDepth(int depth) throws IOException {
        if (depth > MAX_DEPTH) throw new IOException("BTA NBT nesting depth exceeds " + MAX_DEPTH);
    }

}
