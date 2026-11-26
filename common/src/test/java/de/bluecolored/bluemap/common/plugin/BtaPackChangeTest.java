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

import org.junit.jupiter.api.Test;

import static de.bluecolored.bluemap.common.plugin.BtaPackChange.Action.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

public class BtaPackChangeTest {

    @Test
    void decide() {
        assertEquals(RECORD, BtaPackChange.decide(null, "none"));
        assertEquals(RECORD, BtaPackChange.decide(null, "bluemap-bta-resources-abc.zip"));
        assertEquals(NONE, BtaPackChange.decide("none", "none"));
        assertEquals(NONE, BtaPackChange.decide("a.zip", "a.zip"));
        assertEquals(RERENDER, BtaPackChange.decide("none", "a.zip"));
        assertEquals(RERENDER, BtaPackChange.decide("a.zip", "none"));
        assertEquals(RERENDER, BtaPackChange.decide("a.zip", "b.zip"));
    }

    @Test
    void packId() {
        assertEquals("none", BtaPackChange.packId(null));
        assertEquals("a.zip", BtaPackChange.packId("a.zip"));
    }

}
