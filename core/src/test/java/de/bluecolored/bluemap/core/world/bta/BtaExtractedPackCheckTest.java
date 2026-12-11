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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/** BlueMap for BTA: the check that the client-exported pack fits the server. */
public class BtaExtractedPackCheckTest {

    static BtaRegistry registry(Path dir, String mods, String... blockKeys) throws IOException {
        StringBuilder blocks = new StringBuilder("{\"id\":0,\"key\":\"minecraft:block/air\",\"solid\":false,\"translucent\":false,\"lightBlock\":0,\"lightEmission\":0,\"mapColor\":{\"default\":\"#000000\"}}");
        for (int i = 0; i < blockKeys.length; i++) {
            blocks.append(",{\"id\":").append(i + 1).append(",\"key\":\"").append(blockKeys[i])
                    .append("\",\"solid\":true,\"translucent\":false,\"lightBlock\":255,\"lightEmission\":0,\"mapColor\":{\"default\":\"#707070\"}}");
        }
        Path file = dir.resolve("bta-registry.json");
        Files.writeString(file, "{\"format\":1,\"game\":{\"version\":\"8.0.1\"},\"mods\":[" + mods + "],\"blocks\":[" + blocks + "],\"biomes\":[],\"dimensions\":[]}");
        return BtaRegistry.load(file);
    }

    private static Path pack(Path dir, String info) throws IOException {
        return pack(dir, "bta-extracted.zip", info);
    }

    static Path pack(Path dir, String name, String info) throws IOException {
        Path zip = dir.resolve(name);
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
            out.putNextEntry(new ZipEntry(BtaExtractedPackCheck.INFO_FILE));
            out.write(info.getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        return zip;
    }

    private static final String SERVER_MODS = "{\"id\":\"minecraft\",\"version\":\"8.0.1\"},{\"id\":\"halplibe\",\"version\":\"6.2.0\"}," +
            "{\"id\":\"java\",\"version\":\"17\"},{\"id\":\"servermod\",\"version\":\"1.0\"}";

    @Test
    public void matchingPackHasNoWarnings(@TempDir Path dir) throws IOException {
        BtaRegistry registry = registry(dir, SERVER_MODS, "minecraft:block/stone", "minecraft:block/sign");
        Path pack = pack(dir, "{\"mods\":[{\"id\":\"minecraft\",\"version\":\"8.0.1\"},{\"id\":\"halplibe\",\"version\":\"6.2.0\"}," +
                "{\"id\":\"java\",\"version\":\"21\"},{\"id\":\"minimap\",\"version\":\"3\"}]," +
                "\"exportedBlocks\":[\"minecraft:block/stone\"],\"skippedBlocks\":[\"minecraft:block/sign\"]}");
        assertEquals(List.of(), BtaExtractedPackCheck.check(pack, List.of(registry)));
    }

    @Test
    public void reportsMissingBlocksAndSharedModVersions(@TempDir Path dir) throws IOException {
        BtaRegistry registry = registry(dir, SERVER_MODS, "minecraft:block/stone", "servermod:block/ore");
        Path pack = pack(dir, "{\"mods\":[{\"id\":\"minecraft\",\"version\":\"8.0.2\"},{\"id\":\"halplibe\",\"version\":\"6.2.0\"}]," +
                "\"exportedBlocks\":[\"minecraft:block/stone\"],\"skippedBlocks\":[]}");
        List<String> warnings = BtaExtractedPackCheck.check(pack, List.of(registry));
        assertEquals(2, warnings.size(), warnings.toString());
        assertTrue(warnings.get(0).contains("1 block(s)") && warnings.get(0).contains("servermod:block/ore"), warnings.get(0));
        assertTrue(warnings.get(1).contains("minecraft (server 8.0.1, pack 8.0.2)"), warnings.get(1));
        assertFalse(warnings.get(1).contains("halplibe"));
    }

    @Test
    public void olderPackFormatIsReported(@TempDir Path dir) throws IOException {
        BtaRegistry registry = registry(dir, SERVER_MODS, "minecraft:block/stone");
        Path pack = pack(dir, "{\"mods\":[\"minecraft 8.0.1\",\"halplibe 6.2.0\"],\"skippedBlocks\":[]}");
        List<String> warnings = BtaExtractedPackCheck.check(pack, List.of(registry));
        assertEquals(1, warnings.size(), warnings.toString());
        assertTrue(warnings.get(0).contains("older version"));
    }

    @Test
    public void malformedInfoMakesOnlyThatPackUnreadable(@TempDir Path dir) throws IOException {
        BtaRegistry registry = registry(dir, SERVER_MODS, "minecraft:block/stone");
        Path pack = pack(dir, "{\"mods\":[],\"exportedBlocks\":[{\"not\":\"a string\"}],\"skippedBlocks\":[]}");
        BtaExtractedPackCheck.Result result = BtaExtractedPackCheck.evaluate(pack, List.of(registry));
        assertFalse(result.readable());
        assertTrue(result.warnings().get(0).contains("malformed"), result.warnings().toString());
    }

}
