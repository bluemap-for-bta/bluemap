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
package de.bluecolored.bluemap.common.plugin;

import com.flowpowered.math.vector.Vector2i;
import com.github.benmanes.caffeine.cache.Cache;
import de.bluecolored.bluemap.common.rendermanager.MapUpdatePreparationTask;
import de.bluecolored.bluemap.common.rendermanager.RenderFocus;
import de.bluecolored.bluemap.common.rendermanager.RenderManager;
import de.bluecolored.bluemap.common.rendermanager.WorldRegionUpdateTask;
import de.bluecolored.bluemap.core.BlueMap;
import de.bluecolored.bluemap.core.logger.Logger;
import de.bluecolored.bluemap.core.map.BmMap;
import de.bluecolored.bluemap.core.util.Caches;
import de.bluecolored.bluemap.core.util.Grid;
import de.bluecolored.bluemap.core.util.WatchService;
import de.bluecolored.bluemap.core.world.World;
import lombok.NonNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Predicate;

import static de.bluecolored.bluemap.core.util.DurationUtil.isPositive;

public class MapUpdateService extends Thread {

    private static final AtomicInteger NEXT_ID = new AtomicInteger(0);

    /** BlueMap for BTA: how long a region update waits before checking again whether its region is still rendering. */
    private static final long WAIT_POLL_MILLIS = 1000;
    private static final long STOPPED_WAIT_POLL_MILLIS = 10000;
    /** BlueMap for BTA: the shortest delay before a changed region is rendered (the save has to finish). */
    private static final long MIN_UPDATE_DELAY_MILLIS = 1000;

    private final BmMap map;
    private final RenderManager renderManager;
    private volatile Instant lastFullUpdate;
    private final Duration fullUpdateInterval;
    private final Duration regionUpdateCooldown;
    private final Duration regionCheckInterval;
    private final WatchService<Vector2i> watchService;

    private volatile boolean closed;
    private boolean checksPaused;

    private final Map<Vector2i, ScheduledFuture<?>> scheduledUpdates;
    /** BlueMap for BTA: when the first not yet rendered change of each region was seen (for LiveUpdateStats). */
    private final Map<Vector2i, Long> firstChangeSeenMillis = new HashMap<>();
    private final Cache<Vector2i, Long> lastUpdateTimes;
    private @Nullable ScheduledFuture<?> fullUpdateTask;

    private final Map<Vector2i, Long> regionFingerprints;
    private @Nullable ScheduledFuture<?> regionCheckTask;

    private final Consumer<String> verboseLog;
    private final Consumer<Instant> onFullUpdate;

    @lombok.Builder
    public MapUpdateService(
            @NonNull RenderManager renderManager,
            @NonNull BmMap map,
            @NonNull Instant lastFullUpdate,
            @NonNull Duration fullUpdateInterval,
            @NonNull Duration regionUpdateCooldown,
            @Nullable Duration regionCheckInterval,
            boolean verbose,
            @Nullable Consumer<Instant> onFullUpdate
    ) throws IOException {
        super("BlueMap-MapUpdateService-" + NEXT_ID.getAndIncrement());
        this.renderManager = renderManager;
        this.map = map;
        this.lastFullUpdate = lastFullUpdate;
        this.fullUpdateInterval = fullUpdateInterval;
        this.regionUpdateCooldown = regionUpdateCooldown;
        this.regionCheckInterval = regionCheckInterval != null ? regionCheckInterval : Duration.ZERO;
        this.closed = false;
        this.scheduledUpdates = new HashMap<>();
        this.lastUpdateTimes = Caches.with()
                .expireAfterWrite(regionUpdateCooldown)
                .build();
        this.regionFingerprints = new HashMap<>();
        this.watchService = map.getWorld().createRegionWatchService();
        this.verboseLog = verbose ? Logger.global::logInfo : Logger.global::logDebug;
        this.onFullUpdate = onFullUpdate != null ? onFullUpdate : unused -> {};
    }

