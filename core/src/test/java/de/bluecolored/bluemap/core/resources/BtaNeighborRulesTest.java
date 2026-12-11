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

import de.bluecolored.bluemap.core.resources.adapter.ResourcesGson;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.blockstate.Variant;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.blockstate.Variants;
import de.bluecolored.bluemap.core.util.Key;
import de.bluecolored.bluemap.core.world.BlockState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Neighbor rules (btaNeighbors.json) and the indexed variant lookup they rely on. */
public class BtaNeighborRulesTest {

    private static final Key FENCE = Key.parse("minecraft:block/fence");
    private static final Key PLANKS = Key.parse("minecraft:block/planks");
    private static final Key REPEATER = Key.parse("minecraft:block/repeater");

    private static BlockState state(Key id, int meta) {
        return new BlockState(id, Map.of("meta", String.valueOf(meta)));
    }

    private static BtaNeighborRules load(Path dir, String json) throws IOException {
        Path file = dir.resolve("btaNeighbors.json");
        Files.writeString(file, json);
        BtaNeighborRules rules = new BtaNeighborRules();
        rules.load(file);
        return rules;
    }

    /** A table for one position with two groups: entry 0 and 1 hold the models {@code first} and {@code first + 1}. */
    private static String oneGroupRule(int first) {
        ByteBuffer data = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN);
        data.putShort((short) first).putShort((short) (first + 1));
        return """
                {"minecraft:block/fence": {
                  "positions": [[0, 1, 0]],
                  "groups": [{"minecraft:block/planks": 1}],
                  "tableClasses": [0], "groupCounts": [2], "table": {"bits": 16, "data": "%s"}
                }}
                """.formatted(Base64.getEncoder().encodeToString(data.array()));
    }

    @Test
    public void ruleWithoutTableOrThinFenceIsRejected(@TempDir Path dir) throws IOException {
        // the exporter always writes a table (or thinFence): there are no n= variants any more. A bad rule is
        // skipped (that block falls back), the file's other rules still load.
        BtaNeighborRules rules = load(dir, """
                {"minecraft:block/fence": {"positions": [[0, 1, 0]], "groups": [{}]},
                 "minecraft:block/wall": {"positions": [[0, 1, 0]], "groups": [{}], "thinFence": true}}
                """);
        assertNull(rules.getRule(Key.parse("minecraft:block/fence")));
        assertNotNull(rules.getRule(Key.parse("minecraft:block/wall")));
    }

    @Test
    public void tableBitsMustBe16Or32(@TempDir Path dir) throws IOException {
        BtaNeighborRules rules = load(dir, """
                {"minecraft:block/fence": {
                  "positions": [[0, 1, 0]], "groups": [{}],
                  "tableClasses": [0], "groupCounts": [2], "table": {"bits": 8, "data": "AAA="}
                }}
                """);
        assertNull(rules.getRule(Key.parse("minecraft:block/fence")));
    }

    @Test
    public void tableGivesModelPerCombination(@TempDir Path dir) throws IOException {
        // 2 meta classes (5, 9) x 2 groups x 3 groups = 12 entries, entry i holds model 100 + i
        ByteBuffer data = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < 12; i++) data.putShort((short) (100 + i));
        String table = Base64.getEncoder().encodeToString(data.array());
        BtaNeighborRules rules = load(dir, """
                {"minecraft:block/fence": {
                  "positions": [[-1, 0, 0], [1, 0, 0]],
                  "metaClasses": [5, 9, 7],
                  "groups": [{"minecraft:block/planks": 1}, {"minecraft:block/planks": 1, "minecraft:block/repeater": [2, 9]}],
                  "tableClasses": [5, 9], "groupCounts": [2, 3], "table": {"bits": 16, "data": "%s"}
                }}
                """.formatted(table));
        Map<String, BlockState> world = new HashMap<>();
        BtaNeighborRules.Neighbors neighbors = (dx, dy, dz) ->
                world.getOrDefault(dx + "," + dy + "," + dz, BlockState.AIR);
        BtaNeighborRules.Rule rule = rules.getRule(FENCE);
        assertNotNull(rule);

        assertEquals("100", rule.resolve(neighbors, state(FENCE, 0)).getProperties().get("m"));
        world.put("-1,0,0", state(PLANKS, 0));                 // first position group 1: + 1
        assertEquals("101", rule.resolve(neighbors, state(FENCE, 0)).getProperties().get("m"));
        world.put("1,0,0", state(REPEATER, 0));                // second position group 2: + 2 * 2
        assertEquals("105", rule.resolve(neighbors, state(FENCE, 0)).getProperties().get("m"));
        assertEquals("111", rule.resolve(neighbors, state(FENCE, 1)).getProperties().get("m")); // class 9: + 6
        assertEquals("-1", rule.resolve(neighbors, state(FENCE, 2)).getProperties().get("m"));  // class 7 not in the table
        world.put("1,0,0", state(REPEATER, 1));                // group 9 is out of range
        assertEquals("-1", rule.resolve(neighbors, state(FENCE, 0)).getProperties().get("m"));
    }

    @Test
    public void clustersCompactTheTable(@TempDir Path dir) throws IOException {
        // positions 0 and 2 form one cluster (2 x 2 groups -> 2 classes: "either connects"), position 1 another
        // (3 groups -> 2 classes in meta class 5, 3 in meta class 9); entry i holds model 100 + i
        ByteBuffer data = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < 12; i++) data.putShort((short) (100 + i));
        String table = Base64.getEncoder().encodeToString(data.array());
        BtaNeighborRules rules = load(dir, """
                {"minecraft:block/fence": {
                  "positions": [[-1, 0, 0], [0, 1, 0], [1, 0, 0]],
                  "metaClasses": [5, 9],
                  "groups": [{"minecraft:block/planks": 1}, {"minecraft:block/planks": 1, "minecraft:block/repeater": 2}, {"minecraft:block/planks": 1}],
                  "tableClasses": [5, 9], "groupCounts": [2, 3, 2],
                  "clusters": [{"positions": [0, 2], "classCount": 2, "classes": [[0, 1, 1, 1], [0, 1, 1, 1]]},
                               {"positions": [1], "classCount": 3, "classes": [[0, 1, 1], [0, 1, 2]]}],
                  "table": {"bits": 16, "data": "%s"}
                }}
                """.formatted(table));
        Map<String, BlockState> world = new HashMap<>();
        BtaNeighborRules.Neighbors neighbors = (dx, dy, dz) ->
                world.getOrDefault(dx + "," + dy + "," + dz, BlockState.AIR);
        BtaNeighborRules.Rule rule = rules.getRule(FENCE);
        assertNotNull(rule);

        assertEquals("100", rule.resolve(neighbors, state(FENCE, 0)).getProperties().get("m"));
        world.put("1,0,0", state(PLANKS, 0));                  // first cluster class 1: + 1
        assertEquals("101", rule.resolve(neighbors, state(FENCE, 0)).getProperties().get("m"));
        world.put("-1,0,0", state(PLANKS, 0));                 // still class 1
        assertEquals("101", rule.resolve(neighbors, state(FENCE, 0)).getProperties().get("m"));
        world.put("0,1,0", state(REPEATER, 0));                // second cluster: class 1 in meta class 5 (+ 2)
        assertEquals("103", rule.resolve(neighbors, state(FENCE, 0)).getProperties().get("m"));
        assertEquals("111", rule.resolve(neighbors, state(FENCE, 1)).getProperties().get("m")); // class 2 in 9: 6 + 1 + 4
    }

    @Test
    public void thinFenceFollowsBtaRule(@TempDir Path dir) throws IOException {
        Key pane = Key.parse("minecraft:block/fence_steel");
        BtaNeighborRules rules = load(dir, """
                {"minecraft:block/fence_steel": {
                  "positions": [[-1, 0, 0], [0, 0, -1], [0, 0, 1], [1, 0, 0]],
                  "groups": [{"minecraft:block/planks": 1, "minecraft:block/fence_steel": 1},
                             {"minecraft:block/planks": 1, "minecraft:block/fence_steel": 1},
                             {"minecraft:block/planks": 1, "minecraft:block/fence_steel": 1},
                             {"minecraft:block/planks": 1, "minecraft:block/fence_steel": 1}],
                  "thinFence": true
                }}
                """);
        BtaNeighborRules.Rule rule = rules.getRule(pane);
        Map<String, BlockState> world = new HashMap<>();
        BtaNeighborRules.Neighbors neighbors = (dx, dy, dz) ->
                world.getOrDefault(dx + "," + dy + "," + dz, BlockState.AIR);
        BlockState self = state(pane, 0);

        // alone: just the post
        assertEquals(Map.of("north", "none", "east", "none", "south", "none", "west", "none", "post", "true"),
                rule.resolve(neighbors, self).getProperties());

        // straight north-south line: no post, top pieces
        world.put("0,0,-1", state(PLANKS, 0));
        world.put("0,0,1", state(PLANKS, 0));
        assertEquals(Map.of("north", "top", "east", "none", "south", "top", "west", "none", "post", "false"),
                rule.resolve(neighbors, self).getProperties());

        // the same pane above, also a straight line: side pieces below it, still no post
        world.put("0,1,0", self);
        world.put("0,1,-1", state(PLANKS, 0));
        world.put("0,1,1", state(PLANKS, 0));
        assertEquals(Map.of("north", "side", "east", "none", "south", "side", "west", "none", "post", "false"),
                rule.resolve(neighbors, self).getProperties());

        // a pane two below that is a corner (connects north only): the whole run gets a post
        world.put("0,-1,0", self);
        world.put("0,-1,-1", state(PLANKS, 0));
        world.put("0,-1,1", state(PLANKS, 0));
        world.put("0,-2,0", self);
        world.put("0,-2,-1", state(PLANKS, 0));
        assertEquals("true", rule.resolve(neighbors, self).getProperties().get("post"));

        // a different block in between ends the run
        world.put("0,-1,0", state(PLANKS, 0));
        assertEquals("false", rule.resolve(neighbors, self).getProperties().get("post"));
    }

    @Test
    public void firstPackWins(@TempDir Path dir) throws IOException {
        BtaNeighborRules rules = load(dir, oneGroupRule(10));
        Path other = dir.resolve("other.json");
        Files.writeString(other, oneGroupRule(20));
        rules.load(other);
        assertEquals("10", rules.getRule(FENCE).resolve((dx, dy, dz) -> BlockState.AIR, state(FENCE, 0)).getProperties().get("m"));
    }

    @Test
    public void manySinglePropertyVariantsAreFoundByValue() {
        StringBuilder json = new StringBuilder("{\"\": {\"model\": \"test:block/fallback\"}");
        for (int i = 0; i < 40; i++) json.append(", \"m=").append(i).append("\": {\"model\": \"test:block/m").append(i).append("\"}");
        json.append(", \"m=3\": {\"model\": \"test:block/duplicate\"}}");
        Variants variants = ResourcesGson.INSTANCE.fromJson(json.toString(), Variants.class);

        assertEquals("test:block/m3", model(variants, new BlockState(FENCE, Map.of("m", "3"))));
        assertEquals("test:block/m39", model(variants, new BlockState(FENCE, Map.of("m", "39"))));
        assertEquals("test:block/fallback", model(variants, new BlockState(FENCE, Map.of("m", "-1"))));
        assertEquals("test:block/fallback", model(variants, new BlockState(FENCE, Map.of("meta", "0"))));
    }

    private static String model(Variants variants, BlockState state) {
        List<Variant> found = new ArrayList<>();
        variants.forEach(state, 0, 0, 0, found::add);
        assertEquals(1, found.size());
        return found.get(0).getModel().getFormatted();
    }

}
