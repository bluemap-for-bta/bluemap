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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** BlueMap for BTA: compact chunk sections and the chunk fingerprint store. */
public class BtaChunkStorageTest {

    private static void assertSame(short[] blocks, byte[] data, BtaChunk.Section section) {
        for (int i = 0; i < 4096; i++) {
            int expected = (blocks[i] & 0xFFFF) << 8 | (data == null ? 0 : data[i] & 0xFF);
            assertEquals(expected, section.state(i), "index " + i);
        }
    }

    @Test
    public void paletteKeepsEveryBlock() {
        Random random = new Random(1);
        short[] blocks = new short[4096];
        byte[] data = new byte[4096];
        for (int i = 0; i < 4096; i++) {
            blocks[i] = (short) (1000 + random.nextInt(60)); // ids above 255 too
            data[i] = (byte) random.nextInt(4);
        }
        BtaChunk.Section section = BtaChunk.Section.of(blocks, data, null, null);
        assertTrue(section.hasBlocks());
        assertSame(blocks, data, section);
    }

    @Test
    public void moreThan256StatesFallBackToRaw() {
        short[] blocks = new short[4096];
        byte[] data = new byte[4096];
        for (int i = 0; i < 4096; i++) {
            blocks[i] = (short) (i % 300 + 1);
            data[i] = (byte) (i % 7);
        }
        assertSame(blocks, data, BtaChunk.Section.of(blocks, data, null, null));
    }

    @Test
    public void airAndUniformLight() {
        BtaChunk.Section air = BtaChunk.Section.of(new short[4096], null, null, null);
        assertFalse(air.hasBlocks());
        assertEquals(0, air.state(5));
        byte[] sky = new byte[2048];
        java.util.Arrays.fill(sky, (byte) 0xFF);
        assertEquals(15, uniform(sky));
        sky[3] = 0x0F; // one nibble differs
        assertEquals(-1, uniform(sky));
        assertEquals(0, uniform(null));
    }

    private static int uniform(byte[] array) {
        try {
            var method = BtaChunk.Section.class.getDeclaredMethod("uniformNibble", byte[].class);
            method.setAccessible(true);
            return (int) method.invoke(null, (Object) array);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    public void fingerprintsSurviveARestart(@TempDir Path dir) {
        BtaFingerprintStore.setRoot(dir);
        try {
            BtaFingerprintStore store = new BtaFingerprintStore("world/overworld");
            long[] entries = store.region(-1, 2);
            entries[BtaFingerprintStore.index(-5, 70)] = 123L << 32 | 456;
            store.save(-1, 2, entries);

            long[] reread = new BtaFingerprintStore("world/overworld").region(-1, 2);
            assertEquals(123L << 32 | 456, reread[BtaFingerprintStore.index(-5, 70)]);
            assertEquals(0, new BtaFingerprintStore("world/nether").region(-1, 2)[BtaFingerprintStore.index(-5, 70)]);
        } finally {
            BtaFingerprintStore.setRoot(null);
        }
    }

    @Test
    public void seasonChangesTheReportedValue() {
        assertEquals(77, BtaRenderFingerprintRegion.withSeason(77, 0));
        assertNotEquals(BtaRenderFingerprintRegion.withSeason(77, "summer".hashCode()),
                BtaRenderFingerprintRegion.withSeason(77, "fall".hashCode()));
    }

}