    @Override
    public void run() {
        verboseLog.accept("Started watching map '" + map.getId() + "' for updates...");

        synchronized (this) {
            if (!checksPaused) startChecks();
        }

        try {
            while (!closed)
                this.watchService.take().forEach(this::updateRegion);
        } catch (WatchService.ClosedException ignore) {
        } catch (IOException e) {
            Logger.global.logError("Exception trying to watch map '" + map.getId() + "' for updates.", e);
        } catch (InterruptedException iex) {
            Thread.currentThread().interrupt();
        } finally {
            verboseLog.accept("Stopped watching map '" + map.getId() + "' for updates.");
            if (!closed) {
                Logger.global.logWarning("Region-file watch-service for map '" + map.getId() +
                        "' stopped unexpectedly! (This map might not update automatically from now on)");
            }
        }
    }

    private synchronized void updateRegion(Vector2i regionPos) {
        if (closed) return;

        // BlueMap for BTA: throttle: the first change is rendered right away (after a short delay so the save can finish), later
        // changes within the cooldown are collected into one update when it ends. BTA saves changed chunks every few
        // seconds (autosaveInterval), so an already scheduled update is kept instead of being pushed back by every
        // save; it reads the region as it is when it runs.
        firstChangeSeenMillis.putIfAbsent(regionPos, System.currentTimeMillis());
        ScheduledFuture<?> task = scheduledUpdates.get(regionPos);
        if (task != null && !task.isDone()) return;

        Long lastUpdateTime = lastUpdateTimes.getIfPresent(regionPos);
        if (lastUpdateTime == null) lastUpdateTime = 0L;
        long timeSinceLastUpdate = System.currentTimeMillis() - lastUpdateTime;
        long delay = Math.max(cooldownMillis(regionPos) - timeSinceLastUpdate, MIN_UPDATE_DELAY_MILLIS);

        task = BlueMap.SCHEDULER.schedule(() -> scheduleRegionUpdate(regionPos), delay, TimeUnit.MILLISECONDS);
        scheduledUpdates.put(regionPos, task);
    }

    /**
     * BlueMap for BTA: regions near an online player (see {@link RenderFocus#isNearPlayer}) use half the cooldown, so
     * players' own changes show up sooner; the rest use the full {@code update-cooldown}. Still a throttle: changes
     * during the cooldown are collected into one update.
     */
    private long cooldownMillis(Vector2i regionPos) {
        return effectiveCooldownMillis(regionUpdateCooldown.toMillis(),
                RenderFocus.isNearPlayer(RenderFocus.getPlayerRegions(map), regionPos));
    }

    static long effectiveCooldownMillis(long configuredMillis, boolean nearPlayer) {
        return nearPlayer ? configuredMillis / 2 : configuredMillis;
    }

    private synchronized void scheduleRegionUpdate(Vector2i regionPos) {
        if (closed) return;

        try {
            WorldRegionUpdateTask task = new WorldRegionUpdateTask(map, regionPos);

            // BlueMap for BTA: one render per region: scheduling a task for a region cancels that region's running task, and a
            // region task only records its progress when it finishes. A region the player is in changes every few
            // seconds, so a render that takes longer than the cooldown (e.g. a freshly explored region) would be
            // restarted forever. Instead, wait until the queued or running task for this region is done; the next
            // task then re-renders only the chunks that changed meanwhile.
            if (renderManager.isRenderTaskScheduled(task)) {
                // a stopped render manager (player limit, /bluemap stop) doesn't drain its queue: poll less often
                long pollMillis = renderManager.isRunning() ? WAIT_POLL_MILLIS : STOPPED_WAIT_POLL_MILLIS;
                scheduledUpdates.put(regionPos, BlueMap.SCHEDULER.schedule(
                        () -> scheduleRegionUpdate(regionPos), pollMillis, TimeUnit.MILLISECONDS));
                return;
            }

            scheduledUpdates.remove(regionPos);
            Long seen = firstChangeSeenMillis.remove(regionPos);
            task.setChangeSeenMillis(seen != null ? seen : System.currentTimeMillis());
            boolean nearPlayer = RenderFocus.isNearPlayer(RenderFocus.getPlayerRegions(map), regionPos);
            // BlueMap for BTA: live updates near players (3x3 regions around each) run before everything else, nearest
            // first (see RenderManager); others join the normal queue, so a burst of changes far away (e.g. snowfall
            // when the season changes) doesn't hold back the changes next to players
            if (nearPlayer) renderManager.scheduleRenderTaskPriority(task);
            else renderManager.scheduleRenderTask(task);
            lastUpdateTimes.put(regionPos, System.currentTimeMillis());

            verboseLog.accept("Scheduled update for region-file: " + regionPos + " (Map: " + map.getId() + ")");
        } catch (Exception ex) {
            Logger.global.logError("Exception trying to schedule update for region " + regionPos + " of map '" + map.getId() + "'.", ex);
        }
    }

