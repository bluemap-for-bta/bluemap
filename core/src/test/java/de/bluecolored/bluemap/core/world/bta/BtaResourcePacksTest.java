package de.bluecolored.bluemap.core.world.bta;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** BlueMap for BTA: choosing among several client-exported packs in the data folder. */
public class BtaResourcePacksTest {

    private static final String MODS = "{\"id\":\"minecraft\",\"version\":\"8.0.1\"}";
    private static final String FULL = "{\"mods\":[" + MODS + "],\"exportedBlocks\":[\"minecraft:block/stone\",\"mod:block/ore\"],\"skippedBlocks\":[]}";
    private static final String PARTIAL = "{\"mods\":[" + MODS + "],\"exportedBlocks\":[\"minecraft:block/stone\"],\"skippedBlocks\":[]}";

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
    public void newestWinsAmongEqualFitsAndLegacyNameCounts(@TempDir Path dir) throws IOException {
        Path regDir = Files.createDirectory(dir.resolve("reg"));
        BtaRegistry registry = BtaExtractedPackCheckTest.registry(regDir, MODS, "minecraft:block/stone");
        Path legacy = pack(dir, BtaResourcePacks.LEGACY_NAME, PARTIAL, 1_000_000);
        Path newer = pack(dir, "bluemap-bta-resources-cccc.zip", PARTIAL, 3_000_000);
        Path middle = pack(dir, "bluemap-bta-resources-dddd.zip", PARTIAL, 2_000_000);

        BtaResourcePacks.Selection selection = BtaResourcePacks.select(dir, List.of(registry));
        assertNotNull(selection);
        assertEquals(newer, selection.pack());
        assertEquals(List.of(middle, legacy), selection.unused());
        assertNull(BtaResourcePacks.select(regDir, List.of(registry)));
    }

}
