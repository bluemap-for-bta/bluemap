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
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import de.bluecolored.bluemap.core.logger.Logger;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.ResourcePack;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.blockstate.Variant;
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
import java.util.function.Consumer;

/**
 * Blocks whose look depends on their block entity's saved data ({@code btaBlockEntities.json},
 * written by the client export). For each field a rule names, the saved value becomes a block state property, which
 * the block's (multipart) blockstate picks its models by. Values the export didn't record, and blocks without saved
 * data, get the field's default. A rule can also attach models, text and pixel images to the block, picked by the
 * saved data ({@link ModelAttachment}, {@link TextAttachment}, {@link PixelsAttachment}).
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
            Key key = Key.parse(entry.getKey());
            if (rules.containsKey(key)) continue;
            try {
                rules.put(key, Rule.parse(entry.getValue().getAsJsonObject()));
            } catch (RuntimeException ex) { // one bad rule: that block falls back, the others still load
                Logger.global.logWarning("Invalid rule for " + key.getFormatted() + " in " + file + ": " + ex);
            }
        }
    }

    public boolean isEmpty() {
        return rules.isEmpty();
    }

    /** The state to pick the block's model with: {@code state} with the rule's properties added, if a rule applies. */
    public BlockState resolve(BlockAccess block, BlockState state) {
        if (rules.isEmpty()) return state;
        Rule rule = rules.get(state.getId());
        if (rule == null || rule.fields.length == 0) return state;
        return rule.resolve(block.getBtaBlockEntity(), state);
    }

    /** Adds the models the block's saved data attaches (see {@link ModelAttachment}, {@link TextAttachment}, {@link PixelsAttachment}). */
    public void addAttachments(BlockAccess block, BlockState resolvedState, ResourcePack pack, Consumer<Variant> out) {
        if (rules.isEmpty()) return;
        Rule rule = rules.get(resolvedState.getId());
        if (rule == null || (rule.models.length == 0 && rule.texts.length == 0 && rule.pixels.length == 0)) return;
        BtaCompound blockEntity = block.getBtaBlockEntity();
        if (blockEntity == null) return;
        for (ModelAttachment attachment : rule.models) {
            Variant variant = attachment.variant(blockEntity, resolvedState);
            if (variant != null) out.accept(variant);
        }
        for (TextAttachment text : rule.texts) {
            Variant variant = text.variant(blockEntity, resolvedState, pack);
            if (variant != null) out.accept(variant);
        }
        for (PixelsAttachment pixels : rule.pixels) {
            Variant variant = pixels.variant(blockEntity, resolvedState, pack);
            if (variant != null) out.accept(variant);
        }
    }

    /** Textures the rules draw with (pixel images use a plain white one): kept when the pack's textures are filtered. */
    public Set<Key> getUsedTextures() {
        Set<Key> used = new HashSet<>();
        for (Rule rule : rules.values()) for (PixelsAttachment p : rule.pixels) used.add(p.texture);
        return used;
    }

    /**
     * A saved field; {@code paths}: one path, or several ({@code "A+B"} in the file) whose values are joined with
     * {@code /} (e.g. a block id and its data); a later part that is missing counts as 0.
     */
    record Field(String property, FieldPath[] paths, String defaultValue, Set<String> values) {

        @Nullable String read(BtaCompound blockEntity) {
            String first = paths[0].read(blockEntity);
            if (first == null || paths.length == 1) return first;
            StringBuilder value = new StringBuilder(first);
            for (int i = 1; i < paths.length; i++) {
                String part = paths[i].read(blockEntity);
                value.append('/').append(part == null ? "0" : part);
            }
            return value.toString();
        }

        /** The value to use: the saved one if recorded, else (joined values) the first part with the others 0, else the default. */
        String pick(@Nullable String value) {
            if (value == null) return defaultValue;
            if (values.contains(value)) return value;
            int slash = value.indexOf('/');
            if (slash > 0) {
                String zeros = value.substring(0, slash) + "/0".repeat(paths.length - 1);
                if (values.contains(zeros)) return zeros;
            }
            return defaultValue;
        }

        static Field parse(JsonObject json) {
            Set<String> values = new HashSet<>();
            for (JsonElement v : json.getAsJsonArray("values")) values.add(v.getAsString());
            String[] parts = json.get("path").getAsString().split("\\+");
            FieldPath[] paths = new FieldPath[parts.length];
            for (int p = 0; p < parts.length; p++) paths[p] = FieldPath.parse(parts[p]);
            return new Field(json.get("property").getAsString(), paths, json.get("default").getAsString(), values);
        }
    }

    public static final class Rule {

        private final Field[] fields;
        private final ModelAttachment[] models;
        private final TextAttachment[] texts;
        private final PixelsAttachment[] pixels;
        private final Map<ResolvedKey, BlockState> states = new ConcurrentHashMap<>();

        /** The state the rule was applied to and the values picked for its fields. */
        private record ResolvedKey(BlockState state, List<String> values) {}

        private Rule(Field[] fields, ModelAttachment[] models, TextAttachment[] texts, PixelsAttachment[] pixels) {
            this.fields = fields;
            this.models = models;
            this.texts = texts;
            this.pixels = pixels;
        }

        BlockState resolve(@Nullable BtaCompound blockEntity, BlockState state) {
            String[] values = new String[fields.length];
            for (int i = 0; i < fields.length; i++) {
                String value = blockEntity == null ? null : fields[i].read(blockEntity);
                values[i] = fields[i].pick(value);
            }
            return states.computeIfAbsent(new ResolvedKey(state, Arrays.asList(values)), k -> {
                Map<String, String> properties = new HashMap<>(state.getProperties());
                for (int i = 0; i < fields.length; i++) properties.put(fields[i].property(), values[i]);
                return new BlockState(state.getId(), properties);
            });
        }

        static Rule parse(JsonObject json) {
            List<Field> fields = new ArrayList<>();
            if (json.has("fields")) {
                for (JsonElement element : json.getAsJsonArray("fields")) fields.add(Field.parse(element.getAsJsonObject()));
            }
            List<ModelAttachment> models = new ArrayList<>();
            List<TextAttachment> texts = new ArrayList<>();
            List<PixelsAttachment> pixels = new ArrayList<>();
            if (json.has("attachments")) {
                for (JsonElement element : json.getAsJsonArray("attachments")) {
                    JsonObject a = element.getAsJsonObject();
                    String type = a.has("type") ? a.get("type").getAsString() : "model";
                    switch (type) {
                        case "text" -> texts.add(TextAttachment.parse(a));
                        case "pixels" -> pixels.add(new PixelsAttachment(a));
                        case "model" -> models.add(ModelAttachment.parse(a));
                        default -> {} // a newer kind: ignored
                    }
                }
            }
            return new Rule(fields.toArray(Field[]::new), models.toArray(ModelAttachment[]::new), texts.toArray(TextAttachment[]::new),
                    pixels.toArray(PixelsAttachment[]::new));
        }

    }

}
