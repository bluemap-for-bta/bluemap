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
package de.bluecolored.bluemap.common.web;

import org.junit.jupiter.api.Test;

import java.util.concurrent.Semaphore;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** BlueMap for BTA: live streams are capped, across all maps. */
public class SseConnectionManagerTest {

    @Test
    public void capsConnectionsAndFreesSlotsOnClose() {
        SseConnectionManager manager = new SseConnectionManager(2);
        SseConnection a = new SseConnection();
        SseConnection b = new SseConnection();
        SseConnection c = new SseConnection();

        assertFalse(manager.isFull());
        assertTrue(manager.add(a));
        assertTrue(manager.add(b));
        assertTrue(manager.isFull());
        assertFalse(manager.add(c));

        a.close();
        assertFalse(manager.isFull());
        assertTrue(manager.add(c));
        manager.close();
    }

    @Test
    public void mapsShareOneLimit() {
        Semaphore slots = new Semaphore(2);
        SseConnectionManager mapA = new SseConnectionManager(slots);
        SseConnectionManager mapB = new SseConnectionManager(slots);
        SseConnection a = new SseConnection();

        assertTrue(mapA.add(a));
        assertTrue(mapB.add(new SseConnection()));
        assertTrue(mapA.isFull());
        assertFalse(mapB.add(new SseConnection()));

        a.close();
        assertTrue(mapB.add(new SseConnection()));
        mapA.close();
        mapB.close();
        assertTrue(slots.availablePermits() == 2);
    }

    @Test
    public void closedManagerTakesNoConnections() {
        SseConnectionManager manager = new SseConnectionManager(2);
        manager.close();
        assertFalse(manager.add(new SseConnection()));
    }

}
