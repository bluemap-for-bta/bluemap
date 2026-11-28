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

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import de.bluecolored.bluemap.core.util.Key;
import de.bluecolored.bluemap.core.world.BlockState;
import de.bluecolored.bluemap.core.world.block.BlockNeighborhood;
import org.jetbrains.annotations.Nullable;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * BlueMap for BTA: blocks whose look depends on their neighbours ({@code btaNeighbours.json}, written by the client
 * export). BTA keeps no connection state in the world, so the state used to pick the model is made up from the
 * neighbours: for each position the rule names, the neighbour's group (0 for anything not listed, e.g. air), plus
 * the block's own meta class, give the variant {@code n=<class>.<group>.<group>...}.
 * <pre>
 * "minecraft:block/fence_planks_oak": {
 *   "positions": [[-1, 0, 0], [0, 0, -1], ...],
 *   "metaClasses": [0, 0, 1, ...],           (optional, by meta; missing: class 0)
 *   "groups": [{"minecraft:block/planks_oak": 1, "some:block": [0, 1, 1]}, ...]  (per position; an array is by meta)
 *   "thinFence": true                          (optional, see below)
 *   "tableClasses": [0, 3], "groupCounts": [2, 3, ...], "table": {"bits": 16, "data": "<base64>"}  (optional)
 * }
 * </pre>
 * With {@code "table"}, the variant is {@code m=<model>} instead: the table holds the model for every combination,
 * as unsigned little-endian values ({@code bits} 16 or 32), at {@code classIndex * combinations + combination}, where
 * {@code classIndex} is the meta class's place in {@code tableClasses}, {@code combinations} the product of
 * {@code groupCounts}, and {@code combination} the groups in mixed radix (first position least significant). A state
 * the table can't resolve (unknown class, group out of range) gets {@code m=-1}, so the blockstate's fallback applies.
 * With {@code "clusters": [{"positions": [0, 1, 2], "classCount": 3, "classes": [[0, 1, ...], ...]}, ...]} the table
 * is compacted: each cluster's positions (indices into {@code positions}; every position is in one cluster) give an
 * assignment, their groups in mixed radix (first position least significant), {@code classes[classIndex][assignment]}
 * its class, and {@code combination} is the clusters' classes in mixed radix by {@code classCount} (first cluster
 * least significant), {@code combinations} the product of the class counts. Redstone wire: 81 per power level
 * instead of 104,976 (each side is not connected, flat or climbing).
 * {@code "thinFence"}: BTA's thin fences (panes: paper wall, chainlink and steel fence; {@code
 * BlockModelGenericFenceThin}) also depend on the blocks above and below, further than the positions reach. For
 * them the state is made up with BTA's own rule instead: the four positions are the sides (a neighbour in a group
 * other than 0 connects); {@code north}/{@code east}/{@code south}/{@code west} are {@code none}, {@code top} or
 * {@code side} ({@code side} when the same block above also connects that way); {@code post} is true unless the
 * block is a straight line, and also then when any block of the same kind in its vertical run isn't one.
 */
public class BtaNeighbourRules {

    private static final Gson GSON = new Gson();

    private final Map<Key, Rule> rules = new ConcurrentHashMap<>();

