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
package de.bluecolored.bluemap.common.plugin;

import com.flowpowered.math.vector.Vector2i;
import com.flowpowered.math.vector.Vector3d;
import de.bluecolored.bluemap.common.BlueMapService;
import de.bluecolored.bluemap.common.config.ConfigurationException;
import de.bluecolored.bluemap.common.config.PluginConfig.MapListing;
import de.bluecolored.bluemap.common.rendermanager.MapUpdatePreparationTask;
import de.bluecolored.bluemap.common.rendermanager.MapUpdateTask;
import de.bluecolored.bluemap.common.rendermanager.RenderFocus;
import de.bluecolored.bluemap.common.rendermanager.RenderManager;
import de.bluecolored.bluemap.common.rendermanager.RenderTask;
import de.bluecolored.bluemap.common.rendermanager.TileUpdateStrategy;
import de.bluecolored.bluemap.common.rendermanager.WorldRegionUpdateTask;
import de.bluecolored.bluemap.common.serverinterface.Player;
import de.bluecolored.bluemap.common.serverinterface.Server;
import de.bluecolored.bluemap.common.serverinterface.ServerWorld;
import de.bluecolored.bluemap.core.logger.Logger;
import de.bluecolored.bluemap.core.map.BmMap;
import de.bluecolored.bluemap.core.util.Grid;
import de.bluecolored.bluemap.core.world.bta.BtaColorContext;
import de.bluecolored.bluemap.core.world.bta.BtaWorld;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What the plugin does for BTA maps besides rendering them. It gives each BTA map's world its live
 * colour season and re-renders when the season or the resource pack a map was drawn with changed, finds the regions
 * players are in (see {@link RenderFocus}), pauses the background checks while nobody is online, and decides which
 * maps the web app lists (plugin.conf {@code list-maps}) and whether it says the maps are being redrawn. Created by the
 * plugin on load, one instance per load.
 */
class BtaMapChecks {

    /** How often the plugin runs {@link #checkColorContexts()}, {@link #checkMapList()} and {@link #checkRedraws()}. */
    static final long CHECK_INTERVAL_MILLIS = 5000;

    private final Server serverInterface;
    private final BlueMapService blueMap;
    private final PluginState pluginState;
    private final RenderManager renderManager;
    private final MapListing mapListing;

    private boolean checksPaused;
    /** Set by {@link #close()}: the plugin is unloading, so the timer's checks stop touching the closing service. */
    private boolean closed;

    BtaMapChecks(Server serverInterface, BlueMapService blueMap, PluginState pluginState, RenderManager renderManager,
                 MapListing mapListing) {
        this.serverInterface = serverInterface;
        this.blueMap = blueMap;
        this.pluginState = pluginState;
        this.renderManager = renderManager;
        this.mapListing = mapListing;
    }

    /** Stops the checks; waits for one that is running (they are synchronized). */
    synchronized void close() {
        closed = true;
    }

    /** The region positions of the online players in the world of the given map. */
    Collection<Vector2i> playerRegionsOf(BmMap map) {
        ServerWorld serverWorld = serverInterface.getServerWorld(map.getWorld()).orElse(null);
        if (serverWorld == null) return List.of();
        Grid regionGrid = map.getWorld().getRegionGrid();
        Set<Vector2i> regions = new HashSet<>();
        for (Player player : serverInterface.getOnlinePlayers().values()) {
            if (!serverWorld.equals(player.getWorld())) continue;
            Vector3d position = player.getPosition();
            regions.add(regionGrid.getCell(new Vector2i(
                    (int) Math.floor(position.getX()),
                    (int) Math.floor(position.getZ())
            )));
        }
        return regions;
    }

    /**
     * Gives each BTA map's world its live colour season and re-renders when the season differs from the one the map
     * was rendered with. The rendered season is kept in the plugin state, so a season change while the server was off
     * is caught at the next start.
     * <p>
     * A season change marks every chunk of the map as changed (the season is part of the chunk fingerprints, see
     * {@code BtaRenderFingerprintRegion}), so regions are redrawn in the new colours as they're updated: the ones
     * around online players right away (here), the rest with the next full update or when they change. A full redraw
     * of a big map each season (a BTA overworld season lasts about 4.7 hours of server time) would keep the render
     * threads busy most of the time.
     */
    synchronized void checkColorContexts() {
        if (closed) return;
        try {
            for (BmMap map : blueMap.getMaps().values()) {
                if (!(map.getWorld() instanceof BtaWorld world)) continue;
                BtaColorContext context = BtaColorContexts.get(world.getDimension());
                if (context == null) continue;

                if (!context.equals(world.getColorContext())) world.setColorContext(context);

                PluginState.MapState state = pluginState.getMapState(map);
                String rendered = state.getBtaColorContext();
                if (context.fingerprint().equals(rendered)) continue;
                state.setBtaColorContext(context.fingerprint());
                // a frozen map isn't redrawn (the season is part of what its next update compares against)
                if (rendered == null || !state.isUpdateEnabled()) continue;

                Collection<Vector2i> playerRegions = RenderFocus.getPlayerRegions(map);
                Logger.global.logInfo("The season of map '" + map.getId() + "' changed (" + rendered + " -> " +
                        context.fingerprint() + "): redrawing " + (playerRegions.isEmpty() ? "regions as they're updated" :
                        "the areas around players now, the rest as it's updated"));
                scheduleRegionsAround(map, world, playerRegions);
            }
        } catch (RuntimeException ex) {
            Logger.global.logError("Exception trying to check the seasons of the maps", ex);
        }
    }

