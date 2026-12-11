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

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.blockstate.Variant;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.model.Model;
import de.bluecolored.bluemap.core.util.math.MatrixM4f;
import de.bluecolored.bluemap.core.world.BlockState;
import de.bluecolored.bluemap.core.world.bta.nbt.BtaCompound;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A model placed by a transform, picked by saved data: e.g. the item a statue holds, at its hand. The model is
 * {@code models[<value at path>/<value at variantPath>]} or else {@code models[<value at path>]}; the transform
 * is the first of {@code transforms} whose {@code when} matches the block's (resolved) properties ({@code a|b}:
 * either). {@code matrix}: 4x4, row-major, block units.
 */
final class ModelAttachment {

    final FieldPath path;
    final @Nullable FieldPath variantPath;
    final Map<String, ResourcePath<Model>> models;
    final List<Map<String, Set<String>>> conditions;
    final List<MatrixM4f> matrices;
    private final Map<String, Variant> variants = new ConcurrentHashMap<>();

    ModelAttachment(FieldPath path, @Nullable FieldPath variantPath, Map<String, ResourcePath<Model>> models,
                    List<Map<String, Set<String>>> conditions, List<MatrixM4f> matrices) {
        this.path = path;
        this.variantPath = variantPath;
        this.models = models;
        this.conditions = conditions;
        this.matrices = matrices;
    }

    @Nullable Variant variant(BtaCompound blockEntity, BlockState state) {
        String value = path.read(blockEntity);
        if (value == null) return null;
        String key = value;
        if (variantPath != null) {
            String sub = variantPath.read(blockEntity);
            if (sub != null && models.containsKey(value + "/" + sub)) key = value + "/" + sub;
        }
        if (!models.containsKey(key)) return null;
        int transform = StateConditions.firstMatch(conditions, state);
        if (transform < 0) return null;
        String modelKey = key;
        return variants.computeIfAbsent(modelKey + "@" + transform, k -> new Variant(models.get(modelKey), matrices.get(transform)));
    }

    static ModelAttachment parse(JsonObject json) {
        Map<String, ResourcePath<Model>> models = new HashMap<>();
        for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("models").entrySet())
            models.put(e.getKey(), new ResourcePath<>(e.getValue().getAsString()));
        List<Map<String, Set<String>>> conditions = new ArrayList<>();
        List<MatrixM4f> matrices = new ArrayList<>();
        for (JsonElement element : json.getAsJsonArray("transforms")) {
            JsonObject t = element.getAsJsonObject();
            JsonArray m = t.getAsJsonArray("matrix");
            float[] f = new float[16];
            for (int i = 0; i < 16; i++) f[i] = m.get(i).getAsFloat();
            conditions.add(StateConditions.parse(t.getAsJsonObject("when")));
            matrices.add(new MatrixM4f().set(f[0], f[1], f[2], f[3], f[4], f[5], f[6], f[7], f[8], f[9], f[10], f[11],
                    f[12], f[13], f[14], f[15]));
        }
        return new ModelAttachment(FieldPath.parse(json.get("path").getAsString()),
                json.has("variantPath") ? FieldPath.parse(json.get("variantPath").getAsString()) : null, models, conditions, matrices);
    }

}