    public void load(Path file) throws IOException {
        JsonObject root;
        try (BufferedReader reader = Files.newBufferedReader(file)) {
            root = GSON.fromJson(reader, JsonObject.class);
        }
        if (root == null) return;
        for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
            // higher priority packs are loaded first
            rules.computeIfAbsent(Key.parse(entry.getKey()), k -> Rule.parse(entry.getValue().getAsJsonObject()));
        }
    }

    public boolean isEmpty() {
        return rules.isEmpty();
    }

    public @Nullable Rule getRule(Key blockId) {
        return rules.get(blockId);
    }

    /** The state to pick the block's model with: {@code state} itself unless a rule applies. */
    public BlockState resolve(BlockNeighborhood block, BlockState state) {
        if (rules.isEmpty()) return state;
        Rule rule = rules.get(state.getId());
        return rule == null ? state : rule.resolve((dx, dy, dz) -> block.getNeighborBlock(dx, dy, dz).getBlockState(), state);
    }

    /** The block states around a block, by offset. */
    @FunctionalInterface
    public interface Neighbours {
        BlockState get(int dx, int dy, int dz);
    }

    static int meta(BlockState state) {
        String meta = state.getProperties().get("meta");
        if (meta == null) return 0;
        try {
            return Integer.parseInt(meta);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** A neighbour block's group: the same for every meta, or by meta (metas past the end: group 0). */
    record Group(int all, int @Nullable [] byMeta) {
        int get(int meta) {
            if (byMeta == null) return all;
            return meta >= 0 && meta < byMeta.length ? byMeta[meta] : 0;
        }
    }

    public static final class Rule {

        private final int[][] positions;
        private final int @Nullable [] metaClasses;
        private final Map<Key, Group>[] groups;
        private final Map<String, BlockState> states = new ConcurrentHashMap<>();
        /** Table mode (see the class comment), else null. */
        private final @Nullable ModelTable modelTable;
        /** Thin fences: the position index of each side (north, east, south, west), else null. */
        private final int @Nullable [] thinFenceSides;

        Rule(int[][] positions, int @Nullable [] metaClasses, Map<Key, Group>[] groups, boolean thinFence) {
            this(positions, metaClasses, groups, thinFence, null);
        }

        Rule(int[][] positions, int @Nullable [] metaClasses, Map<Key, Group>[] groups, boolean thinFence,
             @Nullable ModelTable modelTable) {
            this.modelTable = modelTable;
            this.positions = positions;
            this.metaClasses = metaClasses;
            this.groups = groups;
            this.thinFenceSides = thinFence ? thinFenceSides(positions) : null;
        }

        private static final int[][] SIDES = {{0, 0, -1}, {1, 0, 0}, {0, 0, 1}, {-1, 0, 0}};
        private static final String[] SIDE_NAMES = {"north", "east", "south", "west"};
        /** How far a thin fence's vertical run is followed (BTA: to the end). */
        private static final int MAX_RUN = 512;

        private static int @Nullable [] thinFenceSides(int[][] positions) {
            int[] sides = new int[4];
            for (int d = 0; d < 4; d++) {
                sides[d] = -1;
                for (int i = 0; i < positions.length; i++) {
                    if (java.util.Arrays.equals(positions[i], SIDES[d])) sides[d] = i;
                }
                if (sides[d] < 0) return null;
            }
            return sides;
        }

        /** BTA's {@code canConnectTo}: whether the block at offset {@code oy} (above or below) connects to side {@code d}. */
        private boolean connects(Neighbours neighbours, int oy, int d) {
            int i = thinFenceSides[d];
            int[] p = positions[i];
            BlockState neighbour = neighbours.get(p[0], p[1] + oy, p[2]);
            Group group = groups[i].get(neighbour.getId());
            return group != null && group.get(meta(neighbour)) != 0;
        }

        /** BTA's {@code BlockLogicFenceThin.shouldDrawColumn_do}: anything but a straight line. */
        private boolean column(Neighbours neighbours, int oy) {
            boolean north = connects(neighbours, oy, 0), east = connects(neighbours, oy, 1);
            boolean south = connects(neighbours, oy, 2), west = connects(neighbours, oy, 3);
            boolean lineNorthSouth = north && south, lineEastWest = east && west;
            return !lineNorthSouth && !lineEastWest
                    || lineNorthSouth && lineEastWest
                    || lineNorthSouth && (east || west)
                    || lineEastWest && (north || south);
        }

        /** BTA's {@code shouldDrawColumn}: also when any block of the same kind in the vertical run needs one. */
        private boolean post(Neighbours neighbours, Key id) {
            if (column(neighbours, 0)) return true;
            int top = 0;
            while (top < MAX_RUN && neighbours.get(0, top + 1, 0).getId().equals(id)) top++;
            for (int oy = top; oy > -MAX_RUN && (oy == 0 || neighbours.get(0, oy, 0).getId().equals(id)); oy--) {
                if (oy != 0 && column(neighbours, oy)) return true;
            }
            return false;
        }

        private BlockState resolveThinFence(Neighbours neighbours, BlockState state) {
            Key id = state.getId();
            boolean sameAbove = neighbours.get(0, 1, 0).getId().equals(id);
            StringBuilder code = new StringBuilder(5);
            for (int d = 0; d < 4; d++) {
                code.append(!connects(neighbours, 0, d) ? 'n' : sameAbove && connects(neighbours, 1, d) ? 's' : 't');
            }
            code.append(post(neighbours, id) ? 'p' : '-');
            return states.computeIfAbsent(code.toString(), c -> {
                Map<String, String> properties = new HashMap<>();
                for (int d = 0; d < 4; d++) {
                    properties.put(SIDE_NAMES[d], c.charAt(d) == 'n' ? "none" : c.charAt(d) == 's' ? "side" : "top");
                }
                properties.put("post", Boolean.toString(c.charAt(4) == 'p'));
                return new BlockState(id, properties);
            });
        }

        /** The variant code of the block with the neighbours it has ({@code <class>.<group>.<group>...}). */
        public String code(Neighbours neighbours, BlockState state) {
            int meta = meta(state);
            int metaClass = metaClasses == null ? 0 : meta >= 0 && meta < metaClasses.length ? metaClasses[meta] : 0;
            StringBuilder code = new StringBuilder(2 + positions.length * 2).append(metaClass);
            for (int i = 0; i < positions.length; i++) {
                int[] p = positions[i];
                BlockState neighbour = neighbours.get(p[0], p[1], p[2]);
                Group group = groups[i].get(neighbour.getId());
                code.append('.').append(group == null ? 0 : group.get(meta(neighbour)));
            }
            return code.toString();
        }

        BlockState resolve(Neighbours neighbours, BlockState state) {
            if (thinFenceSides != null) return resolveThinFence(neighbours, state);
            if (modelTable != null) {
                int model = modelTable.model(this, neighbours, state);
                return modelTable.states.computeIfAbsent(model, m -> new BlockState(state.getId(), Map.of("m", Integer.toString(m))));
            }
            return states.computeIfAbsent(code(neighbours, state), code -> new BlockState(state.getId(), Map.of("n", code)));
        }

        @SuppressWarnings("unchecked")
        static Rule parse(JsonObject json) {
            JsonArray positionsJson = json.getAsJsonArray("positions");
            int[][] positions = new int[positionsJson.size()][];
            for (int i = 0; i < positions.length; i++) {
                JsonArray p = positionsJson.get(i).getAsJsonArray();
                positions[i] = new int[] {p.get(0).getAsInt(), p.get(1).getAsInt(), p.get(2).getAsInt()};
            }

            int[] metaClasses = json.has("metaClasses") ? ints(json.getAsJsonArray("metaClasses")) : null;

            JsonArray groupsJson = json.getAsJsonArray("groups");
            Map<Key, Group>[] groups = new Map[positions.length];
            for (int i = 0; i < positions.length; i++) {
                Map<Key, Group> map = new HashMap<>();
                if (i < groupsJson.size()) {
                    for (Map.Entry<String, JsonElement> e : groupsJson.get(i).getAsJsonObject().entrySet()) {
                        JsonElement value = e.getValue();
                        Group group = value.isJsonArray()
                                ? new Group(0, ints(value.getAsJsonArray()))
                                : new Group(value.getAsInt(), null);
                        map.put(Key.parse(e.getKey()), group);
                    }
                }
                groups[i] = map;
            }
            boolean thinFence = json.has("thinFence") && json.get("thinFence").getAsBoolean();
            ModelTable modelTable = json.has("table") ? ModelTable.parse(json) : null;
            return new Rule(positions, metaClasses, groups, thinFence, modelTable);
        }

        private int metaClass(int meta) {
            return metaClasses == null ? 0 : meta >= 0 && meta < metaClasses.length ? metaClasses[meta] : 0;
        }

        /** The model of every combination, by meta class (see the class comment). */
        static final class ModelTable {
            private final Map<Integer, Integer> classIndex = new HashMap<>();
            private final int[] groupCounts;
            private final int combinations;
            private final int[] models;
            private final Map<Integer, BlockState> states = new ConcurrentHashMap<>();
            // compacted table (see the class comment), else null
            private final int @Nullable [][] clusters;
            private final int @Nullable [] classCounts;
            private final int @Nullable [][][] classes; // [classIndex][cluster][assignment]

            ModelTable(int[] tableClasses, int[] groupCounts, int[] models) {
                this(tableClasses, groupCounts, models, null, null, null);
            }

            ModelTable(int[] tableClasses, int[] groupCounts, int[] models,
                       int @Nullable [][] clusters, int @Nullable [] classCounts, int @Nullable [][][] classes) {
                for (int i = 0; i < tableClasses.length; i++) classIndex.putIfAbsent(tableClasses[i], i);
                this.groupCounts = groupCounts;
                int product = 1;
                for (int count : clusters == null ? groupCounts : classCounts) product *= count;
                this.combinations = product;
                this.models = models;
                this.clusters = clusters;
                this.classCounts = classCounts;
                this.classes = classes;
            }

            int model(Rule rule, Neighbours neighbours, BlockState state) {
                int meta = meta(state);
                // without metaClasses every meta is one class: the table's first
                Integer index = rule.metaClasses == null ? Integer.valueOf(0) : classIndex.get(rule.metaClass(meta));
                if (index == null || groupCounts.length != rule.positions.length) return -1;
                int[] groups = new int[rule.positions.length];
                for (int i = 0; i < rule.positions.length; i++) {
                    int[] p = rule.positions[i];
                    BlockState neighbour = neighbours.get(p[0], p[1], p[2]);
                    Group group = rule.groups[i].get(neighbour.getId());
                    int g = group == null ? 0 : group.get(meta(neighbour));
                    if (g < 0 || g >= groupCounts[i]) return -1;
                    groups[i] = g;
                }
                int combination = 0, stride = 1;
                if (clusters == null) {
                    for (int i = 0; i < groups.length; i++) {
                        combination += groups[i] * stride;
                        stride *= groupCounts[i];
                    }
                } else {
                    if (index >= classes.length) return -1;
                    for (int c = 0; c < clusters.length; c++) {
                        int assignment = 0, s = 1;
                        for (int i : clusters[c]) {
                            assignment += groups[i] * s;
                            s *= groupCounts[i];
                        }
                        int[] classOf = classes[index][c];
                        if (assignment >= classOf.length) return -1;
                        combination += classOf[assignment] * stride;
                        stride *= classCounts[c];
                    }
                }
                long at = (long) index * combinations + combination;
                return at < models.length ? models[(int) at] : -1;
            }

            static ModelTable parse(JsonObject json) {
                int[] tableClasses = ints(json.getAsJsonArray("tableClasses"));
                int[] groupCounts = ints(json.getAsJsonArray("groupCounts"));
                JsonObject table = json.getAsJsonObject("table");
                int bits = table.has("bits") ? table.get("bits").getAsInt() : 16;
                java.nio.ByteBuffer data = java.nio.ByteBuffer.wrap(java.util.Base64.getDecoder().decode(table.get("data").getAsString()))
                        .order(java.nio.ByteOrder.LITTLE_ENDIAN);
                int[] models = new int[data.remaining() / (bits == 32 ? 4 : 2)];
                for (int i = 0; i < models.length; i++) models[i] = bits == 32 ? data.getInt() : Short.toUnsignedInt(data.getShort());
                if (!json.has("clusters")) return new ModelTable(tableClasses, groupCounts, models);
                JsonArray clustersJson = json.getAsJsonArray("clusters");
                int[][] clusters = new int[clustersJson.size()][];
                int[] classCounts = new int[clusters.length];
                int[][][] classes = new int[tableClasses.length][clusters.length][];
                for (int c = 0; c < clusters.length; c++) {
                    JsonObject cluster = clustersJson.get(c).getAsJsonObject();
                    clusters[c] = ints(cluster.getAsJsonArray("positions"));
                    for (int i : clusters[c]) {
                        if (i < 0 || i >= groupCounts.length) throw new IllegalArgumentException("cluster position out of range: " + i);
                    }
                    classCounts[c] = cluster.get("classCount").getAsInt();
                    JsonArray byClass = cluster.getAsJsonArray("classes");
                    for (int k = 0; k < tableClasses.length; k++) {
                        classes[k][c] = ints(byClass.get(Math.min(k, byClass.size() - 1)).getAsJsonArray());
                        for (int v : classes[k][c]) {
                            if (v < 0 || v >= classCounts[c]) throw new IllegalArgumentException("class out of range: " + v);
                        }
                    }
                }
                return new ModelTable(tableClasses, groupCounts, models, clusters, classCounts, classes);
            }
        }

        private static int[] ints(JsonArray array) {
            int[] out = new int[array.size()];
            for (int i = 0; i < out.length; i++) out[i] = array.get(i).getAsInt();
            return out;
        }

    }

}
