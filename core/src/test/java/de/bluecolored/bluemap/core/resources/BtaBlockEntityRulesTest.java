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
package de.bluecolored.bluemap.core.resources;

import com.google.gson.JsonParser;
import de.bluecolored.bluemap.core.util.Key;
import de.bluecolored.bluemap.core.world.BlockState;
import de.bluecolored.bluemap.core.world.bta.nbt.BtaCompound;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class BtaBlockEntityRulesTest {

    private static final BlockState STATUE = new BlockState(Key.parse("minecraft:block/statue_stone_lower"), Map.of("meta", "5"));

    private static BtaBlockEntityRules.Rule rule() {
        return BtaBlockEntityRules.Rule.parse(JsonParser.parseString("""
                {"fields": [
                  {"property": "pose", "path": "Pose", "default": "0", "values": ["0", "3", "8"]},
                  {"property": "helmet", "path": "Armor[Slot=0].id", "default": "none", "values": ["16501"]}
                ]}""").getAsJsonObject());
    }

    @Test
    void savedValuesBecomeProperties() {
        BtaCompound saved = BtaCompound.of(Map.of(
                "Pose", 3,
                "Armor", List.of(
                        BtaCompound.of(Map.of("Slot", (byte) 1, "id", (short) 16600)),
                        BtaCompound.of(Map.of("Slot", (byte) 0, "id", (short) 16501)))));
        BlockState state = rule().resolve(saved, STATUE);
        assertEquals(Map.of("meta", "5", "pose", "3", "helmet", "16501"), state.getProperties());
    }

    @Test
    void unknownOrMissingValuesUseTheDefault() {
        BtaBlockEntityRules.Rule rule = rule();
        BlockState noData = rule.resolve(null, STATUE);
        assertEquals(Map.of("meta", "5", "pose", "0", "helmet", "none"), noData.getProperties());
        BlockState unknownPose = rule.resolve(BtaCompound.of(Map.of("Pose", 7)), STATUE);
        assertEquals("0", unknownPose.getProperties().get("pose"));
        assertSame(noData, unknownPose, "resolved states are cached");
    }

}
