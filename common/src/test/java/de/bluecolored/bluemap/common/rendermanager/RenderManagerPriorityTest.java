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

import com.flowpowered.math.vector.Vector2i;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/** Priority tasks pause the running task and run first. */
public class RenderManagerPriorityTest {

    private static final class CountingTask implements RenderTask {
        final String name;
        final int total;
        final AtomicInteger done = new AtomicInteger();
        final List<String> log;

        CountingTask(String name, int total, List<String> log) {
            this.name = name;
            this.total = total;
            this.log = log;
        }

        @Override
        public void doWork() throws Exception {
            int unit = done.getAndUpdate(d -> d < total ? d + 1 : d);
            if (unit >= total) return; // another thread took the last unit
            Thread.sleep(5);
            if (unit + 1 == total) log.add(name);
        }

        @Override public boolean hasMoreWork() { return done.get() < total; }
        @Override public void cancel() {}
        @Override public String getDescription() { return name; }
    }

    @Test
    public void priorityTaskPreemptsRunningTask() throws Exception {
        List<String> finished = new CopyOnWriteArrayList<>();
        RenderManager manager = new RenderManager();
        CountingTask full = new CountingTask("full", 200, finished);
        CountingTask normal = new CountingTask("normal", 5, finished);
        CountingTask live = new CountingTask("live", 5, finished);

        try {
            manager.scheduleRenderTask(full);
            manager.scheduleRenderTask(normal);
            manager.start(2, Thread.NORM_PRIORITY);
            awaitUntil(() -> full.done.get() >= 20);

            assertTrue(manager.scheduleRenderTaskPriority(live));
            assertFalse(manager.scheduleRenderTaskPriority(live), "an equal queued task is not added twice");

            awaitUntil(() -> finished.size() >= 3);

            assertEquals(List.of("live", "full", "normal"), finished);
            assertEquals(200, full.done.get());
        } finally {
            manager.stop();
            manager.awaitShutdown();
        }
    }

    private static List<String> queue(RenderManager manager) {
        return manager.getScheduledRenderTasks().stream().map(RenderTask::getDescription).toList();
    }

    /**
     * A task that was removed and is queued again normally must not still count as a priority task: a later
     * priority task goes right behind the running one, not behind it.
     */
    private static void assertQueuedAgainAsNormal(RenderManager manager, List<String> log, RenderTask removed) {
        CountingTask other = new CountingTask("other", 1, log);
        CountingTask live = new CountingTask("live", 1, log);
        assertTrue(manager.scheduleRenderTask(removed));
        assertTrue(manager.scheduleRenderTask(other));
        assertTrue(manager.scheduleRenderTaskPriority(live));
        assertEquals(List.of("running", "live", removed.getDescription(), "other"), queue(manager));
    }

    @Test
    public void removeRenderTaskForgetsItsPriority() {
        List<String> log = new CopyOnWriteArrayList<>();
        RenderManager manager = new RenderManager();
        CountingTask running = new CountingTask("running", 1, log), priority = new CountingTask("priority", 1, log);
        manager.scheduleRenderTask(running);
        assertTrue(manager.scheduleRenderTaskPriority(priority));
        assertEquals(List.of("running", "priority"), queue(manager));

        assertTrue(manager.removeRenderTask(priority));
        assertEquals(List.of("running"), queue(manager));
        assertQueuedAgainAsNormal(manager, log, priority);
    }

    @Test
    public void removeRenderTasksIfForgetsTheirPriority() {
        List<String> log = new CopyOnWriteArrayList<>();
        RenderManager manager = new RenderManager();
        CountingTask running = new CountingTask("running", 1, log), priority = new CountingTask("priority", 1, log);
        manager.scheduleRenderTask(running);
        manager.scheduleRenderTaskPriority(priority);

        manager.removeRenderTasksIf(task -> task == priority);
        assertEquals(List.of("running"), queue(manager));
        assertQueuedAgainAsNormal(manager, log, priority);
    }

    @Test
    public void removeAllRenderTasksForgetsPriorities() {
        List<String> log = new CopyOnWriteArrayList<>();
        RenderManager manager = new RenderManager();
        CountingTask running = new CountingTask("running", 1, log), priority = new CountingTask("priority", 1, log);
        manager.scheduleRenderTask(running);
        manager.scheduleRenderTaskPriority(priority);

        manager.removeAllRenderTasks(); // the running task stays queued (cancelled) until a worker finishes it
        assertEquals(List.of("running"), queue(manager));
        assertQueuedAgainAsNormal(manager, log, priority);
    }

    private static void awaitUntil(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 30000;
        while (!condition.getAsBoolean()) {
            if (System.currentTimeMillis() > deadline) fail("timed out");
            Thread.sleep(5);
        }
    }

    @Test
    public void liveUpdatesNearestToPlayersGoFirst() {
        List<Vector2i> players = List.of(new Vector2i(0, -1), new Vector2i(8, 8));
        long own = RenderManager.priorityScore(true, players, new Vector2i(0, -1));
        long next = RenderManager.priorityScore(true, players, new Vector2i(1, -1));
        long far = RenderManager.priorityScore(true, players, new Vector2i(4, 4));
        long noPlayers = RenderManager.priorityScore(true, List.of(), new Vector2i(0, 0));
        long notRegion = RenderManager.priorityScore(true, List.of(), null);
        assertTrue(own < next && next < far && far < noPlayers, "player's map first, nearest region first");
        assertEquals(noPlayers, notRegion);
        assertTrue(noPlayers < Long.MAX_VALUE, "live updates without players still beat normal tasks");

        // a normal (queued) region update is promoted only once a player is near it
        assertEquals(1, RenderManager.priorityScore(false, players, new Vector2i(1, -1)));
        assertEquals(Long.MAX_VALUE, RenderManager.priorityScore(false, players, new Vector2i(4, 4)));
        assertEquals(Long.MAX_VALUE, RenderManager.priorityScore(false, List.of(), new Vector2i(0, 0)));
    }

}
