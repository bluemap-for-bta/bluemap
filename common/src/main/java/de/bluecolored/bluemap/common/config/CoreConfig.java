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
package de.bluecolored.bluemap.common.config;

import lombok.Getter;
import org.spongepowered.configurate.objectmapping.ConfigSerializable;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

@SuppressWarnings({"FieldMayBeFinal", "FieldCanBeLocal"})
@ConfigSerializable
@Getter
public class CoreConfig {

    private int renderThreadCount = 1;

    private int renderThreadPriority = Thread.NORM_PRIORITY;

    private int updateCooldown = 10;
    private int fullUpdateInterval = 1440;
    private int regionFileCheckInterval = 5;

    private Path data = Path.of("bluemap");
    // BlueMap for BTA: off, the exported pack covers mod blocks (see core.conf)
    private boolean scanForModResources = false;
    // BlueMap for BTA: dimensions (e.g. "minecraft:drift") that don't get a map when they first appear
    private List<String> skipNewDimensions = List.of();
    // BlueMap for BTA: a log summary every 10 minutes of how quickly changes reach the map
    private boolean liveUpdateStats = false;

    private LogConfig log = new LogConfig();

    public Duration getUpdateCooldown() {
        return Duration.ofSeconds(updateCooldown);
    }

    public Duration getFullUpdateInterval() {
        return Duration.ofMinutes(fullUpdateInterval);
    }

    public Duration getRegionFileCheckInterval() {
        return Duration.ofMinutes(regionFileCheckInterval);
    }

    public int resolveRenderThreadCount() {
        if (renderThreadCount > 0) return renderThreadCount;
        return Math.max(Runtime.getRuntime().availableProcessors() + renderThreadCount, 1);
    }

    @ConfigSerializable
    @Getter
    public static class LogConfig {

        private String file = null;
        private boolean append = false;

    }

}
