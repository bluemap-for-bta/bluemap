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

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import de.bluecolored.bluemap.core.util.Key;
import de.bluecolored.bluemap.core.world.BlockState;
import de.bluecolored.bluemap.core.world.block.BlockAccess;
import de.bluecolored.bluemap.core.world.bta.nbt.BtaCompound;
import org.jetbrains.annotations.Nullable;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * BlueMap for BTA: blocks whose look depends on their tile entity's saved data ({@code btaBlockEntities.json},
 * written by the client export). For each field a rule names, the saved value becomes a block state property, which
 * the block's (multipart) blockstate picks its models by. Values the export didn't record, and blocks without saved
 * data, get the field's default.
 * <pre>
 * "minecraft:block/statue_stone_lower": {
 *   "fields": [{"property": "pose", "path": "Pose", "default": "0", "values": ["0", "1", ...]}]
 * }
 * </pre>
 * {@code path}: keys separated by dots; {@code Key[Name=Value]} picks the first compound in the list {@code Key} whose
 * {@code Name} is {@code Value}. Whole numbers read as decimal text, strings as they are.
 */
public class BtaBlockEntityRules {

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

    /** The state to pick the block's model with: {@code state} with the rule's properties added, if a rule applies. */
    public BlockState resolve(BlockAccess block, BlockState state) {
        if (rules.isEmpty()) return state;
        Rule rule = rules.get(state.getId());
        if (rule == null) return state;
        return rule.resolve(block.getBtaTileEntity(), state);
    }

    record Field(String property, String[] path, String defaultValue, Set<String> values) {}

    public static final class Rule {

        private final Field[] fields;
        private final Map<String, BlockState> states = new ConcurrentHashMap<>();

        Rule(Field[] fields) {
            this.fields = fields;
        }

        BlockState resolve(@Nullable BtaCompound tileEntity, BlockState state) {
            StringBuilder key = new StringBuilder(state.toString());
            String[] values = new String[fields.length];
            for (int i = 0; i < fields.length; i++) {
                String value = tileEntity == null ? null : value(tileEntity, fields[i].path());
                values[i] = value != null && fields[i].values().contains(value) ? value : fields[i].defaultValue();
                key.append('|').append(values[i]);
            }
            return states.computeIfAbsent(key.toString(), k -> {
                Map<String, String> properties = new HashMap<>(state.getProperties());
                for (int i = 0; i < fields.length; i++) properties.put(fields[i].property(), values[i]);
                return new BlockState(state.getId(), properties);
            });
        }

        /** The saved value at a path as text, or null. */
        static @Nullable String value(BtaCompound compound, String[] path) {
            Object current = compound;
            for (String segment : path) {
                if (!(current instanceof BtaCompound c)) return null;
                int bracket = segment.indexOf('[');
                if (bracket < 0) {
                    current = c.get(segment);
                    continue;
                }
                String list = segment.substring(0, bracket);
                String[] select = segment.substring(bracket + 1, segment.length() - 1).split("=", 2);
                current = null;
                for (BtaCompound element : c.getCompoundList(list)) {
                    Object v = element.get(select[0]);
                    if (v != null && select.length == 2 && select[1].equals(text(v))) {
                        current = element;
                        break;
                    }
                }
            }
            return current == null ? null : text(current);
        }

        private static @Nullable String text(Object value) {
            if (value instanceof Byte || value instanceof Short || value instanceof Integer || value instanceof Long)
                return Long.toString(((Number) value).longValue());
            if (value instanceof String s) return s;
            return null;
        }

        static Rule parse(JsonObject json) {
            JsonArray fieldsJson = json.getAsJsonArray("fields");
            List<Field> fields = new ArrayList<>();
            for (JsonElement element : fieldsJson) {
                JsonObject f = element.getAsJsonObject();
                Set<String> values = new HashSet<>();
                for (JsonElement v : f.getAsJsonArray("values")) values.add(v.getAsString());
                fields.add(new Field(f.get("property").getAsString(), f.get("path").getAsString().split("\\.(?![^\\[]*\\])"),
                        f.get("default").getAsString(), values));
            }
            return new Rule(fields.toArray(Field[]::new));
        }

    }

}
