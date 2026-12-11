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
 * Finds the client-exported resource packs in the {@code packs} folder of BlueMap's data folder (on a BTA server
 * {@code bluemap-bta/packs/}, the same path the client mod writes to) and picks the one to load. The client
 * mod names its packs {@code bluemap-bta-resources-<hash>.zip} (the hash identifies the mods, textures and settings
 * it was made with), so a folder can hold several: an older one, or one from a client with other mods. The best fit
 * for the server's blocks and mods wins (see {@link BtaPackCheck.Result#BEST_FIRST}), then the newest.
 */
public final class BtaResourcePacks {

    public static final String PREFIX = "bluemap-bta-resources-";
    public static final String SUFFIX = ".zip";
    /** The folder, inside BlueMap's data folder, that holds the client-exported packs. */
    public static final String FOLDER = "packs";
    /**
     * The format number the server's pack reading needs (the {@code format} in the pack's info file). Must match
     * bluemap-bta's {@code PackExporter.PACK_FORMAT_VERSION}; packs with another number are not used.
     */
    public static final int PACK_FORMAT = 46;

    private BtaResourcePacks() {}

    /** The folder holding the client-exported packs, for BlueMap's data folder. */
    public static Path folder(Path dataFolder) {
        return dataFolder.resolve(FOLDER);
    }

    /** The pack file name for an export fingerprint. */
    public static String fileName(String hash) {
        return PREFIX + hash + SUFFIX;
    }

    public static boolean isPackName(String name) {
        return name.startsWith(PREFIX) && name.endsWith(SUFFIX);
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

    /**
     * The chosen pack and how it fits; {@code unused}: the other packs found; {@code warned}: those of them that can't
     * be used at all, which {@link #select} already reported as warnings.
     */
    public record Selection(Path pack, BtaPackCheck.Result result, List<Path> unused, List<Path> warned) {}

    /**
     * Picks the pack to load: the best fit for the registries, then the newest. Null if there is none. Packs that
     * can't be used (unreadable, or exported with another {@link #PACK_FORMAT}) are never picked; each is reported as
     * a warning and counts as unused.
     */
    public static @Nullable Selection select(Path folder, Collection<BtaRegistry> registries) {
        List<Path> packs = find(folder); // newest first, so the stable sort keeps the newest of equal fits first
        Map<Path, BtaPackCheck.Result> results = new LinkedHashMap<>();
        List<Path> usable = new ArrayList<>(), unusable = new ArrayList<>();
        for (Path pack : packs) {
            BtaPackCheck.Result result = BtaPackCheck.evaluate(pack, registries);
            results.put(pack, result);
            if (result.readable()) {
                usable.add(pack);
            } else {
                unusable.add(pack);
                for (String warning : result.warnings()) Logger.global.logWarning(warning);
            }
        }
        if (usable.isEmpty()) return null;
        usable.sort(Comparator.comparing(results::get, BtaPackCheck.Result.BEST_FIRST));
        Path best = usable.remove(0);
        List<Path> unused = new ArrayList<>(usable);
        unused.addAll(unusable);
        return new Selection(best, results.get(best), unused, unusable);
    }

    private static FileTime modified(Path file) {
        try {
            return Files.getLastModifiedTime(file);
        } catch (IOException ex) {
            return FileTime.fromMillis(0);
        }
    }

}
