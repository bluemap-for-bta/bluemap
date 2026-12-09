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
package de.bluecolored.bluemap.common.web;

import de.bluecolored.bluemap.common.web.http.*;
import de.bluecolored.bluemap.core.storage.compression.CompressedInputStream;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/** BlueMap for BTA: ETags only for items up to the buffer cap, larger ones are streamed. */
public class MapStorageRequestHandlerTest {

    private static HttpRequest request(String ifNoneMatch) {
        HttpRequest request = new HttpRequest(InetAddress.getLoopbackAddress(), "GET", "/x", "HTTP/1.1");
        if (ifNoneMatch != null) request.setHeader("If-None-Match", ifNoneMatch);
        return request;
    }

    private static HttpResponse respond(byte[] data, HttpRequest request, int cap) throws Exception {
        return MapStorageRequestHandler.respond(
                new CompressedInputStream(new ByteArrayInputStream(data)),
                new HttpResponse(HttpStatusCode.OK), request, false, cap);
    }

    @Test
    public void smallItemGetsEtagAnd304() throws Exception {
        byte[] data = "hello tile".getBytes(StandardCharsets.UTF_8);
        try (HttpResponse first = respond(data, request(null), 1024)) {
            assertEquals(HttpStatusCode.OK, first.getStatusCode());
            String etag = first.getHeader("ETag").getValue();
            try (HttpResponse second = respond(data, request(etag), 1024)) {
                assertEquals(HttpStatusCode.NOT_MODIFIED, second.getStatusCode());
            }
        }
    }

    @Test
    public void largeItemIsStreamedWithoutEtag() throws Exception {
        byte[] data = new byte[100];
        for (int i = 0; i < data.length; i++) data[i] = (byte) (i + 1);

        // exactly at the cap still gets an ETag
        try (HttpResponse atCap = respond(data, request(null), 100)) {
            assertNotNull(atCap.getHeader("ETag"));
        }

        try (HttpResponse big = respond(data, request("W/\"anything\""), 99)) {
            assertEquals(HttpStatusCode.OK, big.getStatusCode());
            assertNull(big.getHeader("ETag"));

            ByteArrayOutputStream raw = new ByteArrayOutputStream();
            ChunkedOutputStream out = new ChunkedOutputStream(raw);
            big.getBody().write(out);
            out.close();
            String framed = raw.toString(StandardCharsets.ISO_8859_1);
            assertTrue(framed.contains(new String(data, StandardCharsets.ISO_8859_1)), "whole body streamed intact");
        }
    }

}
