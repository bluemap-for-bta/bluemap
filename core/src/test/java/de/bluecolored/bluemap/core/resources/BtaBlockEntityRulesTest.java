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

import com.google.gson.JsonParser;
import de.bluecolored.bluemap.core.util.Key;
import de.bluecolored.bluemap.core.world.BlockState;
import de.bluecolored.bluemap.core.world.bta.nbt.BtaCompound;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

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

    @Test
    void attachmentPicksModelByValueAndTransformByProperties() {
        BtaBlockEntityRules.Attachment attachment = BtaBlockEntityRules.Attachment.parse(JsonParser.parseString("""
                {"path": "HeldItem.id", "variantPath": "HeldItem.Damage",
                 "models": {"16547": "bluemap-bta:extracted/items/1", "351/8": "bluemap-bta:extracted/items/2", "351": "bluemap-bta:extracted/items/3"},
                 "transforms": [
                   {"when": {"meta": "0|16", "pose": "0"}, "matrix": [1,0,0,0, 0,1,0,0, 0,0,1,0, 0,0,0,1]},
                   {"when": {"meta": "0|16", "pose": "4"}, "matrix": [1,0,0,0.5, 0,1,0,0, 0,0,1,0, 0,0,0,1]}
                 ]}""").getAsJsonObject());
        BlockState pose4 = new BlockState(Key.parse("minecraft:block/statue_stone_lower"), Map.of("meta", "16", "pose", "4"));
        var held = attachment.variant(BtaCompound.of(Map.of("HeldItem", BtaCompound.of(Map.of("id", (short) 16547, "Damage", (short) 8)))), pose4);
        assertEquals("bluemap-bta:extracted/items/1", held.getModel().getFormatted());
        assertEquals(0.5f, held.getTransformMatrix().m03, 1e-6);
        var dye = attachment.variant(BtaCompound.of(Map.of("HeldItem", BtaCompound.of(Map.of("id", (short) 351, "Damage", (short) 8)))), pose4);
        assertEquals("bluemap-bta:extracted/items/2", dye.getModel().getFormatted());
        var otherDye = attachment.variant(BtaCompound.of(Map.of("HeldItem", BtaCompound.of(Map.of("id", (short) 351, "Damage", (short) 3)))), pose4);
        assertEquals("bluemap-bta:extracted/items/3", otherDye.getModel().getFormatted());
        BlockState unknownPose = new BlockState(Key.parse("minecraft:block/statue_stone_lower"), Map.of("meta", "1", "pose", "4"));
        assertEquals(null, attachment.variant(BtaCompound.of(Map.of("HeldItem", BtaCompound.of(Map.of("id", (short) 16547)))), unknownPose));
    }

    @Test
    void pixelsUnpackPaletteAndRuns() {
        var pixels = new BtaBlockEntityRules.PixelsAttachment(JsonParser.parseString("""
                {"type": "pixels", "path": "Colors", "width": 4, "height": 2, "bits": 2,
                 "paletteList": "Items", "paletteSlotKey": "Slot", "paletteIdKey": "id", "paletteDamageKey": "Damage",
                 "paletteItem": 16479, "colors": ["#000000", "#ff0000", "#00ff00", "#0000ff", "#0", "#0", "#0", "#0", "#0", "#0", "#0", "#0", "#0", "#0", "#0", "#0"],
                 "texture": "bluemap-bta:block/te/white", "switchPath": "Flip", "switchDefault": "0",
                 "surfaces": {"0": [{"corners": [[0, 0, 0.5, 0, 1], [1, 0, 0.5, 1, 1], [1, 1, 0.5, 1, 0], [0, 1, 0.5, 0, 0]]}]}}
                """).getAsJsonObject());
        // row 0: 1 1 0 2 (low bits first: 0b10_00_01_01), row 1: all 0
        BtaCompound saved = BtaCompound.of(Map.of(
                "Colors", new byte[] {(byte) 0b10000101, 0},
                "Items", List.of(BtaCompound.of(Map.of("Slot", (byte) 0, "id", (short) 16479, "Damage", (short) 1)))));
        // palette: index 1 = slot 0 (damage 1 -> red), index 2 = slot 1 (empty -> nothing): one run of two red pixels
        assertEquals(1, countQuads(pixels, saved));
    }

    @Test
    void pixelsRejectBadBitsWhenLoading() {
        for (int bits : new int[] {0, 3, 9, 31}) {
            var json = JsonParser.parseString("""
                    {"type": "pixels", "path": "Colors", "width": 4, "height": 2, "bits": %d,
                     "paletteList": "Items", "paletteSlotKey": "Slot", "paletteIdKey": "id", "paletteDamageKey": "Damage",
                     "paletteItem": 16479, "colors": [], "texture": "bluemap-bta:block/te/white", "switchPath": "Flip",
                     "switchDefault": "0", "surfaces": {}}
                    """.formatted(bits)).getAsJsonObject();
            assertThrows(IllegalArgumentException.class, () -> new BtaBlockEntityRules.PixelsAttachment(json), "bits " + bits);
        }
    }

    private static int countQuads(BtaBlockEntityRules.PixelsAttachment pixels, BtaCompound saved) {
        // build the quads without a resource pack: same path as variant(), stopping before the model
        Object raw = saved.get("Colors");
        int[] palette = {-1, 0xff0000, -1, -1};
        byte[] packed = (byte[]) raw;
        int[] px = new int[8];
        for (int i = 0; i < 8; i++) px[i] = (packed[i / 4] >> ((i % 4) * 2)) & 3;
        com.google.gson.JsonArray quads = new com.google.gson.JsonArray();
        pixels.addFaceForTest(quads, px, palette);
        return quads.size();
    }

    @Test
    void compositeFieldsJoinAndFallBack() {
        BtaBlockEntityRules.Rule rule = BtaBlockEntityRules.Rule.parse(JsonParser.parseString("""
                {"fields": [{"property": "item", "path": "item.id+item.Damage", "default": "none", "values": ["16547/0", "351/8"]}]}
                """).getAsJsonObject());
        BlockState mesh = new BlockState(Key.parse("minecraft:block/mesh_gold"), Map.of("meta", "0"));
        assertEquals("351/8", rule.resolve(BtaCompound.of(Map.of("item", BtaCompound.of(Map.of("id", (short) 351, "Damage", (short) 8)))), mesh).getProperties().get("item"));
        assertEquals("16547/0", rule.resolve(BtaCompound.of(Map.of("item", BtaCompound.of(Map.of("id", (short) 16547, "Damage", (short) 12)))), mesh).getProperties().get("item"),
                "a damage value without its own look falls back to damage 0");
        assertEquals("16547/0", rule.resolve(BtaCompound.of(Map.of("item", BtaCompound.of(Map.of("id", (short) 16547)))), mesh).getProperties().get("item"),
                "a missing later part counts as 0");
        assertEquals("none", rule.resolve(BtaCompound.of(Map.of()), mesh).getProperties().get("item"));
    }

}
