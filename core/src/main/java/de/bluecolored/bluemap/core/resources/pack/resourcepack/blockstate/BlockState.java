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

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.NoArgsConstructor;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;

@SuppressWarnings({"FieldMayBeFinal", "unused"})
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public class BlockState {

    private Variants variants = null;
    private Multipart multipart = null;
    /**
     * BlueMap for BTA: a y rotation (degrees) by meta value, applied to every variant the block uses, e.g.
     * {@code {"22.5": "1|17|33", "45": "2|18|34"}}: a sign or statue's parts are then listed once, not once per facing.
     */
    @com.google.gson.annotations.SerializedName("btaYRotation") // the resource Gson otherwise expects bta_y_rotation
    private java.util.Map<String, String> btaYRotation = null;
    private transient float @Nullable [] yRotationByMeta;

    public BlockState(Variants variants){
        this.variants = variants;
    }

    public BlockState(Multipart multipart){
        this.multipart = multipart;
    }

    @Nullable
    public Variants getVariants() {
        return variants;
    }

    @Nullable
    public Multipart getMultipart() {
        return multipart;
    }

    public void forEach(Consumer<Variant> consumer) {
        if (variants != null) variants.forEach(consumer);
        if (multipart != null) multipart.forEach(consumer);
    }

    public void forEach(de.bluecolored.bluemap.core.world.BlockState blockState, int x, int y, int z, Consumer<Variant> consumer) {
        float rotation = yRotation(blockState);
        if (rotation != 0) {
            Consumer<Variant> plain = consumer;
            consumer = variant -> plain.accept(variant.rotatedY(rotation));
        }
        if (variants != null) variants.forEach(blockState, x, y, z, consumer);
        if (multipart != null) multipart.forEach(blockState, x, y, z, consumer);
    }

    private float yRotation(de.bluecolored.bluemap.core.world.BlockState blockState) {
        if (btaYRotation == null) return 0;
        float[] byMeta = yRotationByMeta;
        if (byMeta == null) {
            byMeta = new float[256];
            for (java.util.Map.Entry<String, String> e : btaYRotation.entrySet()) {
                float angle;
                try {
                    angle = Float.parseFloat(e.getKey());
                } catch (NumberFormatException ex) {
                    continue;
                }
                for (String meta : e.getValue().split("\\|")) {
                    try {
                        int m = Integer.parseInt(meta.trim());
                        if (m >= 0 && m < byMeta.length) byMeta[m] = angle;
                    } catch (NumberFormatException ignored) {}
                }
            }
            yRotationByMeta = byMeta;
        }
        String meta = blockState.getProperties().get("meta");
        if (meta == null) return 0;
        try {
            int m = Integer.parseInt(meta);
            return m >= 0 && m < byMeta.length ? byMeta[m] : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

}
