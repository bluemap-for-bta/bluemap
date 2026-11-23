package de.bluecolored.bluemap.common.rendermanager;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** BlueMap for BTA: priority tasks pause the running task and run first. */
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

        manager.scheduleRenderTask(full);
        manager.scheduleRenderTask(normal);
        manager.start(2, Thread.NORM_PRIORITY);
        while (full.done.get() < 20) Thread.sleep(5);

        assertTrue(manager.scheduleRenderTaskPriority(live));
        assertFalse(manager.scheduleRenderTaskPriority(live), "an equal queued task is not added twice");

        long deadline = System.currentTimeMillis() + 20000;
        while (finished.size() < 3 && System.currentTimeMillis() < deadline) Thread.sleep(10);
        manager.stop();

        assertEquals(List.of("live", "full", "normal"), finished);
        assertEquals(200, full.done.get());
    }

}