    private void scheduleRegionsAround(BmMap map, BtaWorld world, Collection<Vector2i> playerRegions) {
        Grid regionGrid = world.getRegionGrid();
        for (Vector2i region : new HashSet<>(playerRegions)) {
            Vector2i center = regionGrid.getCellMin(region).add(regionGrid.getGridSize().div(2));
            renderManager.scheduleRenderTask(MapUpdatePreparationTask.builder()
                    .map(map)
                    .center(center)
                    .radius(regionGrid.getGridSize().getX()) // the player's region and the ones around it
                    .taskConsumer(renderManager::scheduleRenderTask)
                    .build());
        }
    }

    /**
     * Compares the resource pack each (not frozen) BTA map was rendered with to the loaded one, and re-renders the
     * whole map if it changed. At load only: the pack doesn't change while loaded. A frozen map is handled when it is
     * unfrozen, see {@link #takePackChange}.
     */
    synchronized void checkPackChange() {
        try {
            String packId = blueMap.getBtaPackId();
            int redrawn = 0;
            for (BmMap map : blueMap.getMaps().values()) {
                if (!(map.getWorld() instanceof BtaWorld)) continue;
                if (!pluginState.getMapState(map).isUpdateEnabled()) continue;

                String rendered = pluginState.getMapState(map).getBtaPackId();
                if (!takePackChange(map)) continue;
                Logger.global.logInfo("The resource pack of map '" + map.getId() + "' changed (" + rendered + " -> " +
                        packId + "), re-rendering it ...");
                renderManager.scheduleRenderTask(MapUpdatePreparationTask.updateMap(map, TileUpdateStrategy.FORCE_ALL, renderManager));
                redrawn++;
            }
            String maps = redrawn == 1 ? "1 map" : redrawn + " maps";
            if (redrawn > 0 && BtaPackChange.PLACEHOLDER_PACK_ID.equals(packId)) {
                Logger.global.logInfo("Redrawing " + maps + " in placeholder colours, since no BTA resource pack is " +
                        "loaded. Progress: /bluemap");
            } else if (redrawn > 0) {
                Logger.global.logInfo("Redrawing " + maps + " with the new resource pack. Areas near players come " +
                        "first; the rest can take minutes to hours, depending on the size of the world. Until then the " +
                        "map shows flat colours where it isn't redrawn yet. Progress: /bluemap");
            }
        } catch (RuntimeException ex) {
            Logger.global.logError("Exception trying to check the resource packs of the maps", ex);
        }
    }

    /**
     * Whether the web app lists the map ({@code list-maps}; the filter of {@link BlueMapService#setListedMapFilter}).
     * Maps of other worlds and BTA overworld maps are always listed; another dimension's map once a player has been
     * there ("visited", see {@link #checkMapList()}) or it has chunks outside the spawn area ("explored", see
     * {@link BtaWorld#hasChunksOutsideSpawnArea()}).
     */
    boolean isListed(BmMap map) {
        if (!(map.getWorld() instanceof BtaWorld world) || world.getDimension().equals(BtaWorld.DIMENSION_OVERWORLD)) {
            return true;
        }
        return switch (mapListing) {
            case VISITED -> pluginState.getMapState(map).isBtaVisited();
            case EXPLORED -> world.hasChunksOutsideSpawnArea();
            case ALWAYS -> true;
        };
    }

    /**
     * Marks the maps of the dimensions online players are in as visited ("visited"), and lists maps in the web app
     * that are now to be listed (see {@link BlueMapService#updateListedMaps}).
     */
    synchronized void checkMapList() {
        if (closed) return;
        try {
            if (mapListing == MapListing.VISITED) recordVisits();
            blueMap.updateListedMaps();
        } catch (ConfigurationException | RuntimeException ex) {
            Logger.global.logError("Exception trying to update the web app's map list", ex);
        }
    }

    private void recordVisits() {
        Collection<Player> players = serverInterface.getOnlinePlayers().values();
        if (players.isEmpty()) return;
        for (BmMap map : blueMap.getMaps().values()) {
            if (!(map.getWorld() instanceof BtaWorld)) continue;
            PluginState.MapState state = pluginState.getMapState(map);
            if (state.isBtaVisited()) continue;
            ServerWorld serverWorld = serverInterface.getServerWorld(map.getWorld()).orElse(null);
            if (serverWorld == null) continue;
            for (Player player : players) {
                if (serverWorld.equals(player.getWorld())) {
                    state.setBtaVisited(true);
                    break;
                }
            }
        }
    }

