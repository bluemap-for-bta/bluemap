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

import de.bluecolored.bluemap.core.util.stream.LimitExceededException;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/** A failed chunked body keeps failing with the same kind of exception (the stream's error is sticky). */
public class ChunkedInputStreamTest {

    private static ChunkedInputStream chunked(String body) {
        return new ChunkedInputStream(new ByteArrayInputStream(body.getBytes(StandardCharsets.US_ASCII)));
    }

    private static InputStream failing(IOException failure) {
        return new InputStream() {
            @Override
            public int read() throws IOException {
                throw failure;
            }
        };
    }

    @Test
    public void readsChunksUntilTheEnd() throws IOException {
        ChunkedInputStream in = chunked("3\r\nabc\r\n2;ext=1\r\nde\r\n0\r\n\r\n");
        assertEquals("abcde", new String(in.readAllBytes(), StandardCharsets.US_ASCII));
        assertEquals(-1, in.read());
    }

    @Test
    public void truncatedBodyKeepsReportingEof() {
        ChunkedInputStream in = chunked("5\r\nab");
        assertThrows(EOFException.class, in::readAllBytes);
        assertThrows(EOFException.class, in::read);
        assertThrows(EOFException.class, in::available);
    }

    @Test
    public void badChunkSizeKeepsReportingTheHttpError() {
        ChunkedInputStream in = chunked("zz\r\nabc\r\n");
        HttpRequestException first = assertThrows(HttpRequestException.class, in::read);
        assertEquals(HttpStatusCode.BAD_REQUEST, first.getStatus());

        HttpRequestException again = assertThrows(HttpRequestException.class, in::read);
        assertNotSame(first, again);
        assertEquals(HttpStatusCode.BAD_REQUEST, again.getStatus());
        assertSame(first, again.getCause());
    }

    @Test
    public void limitExceededKeepsBeingReportedAsSuch() {
        ChunkedInputStream in = new ChunkedInputStream(failing(new LimitExceededException()));
        assertThrows(LimitExceededException.class, in::read);
        assertThrows(LimitExceededException.class, in::read);
    }

    @Test
    public void otherIoErrorsAreWrapped() {
        IOException failure = new IOException("boom");
        ChunkedInputStream in = new ChunkedInputStream(failing(failure));
        assertSame(failure, assertThrows(IOException.class, in::read));

        IOException again = assertThrows(IOException.class, in::read);
        assertNotSame(failure, again);
        assertEquals("boom", again.getMessage());
        assertSame(failure, again.getCause());
    }

    @Test
    public void closedStreamCantBeRead() throws IOException {
        ChunkedInputStream in = chunked("0\r\n\r\n");
        in.close();
        assertEquals("Stream closed", assertThrows(IOException.class, in::read).getMessage());
    }

}
