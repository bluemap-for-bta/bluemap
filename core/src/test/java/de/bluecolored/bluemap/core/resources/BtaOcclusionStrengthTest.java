package de.bluecolored.bluemap.core.resources;

import de.bluecolored.bluemap.core.util.Key;
import de.bluecolored.bluemap.core.world.BlockState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** BlueMap for BTA: partial corner shading (occlusionStrength in blockProperties.json). */
public class BtaOcclusionStrengthTest {

    @Test
    public void strengthFromConfigOrOccluding(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("blockProperties.json");
        Files.writeString(file, "{\"minecraft:block/leaves_oak\": {\"occluding\": true, \"occlusionStrength\": 0.8}," +
                "\"minecraft:block/stone\": {\"occluding\": true}, \"minecraft:block/glass\": {\"occluding\": false}}");
        BlockPropertiesConfig config = new BlockPropertiesConfig();
        config.load(file);
        assertEquals(0.8f, strength(config, "minecraft:block/leaves_oak"), 1e-6);
        assertEquals(1f, strength(config, "minecraft:block/stone"), 1e-6);
        assertEquals(0f, strength(config, "minecraft:block/glass"), 1e-6);
    }

    private static float strength(BlockPropertiesConfig config, String id) {
        return config.getBlockProperties(new BlockState(Key.parse(id), Map.of("meta", "0"))).getOcclusionStrength();
    }

}