    /**
     * Records the loaded resource pack as the one the map is rendered with, and returns true if the map was rendered
     * with another one (all of it must then be re-rendered). Used at load and when a map is unfrozen (a frozen map
     * isn't re-rendered, so it keeps the old pack id until then).
     */
    synchronized boolean takePackChange(BmMap map) {
        if (!(map.getWorld() instanceof BtaWorld)) return false;
        String packId = blueMap.getBtaPackId();
        if (packId == null) return false;
        PluginState.MapState state = pluginState.getMapState(map);
        BtaPackChange.Action action = BtaPackChange.decide(state.getBtaPackId(), packId);
        if (action != BtaPackChange.Action.NONE) state.setBtaPackId(packId);
        if (action == BtaPackChange.Action.RERENDER) state.setBtaRedrawing(true);
        return action == BtaPackChange.Action.RERENDER;
    }

    /** The loaded BTA maps being redrawn after a resource pack change (see {@link #checkRedraws()}). */
    List<BmMap> redrawingMaps() {
        List<BmMap> redrawing = new ArrayList<>();
        for (BmMap map : blueMap.getMaps().values()) {
            if (map.getWorld() instanceof BtaWorld && pluginState.getMapState(map).isBtaRedrawing()) redrawing.add(map);
        }
        return redrawing;
    }

    /**
     * Ends the redraw of maps that have no redraw task left. Also called on unload, so a redraw that finished just
     * before isn't started again by {@link #resumeRedraws()} at the next load.
     */
    synchronized void clearFinishedRedraws() {
        List<RenderTask> tasks = renderManager.getScheduledRenderTasks();
        for (BmMap map : redrawingMaps()) {
            if (!hasRedrawTask(tasks, map)) pluginState.getMapState(map).setBtaRedrawing(false);
        }
    }

    /**
     * Starts again the redraws a reload or restart cut off: the task that prepares a redraw isn't saved with the other
     * render tasks, so a reload right after a pack change (before it ran) dropped the redraw, while the map already
     * recorded the new pack. Call at load, after the saved render tasks are scheduled again.
     */
    synchronized void resumeRedraws() {
        try {
            List<RenderTask> tasks = renderManager.getScheduledRenderTasks();
            for (BmMap map : redrawingMaps()) {
                if (!pluginState.getMapState(map).isUpdateEnabled() || hasRedrawTask(tasks, map)) continue;
                Logger.global.logInfo("The redraw of map '" + map.getId() + "' after the resource pack change was " +
                        "interrupted, starting it again ...");
                renderManager.scheduleRenderTask(MapUpdatePreparationTask.updateMap(map, TileUpdateStrategy.FORCE_ALL, renderManager));
            }
        } catch (RuntimeException ex) {
            Logger.global.logError("Exception trying to resume the redraw after the resource pack change", ex);
        }
    }

    /** True if a task redraws the whole map (forced), as a pack change does; live and normal updates don't count. */
    private static boolean hasRedrawTask(List<RenderTask> tasks, BmMap map) {
        for (RenderTask task : tasks) {
            if (isRedrawTask(task, map)) return true;
        }
        return false;
    }

    private static boolean isRedrawTask(RenderTask task, BmMap map) {
        if (task instanceof MapUpdatePreparationTask preparation) {
            return preparation.getMap() == map && preparation.getForce() == TileUpdateStrategy.FORCE_ALL;
        }
        if (task instanceof MapUpdateTask update) {
            if (update.getMap() != map) return false;
            for (RenderTask regionTask : update.getTasks()) {
                if (isRedrawTask(regionTask, map)) return true;
            }
            return false;
        }
        return task instanceof WorldRegionUpdateTask region &&
                region.getMap() == map && region.getForce() == TileUpdateStrategy.FORCE_ALL;
    }

    boolean isRedrawing() {
        return !redrawingMaps().isEmpty();
    }

    /**
     * Ends the redraw of maps that have no redraw task left (queued or running), and once none is left, says so and
     * removes the web app's notice. A map counts as redrawing from the pack change (see {@link #takePackChange}) until
     * then, also across restarts (the flag is in the plugin state).
     */
    synchronized void checkRedraws() {
        if (closed) return;
        try {
            if (!isRedrawing()) return;
            clearFinishedRedraws();
            if (!isRedrawing()) {
                Logger.global.logInfo("Redraw after the resource pack change finished.");
                blueMap.updateWebAppSettings();
            }
        } catch (ConfigurationException | RuntimeException ex) {
            Logger.global.logError("Exception trying to check the redraw after the resource pack change", ex);
        }
    }

    boolean isChecksPaused() {
        return checksPaused;
    }

    /**
     * Pauses the fallback update checks of all maps while no players are online (see pause-checks-while-empty).
     * Logs when the state changes.
     */
    synchronized void updateChecksPaused(Map<String, MapUpdateService> mapUpdateServices) {
        boolean paused = blueMap.getConfig().getPluginConfig().isPauseChecksWhileEmpty() &&
                serverInterface.getOnlinePlayers().isEmpty();
        if (paused != checksPaused) {
            checksPaused = paused;
            Logger.global.logInfo(paused ?
                    "No players online: pausing background checks for world changes." :
                    "Players online: resuming background checks for world changes.");
        }
        mapUpdateServices.values().forEach(service -> service.setChecksPaused(paused));
    }

}
