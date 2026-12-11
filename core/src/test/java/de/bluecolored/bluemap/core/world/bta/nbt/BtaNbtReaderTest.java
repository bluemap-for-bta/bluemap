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

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.*;

public class BtaNbtReaderTest {

    private static BtaCompound parse(ByteArrayOutputStream out) throws IOException {
        return BtaNbtReader.read(new ByteArrayInputStream(out.toByteArray()));
    }

    private static DataOutputStream start(ByteArrayOutputStream out) throws IOException {
        DataOutputStream d = new DataOutputStream(out);
        d.writeByte(10);
        d.writeUTF("root");
        return d;
    }

    private static void name(DataOutputStream d, int type, String name) throws IOException {
        d.writeByte(type);
        d.writeUTF(name);
    }

    @Test
    public void testAllTagTypes() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataOutputStream d = start(out);

        name(d, 1, "byte"); d.writeByte(-5);
        name(d, 2, "short"); d.writeShort(-1234);
        name(d, 3, "int"); d.writeInt(123456789);
        name(d, 4, "long"); d.writeLong(1L << 40);
        name(d, 5, "float"); d.writeFloat(1.5f);
        name(d, 6, "double"); d.writeDouble(-2.25);
        name(d, 7, "bytes"); d.writeInt(3); d.write(new byte[]{1, 2, 3});
        name(d, 8, "string"); d.writeUTF("héllo");
        name(d, 9, "ints"); d.writeByte(3); d.writeInt(2); d.writeInt(7); d.writeInt(8);
        name(d, 9, "compounds"); d.writeByte(10); d.writeInt(2);
        name(d, 3, "a"); d.writeInt(1); d.writeByte(0);
        d.writeByte(0);
        name(d, 9, "empty"); d.writeByte(0); d.writeInt(0);
        name(d, 10, "nested");
        name(d, 1, "flag"); d.writeByte(1);
        d.writeByte(0);
        // array elements are little-endian in BTA's format, the length prefix is big-endian
        name(d, 11, "shorts"); d.writeInt(2); d.write(littleEndian(4).putShort((short) -1).putShort((short) 300).array());
        name(d, 12, "doubles"); d.writeInt(2); d.write(littleEndian(16).putDouble(0.5).putDouble(-1.0).array());
        name(d, 13, "longs"); d.writeInt(2); d.write(littleEndian(16).putLong(Long.MIN_VALUE).putLong(42).array());
        d.writeByte(0);

        BtaCompound c = parse(out);
        assertEquals((byte) -5, c.get("byte"));
        assertEquals(-5, c.getInt("byte", 0));
        assertEquals(-1234, c.getInt("short", 0));
        assertEquals(123456789, c.getInt("int", 0));
        assertEquals(1L << 40, c.getLong("long", 0));
        assertEquals(0, c.getInt("long", 0));
        assertEquals(1.5f, c.get("float"));
        assertEquals(-2.25, c.get("double"));
        assertArrayEquals(new byte[]{1, 2, 3}, c.getByteArray("bytes"));
        assertEquals("héllo", c.getString("string"));
        assertEquals(List.of(7, 8), c.getList("ints"));

        List<BtaCompound> compounds = c.getCompoundList("compounds");
        assertEquals(2, compounds.size());
        assertEquals(1, compounds.get(0).getInt("a", 0));
        assertTrue(compounds.get(1).keys().isEmpty());

        assertTrue(c.getList("empty").isEmpty());
        assertTrue(c.contains("empty"));
        assertTrue(c.getCompound("nested").getBoolean("flag", false));
        assertArrayEquals(new short[]{-1, 300}, c.getShortArray("shorts"));
        assertArrayEquals(new double[]{0.5, -1.0}, c.getDoubleArray("doubles"));
        assertArrayEquals(new long[]{Long.MIN_VALUE, 42}, c.getLongArray("longs"));

