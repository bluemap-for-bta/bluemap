package de.bluecolored.bluemap.core.map.hires.block.color;

import de.bluecolored.bluemap.core.resources.pack.PackVersion;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.ResourcePack;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.texture.ColorMap;
import de.bluecolored.bluemap.core.util.Key;
import de.bluecolored.bluemap.core.util.math.Color;
import de.bluecolored.bluemap.core.world.bta.BtaColorSeason;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** BlueMap for BTA: colour map choice by season, world type and dimension, as BTA's Colorizer. */
public class BtaColorizerCalculatorTest {

    private static ColorMap uniform(int rgb) {
        int[] map = new int[65536];
        Arrays.fill(map, rgb);
        return new ColorMap(map);
    }

    private static int rgb(ColorMap map) {
        Color c = map.getColor(0.5, 0.5, new Color(), new Color());
        return Math.round(c.r * 255) << 16 | Math.round(c.g * 255) << 8 | Math.round(c.b * 255);
    }

    @Test
    public void picksSeasonThenWorldTypeThenDimensionThenDefault() {
        ResourcePack pack = new ResourcePack(new PackVersion(0, 0));
        pack.getColormaps().put(Key.minecraft("colormap/grass/default"), uniform(0x000001));
        pack.getColormaps().put(Key.minecraft("colormap/grass/nether"), uniform(0x000002));
        pack.getColormaps().put(Key.minecraft("colormap/grass/winter"), uniform(0x000003));
        pack.getColormaps().put(Key.minecraft("colormap/grass/overworld_summer"), uniform(0x000004));
        BtaColorizerCalculator grass = new BtaColorizerCalculator(pack, "grass", null);

        assertEquals(4, rgb(grass.colorMap(new BtaColorSeason("overworld_summer", null, "overworld", false))));
        assertEquals(1, rgb(grass.colorMap(new BtaColorSeason("overworld_fall", null, "overworld", false))));
        assertEquals(3, rgb(grass.colorMap(new BtaColorSeason("overworld_winter", "winter", "overworld", false))));
        assertEquals(2, rgb(grass.colorMap(BtaColorSeason.of(Key.minecraft("nether")))));
        assertNull(new BtaColorizerCalculator(pack, "oak", null).colorMap(BtaColorSeason.of(Key.minecraft("overworld"))));
    }

    @Test
    public void colorMapFilesAndId() {
        BtaColorSeason season = new BtaColorSeason("overworld_spring", "hell", "overworld", true);
        assertEquals(List.of("overworld_spring", "hell", "overworld", "default"), season.colorMapFiles());
        assertEquals("overworld_spring/hell/overworld/retro", season.id());
        assertEquals(List.of("drift", "default"), BtaColorSeason.of(Key.minecraft("drift")).colorMapFiles());
    }

}
