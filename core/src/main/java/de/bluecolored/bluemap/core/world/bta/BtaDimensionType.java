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
package de.bluecolored.bluemap.core.world.bta;

import de.bluecolored.bluemap.core.world.DimensionType;
import lombok.Getter;
import lombok.experimental.Accessors;

/**
 * Dimension properties derived from the BTA registry export instead of datapacks.
 */
@Getter
public class BtaDimensionType implements DimensionType {

    @Accessors(fluent = true) private final boolean hasSkylight;
    @Accessors(fluent = true) private final boolean hasCeiling;
    private final float ambientLight;
    private final int minY;
    private final int height;
    private final Long fixedTime;
    private final double coordinateScale;

    BtaDimensionType(BtaRegistry.DimensionInfo info) {
        // BTA's nether is the only dimension with a ceiling and without sky light.
        this.hasSkylight = !info.isHasCeiling();
        this.hasCeiling = info.isHasCeiling();
        this.ambientLight = info.isHasCeiling() ? 0.1f : 0f;
        this.minY = info.getMinY();
        this.height = info.getMaxY() - info.getMinY() + 1;
        this.fixedTime = null;
        // BTA stores how much smaller a dimension is than the overworld (nether 0.125); BlueMap wants the inverse.
        this.coordinateScale = info.getWorldScale() > 0 ? 1.0 / info.getWorldScale() : 1.0;
    }

}
