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
package de.bluecolored.bluemap.core.map.hires.block;

import com.github.benmanes.caffeine.cache.LoadingCache;
import de.bluecolored.bluemap.core.map.TextureGallery;
import de.bluecolored.bluemap.core.map.hires.RenderSettings;
import de.bluecolored.bluemap.core.map.hires.TileModelView;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.ResourcePack;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.blockstate.Variant;
import de.bluecolored.bluemap.core.util.Caches;
import de.bluecolored.bluemap.core.util.math.Color;
import de.bluecolored.bluemap.core.world.BlockState;
import de.bluecolored.bluemap.core.world.block.Block;
import de.bluecolored.bluemap.core.world.block.BlockAccess;
import de.bluecolored.bluemap.core.world.block.BlockNeighborhood;
import de.bluecolored.bluemap.core.world.block.ExtendedBlock;
import de.bluecolored.bluemap.core.world.bta.BtaWorld;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

public class BlockStateModelRenderer {

    private final ResourcePack resourcePack;
    private final LoadingCache<BlockRendererType, BlockRenderer> blockRenderers;

    private final List<Variant> variants = new ArrayList<>();
    private final Consumer<Variant> addVariant = variants::add;

    public BlockStateModelRenderer(ResourcePack resourcePack, TextureGallery textureGallery, RenderSettings renderSettings) {
        this.resourcePack = resourcePack;
        this.blockRenderers = Caches.build(type -> type.create(resourcePack, textureGallery, renderSettings));
    }

    public void render(BlockNeighborhood block, TileModelView blockModel, Color blockColor) {
        render(block, block.getBlockState(), blockModel, blockColor);
    }

    private final Color waterloggedColor = new Color();
    public void render(BlockNeighborhood block, BlockState blockState, TileModelView tileModel, Color blockColor) {
        blockColor.set(0, 0, 0, 0, true);

        //shortcut for air
        if (blockState.isAir()) return;

        int modelStart = tileModel.getStart();

        // render block
        renderModel(block, blockState, tileModel.initialize(), blockColor);

        // add water if block is waterlogged
        if (blockState.isWaterlogged() || block.getProperties().isAlwaysWaterlogged()) {
            waterloggedColor.set(0f, 0f, 0f, 0f, true);
            renderModel(block, BlockState.WATER, tileModel.initialize(), waterloggedColor);
            blockColor.set(waterloggedColor.overlay(blockColor.premultiplied()));
        }

        tileModel.initialize(modelStart);
    }

    /** BlueMap for BTA: true if the block is in a world of a retro type (see {@link ResourcePack#getBtaRetroState}). */
    private static boolean isBtaRetro(BlockNeighborhood block) {
        BlockAccess access = block;
        while (access instanceof ExtendedBlock extended) access = extended.getBlockAccess();
        return access instanceof Block b && b.getWorld() instanceof BtaWorld world && world.getColorSeason().retro();
    }

    private final Color variantColor = new Color();
    private void renderModel(BlockNeighborhood block, BlockState blockState, TileModelView tileModel, Color blockColor) {
        int modelStart = tileModel.getStart();

        // BlueMap for BTA: in retro world types, blocks with a retro look use it (exported as a block of its own)
        if (isBtaRetro(block)) blockState = resourcePack.getBtaRetroState(blockState);
        // BlueMap for BTA: blocks whose look depends on their neighbours pick their model by those neighbours
        blockState = resourcePack.getBtaNeighbourRules().resolve(block, blockState);
        // BlueMap for BTA: blocks whose look depends on their tile entity's saved data (statue pose, spawner mob, ...)
        blockState = resourcePack.getBtaBlockEntityRules().resolve(block, blockState);

        var stateResource = resourcePack.getBlockState(blockState);
        if (stateResource == null) return;

        float blockColorOpacity = 0;
        variants.clear();
        stateResource.forEach(blockState, block.getX(), block.getY(), block.getZ(), addVariant);
        // BlueMap for BTA: models attached by saved data (an item in a statue's hand)
        resourcePack.getBtaBlockEntityRules().addAttachments(block, blockState, resourcePack, addVariant);

        //noinspection ForLoopReplaceableByForEach
        for (int i = 0; i < variants.size(); i++) {
            variantColor.set(0f, 0f, 0f, 0f, true);

            Variant variant = variants.get(i);
            blockRenderers.get(variant.getRenderer())
                    .render(block, variant, tileModel.initialize(), variantColor);

            if (variantColor.a > blockColorOpacity)
                blockColorOpacity = variantColor.a;
            blockColor.add(variantColor.premultiplied());
        }

        if (blockColor.a > 0) {
            blockColor.flatten().straight();
            blockColor.a = blockColorOpacity;
        }

        tileModel.initialize(modelStart);
    }

}
