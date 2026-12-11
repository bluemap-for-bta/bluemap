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
package de.bluecolored.bluemap.common.web;

import java.io.Closeable;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.function.Consumer;

/**
 * Tracks active {@link SseConnection}s and provides broadcast delivery.
 * <p>
 * Broadcasting just queues events into each managed {@link SseConnection} without
 * blocking so a slow or stuck client only affects itself.
 */
public class SseConnectionManager implements Closeable {

    /**
     * BlueMap for BTA: how many live streams may be open at once, across all maps; each one occupies a web server
     * thread.
     */
    public static final int DEFAULT_MAX_CONNECTIONS = 128;
    private static final Semaphore SHARED_SLOTS = new Semaphore(DEFAULT_MAX_CONNECTIONS);

    private final Set<SseConnection> connections = ConcurrentHashMap.newKeySet();
    /** One per open connection; shared by every manager (every map) unless a manager was given its own limit. */
    private final Semaphore slots;
    private volatile boolean closed;

    // allow objects to listen for when the connection count transitions between 0 and non-0
    private final Set<Consumer<Boolean>> hasConnectionsListeners = ConcurrentHashMap.newKeySet();

    public SseConnectionManager() {
        this(SHARED_SLOTS);
    }

    /** A manager with its own limit, not counted against the shared one. */
    public SseConnectionManager(int maxConnections) {
        this(new Semaphore(maxConnections));
    }

    SseConnectionManager(Semaphore slots) {
        this.slots = slots;
    }

    /**
     * BlueMap for BTA: true if no further connection is accepted.
     */
    public boolean isFull() {
        return slots.availablePermits() <= 0;
    }

    public void addHasConnectionsListener(Consumer<Boolean> listener) {
        hasConnectionsListeners.add(listener);
    }

    public void removeHasConnectionsListener(Consumer<Boolean> listener) {
        hasConnectionsListeners.remove(listener);
    }

    /**
     * Creates a new {@link SseConnection}, registers it, and delivers events to {@code out} until
     * the connection closes (either because the client disconnected or the server closed the
     * connection), blocking the calling thread for that whole time. The connection is
     * automatically removed from this manager once it closes.
     */
    public void handleConnection(OutputStream out) throws IOException {
        SseConnection connection = new SseConnection();
        if (!add(connection)) return; // full (lost a race with isFull) or closed: end the stream, the client falls back
        connection.run(out);
    }

    /**
     * Registers the connection. Returns false (without registering) if the connection limit is reached or this
     * manager is closed.
     */
    public boolean add(SseConnection connection) {
        boolean fire;
        synchronized (this) {
            if (closed || !slots.tryAcquire()) return false;
            fire = connections.isEmpty();
            if (connections.add(connection)) {
                if (!connection.setOnClose(() -> remove(connection))){
                    // failed to register an onClose callback (connection is already closed?)
                    connections.remove(connection);
                    slots.release();
                    fire = false;
                }
            } else {
                slots.release(); // already registered
            }
        }
        if (fire) notifyHasConnections(true);
        return true;
    }

    public void remove(SseConnection connection) {
        boolean removed, fire;
        synchronized (this) {
            removed = connections.remove(connection);
            fire = removed && connections.isEmpty();
        }
        if (removed) slots.release();
        if (fire) notifyHasConnections(false);
    }

    /**
     * Broadcast an SSE event to all live connections.
     * Returns immediately without blocking.
     *
     * @param eventType the SSE event type
     * @param data      the event data payload
     */
    public void broadcast(String eventType, String data) {
        if (closed) return;
        SseConnection.SseEvent event = new SseConnection.SseEvent(eventType, data);
        for (SseConnection conn : connections) {
            conn.enqueue(event);
        }
    }

    /**
     * Closes all registered connections. Each connection removes itself from the registry
     * (via {@link #remove(SseConnection)}) as it closes.
     */
    @Override
    public void close() {
        closed = true;
        for (SseConnection conn : connections) {
            conn.close();
        }
    }

    private void notifyHasConnections(boolean hasConnections) {
        hasConnectionsListeners.forEach(listener -> listener.accept(hasConnections));
    }

}
