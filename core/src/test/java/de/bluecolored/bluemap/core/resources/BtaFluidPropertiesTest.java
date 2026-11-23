package de.bluecolored.bluemap.core.resources;

import de.bluecolored.bluemap.core.util.Key;
import de.bluecolored.bluemap.core.world.BlockState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** BlueMap for BTA: fluid groups in blockProperties.json and fluid levels from block metadata. */
public class BtaFluidPropertiesTest {

    @Test
    public void parsesFluidGroup(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("blockProperties.json");
        Files.writeString(file, "{\"minecraft:block/fluid_water_still\": {\"fluid\": \"minecraft:block/fluid_water_flowing\"}}");
        BlockPropertiesConfig config = new BlockPropertiesConfig();
        config.load(file);

        BlockState still = new BlockState(Key.parse("minecraft:block/fluid_water_still"), Map.of("meta", "0"));
        assertEquals("minecraft:block/fluid_water_flowing", config.getBlockProperties(still).getFluid());
        BlockState stone = new BlockState(Key.parse("minecraft:block/stone"), Map.of("meta", "0"));
        assertNull(config.getBlockProperties(stone).getFluid());
    }

    @Test
    public void liquidLevelFallsBackToMeta() {
        assertEquals(3, new BlockState(Key.parse("minecraft:block/fluid_water_flowing"), Map.of("meta", "3")).getLiquidLevel());
        assertEquals(15, new BlockState(Key.parse("minecraft:block/fluid_water_flowing"), Map.of("meta", "40")).getLiquidLevel());
        assertEquals(5, new BlockState(Key.parse("minecraft:water"), Map.of("level", "5")).getLiquidLevel());
    }

}
