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

import lombok.Getter;
import lombok.Setter;

import java.io.IOException;
import java.nio.channels.SocketChannel;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public class HttpServer extends Server {

    @Getter @Setter
    private HttpRequestHandler requestHandler;
    private ExecutorService executor;

    public HttpServer(String name, HttpRequestHandler requestHandler, ExecutorService executor) throws IOException {
        super(name);
        this.requestHandler = requestHandler;
        this.executor = executor;
    }

    public HttpServer(String name, HttpRequestHandler requestHandler, int maxConnectionThreads) throws IOException {
        this(name, requestHandler, createConnectionExecutor(name, maxConnectionThreads));
    }

    /**
     * Creates threads on demand up to {@code maxThreads}, queues connections beyond that,
     * and releases threads that stay idle for a minute.
     */
    private static ExecutorService createConnectionExecutor(String name, int maxThreads) {
        int threads = Math.max(maxThreads, 1);
        AtomicInteger threadCounter = new AtomicInteger();
        ThreadPoolExecutor executor = new ThreadPoolExecutor(
                threads, threads,
                1, TimeUnit.MINUTES,
                new LinkedBlockingQueue<>(),
                runnable -> {
                    Thread thread = new Thread(runnable, name + "-Connection-" + threadCounter.getAndIncrement());
                    thread.setDaemon(true);
                    return thread;
                }
        );
        executor.allowCoreThreadTimeOut(true);
        return executor;
    }

    @Override
    public void handleConnection(SocketChannel connection) throws IOException {
        connection.socket().setSoTimeout(600000); // set a 10 min max idle timeout
        executor.execute(new HttpConnection(connection.socket(), requestHandler));
    }

}
