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
package de.bluecolored.bluemap.common.web.http;

import de.bluecolored.bluemap.core.logger.Logger;
import lombok.Getter;
import lombok.Setter;

import java.io.IOException;
import java.net.Socket;
import java.nio.channels.SocketChannel;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

public class HttpServer extends Server {

    /** BlueMap for BTA: how many accepted connections may wait for a free thread before new ones are dropped. */
    static final int CONNECTION_QUEUE_CAPACITY = 128;
    private static final long REJECT_WARNING_INTERVAL_MILLIS = 60_000;

    private final AtomicLong lastRejectedWarning = new AtomicLong(0);
    private final AtomicLong rejectedSinceWarning = new AtomicLong(0);

    @Getter @Setter
    private HttpRequestHandler requestHandler;
    private final ExecutorService executor;

    public HttpServer(String name, HttpRequestHandler requestHandler, ExecutorService executor) throws IOException {
        super(name);
        this.requestHandler = requestHandler;
        this.executor = executor;
    }

    public HttpServer(String name, HttpRequestHandler requestHandler, int maxConnectionThreads) throws IOException {
        this(name, requestHandler, createDefaultConnectionExecutor(name, maxConnectionThreads));
    }

    /**
     * Creates threads on demand up to {@code maxThreads}, queues up to {@code queueCapacity} connections beyond that,
     * and rejects (throws {@link RejectedExecutionException}) when the queue is full.
     * Threads that stay idle for a minute are released.
     */
    static ThreadPoolExecutor createConnectionExecutor(String name, int maxThreads, int queueCapacity) {
        int threads = Math.max(maxThreads, 1);
        AtomicInteger threadCounter = new AtomicInteger();
        ThreadPoolExecutor executor = new ThreadPoolExecutor(
                threads, threads,
                1, TimeUnit.MINUTES,
                new LinkedBlockingQueue<>(Math.max(queueCapacity, 1)),
                runnable -> {
                    Thread thread = new Thread(runnable, name + "-Connection-" + threadCounter.getAndIncrement());
                    thread.setDaemon(true);
                    return thread;
                }
        );
        executor.allowCoreThreadTimeOut(true);
        return executor;
    }

    private static ExecutorService createDefaultConnectionExecutor(String name, int maxThreads) {
        return createConnectionExecutor(name, maxThreads, CONNECTION_QUEUE_CAPACITY);
    }

    @Override
    public void handleConnection(SocketChannel connection) throws IOException {
        Socket socket = connection.socket();
        socket.setSoTimeout(HttpConnection.FIRST_REQUEST_TIMEOUT_MILLIS);
        socket.setTcpNoDelay(true);
        try {
            executor.execute(new HttpConnection(socket, requestHandler));
        } catch (RejectedExecutionException e) {
            // BlueMap for BTA: all threads busy and the queue is full: drop the connection instead of queueing it forever
            try {
                socket.close();
            } catch (IOException ignored) {}
            if (!executor.isShutdown()) warnRejected(); // after close() it's not an overload
        }
    }

    @Override
    public void close() throws IOException {
        try {
            super.close();
        } finally {
            executor.shutdown(); // idle connection threads end now instead of after their idle timeout
        }
    }

    private void warnRejected() {
        rejectedSinceWarning.incrementAndGet();
        long now = System.currentTimeMillis();
        long last = lastRejectedWarning.get();
        if (now - last < REJECT_WARNING_INTERVAL_MILLIS || !lastRejectedWarning.compareAndSet(last, now)) return;
        long count = rejectedSinceWarning.getAndSet(0);
        Logger.global.logWarning("The webserver is overloaded (all connection threads busy, queue full): " +
                count + " connection(s) dropped. Consider raising 'max-connection-threads' in webserver.conf.");
    }

}
