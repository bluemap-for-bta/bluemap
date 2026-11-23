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
package de.bluecolored.bluemap.core.world.bta.nbt;

import de.bluecolored.bluemap.core.world.bta.BtaRenderFingerprint;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

// In this package because BtaCompound's constructor is package-private.
public class BtaRenderFingerprintTest {

    private static BtaCompound level(long ticksOnUnload, short block, String entityId, List<String> keyOrder) {
        Map<String, Object> section = new LinkedHashMap<>();
        section.put("yPos", (byte) 4);
        section.put("Blocks", new short[] {1, block, 3});
        section.put("Data", new byte[] {0, 5, 0});

        Map<String, Object> all = new LinkedHashMap<>();
        all.put("xPos", 2);
        all.put("zPos", -7);
        all.put("Sections", List.of(new BtaCompound(section)));
        all.put("HeightMap", new short[] {64, 65});
        all.put("TicksOnUnload", ticksOnUnload);
        all.put("TicksList", List.of(new BtaCompound(Map.of("t", (int) ticksOnUnload))));
        all.put("Entities", List.of(new BtaCompound(Map.of("id", entityId))));

        Map<String, Object> ordered = new LinkedHashMap<>();
        for (String key : keyOrder) ordered.put(key, all.get(key));
        return new BtaCompound(ordered);
    }

    private static final List<String> ORDER = List.of(
            "xPos", "zPos", "Sections", "HeightMap", "TicksOnUnload", "TicksList", "Entities");

    private static List<String> reversed(List<String> list) {
        List<String> copy = new java.util.ArrayList<>(list);
        java.util.Collections.reverse(copy);
        return copy;
    }

    @Test
    public void ignoresWorldTimeScheduledTicksAndEntities() {
        assertEquals(
                BtaRenderFingerprint.of(level(1000, (short) 2, "Pig", ORDER)),
                BtaRenderFingerprint.of(level(2000, (short) 2, "Cow", ORDER))
        );
    }

    @Test
    public void changesWhenBlocksChange() {
        assertNotEquals(
                BtaRenderFingerprint.of(level(1000, (short) 2, "Pig", ORDER)),
                BtaRenderFingerprint.of(level(1000, (short) 9, "Pig", ORDER))
        );
    }

    @Test
    public void ignoresTagOrder() {
        assertEquals(
                BtaRenderFingerprint.of(level(1000, (short) 2, "Pig", ORDER)),
                BtaRenderFingerprint.of(level(1000, (short) 2, "Pig", reversed(ORDER)))
        );
    }

}
