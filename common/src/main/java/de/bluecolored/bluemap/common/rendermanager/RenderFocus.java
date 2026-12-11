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
package de.bluecolored.bluemap.common.rendermanager;

import com.flowpowered.math.vector.Vector2i;
import de.bluecolored.bluemap.core.logger.Logger;
import de.bluecolored.bluemap.core.map.BmMap;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * BlueMap for BTA: where players are, so full map updates render the regions around them first. The plugin sets
 * the provider while it is loaded; without one (CLI, nobody online), updates keep upstream's order.
 */
public final class RenderFocus {

    /** Live updates within this many regions (in x and z) of a player's region count as near the player. */
    public static final int NEAR_PLAYER_REGIONS = 1;
    /** How long player regions are cached: the render queue asks often (see RenderManager), players move slowly. */
    static final long CACHE_MILLIS = 1000;

    private static volatile Function<BmMap, Collection<Vector2i>> playerRegionsProvider;
    private static final Map<String, Cached> cache = new ConcurrentHashMap<>();

    private record Cached(BmMap map, long time, Collection<Vector2i> regions) {}

    private RenderFocus() {}

    /**
     * Sets the function giving the region positions of the online players in a map's world (null to clear). Static
     * because the render queue and the update services have no common owner; the plugin sets it on load and clears
     * it on unload.
     */
    public static void setPlayerRegionsProvider(Function<BmMap, Collection<Vector2i>> provider) {
        playerRegionsProvider = provider;
        cache.clear();
    }

    public static Collection<Vector2i> getPlayerRegions(BmMap map) {
        Function<BmMap, Collection<Vector2i>> provider = playerRegionsProvider;
        if (provider == null) return List.of();
        long now = System.currentTimeMillis();
        Cached cached = cache.get(map.getId());
        if (cached != null && now - cached.time() < CACHE_MILLIS) return cached.regions();
        return load(provider, map, now);
    }

    /**
     * The last known player regions of a map, never calling the provider (empty for a map nobody has asked about
     * yet). For code that holds a lock the server interface must not be called under, see {@link #refreshStale()}.
     */
    public static Collection<Vector2i> getCachedPlayerRegions(BmMap map) {
        Cached cached = cache.get(map.getId());
        return cached != null ? cached.regions() : List.of();
    }

    /** Reloads the cached player regions that are older than the cache time. Call without holding any lock. */
    public static void refreshStale() {
        Function<BmMap, Collection<Vector2i>> provider = playerRegionsProvider;
        if (provider == null) return;
        long now = System.currentTimeMillis();
        for (Cached cached : cache.values()) {
            if (now - cached.time() >= CACHE_MILLIS) load(provider, cached.map(), now);
        }
    }

    private static Collection<Vector2i> load(Function<BmMap, Collection<Vector2i>> provider, BmMap map, long now) {
        Collection<Vector2i> regions;
        try {
            regions = List.copyOf(provider.apply(map));
        } catch (RuntimeException ex) {
            Logger.global.logDebug("Failed to get the player regions of map '" + map.getId() + "': " + ex);
            regions = List.of();
        }
        cache.put(map.getId(), new Cached(map, now, regions));
        return regions;
    }

    /** Squared distance (in regions) from the region to the nearest of the players' regions, or -1 without players. */
    public static long distanceSquared(Collection<Vector2i> playerRegions, Vector2i region) {
        long best = -1;
        for (Vector2i player : playerRegions) {
            long dx = region.getX() - player.getX(), dz = region.getY() - player.getY();
            long distance = dx * dx + dz * dz;
            if (best < 0 || distance < best) best = distance;
        }
        return best;
    }

    /** Whether the region is within {@link #NEAR_PLAYER_REGIONS} of a player's region (in x and z). */
    public static boolean isNearPlayer(Collection<Vector2i> playerRegions, Vector2i region) {
        for (Vector2i player : playerRegions) {
            if (Math.abs(player.getX() - region.getX()) <= NEAR_PLAYER_REGIONS &&
                    Math.abs(player.getY() - region.getY()) <= NEAR_PLAYER_REGIONS) return true;
        }
        return false;
    }

}
