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
package de.bluecolored.bluemap.common.rendermanager;

import de.bluecolored.bluemap.core.logger.Logger;

import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * BlueMap for BTA: how quickly changes reach the map, summed up in one log line every {@link #SUMMARY_INTERVAL_MINUTES}
 * minutes in which something changed on the map or BTA saved chunks players changed (nothing while idle). Off unless
 * the admin turns on {@code live-update-stats} (core.conf); while off, every method returns at once. Fed by live
 * region updates, the render queue and (in the server mod) BTA's autosaves.
 */
public final class LiveUpdateStats {

    public static final int SUMMARY_INTERVAL_MINUTES = 10;

    private static volatile boolean enabled;

    private static int updates, tiles, reorders;
    private static long waitMillisSum, renderMillisSum, maxTotalMillis;
    private static int autosaves, chunksWritten, limitHits, playersFirst;
    private static final Map<String, Integer> waitingChunks = new TreeMap<>();
    private static boolean playersFirstHookRan;

    private LiveUpdateStats() {}

    public static boolean isEnabled() {
        return enabled;
    }

    public static synchronized void setEnabled(boolean enabled) {
        LiveUpdateStats.enabled = enabled;
        reset();
    }

    /** A live update that changed tiles: waited (cooldown + queue) and rendered (reading chunks + tiles). */
    public static synchronized void recordLiveUpdate(int renderedTiles, long waitMillis, long renderMillis) {
        if (!enabled) return;
        updates++;
        tiles += renderedTiles;
        waitMillisSum += waitMillis;
        renderMillisSum += renderMillis;
        maxTotalMillis = Math.max(maxTotalMillis, waitMillis + renderMillis);
    }

    /** The render queue moved a task near a player to the front. */
    public static synchronized void recordReorder() {
        if (enabled) reorders++;
    }

    /** One BTA autosave of a dimension (server mod). */
    public static synchronized void recordAutosave(String dimension, int written, boolean limitHit, boolean wrotePlayersFirst,
                                             boolean hookRan, int waitingNow) {
        if (!enabled) return;
        autosaves++;
        chunksWritten += written;
        if (limitHit) limitHits++;
        if (wrotePlayersFirst) playersFirst++;
        playersFirstHookRan |= hookRan;
        waitingChunks.put(dimension, waitingNow);
    }

    /**
     * Logs the summary of the last interval and starts a new one. Skipped while idle: autosaves alone (BTA re-saves
     * chunks with entities every 30 s) don't count, only map changes and autosaves of chunks players changed.
     */
    public static synchronized void logSummary() {
        if (!enabled) return;
        if (updates > 0 || playersFirst > 0) {
            StringBuilder line = new StringBuilder("Live updates, last " + SUMMARY_INTERVAL_MINUTES + " min: ");
            if (updates > 0) {
                line.append(updates).append(" updates rendered ").append(tiles).append(" tiles; change to map ")
                        .append(seconds((waitMillisSum + renderMillisSum) / updates)).append(" on average (")
                        .append(seconds(waitMillisSum / updates)).append(" waiting, ")
                        .append(seconds(renderMillisSum / updates)).append(" rendering), at most ")
                        .append(seconds(maxTotalMillis)).append("; ").append(reorders)
                        .append(" moved ahead for players.");
            } else {
                line.append("none.");
            }
            if (autosaves > 0) {
                line.append(" BTA autosaves: ").append(autosaves).append(" wrote ").append(chunksWritten)
                        .append(" chunks, ").append(limitHits).append(" reached maxChunksSavedPerAutosave, ")
                        .append(playersFirst).append(" wrote players' changes first")
                        .append(playersFirstHookRan ? "" : " (players-first order not applied)")
                        .append("; chunks waiting to be saved: ").append(waitingChunks).append(".");
            }
            Logger.global.logInfo(line.toString());
        }
        reset();
    }

    private static String seconds(long millis) {
        return String.format(Locale.ROOT, "%.1f s", millis / 1000.0);
    }

    private static void reset() {
        updates = tiles = reorders = autosaves = chunksWritten = limitHits = playersFirst = 0;
        waitMillisSum = renderMillisSum = maxTotalMillis = 0;
        waitingChunks.clear();
        playersFirstHookRan = false;
    }

}
