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
package de.bluecolored.bluemap.common.web.http;

import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** BlueMap for BTA: a client sending its request a byte at a time can't keep a connection thread forever. */
public class HttpConnectionDeadlineTest {

    @Test
    public void slowRequestIsClosedAtTheDeadline() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
             Socket client = new Socket(InetAddress.getLoopbackAddress(), server.getLocalPort());
             Socket accepted = server.accept()) {
            accepted.setSoTimeout(HttpConnection.FIRST_REQUEST_TIMEOUT_MILLIS);
            HttpConnection connection = new HttpConnection(accepted, request -> new HttpResponse(HttpStatusCode.OK));
            Thread thread = new Thread(connection);
            thread.start();

            OutputStream out = client.getOutputStream();
            out.write("GET / HTTP/1.1\r\nHost: x\r\n".getBytes(StandardCharsets.UTF_8)); // headers never finish
            out.flush();

            // wait until the connection's thread is reading the request
            for (int i = 0; i < 500 && !connection.isOverdue(System.nanoTime() + deadline()); i++) Thread.sleep(10);
            long now = System.nanoTime();
            assertFalse(connection.isOverdue(now), "not overdue before the deadline");
            assertTrue(connection.isOverdue(now + deadline()), "reading the request counts towards the deadline");

            HttpConnection.closeOverdue(now + deadline());
            thread.join(5_000);
            assertFalse(thread.isAlive(), "closing the socket ends the connection's thread");
        }
    }

    private static long deadline() {
        return TimeUnit.MILLISECONDS.toNanos(HttpConnection.REQUEST_DEADLINE_MILLIS) + 1;
    }

}
