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
package de.bluecolored.bluemap.core.logger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** BlueMap for BTA: file logs roll over and keep a fixed number of files; a % in the path is literal. */
public class FileLoggerRollingTest {

    @Test
    public void rollsOverAndKeepsLimitedFiles(@TempDir Path dir) throws Exception {
        Logger logger = Logger.file(dir.resolve("100%g-test.log"), null, false, 1000, 3);
        for (int i = 0; i < 200; i++) logger.logInfo("line " + i + " xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx");

        try (Stream<Path> files = Files.list(dir)) {
            long logs = files.filter(p -> p.getFileName().toString().contains(".log.")
                    && !p.getFileName().toString().endsWith(".lck")).count();
            assertEquals(3, logs);
        }
        for (int i = 0; i < 3; i++) {
            long size = Files.size(dir.resolve("100%g-test.log." + i));
            assertTrue(size <= 1100, "file " + i + " too big: " + size);
        }
    }

}
