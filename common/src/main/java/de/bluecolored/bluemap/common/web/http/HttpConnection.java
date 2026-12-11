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

import de.bluecolored.bluemap.core.BlueMap;
import de.bluecolored.bluemap.core.logger.Logger;
import de.bluecolored.bluemap.core.util.stream.LimitExceededException;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.EOFException;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

public class HttpConnection implements Runnable {

    /** How long a new connection may take to send its first request. */
    public static final int FIRST_REQUEST_TIMEOUT_MILLIS = 30_000;
    /** How long a kept-alive connection may stay idle between two requests before it is closed. */
    public static final int KEEP_ALIVE_TIMEOUT_MILLIS = 15_000;

    /**
     * BlueMap for BTA: how long a request may take to arrive, counted from when the connection starts waiting for it.
     * The socket timeouts above only limit the pause between two reads, so without this a client sending a byte now
     * and then would keep its thread forever.
     */
    public static final long REQUEST_DEADLINE_MILLIS = 45_000;
    /** BlueMap for BTA: how long one write may block, for clients that stop reading (e.g. a stalled live stream). */
    public static final long WRITE_DEADLINE_MILLIS = 30_000;
    private static final long DEADLINE_CHECK_SECONDS = 5;

    /** BlueMap for BTA: the open connections, checked against their deadlines every few seconds. */
    private static final Set<HttpConnection> OPEN = ConcurrentHashMap.newKeySet();
    static {
        BlueMap.SCHEDULER.scheduleAtFixedRate(() -> {
            // an exception would cancel the periodic task, and with it every deadline
            try {
                closeOverdue(System.nanoTime());
            } catch (RuntimeException ex) {
                Logger.global.logDebug("Failed to check the connection deadlines: " + ex);
            }
        }, DEADLINE_CHECK_SECONDS, DEADLINE_CHECK_SECONDS, TimeUnit.SECONDS);
    }

    private final Socket socket;
    /** {@link System#nanoTime()} when the current request read or socket write began, 0 while none is going on. */
    private volatile long readingSince, writingSince;
    private final HttpRequestInputStream requestIn;
    private final HttpResponseOutputStream responseOut;
    private final HttpRequestHandler requestHandler;

    private boolean responseOpen = false;

    public HttpConnection(Socket socket, HttpRequestHandler requestHandler) throws IOException {
        this.socket = socket;
        this.requestHandler = requestHandler;

        this.requestIn = new HttpRequestInputStream(new BufferedInputStream(socket.getInputStream()), socket.getInetAddress());
        this.responseOut = new HttpResponseOutputStream(new BufferedOutputStream(new TimedOutputStream(socket.getOutputStream())));
    }

    /** BlueMap for BTA: closes the connections whose request or write has run past its deadline. */
    static void closeOverdue(long nowNanos) {
        for (HttpConnection connection : OPEN) {
            if (connection.isOverdue(nowNanos)) connection.closeSocket();
        }
    }

    boolean isOverdue(long nowNanos) {
        long reading = readingSince, writing = writingSince;
        return reading != 0 && nowNanos - reading > TimeUnit.MILLISECONDS.toNanos(REQUEST_DEADLINE_MILLIS) ||
                writing != 0 && nowNanos - writing > TimeUnit.MILLISECONDS.toNanos(WRITE_DEADLINE_MILLIS);
    }

    private void closeSocket() {
        try {
            socket.close(); // unblocks the connection's thread, which then ends
        } catch (IOException e) {
            Logger.global.logDebug("Exception closing HttpConnection: " + e);
        }
    }

    /** Notes when each write to the socket begins, for {@link #WRITE_DEADLINE_MILLIS}. */
    private class TimedOutputStream extends FilterOutputStream {

        TimedOutputStream(OutputStream out) {
            super(out);
        }

        @Override
        public void write(int b) throws IOException {
            writingSince = System.nanoTime();
            try {
                out.write(b);
            } finally {
                writingSince = 0;
            }
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            writingSince = System.nanoTime();
            try {
                out.write(b, off, len);
            } finally {
                writingSince = 0;
            }
        }

        @Override
        public void flush() throws IOException {
            writingSince = System.nanoTime();
            try {
                out.flush();
            } finally {
                writingSince = 0;
            }
        }

    }

    public void run() {
        OPEN.add(this);
        try {
            while (socket.isConnected() && !socket.isClosed() && !socket.isInputShutdown() && !socket.isOutputShutdown()) {
                responseOpen = true;
                readingSince = System.nanoTime();
                try (HttpRequest request = requestIn.read()) {
                    readingSince = 0;
                    try (HttpResponse response = requestHandler.handle(request)) {
                        responseOpen = false;
                        responseOut.write(response);
                    }
                } catch (LimitExceededException e) {
                    throw new HttpRequestException(HttpStatusCode.CONTENT_TOO_LARGE, "Exceeded maximum size for request.");
                }
                socket.setSoTimeout(KEEP_ALIVE_TIMEOUT_MILLIS);
            }
        } catch (HttpRequestException e) {
            Logger.global.logDebug("Rejected invalid HTTP request (" + e.getStatus() + "): " + e.getMessage());
            sendErrorStatus(e.getStatus());
        } catch (EOFException | SocketTimeoutException ignore) {
            // ignore known exceptions that happen when browsers or us close the connection
        } catch (IOException e) {
            if ( // ignore known exceptions that happen when browsers close the connection
                    e.getMessage() == null ||
                    !e.getMessage().equals("Broken pipe")
            ) {
                Logger.global.logDebug("Exception in HttpConnection: " + e);
            }
        } catch (Exception e) {
            Logger.global.logDebug("Exception in HttpConnection: " + e);
        } finally {
            OPEN.remove(this);
            try { socket.shutdownInput(); } catch (IOException ignored) {}
            try { socket.shutdownOutput(); } catch (IOException ignored) {}
            try {
                socket.close();
            } catch (IOException e) {
                Logger.global.logDebug("Exception closing HttpConnection: " + e);
            }
        }
    }

    private void sendErrorStatus(HttpStatusCode status) {
        if (!responseOpen) return;
        responseOpen = false;

        try {
            HttpResponse response = new HttpResponse(status);
            response.setHeader("Connection", "close");
            responseOut.write(response);
        } catch (IOException ignore) {}
    }

}
