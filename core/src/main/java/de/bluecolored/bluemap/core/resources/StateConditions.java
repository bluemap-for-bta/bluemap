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

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import de.bluecolored.bluemap.core.world.BlockState;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The block state properties an attachment's transform applies to ({@code "when"} in the pack): per property, the
 * accepted values ({@code a|b}: either). A transform applies if the state has all of them.
 */
final class StateConditions {

    private StateConditions() {}

    static Map<String, Set<String>> parse(JsonObject json) {
        Map<String, Set<String>> conditions = new HashMap<>();
        for (Map.Entry<String, JsonElement> c : json.entrySet())
            conditions.put(c.getKey(), Set.of(c.getValue().getAsString().split("\\|")));
        return conditions;
    }

    /** The index of the first conditions the state's properties match, or -1. */
    static int firstMatch(List<Map<String, Set<String>>> conditions, BlockState state) {
        for (int i = 0; i < conditions.size(); i++) {
            boolean match = true;
            for (Map.Entry<String, Set<String>> condition : conditions.get(i).entrySet()) {
                String actual = state.getProperties().get(condition.getKey());
                if (actual == null || !condition.getValue().contains(actual)) {
                    match = false;
                    break;
                }
            }
            if (match) return i;
        }
        return -1;
    }

}
