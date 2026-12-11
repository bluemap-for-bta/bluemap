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
package de.bluecolored.bluemap.core.resources.pack.resourcepack.blockstate;

import com.google.gson.Gson;
import com.google.gson.annotations.JsonAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import de.bluecolored.bluemap.core.resources.adapter.AbstractTypeAdapterFactory;
import de.bluecolored.bluemap.core.world.BlockState;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.IntStream;

@SuppressWarnings("FieldMayBeFinal")
@AllArgsConstructor
@NoArgsConstructor(access = AccessLevel.PRIVATE)
@JsonAdapter(Multipart.Adapter.class)
public class Multipart {

    private static final int[] NONE = new int[0]; // BlueMap for BTA
    private static final int INDEX_MIN_PARTS = 32; // BlueMap for BTA

    @Getter
    private VariantSet[] parts = new VariantSet[0];
    private transient volatile Index index; // BlueMap for BTA: see Index

    /**
     * BlueMap for BTA: the parts by the value of one property, so a block with many parts (a flower jar has one per
     * plant, a statue hundreds of armour pieces) only tests those that can match: the property whose largest set of
     * candidates is smallest. Built on first use; blocks with few parts keep the plain loop.
     */
    private record Index(String key, Map<String, int[]> byValue, int[] always) {}

    public void forEach(Consumer<Variant> consumer) {
        for (VariantSet part : parts) {
            part.forEach(consumer);
        }
    }

    public void forEach(BlockState blockState, int x, int y, int z, Consumer<Variant> consumer) {
        Index index = index();
        if (index.key == null) {
            for (VariantSet part : parts) {
                if (part.getCondition().matches(blockState)) {
                    part.forEach(x, y, z, consumer);
                }
            }
            return;
        }
        // the parts that can match: those without a condition on the key, and those listing the block's value (both
        // ascending, merged so the parts keep their order)
        String value = blockState.getProperties().get(index.key);
        int[] always = index.always, listed = value == null ? NONE : index.byValue.getOrDefault(value, NONE);
        int a = 0, l = 0;
        while (a < always.length || l < listed.length) {
            int i = l >= listed.length || (a < always.length && always[a] < listed[l]) ? always[a++] : listed[l++];
            VariantSet part = parts[i];
            if (part.getCondition().matches(blockState)) part.forEach(x, y, z, consumer);
        }
    }

    private Index index() {
        Index index = this.index;
        if (index != null) return index;
        index = new Index(null, Map.of(), NONE);
        if (parts.length >= INDEX_MIN_PARTS) {
            Map<String, Map<String, List<Integer>>> byKey = new HashMap<>();
            for (int i = 0; i < parts.length; i++) {
                for (Map.Entry<String, Set<String>> e : terms(parts[i].getCondition()).entrySet()) {
                    Map<String, List<Integer>> byValue = byKey.computeIfAbsent(e.getKey(), k -> new HashMap<>());
                    for (String v : e.getValue()) byValue.computeIfAbsent(v, k -> new ArrayList<>()).add(i);
                }
            }
            int best = parts.length;
            for (Map.Entry<String, Map<String, List<Integer>>> e : byKey.entrySet()) {
                Set<Integer> listed = new HashSet<>();
                int largest = 0;
                for (List<Integer> l : e.getValue().values()) {
                    listed.addAll(l);
                    largest = Math.max(largest, l.size());
                }
                int cost = parts.length - listed.size() + largest;
                if (cost < best) {
                    best = cost;
                    Map<String, int[]> byValue = new HashMap<>();
                    e.getValue().forEach((v, l) -> byValue.put(v, l.stream().mapToInt(Integer::intValue).toArray()));
                    int[] always = IntStream.range(0, parts.length).filter(i -> !listed.contains(i)).toArray();
                    index = new Index(e.getKey(), byValue, always);
                }
            }
        }
        this.index = index;
        return index;
    }

    /** The values a condition requires per property, for the properties it names directly (in an AND, or alone). */
    private static Map<String, Set<String>> terms(BlockStateCondition condition) {
        Map<String, Set<String>> out = new HashMap<>();
        BlockStateCondition[] all = condition instanceof BlockStateCondition.And and
                ? and.conditions : new BlockStateCondition[] {condition};
        for (BlockStateCondition c : all) {
            if (c instanceof BlockStateCondition.Property p) out.put(p.getKey(), Set.of(p.getValue()));
            else if (c instanceof BlockStateCondition.PropertySet p) out.put(p.getKey(), p.getPossibleValues());
        }
        return out;
    }

    static class Adapter extends AbstractTypeAdapterFactory<Multipart> {

        public Adapter() {
            super(Multipart.class);
        }

        @Override
        public Multipart read(JsonReader in, Gson gson) throws IOException {
            List<VariantSet> parts = new ArrayList<>();

            in.beginArray();
            while (in.hasNext()) {
                VariantSet variantSet = null;
                BlockStateCondition condition = null;

                in.beginObject();
                while (in.hasNext()) {
                    String key = in.nextName();
                    switch (key) {
                        case "when" -> condition = readCondition(in);
                        case "apply" -> variantSet = gson.fromJson(in, VariantSet.class);
                        default -> in.skipValue();
                    }
                }
                in.endObject();

                if (variantSet == null) continue;
                if (condition != null) variantSet.setCondition(condition);
                parts.add(variantSet);
            }
            in.endArray();

            Multipart result = new Multipart();
            result.parts = parts.toArray(VariantSet[]::new);
            return result;
        }

        public BlockStateCondition readCondition(JsonReader in) throws IOException {
            List<BlockStateCondition> andConditions = new ArrayList<>();
            in.beginObject();
            while (in.hasNext()) {
                String name = in.nextName();
                switch (name) {
                    case JSON_COMMENT -> in.skipValue();
                    case "OR" -> {
                        List<BlockStateCondition> orConditions = new ArrayList<>();
                        in.beginArray();
                        while (in.hasNext()) {
                            orConditions.add(readCondition(in));
                        }
                        in.endArray();
                        andConditions.add(
                                BlockStateCondition.or(orConditions.toArray(new BlockStateCondition[0])));
                    }
                    case "AND" -> {
                        List<BlockStateCondition> andArray = new ArrayList<>();
                        in.beginArray();
                        while (in.hasNext()) {
                            andArray.add(readCondition(in));
                        }
                        in.endArray();
                        andConditions.add(
                                BlockStateCondition.and(andArray.toArray(new BlockStateCondition[0])));
                    }
                    default -> {
                        String[] values = nextStringOrBoolean(in).split("\\|");
                        andConditions.add(BlockStateCondition.property(name, values));
                    }
                }
            }
            in.endObject();

            // BlueMap for BTA: an empty "when" applies always (as in Minecraft); and() needs at least one condition
            if (andConditions.isEmpty()) return BlockStateCondition.all();
            return BlockStateCondition.and(andConditions.toArray(new BlockStateCondition[0]));
        }

        private String nextStringOrBoolean(JsonReader in) throws IOException {
            if (in.peek() == JsonToken.BOOLEAN) return Boolean.toString(in.nextBoolean());
            return in.nextString();
        }

    }

}
