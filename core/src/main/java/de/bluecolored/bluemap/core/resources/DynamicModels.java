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

import com.github.benmanes.caffeine.cache.Cache;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.ResourcePack;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.blockstate.Variant;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.model.Model;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.model.Quad;
import de.bluecolored.bluemap.core.util.Caches;

import java.util.List;
import java.util.concurrent.TimeUnit;

/** Models built at render time from saved data (text, pixel images). */
final class DynamicModels {

    private DynamicModels() {}

    /**
     * A cache of the models by value: few repeat, so it is small and forgets what isn't drawn for a while (thousands
     * of distinct signs or flags would otherwise hold a model each).
     */
    static Cache<String, Variant> newCache() {
        return Caches.with().maximumSize(256).expireAfterAccess(2, TimeUnit.MINUTES).build();
    }

    /** A model of the quads, prepared like the pack's models. */
    static Variant variant(List<Quad> quads, ResourcePack pack) {
        Model model = Model.ofQuads(quads.toArray(Quad[]::new));
        model.optimize(pack.getTextures());
        model.applyParent(pack.getModels());
        model.calculateProperties(pack.getTextures());
        ResourcePath<Model> path = new ResourcePath<>("bluemap-bta", "dynamic");
        path.setResource(model);
        return new Variant(path, 0, 0, 0);
    }

}
