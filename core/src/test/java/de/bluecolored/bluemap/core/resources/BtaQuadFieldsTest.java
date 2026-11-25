package de.bluecolored.bluemap.core.resources;

import de.bluecolored.bluemap.core.resources.adapter.ResourcesGson;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.model.Quad;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** BlueMap for BTA: raw-face quad fields survive the models' Gson (which maps field names to snake_case). */
class BtaQuadFieldsTest {

    @Test
    void btaQuadFieldsAreRead() {
        Quad quad = ResourcesGson.INSTANCE.fromJson("""
                {"vertices": [[0,0,0,0,0],[0,16,0,0,16],[16,16,0,16,16],[16,0,0,16,0]], "texture": "minecraft:block/stone",
                 "color": "#ff0000", "colorizer": "grass", "climate": [0.5, 0.25], "hideIfOccupied": [1, 0, -2]}
                """, Quad.class);
        assertArrayEquals(new int[] {1, 0, -2}, quad.getHideIfOccupied());
        assertEquals("#ff0000", quad.getColor());
        assertEquals("grass", quad.getColorizer());
        assertArrayEquals(new float[] {0.5f, 0.25f}, quad.getClimate());
    }

}