        // type mismatches and missing keys yield defaults
        assertNull(c.getString("int"));
        assertNull(c.getCompound("missing"));
        assertNull(c.getShortArray("longs"));
        assertEquals(9, c.getInt("string", 9));
        assertTrue(c.getBoolean("string", true));
        assertTrue(c.getCompoundList("ints").isEmpty());
        assertTrue(c.getList("missing").isEmpty());
        assertIterableEquals(List.of("byte", "short"), c.keys().stream().limit(2).toList());
    }

    @Test
    public void testUnknownTagId() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataOutputStream d = start(out);
        name(d, 14, "bad");
        d.writeByte(0);
        IOException e = assertThrows(IOException.class, () -> parse(out));
        assertTrue(e.getMessage().contains("14"));
    }

    @Test
    public void testNegativeArrayLength() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataOutputStream d = start(out);
        name(d, 11, "bad");
        d.writeInt(-1);
        d.writeByte(0);
        assertThrows(IOException.class, () -> parse(out));
    }

    @Test
    public void testRootMustBeCompound() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataOutputStream d = new DataOutputStream(out);
        d.writeByte(3);
        d.writeUTF("root");
        d.writeInt(1);
        assertThrows(IOException.class, () -> parse(out));
    }

    @Test
    public void testDepthLimit() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataOutputStream d = start(out);
        for (int i = 0; i < 600; i++) name(d, 10, "n");
        assertThrows(IOException.class, () -> parse(out));
    }

    @Test
    public void testNestedListsAreChargedAgainstTheBudget() throws IOException {
        // 100 empty compounds are only 100 bytes of input but real objects: the budget counts what is built
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataOutputStream d = start(out);
        name(d, 9, "compounds"); d.writeByte(10); d.writeInt(100);
        for (int i = 0; i < 100; i++) d.writeByte(0);
        d.writeByte(0);
        byte[] bytes = out.toByteArray();

        assertEquals(100, BtaNbtReader.read(new ByteArrayInputStream(bytes), 100 * 128).getCompoundList("compounds").size());
        IOException e = assertThrows(IOException.class, () -> BtaNbtReader.read(new ByteArrayInputStream(bytes), 100 * 32));
        assertTrue(e.getMessage().contains("allowed size"), e.getMessage());
    }

    @Test
    public void testArraysAreChargedBeforeTheyAreAllocated() throws IOException {
        // the claimed length alone exceeds the budget: no bytes follow, so reading them would only fail at the end
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataOutputStream d = start(out);
        name(d, 13, "longs"); d.writeInt(1 << 20);
        IOException e = assertThrows(IOException.class, () -> BtaNbtReader.read(new ByteArrayInputStream(out.toByteArray()), 1 << 20));
        assertTrue(e.getMessage().contains("allowed size"), e.getMessage());
    }

    @Test
    public void testDefaultBudgetFitsALargeButRealChunk() throws IOException {
        // sixteen full sections: raw block ids, meta and both light arrays (about 0.2 MB each)
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataOutputStream d = start(out);
        name(d, 9, "Sections"); d.writeByte(10); d.writeInt(16);
        for (int i = 0; i < 16; i++) {
            name(d, 11, "Blocks"); d.writeInt(4096); d.write(new byte[8192]);
            name(d, 7, "Data"); d.writeInt(4096); d.write(new byte[4096]);
            name(d, 7, "SkyLight"); d.writeInt(2048); d.write(new byte[2048]);
            name(d, 7, "BlockLight"); d.writeInt(2048); d.write(new byte[2048]);
            d.writeByte(0);
        }
        d.writeByte(0);
        assertEquals(16, parse(out).getCompoundList("Sections").size());
    }

    @Test
    public void testRealChunk() throws IOException {
        BtaCompound root;
        try (InputStream in = getClass().getResourceAsStream("/bta/chunk_r0_0_first.nbt")) {
            assertNotNull(in);
            root = BtaNbtReader.read(in);
        }

        BtaCompound level = root.getCompound("Level");
        assertNotNull(level);
        assertTrue(level.get("xPos") instanceof Integer);
        assertTrue(level.get("zPos") instanceof Integer);
        assertEquals(3, level.getInt("Version", -1));

        Set<Integer> blockIds = new TreeSet<>();
        List<BtaCompound> sections = level.getCompoundList("Sections");
        assertEquals(16, sections.size());
        for (BtaCompound section : sections) {
            int y = section.getInt("yPos", -1);
            assertTrue(y >= 0 && y <= 15);
            short[] blocks = section.getShortArray("Blocks");
            if (blocks != null) {
                assertEquals(4096, blocks.length);
                for (short id : blocks) blockIds.add(id & 0xFFFF);
            }
        }
        // ids from BTA 8.0.1's registry: stone (1) and grass (200) must appear in a surface chunk
        assertTrue(blockIds.contains(1), "stone missing, ids: " + blockIds);
        assertTrue(blockIds.contains(200), "grass missing, ids: " + blockIds);
        assertTrue(blockIds.stream().allMatch(id -> id < 2048), "implausible block ids: " + blockIds);

        short[] heightMap = level.getShortArray("HeightMap");
        assertEquals(256, heightMap.length);
        for (short height : heightMap) assertTrue(height >= 0 && height <= 256, "implausible height " + height);

        double[] temperatures = level.getDoubleArray("TemperatureMap");
        assertEquals(256, temperatures.length);
        for (double temperature : temperatures) assertTrue(temperature >= -1 && temperature <= 2, "implausible temperature " + temperature);

        BtaCompound biomes = level.getCompound("Registries").getCompound("Biomes");
        assertNotNull(biomes);
        assertFalse(biomes.keys().isEmpty());
        for (String key : biomes.keys())
            assertTrue(biomes.get(key) instanceof Integer, key);
    }

    private static ByteBuffer littleEndian(int size) {
        return ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
    }

}
