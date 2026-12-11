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

import com.flowpowered.math.vector.Vector2i;
import de.bluecolored.bluemap.common.rendermanager.RenderFocus;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** BlueMap for BTA: only live updates near an online player are priority tasks. */
public class LiveUpdatePriorityTest {

    @Test
    public void regionsAroundPlayersArePriority() {
        List<Vector2i> players = List.of(new Vector2i(0, -1), new Vector2i(10, 10));
        assertTrue(RenderFocus.isNearPlayer(players, new Vector2i(0, -1)));
        assertTrue(RenderFocus.isNearPlayer(players, new Vector2i(1, 0)));
        assertTrue(RenderFocus.isNearPlayer(players, new Vector2i(-1, -2)));
        assertTrue(RenderFocus.isNearPlayer(players, new Vector2i(9, 11)));
        assertFalse(RenderFocus.isNearPlayer(players, new Vector2i(2, -1)));
        assertFalse(RenderFocus.isNearPlayer(players, new Vector2i(0, 1)));
        assertFalse(RenderFocus.isNearPlayer(List.of(), new Vector2i(0, 0)));
    }

    @Test
    public void regionsNearPlayersUseHalfTheCooldown() {
        assertEquals(5000, MapUpdateService.cooldownMillis(10000, true));
        assertEquals(10000, MapUpdateService.cooldownMillis(10000, false));
        assertEquals(30000, MapUpdateService.cooldownMillis(60000, true), "follows the admin's setting");
    }

}
