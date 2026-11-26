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
package de.bluecolored.bluemap.core.logger;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.FileHandler;
import java.util.logging.Level;
import java.util.stream.StreamSupport;

public abstract class Logger implements AutoCloseable {

    @SuppressWarnings("StaticInitializerReferencesSubClass")
    public static final MultiLogger global = new MultiLogger(stdOut());
    static {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                global.close();
            } catch (Exception ignore) {}
        }));
    }

    public void logError(@NotNull Throwable throwable) {
        logError(throwable.getMessage(), throwable);
    }

    public abstract void logError(String message, @Nullable Throwable throwable);

    public abstract void logWarning(String message);

    public abstract void logInfo(String message);

    public abstract void logDebug(String message);

    /**
     * Only log the error if no message has been logged before with the same key.
     */
    public abstract void noFloodError(String key, String message, @Nullable Throwable throwable);

    /**
     * Only log the warning if no message has been logged before with the same key.
     */
    public abstract void noFloodWarning(String key, String message);

    /**
     * Only log the info if no message has been logged before with the same key.
     */
    public abstract void noFloodInfo(String key, String message);

    /**
     * Only log the debug-message if no message has been logged before with the same key.
     */
    public abstract void noFloodDebug(String key, String message);

    /**
     * Only log the error if no message has been logged before with the same content.
     */
    public void noFloodError(@NotNull Throwable throwable){
        noFloodError(throwable.getMessage(), throwable);
    }

    /**
     * Only log the error if no message has been logged before with the same content.
     */
    public void noFloodError(String message, @Nullable Throwable throwable){
        noFloodError(message, message, throwable);
    }

    /**
     * Only log the warning if no message has been logged before with the same content.
     */
    public void noFloodWarning(String message){
        noFloodWarning(message, message);
    }

    /**
     * Only log the info if no message has been logged before with the same content.
     */
    public void noFloodInfo(String message){
        noFloodInfo(message, message);
    }

    /**
     * Only log the debug-message if no message has been logged before with the same content.
     */
    public void noFloodDebug(String message){
        noFloodDebug(message, message);
    }

    @Override
    public void close() throws Exception {}

    public abstract void clearNoFloodLog();

    public abstract void removeNoFloodKey(String key);

    public void removeNoFloodMessage(String message){
        removeNoFloodKey(message);
    }

    public static Logger stdOut() {
        return new PrintStreamLogger(System.out, System.err);
    }

    public static Logger stdOut(boolean debug){
        return new PrintStreamLogger(System.out, System.err, debug);
    }

    public static Logger file(Path path) throws IOException {
        return file(path, null);
    }

    public static Logger file(Path path, boolean append) throws IOException {
        return file(path, null, append);
    }

    public static Logger file(Path path, String format) throws IOException {
        return file(path, format, true);
    }

    /** Size limit of one log file, in bytes. */
    public static final int FILE_LOG_LIMIT_BYTES = 5 * 1024 * 1024;

    /** Number of log files kept: the current one and the older ones it rolled over from ({@code name.log.0}, {@code .1}, ...). */
    public static final int FILE_LOG_COUNT = 3;

    public static Logger file(Path path, @Nullable String format, boolean append) throws IOException {
        return file(path, format, append, FILE_LOG_LIMIT_BYTES, FILE_LOG_COUNT);
    }

    /**
     * Creates a rolling file logger: when a file reaches {@code limitBytes}, the next of {@code count} files is used,
     * overwriting the oldest. With count above 1, files are named {@code <path>.0}, {@code <path>.1}, ... (newest is .0).
     */
    public static Logger file(Path path, @Nullable String format, boolean append, int limitBytes, int count) throws IOException {
        Files.createDirectories(path.toAbsolutePath().getParent());

        // FileHandler treats % in the pattern specially (%g, %t, %h, %u): escape any in the path
        String pattern = path.toString().replace("%", "%%");
        FileHandler fileHandler = new FileHandler(pattern, limitBytes, count, append);
        fileHandler.setFormatter(format == null ? new LogFormatter() : new LogFormatter(format));

        java.util.logging.Logger javaLogger = java.util.logging.Logger.getAnonymousLogger();
        javaLogger.setLevel(Level.ALL);
        javaLogger.setUseParentHandlers(false);
        javaLogger.addHandler(fileHandler);

        return new JavaLogger(javaLogger);
    }

    public static Logger combine(Iterable<Logger> logger) {
        return combine(StreamSupport.stream(logger.spliterator(), false)
                .toArray(Logger[]::new));
    }

    public static Logger combine(Logger... logger) {
        if (logger.length == 0) return new VoidLogger();
        if (logger.length == 1) return logger[0];
        return new MultiLogger(logger);
    }

}
