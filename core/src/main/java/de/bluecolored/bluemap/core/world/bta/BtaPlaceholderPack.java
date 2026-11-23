/*
 * This file is part of BlueMap, licensed under the MIT License (MIT).
 *
 * Copyright (c) Blue (Lukas Rieger) <https://bluecolored.de>
 * Copyright (c) contributors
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

import de.bluecolored.bluemap.core.util.Key;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Generates a fallback resource pack that draws every BTA block as a cube in its BTA map colour (per metadata
 * value). It is the lowest-priority pack, so real BTA models and textures replace it wherever they exist.
 * Blocks without a map colour (glass, torches, ...) are invisible unless they are solid.
 */
public final class BtaPlaceholderPack {

    private static final String NAMESPACE = "bluemap-bta";
    private static final int SOLID_FALLBACK_COLOR = 0xFF808080;
    private static final String EMPTY_MODEL = NAMESPACE + ":block/placeholder/empty";

    private BtaPlaceholderPack() {}

    public static void write(Path zipFile, Collection<BtaRegistry> registries) throws IOException {
        // block key -> (meta -> colour); later registries only add blocks the earlier ones don't know
        Map<Key, int[]> colorsByBlock = new LinkedHashMap<>();
        for (BtaRegistry registry : registries) {
            for (BtaRegistry.BlockInfo block : registry.getBlocks()) {
                colorsByBlock.computeIfAbsent(block.getKey(), key -> blockColors(block));
            }
        }

        Set<Integer> colors = new TreeSet<>();
        for (int[] metaColors : colorsByBlock.values())
            for (int color : metaColors) if (color != 0) colors.add(color);

        Files.createDirectories(zipFile.toAbsolutePath().getParent());
        try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(Files.newOutputStream(zipFile)))) {
            writeText(zip, "assets/" + NAMESPACE + "/models/block/placeholder/empty.json", "{\"elements\":[]}");
            for (int color : colors) {
                String name = colorName(color);
                writeText(zip, "assets/" + NAMESPACE + "/models/block/placeholder/" + name + ".json", cubeModel(name));
                zip.putNextEntry(new ZipEntry("assets/" + NAMESPACE + "/textures/block/placeholder/" + name + ".png"));
                writeTexture(zip, color);
                zip.closeEntry();
            }
            for (Map.Entry<Key, int[]> entry : colorsByBlock.entrySet()) {
                Key key = entry.getKey();
                writeText(zip, "assets/" + key.getNamespace() + "/blockstates/" + key.getValue() + ".json", blockState(entry.getValue()));
            }
        }
    }

    private static int[] blockColors(BtaRegistry.BlockInfo block) {
        int[] colors = new int[BtaRegistry.META_VALUES];
        for (int meta = 0; meta < colors.length; meta++) {
            int color = block.getMapColor(meta);
            colors[meta] = color == 0 && block.isSolid() ? SOLID_FALLBACK_COLOR : color;
        }
        return colors;
    }

    /** Variants for every metadata value whose colour differs from metadata 0, plus a default variant. */
    private static String blockState(int[] colors) {
        StringBuilder json = new StringBuilder("{\"variants\":{");
        for (int meta = 1; meta < colors.length; meta++) {
            if (colors[meta] == colors[0]) continue;
            json.append("\"meta=").append(meta).append("\":{\"model\":\"").append(modelFor(colors[meta])).append("\"},");
        }
        json.append("\"\":{\"model\":\"").append(modelFor(colors[0])).append("\"}}}");
        return json.toString();
    }

    private static String modelFor(int color) {
        return color == 0 ? EMPTY_MODEL : NAMESPACE + ":block/placeholder/" + colorName(color);
    }

    private static String cubeModel(String name) {
        String texture = NAMESPACE + ":block/placeholder/" + name;
        StringBuilder faces = new StringBuilder();
        for (String face : new String[] {"down", "up", "north", "south", "west", "east"}) {
            if (faces.length() > 0) faces.append(',');
            faces.append('"').append(face).append("\":{\"texture\":\"#all\",\"cullface\":\"").append(face).append("\"}");
        }
        return "{\"textures\":{\"all\":\"" + texture + "\",\"particle\":\"" + texture + "\"}," +
                "\"elements\":[{\"from\":[0,0,0],\"to\":[16,16,16],\"faces\":{" + faces + "}}]}";
    }

    private static String colorName(int color) {
        return String.format("%06x", color & 0xFFFFFF);
    }

    private static void writeTexture(OutputStream out, int color) throws IOException {
        BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        for (int x = 0; x < 16; x++) for (int y = 0; y < 16; y++) image.setRGB(x, y, color);
        ImageIO.write(image, "png", out);
    }

    private static void writeText(ZipOutputStream zip, String path, String text) throws IOException {
        zip.putNextEntry(new ZipEntry(path));
        zip.write(text.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

}