    /**
     * Pauses or resumes the two fallback checks: the periodic full update and the region-file scan. File-system
     * events are still handled while paused. Resuming scans the region-files right away, so changes the file
     * watcher missed meanwhile are caught.
     */
    public synchronized void setChecksPaused(boolean paused) {
        if (paused == checksPaused) return;
        checksPaused = paused;
        if (!isAlive()) return; // run() starts the checks unless paused

        if (paused) stopChecks();
        else startChecks();
    }

    private synchronized void startChecks() {
        if (!closed && fullUpdateTask == null && isPositive(fullUpdateInterval)) {
            Duration delay = Duration.between(Instant.now(), lastFullUpdate.plus(fullUpdateInterval));
            if (delay.isNegative()) delay = Duration.ZERO;
            fullUpdateTask = BlueMap.SCHEDULER.scheduleAtFixedRate(
                    this::fullUpdate,
                    delay.toMillis(), fullUpdateInterval.toMillis(), TimeUnit.MILLISECONDS
            );
        }

        if (!closed && regionCheckTask == null && isPositive(regionCheckInterval)) {
            long interval = regionCheckInterval.toMillis();
            regionCheckTask = BlueMap.SCHEDULER.scheduleWithFixedDelay(
                    this::checkRegions,
                    0, interval, TimeUnit.MILLISECONDS
            );
        }
    }

    private synchronized void stopChecks() {
        if (fullUpdateTask != null) fullUpdateTask.cancel(false);
        if (regionCheckTask != null) regionCheckTask.cancel(false);
        fullUpdateTask = null;
        regionCheckTask = null;
    }

    private synchronized void fullUpdate() {
        if (closed) return;

        try {
            verboseLog.accept("Start updating map '" + map.getId() + "'...");
            lastFullUpdate = Instant.now();
            onFullUpdate.accept(lastFullUpdate);
            renderManager.scheduleRenderTaskNext(MapUpdatePreparationTask.updateMap(map, renderManager));
        } catch (Exception ex) {
            Logger.global.logError("Exception trying to start full-update of map '" + map.getId() + "'.", ex);
        }
    }

    private void checkRegions() {
        try {
            World world = map.getWorld();
            Grid regionGrid = world.getRegionGrid();
            Predicate<Vector2i> regionBoundsFilter = map.getMapSettings().getCellRenderBoundariesFilter(regionGrid, true);

            Set<Vector2i> removedRegions = new HashSet<>(regionFingerprints.keySet());
            for (Vector2i regionPos : world.listRegions()) {
                if (closed) return;
                if (!regionBoundsFilter.test(regionPos)) continue;
                removedRegions.remove(regionPos);

                long fingerprint;
                try {
                    fingerprint = world.getRegion(regionPos.getX(), regionPos.getY()).fingerprint();
                } catch (IOException ex) {
                    Logger.global.logDebug("Failed to check region-file " + regionPos + " for changes (Map: " + map.getId() + "): " + ex);
                    continue;
                }

                Long lastFingerprint = regionFingerprints.put(regionPos, fingerprint);
                if (lastFingerprint != null && lastFingerprint != fingerprint)
                    updateRegion(regionPos);
            }

            for (Vector2i regionPos : removedRegions) {
                if (closed) return;
                regionFingerprints.remove(regionPos);
                updateRegion(regionPos);
            }
        } catch (Exception ex) {
            Logger.global.logError("Exception trying to check region-files of map '" + map.getId() + "' for changes.", ex);
        }
    }

    public synchronized void close() {
        this.closed = true;
        this.interrupt();

        if (this.fullUpdateTask != null) this.fullUpdateTask.cancel(false);
        if (this.regionCheckTask != null) this.regionCheckTask.cancel(false);

        this.scheduledUpdates.values().forEach(task -> task.cancel(false));
        this.scheduledUpdates.clear();

        try {
            this.watchService.close();
        } catch (Exception ex) {
            Logger.global.logError("Exception while trying to close WatchService!", ex);
        }
    }

}
