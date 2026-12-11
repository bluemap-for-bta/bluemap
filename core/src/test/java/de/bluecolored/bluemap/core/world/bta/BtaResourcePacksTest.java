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
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Choosing among several client-exported packs in the data folder. */
public class BtaResourcePacksTest {

    private static final String MODS = "{\"id\":\"minecraft\",\"version\":\"8.0.1\"}";
    private static final String FULL = BtaExtractedPackCheckTest.info("\"mods\":[" + MODS + "],\"exportedBlocks\":[\"minecraft:block/stone\",\"mod:block/ore\"],\"skippedBlocks\":[]");
    private static final String PARTIAL = BtaExtractedPackCheckTest.info("\"mods\":[" + MODS + "],\"exportedBlocks\":[\"minecraft:block/stone\"],\"skippedBlocks\":[]");

    private static Path pack(Path dir, String name, String info, long modified) throws IOException {
        Path pack = BtaExtractedPackCheckTest.pack(dir, name, info);
        Files.setLastModifiedTime(pack, FileTime.fromMillis(modified));
        return pack;
    }

    @Test
    public void bestFitWinsOverNewer(@TempDir Path dir) throws IOException {
        Path regDir = Files.createDirectory(dir.resolve("reg"));
        BtaRegistry registry = BtaExtractedPackCheckTest.registry(regDir, MODS, "minecraft:block/stone", "mod:block/ore");
        Path full = pack(dir, "bluemap-bta-resources-aaaa.zip", FULL, 1_000_000);
        Path partial = pack(dir, "bluemap-bta-resources-bbbb.zip", PARTIAL, 2_000_000);
        Files.writeString(dir.resolve("other.zip"), "not a pack");

        BtaResourcePacks.Selection selection = BtaResourcePacks.select(dir, List.of(registry));
        assertNotNull(selection);
        assertEquals(full, selection.pack());
        assertEquals(List.of(partial), selection.unused());
        assertEquals(List.of(), selection.result().warnings());
    }

    @Test
    public void newestWinsAmongEqualFits(@TempDir Path dir) throws IOException {
        Path regDir = Files.createDirectory(dir.resolve("reg"));
        BtaRegistry registry = BtaExtractedPackCheckTest.registry(regDir, MODS, "minecraft:block/stone");
        Path oldest = pack(dir, "bluemap-bta-resources-bbbb.zip", PARTIAL, 1_000_000);
        Path newer = pack(dir, "bluemap-bta-resources-cccc.zip", PARTIAL, 3_000_000);
        Path middle = pack(dir, "bluemap-bta-resources-dddd.zip", PARTIAL, 2_000_000);

        BtaResourcePacks.Selection selection = BtaResourcePacks.select(dir, List.of(registry));
        assertNotNull(selection);
        assertEquals(newer, selection.pack());
        assertEquals(List.of(middle, oldest), selection.unused());
        assertNull(BtaResourcePacks.select(regDir, List.of(registry)));
    }

    @Test
    public void packOfAnotherFormatIsNeverUsed(@TempDir Path dir) throws IOException {
        BtaRegistry registry = BtaExtractedPackCheckTest.registry(Files.createDirectory(dir.resolve("reg")), MODS, "minecraft:block/stone");
        String otherFormat = PARTIAL.replace("\"format\":" + BtaResourcePacks.PACK_FORMAT, "\"format\":" + (BtaResourcePacks.PACK_FORMAT + 1));
        Path wrong = pack(dir, "bluemap-bta-resources-eeee.zip", otherFormat, 9_000_000); // the newest
        assertNull(BtaResourcePacks.select(dir, List.of(registry)));
        assertNull(BtaResourcePacks.select(dir, List.of()), "also for servers without BTA maps");

        Path good = pack(dir, "bluemap-bta-resources-ffff.zip", PARTIAL, 1_000_000);
        BtaResourcePacks.Selection selection = BtaResourcePacks.select(dir, List.of(registry));
        assertNotNull(selection);
        assertEquals(good, selection.pack());
        assertEquals(List.of(wrong), selection.unused());
    }

    @Test
    public void onlyTheExporterNamesCount() {
        assertTrue(BtaResourcePacks.isPackName("bluemap-bta-resources-abc.zip"));
        assertFalse(BtaResourcePacks.isPackName("bta-extracted.zip"));
        assertFalse(BtaResourcePacks.isPackName("bluemap-bta-resources-abc.jar"));
    }

}
