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

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Checks whether a client-exported pack ({@code bluemap-bta-resources-<hash>.zip}) fits the server's blocks and
 * mods. Blocks the pack doesn't cover fall back to flat placeholder colours; a mod present on both sides with a
 * different version may draw its blocks differently than the pack shows.
 */
public final class BtaExtractedPackCheck {

    /** Written by the client mod's exporter at the root of the pack. */
    public static final String INFO_FILE = "bluemap-bta-extract.json";
    /** Not content: the JVM and the mod loader can differ without changing any block. */
    private static final Set<String> IGNORED_MODS = Set.of("java", "fabricloader");
    private static final int EXAMPLES = 5;
    /** The most the pack's info file may take when read; real ones are a few hundred KB (the lists of blocks). */
    static final long MAX_INFO_BYTES = 8L << 20;

    private BtaExtractedPackCheck() {}

    /**
     * How well a pack fits: human-readable warnings, and the counts packs are compared by (fewer is better;
     * an unreadable pack is worst).
     */
    public record Result(List<String> warnings, boolean readable, int missingBlocks, int modMismatches) {

        /** Orders packs from best to worst fit. */
        public static final Comparator<Result> BEST_FIRST = Comparator
                .comparing((Result r) -> !r.readable())
                .thenComparingInt(Result::missingBlocks)
                .thenComparingInt(Result::modMismatches);

    }

    public static Result evaluate(Path pack, Collection<BtaRegistry> registries) {
        JsonObject info;
        try (ZipFile zip = new ZipFile(pack.toFile())) {
            ZipEntry entry = zip.getEntry(INFO_FILE);
            if (entry == null) return new Result(List.of(pack.getFileName() + " has no " + INFO_FILE +
                    "; it can't be checked against this server."), false, 0, 0);
            try (InputStream in = zip.getInputStream(entry)) {
                // read one byte more than allowed: a longer file is cut off there, which makes it unreadable
                byte[] bytes = in.readNBytes((int) MAX_INFO_BYTES + 1);
                if (bytes.length > MAX_INFO_BYTES)
                    throw new IOException(INFO_FILE + " is larger than " + (MAX_INFO_BYTES >> 20) + " MB");
                info = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
            }
        } catch (IOException | RuntimeException ex) {
            return new Result(List.of("Failed to read " + INFO_FILE + " from " + pack.getFileName() + ": " + ex), false, 0, 0);
        }
        try {
            return evaluate(pack, info, registries);
        } catch (RuntimeException ex) { // e.g. an entry of the wrong type: this pack is unusable, not every pack
            return new Result(List.of(pack.getFileName() + " has a malformed " + INFO_FILE + ": " + ex), false, 0, 0);
        }
    }

    private static Result evaluate(Path pack, JsonObject info, Collection<BtaRegistry> registries) {
        int format = info.has("format") ? info.get("format").getAsInt() : -1;
        if (format != BtaResourcePacks.PACK_FORMAT) {
            return new Result(List.of(pack.getFileName() + " was exported by another version of the client mod (format " +
                    (format < 0 ? "unknown" : format) + ", this server needs " + BtaResourcePacks.PACK_FORMAT +
                    "): export it again."), false, 0, 0);
        }

        List<String> warnings = new ArrayList<>();
        Map<String, String> packMods = mods(info);

        Set<String> covered = new HashSet<>();
        info.getAsJsonArray("exportedBlocks").forEach(e -> covered.add(e.getAsString()));
        info.getAsJsonArray("skippedBlocks").forEach(e -> covered.add(e.getAsString()));

        Set<String> missing = new TreeSet<>();
        Map<String, String> versionDiffs = new TreeMap<>();
        for (BtaRegistry registry : registries) {
            for (BtaRegistry.BlockInfo block : registry.getBlocks()) {
                if (block.getId() == 0) continue; // air
                String key = block.getKey().getFormatted();
                if (!covered.contains(key)) missing.add(key);
            }
            registry.getMods().forEach((id, serverVersion) -> {
                if (IGNORED_MODS.contains(id)) return;
                String packVersion = packMods.get(id);
                if (packVersion != null && !packVersion.equals(serverVersion))
                    versionDiffs.put(id, "server " + serverVersion + ", pack " + packVersion);
            });
        }

        if (!missing.isEmpty()) {
            warnings.add(missing.size() + " block(s) of this server aren't in " + pack.getFileName() +
                    " and are drawn as flat colours: " + examples(missing) +
                    ". Export the pack again from a client with the server's mods.");
        }
        if (!versionDiffs.isEmpty()) {
            List<String> diffs = new ArrayList<>();
            versionDiffs.forEach((id, versions) -> diffs.add(id + " (" + versions + ")"));
            warnings.add(pack.getFileName() + " was exported with different mod versions than this server runs: " +
                    String.join(", ", diffs) + ". Blocks of these mods may look different on the map than in game.");
        }
        return new Result(warnings, true, missing.size(), versionDiffs.size());
    }

    /** {@code "mods": [{"id": ..., "version": ...}]} */
    private static Map<String, String> mods(JsonObject info) {
        Map<String, String> mods = new HashMap<>();
        for (JsonElement element : info.getAsJsonArray("mods")) {
            JsonObject mod = element.getAsJsonObject();
            mods.put(mod.get("id").getAsString(), mod.get("version").getAsString());
        }
        return mods;
    }

    private static String examples(Collection<String> keys) {
        List<String> list = new ArrayList<>(keys);
        String shown = String.join(", ", list.subList(0, Math.min(EXAMPLES, list.size())));
        return list.size() > EXAMPLES ? shown + ", ..." : shown;
    }

}
