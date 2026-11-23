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
package de.bluecolored.bluemap.core.world.bta;

import de.bluecolored.bluemap.core.logger.Logger;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.*;
import java.util.stream.Stream;

/**
 * BlueMap for BTA: finds the client-exported resource packs in a data folder and picks the one to load. The client
 * mod names its packs {@code bluemap-bta-resources-<hash>.zip} (the hash identifies the mods, textures and settings
 * it was made with), so a folder can hold several: an older one, or one from a client with other mods. The best fit
 * for the server's blocks and mods wins (see {@link BtaExtractedPackCheck.Result#BEST_FIRST}), then the newest.
 * {@code bta-extracted.zip}, the name used before, still counts.
 */
public final class BtaResourcePacks {

    public static final String PREFIX = "bluemap-bta-resources-";
    public static final String SUFFIX = ".zip";
    public static final String LEGACY_NAME = "bta-extracted.zip";

    private BtaResourcePacks() {}

    /** The pack file name for an export fingerprint. */
    public static String fileName(String hash) {
        return PREFIX + hash + SUFFIX;
    }

    public static boolean isPackName(String name) {
        return name.equals(LEGACY_NAME) || name.startsWith(PREFIX) && name.endsWith(SUFFIX);
    }

    /** All client-exported packs in the folder, newest first. */
    public static List<Path> find(Path folder) {
        if (!Files.isDirectory(folder)) return List.of();
        List<Path> packs = new ArrayList<>();
        try (Stream<Path> files = Files.list(folder)) {
            files.filter(f -> isPackName(f.getFileName().toString()))
                    .filter(Files::isRegularFile)
                    .forEach(packs::add);
        } catch (IOException ex) {
            Logger.global.logWarning("Failed to list the resource packs in " + folder + ": " + ex);
        }
        packs.sort(Comparator.comparing(BtaResourcePacks::modified).reversed());
        return packs;
    }

    /** The chosen pack and how it fits; {@code unused}: the other packs found. */
    public record Selection(Path pack, BtaExtractedPackCheck.Result result, List<Path> unused) {}

    /**
     * Picks the pack to load: the best fit for the registries, then the newest. Null if there is none. Without
     * registries (no BTA maps), the newest.
     */
    public static @Nullable Selection select(Path folder, Collection<BtaRegistry> registries) {
        List<Path> packs = find(folder); // newest first, so the stable sort keeps the newest of equal fits first
        if (packs.isEmpty()) return null;
        Map<Path, BtaExtractedPackCheck.Result> results = new LinkedHashMap<>();
        for (Path pack : packs) {
            results.put(pack, registries.isEmpty()
                    ? new BtaExtractedPackCheck.Result(List.of(), true, 0, 0)
                    : BtaExtractedPackCheck.evaluate(pack, registries));
        }
        List<Path> ranked = new ArrayList<>(packs);
        ranked.sort(Comparator.comparing(results::get, BtaExtractedPackCheck.Result.BEST_FIRST));
        Path best = ranked.get(0);
        List<Path> unused = new ArrayList<>(packs);
        unused.remove(best);
        return new Selection(best, results.get(best), unused);
    }

    private static FileTime modified(Path file) {
        try {
            return Files.getLastModifiedTime(file);
        } catch (IOException ex) {
            return FileTime.fromMillis(0);
        }
    }

}
