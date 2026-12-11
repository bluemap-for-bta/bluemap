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

/** The check that the client-exported pack fits the server. */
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

    /** An info file of the current pack format with these fields (the rest of the JSON object, without braces). */
    static String info(String fields) {
        return "{\"format\":" + BtaResourcePacks.PACK_FORMAT + "," + fields + "}";
    }

    private static Path pack(Path dir, String info) throws IOException {
        return pack(dir, BtaResourcePacks.fileName("test"), info);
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
        Path pack = pack(dir, info("\"mods\":[{\"id\":\"minecraft\",\"version\":\"8.0.1\"},{\"id\":\"halplibe\",\"version\":\"6.2.0\"}," +
                "{\"id\":\"java\",\"version\":\"21\"},{\"id\":\"minimap\",\"version\":\"3\"}]," +
                "\"exportedBlocks\":[\"minecraft:block/stone\"],\"skippedBlocks\":[\"minecraft:block/sign\"]"));
        assertEquals(List.of(), BtaExtractedPackCheck.evaluate(pack, List.of(registry)).warnings());
    }

    @Test
    public void reportsMissingBlocksAndSharedModVersions(@TempDir Path dir) throws IOException {
        BtaRegistry registry = registry(dir, SERVER_MODS, "minecraft:block/stone", "servermod:block/ore");
        Path pack = pack(dir, info("\"mods\":[{\"id\":\"minecraft\",\"version\":\"8.0.2\"},{\"id\":\"halplibe\",\"version\":\"6.2.0\"}]," +
                "\"exportedBlocks\":[\"minecraft:block/stone\"],\"skippedBlocks\":[]"));
        List<String> warnings = BtaExtractedPackCheck.evaluate(pack, List.of(registry)).warnings();
        assertEquals(2, warnings.size(), warnings.toString());
        assertTrue(warnings.get(0).contains("1 block(s)") && warnings.get(0).contains("servermod:block/ore"), warnings.get(0));
        assertTrue(warnings.get(1).contains("minecraft (server 8.0.1, pack 8.0.2)"), warnings.get(1));
        assertFalse(warnings.get(1).contains("halplibe"));
    }

    @Test
    public void otherPackFormatIsUnusable(@TempDir Path dir) throws IOException {
        BtaRegistry registry = registry(dir, SERVER_MODS, "minecraft:block/stone");
        int other = BtaResourcePacks.PACK_FORMAT - 1;
        Path pack = pack(dir, "{\"format\":" + other + ",\"mods\":[],\"exportedBlocks\":[\"minecraft:block/stone\"],\"skippedBlocks\":[]}");
        BtaExtractedPackCheck.Result result = BtaExtractedPackCheck.evaluate(pack, List.of(registry));
        assertFalse(result.readable());
        assertEquals(1, result.warnings().size(), result.warnings().toString());
        String warning = result.warnings().get(0);
        assertTrue(warning.contains("another version of the client mod") && warning.contains("format " + other)
                && warning.contains("needs " + BtaResourcePacks.PACK_FORMAT) && warning.contains("export it again"), warning);
    }

    @Test
    public void missingPackFormatIsUnusable(@TempDir Path dir) throws IOException {
        BtaRegistry registry = registry(dir, SERVER_MODS, "minecraft:block/stone");
        Path pack = pack(dir, "{\"mods\":[],\"exportedBlocks\":[],\"skippedBlocks\":[]}");
        BtaExtractedPackCheck.Result result = BtaExtractedPackCheck.evaluate(pack, List.of(registry));
        assertFalse(result.readable());
        assertTrue(result.warnings().get(0).contains("format unknown"), result.warnings().toString());
    }

    @Test
    public void oversizedInfoFileIsUnreadable(@TempDir Path dir) throws IOException {
        BtaRegistry registry = registry(dir, SERVER_MODS, "minecraft:block/stone");
        String padding = " ".repeat((int) BtaExtractedPackCheck.MAX_INFO_BYTES);
        Path pack = pack(dir, info("\"mods\":[],\"exportedBlocks\":[],\"skippedBlocks\":[]") + padding);
        BtaExtractedPackCheck.Result result = BtaExtractedPackCheck.evaluate(pack, List.of(registry));
        assertFalse(result.readable());
        assertTrue(result.warnings().get(0).contains("larger than"), result.warnings().toString());
    }

    @Test
    public void malformedInfoMakesOnlyThatPackUnreadable(@TempDir Path dir) throws IOException {
        BtaRegistry registry = registry(dir, SERVER_MODS, "minecraft:block/stone");
        Path pack = pack(dir, info("\"mods\":[],\"exportedBlocks\":[{\"not\":\"a string\"}],\"skippedBlocks\":[]"));
        BtaExtractedPackCheck.Result result = BtaExtractedPackCheck.evaluate(pack, List.of(registry));
        assertFalse(result.readable());
        assertTrue(result.warnings().get(0).contains("malformed"), result.warnings().toString());
    }

}
