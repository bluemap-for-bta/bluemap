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
package de.bluecolored.bluemap.common.plugin;

import com.flowpowered.math.vector.Vector2i;
import de.bluecolored.bluemap.common.BlueMapService;
import de.bluecolored.bluemap.common.InterruptableReentrantLock;
import de.bluecolored.bluemap.common.api.BlueMapAPIImpl;
import de.bluecolored.bluemap.common.config.*;
import de.bluecolored.bluemap.common.debug.StateDumper;
import de.bluecolored.bluemap.common.live.LiveMarkersDataSupplier;
import de.bluecolored.bluemap.common.live.LivePlayersDataSupplier;
import de.bluecolored.bluemap.common.live.PluginLivePlayerInfoTransformer;
import de.bluecolored.bluemap.common.plugin.skins.PlayerSkinUpdater;
import de.bluecolored.bluemap.common.rendermanager.MapUpdatePreparationTask;
import de.bluecolored.bluemap.common.rendermanager.RenderManager;
import de.bluecolored.bluemap.common.rendermanager.RenderTask;
import de.bluecolored.bluemap.common.rendermanager.TileUpdateStrategy;
import de.bluecolored.bluemap.common.rendermanager.serialization.BmMapAdapter;
import de.bluecolored.bluemap.common.rendermanager.serialization.RenderTaskAdapter;
import de.bluecolored.bluemap.common.rendermanager.LiveUpdateStats;
import de.bluecolored.bluemap.common.rendermanager.RenderFocus;
import de.bluecolored.bluemap.common.rendermanager.serialization.Vector2iAdapter;
import de.bluecolored.bluemap.common.serverinterface.Server;
import de.bluecolored.bluemap.common.serverinterface.ServerEventListener;
import de.bluecolored.bluemap.common.serverinterface.ServerWorld;
import de.bluecolored.bluemap.common.web.*;
import de.bluecolored.bluemap.common.web.http.HttpServer;
import de.bluecolored.bluemap.core.BlueMap;
import de.bluecolored.bluemap.core.logger.Logger;
import de.bluecolored.bluemap.core.map.BmMap;
import de.bluecolored.bluemap.core.util.Grid;
import com.flowpowered.math.vector.Vector3d;
import de.bluecolored.bluemap.common.serverinterface.Player;
import de.bluecolored.bluemap.core.map.hires.ArrayTileModel;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.ResourcePack;
import de.bluecolored.bluemap.core.storage.Storage;
import de.bluecolored.bluemap.core.util.FileHelper;
import de.bluecolored.bluemap.core.util.Key;
import de.bluecolored.bluemap.core.util.nbt.LenientListAdapter;
import de.bluecolored.bluemap.core.util.nbt.RegistryAdapter;
import de.bluecolored.bluemap.core.util.stream.FilepartTransaction;
import de.bluecolored.bluemap.core.world.World;
import de.bluecolored.bluemap.core.world.bta.BtaColorSeason;
import de.bluecolored.bluemap.core.world.bta.BtaWorld;
import de.bluecolored.bluenbt.BlueNBT;
import de.bluecolored.bluenbt.TypeToken;
import lombok.AccessLevel;
import lombok.Getter;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.configurate.gson.GsonConfigurationLoader;
import org.spongepowered.configurate.serialize.SerializationException;

import java.io.IOException;
import java.io.InputStream;
import java.io.Writer;
import java.net.BindException;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.*;
import java.util.concurrent.TimeUnit;

import static de.bluecolored.bluemap.core.util.DurationUtil.isPositive;

@Getter
public class Plugin implements ServerEventListener {

    public static final String PLUGIN_ID = "bluemap";
    public static final String PLUGIN_NAME = "BlueMap";

    private static final String DEBUG_FILE_LOG_NAME = "file-debug-log";

    @Getter(AccessLevel.NONE)
    private final InterruptableReentrantLock loadingLock = new InterruptableReentrantLock();

    private final String implementationType;
    private final Server serverInterface;

    private BlueMapService blueMap;
    private PluginState pluginState;
    private RenderManager renderManager;
    private BlueMapAPIImpl api;

    private HttpServer webServer;
    private RoutingRequestHandler webRequestHandler;
    private Logger webLogger;

    private Timer timer;
    private java.util.concurrent.ScheduledFuture<?> liveUpdateStatsTask;
    private Map<String, MapUpdateService> mapUpdateServices;
    private boolean checksPaused;
    private PlayerSkinUpdater skinUpdater;
    private PluginLivePlayerInfoTransformer livePlayerInfoTransformer;

    private boolean loaded = false;

    public Plugin(String implementationType, Server serverInterface) {
        this.implementationType = implementationType.toLowerCase();
        this.serverInterface = serverInterface;

        StateDumper.global().register(this);
    }

    public void load() throws IOException {
        load(null, null);
    }

    private void load(@Nullable ResourcePack preloadedResourcePack, @Nullable String preloadedBtaPackId) throws IOException {
        loadingLock.lock();
        try {
            synchronized (this) {

                if (loaded) return;
                unload(); //ensure nothing is left running (from a failed load or something)

                Path packsFolder = serverInterface.getConfigFolder().resolve("packs");
                Files.createDirectories(packsFolder);

                //load configs
                BlueMapConfigManager configManager = BlueMapConfigManager.builder()
                        .gameVersion(serverInterface.getGameVersion())
                        .configRoot(serverInterface.getConfigFolder())
                        .defaultDataFolder(serverInterface.getDefaultDataFolder())
                        .defaultWebroot(serverInterface.getDefaultDataFolder().resolve("web"))
                        .packsFolder(packsFolder)
                        .modsFolder(serverInterface.getModsFolder().orElse(null))
                        .defaultBlockStates(serverInterface.getDefaultBlockstates())
                        .autoConfigWorlds(serverInterface.getLoadedServerWorlds())
                        .build();
                CoreConfig coreConfig = configManager.getCoreConfig();
                WebserverConfig webserverConfig = configManager.getWebserverConfig();
                WebappConfig webappConfig = configManager.getWebappConfig();
                PluginConfig pluginConfig = configManager.getPluginConfig();

                //apply new file-logger config
                if (coreConfig.getLog().getFile() != null) {
                    ZonedDateTime zdt = ZonedDateTime.ofInstant(Instant.now(), ZoneId.systemDefault());
                    Logger.global.put(DEBUG_FILE_LOG_NAME, () -> Logger.file(
                            Path.of(String.format(coreConfig.getLog().getFile(), zdt)),
                            coreConfig.getLog().isAppend()
                    ));
                } else {
                    Logger.global.remove(DEBUG_FILE_LOG_NAME);
                }

                Logger.global.logDebug("Loading BlueMap v%s (%s) on %s %s ...".formatted(
                        BlueMap.VERSION,
                        BlueMap.GIT_HASH,
                        implementationType,
                        serverInterface.getGameVersion()
                ));

                //load plugin state
                try {
                    GsonConfigurationLoader loader = GsonConfigurationLoader.builder()
                            .path(coreConfig.getData().resolve("pluginState.json"))
                            .build();
                    pluginState = loader.load().get(PluginState.class);
                } catch (SerializationException ex) {
                    Logger.global.logWarning("Failed to load pluginState.json (invalid format), creating a new one...");
                    pluginState = new PluginState();
                }

                //create bluemap-service
                blueMap = new BlueMapService(configManager, preloadedResourcePack);
                if (preloadedResourcePack != null) blueMap.setPreloadedBtaPackId(preloadedBtaPackId);

                //load resources
                blueMap.getOrLoadResourcePack();

                //load maps
                Map<String, BmMap> maps = blueMap.getOrLoadMaps();

                //init live data suppliers
                livePlayerInfoTransformer = new PluginLivePlayerInfoTransformer(this);

                //create and start webserver
                if (webserverConfig.isEnabled()) {
                    Path webroot = webserverConfig.getWebroot();
                    FileHelper.createDirectories(webroot);

                    this.webRequestHandler = new RoutingRequestHandler();

                    // default route
                    webRequestHandler.mount("/", new FileRequestHandler(webroot));

                    // map route
                    for (var mapConfigEntry : configManager.getMapConfigs().entrySet()) {
                        String id = mapConfigEntry.getKey();
                        MapConfig mapConfig = mapConfigEntry.getValue();

                        MapRequestHandler mapRequestHandler;
                        BmMap map = maps.get(id);
                        if (map != null) {
                            LivePlayersDataSupplier livePlayersDataSupplier = pluginConfig.isLivePlayerMarkers() ?
                                    new LivePlayersDataSupplier(serverInterface, map.getWorld(), livePlayerInfoTransformer, pluginConfig.isHideDifferentWorld()) :
                                    null;
                            LiveMarkersDataSupplier liveMarkersDataSupplier = new LiveMarkersDataSupplier(map.getMarkerSets());

                            mapRequestHandler = new MapRequestHandler(map, livePlayersDataSupplier, liveMarkersDataSupplier, webserverConfig.isSseEnabled(), pluginConfig.getPlayerUpdateInterval());
                        } else {
                            Storage storage = blueMap.getOrLoadStorage(mapConfig.getStorage());
                            mapRequestHandler = new MapRequestHandler(storage.map(id));
                        }

                        webRequestHandler.mount("/maps/" + id, mapRequestHandler);
                    }

                    // create web-logger
                    List<Logger> webLoggerList = new ArrayList<>();
                    if (webserverConfig.getLog().getFile() != null) {
                        ZonedDateTime zdt = ZonedDateTime.ofInstant(Instant.now(), ZoneId.systemDefault());
                        webLoggerList.add(Logger.file(
                                Path.of(String.format(webserverConfig.getLog().getFile(), zdt)),
                                webserverConfig.getLog().isAppend()
                        ));
                    }
                    webLogger = Logger.combine(webLoggerList);

                    try {
                        webServer = new HttpServer(
                                "BlueMap-Webserver",
                                new LoggingRequestHandler(
                                        new BlueMapResponseModifier(webRequestHandler, webserverConfig.getAdditionalHeaders()),
                                        webserverConfig.getLog().getFormat(),
                                        webLogger
                                ),
                                webserverConfig.getMaxConnectionThreads()
                        );
                        webServer.bind(new InetSocketAddress(
                                webserverConfig.resolveIp(),
                                webserverConfig.getPort()
                        ));
                        webServer.start();
                    } catch (UnknownHostException ex) {
                        throw new ConfigurationException("BlueMap failed to resolve the ip in your webserver-config.\n" +
                                "Check if that is correctly configured.", ex);
                    } catch (BindException ex) {
                        throw new ConfigurationException("BlueMap failed to bind to the configured address.\n" +
                                "This usually happens when the configured port (" + webserverConfig.getPort() + ") is already in use by some other program.", ex);
                    } catch (IOException ex) {
                        throw new ConfigurationException("""
                                BlueMap failed to initialize the webserver.
                                Check your webserver-config if everything is configured correctly.
                                (Make sure you DON'T use the same port for bluemap that you also use for your minecraft server)
                                """.strip(), ex);
                    }
                }

                //warn if no maps are configured
                if (maps.isEmpty()) {
                    Logger.global.logWarning("There are no valid maps configured, please check your map-configs! Disabling BlueMap...");
                    unload(true);
                    return;
                }

                //initialize render manager
                renderManager = new RenderManager();

                // BlueMap for BTA: full map updates render the regions around online players first
                RenderFocus.setPlayerRegions(this::playerRegions);

                // BlueMap for BTA: opt-in summary of how quickly changes reach the map (core.conf live-update-stats)
                LiveUpdateStats.setEnabled(coreConfig.isLiveUpdateStats());
                if (coreConfig.isLiveUpdateStats())
                    liveUpdateStatsTask = BlueMap.SCHEDULER.scheduleAtFixedRate(LiveUpdateStats::logSummary,
                            LiveUpdateStats.INTERVAL_MINUTES, LiveUpdateStats.INTERVAL_MINUTES, TimeUnit.MINUTES);

                // BlueMap for BTA: colours follow the live world's season (before anything renders)
                // and re-render maps that were rendered with another resource pack
                checkColorSeasons(true);

                //update webapp and settings
                if (webappConfig.isEnabled())
                    blueMap.createOrUpdateWebApp(false);

                //start skin updater
                this.skinUpdater = new PlayerSkinUpdater(this);
                if (pluginConfig.isSkinDownload()) {
                    serverInterface.registerListener(skinUpdater);
                }

                //init timer
                timer = new Timer("BlueMap-Plugin-Timer", true);

                //periodically save and release memory
                TimerTask saveTask = new TimerTask() {
                    @Override
                    public void run() {
                        save();

                        // if nothing is being actively rendered, clear caches and pools to release some heap-space
                        if (!renderManager.isRunning() || renderManager.getCurrentRenderTask() == null)
                            ArrayTileModel.instancePool().clear();
                    }
                };
                timer.schedule(saveTask, TimeUnit.MINUTES.toMillis(10), TimeUnit.MINUTES.toMillis(10));

                //periodically save markers
                int writeMarkersInterval = pluginConfig.getWriteMarkersInterval();
                if (writeMarkersInterval > 0) {
                    TimerTask saveMarkersTask = new TimerTask() {
                        @Override
                        public void run() {
                            saveMarkerStates();
                        }
                    };
                    timer.schedule(saveMarkersTask, TimeUnit.SECONDS.toMillis(writeMarkersInterval), TimeUnit.SECONDS.toMillis(writeMarkersInterval));
                }

                //periodically save players
                int writePlayersInterval = pluginConfig.getWritePlayersInterval();
                if (writePlayersInterval > 0) {
                    TimerTask savePlayersTask = new TimerTask() {
                        @Override
                        public void run() {
                            savePlayerStates();
                        }
                    };
                    timer.schedule(savePlayersTask, TimeUnit.SECONDS.toMillis(writePlayersInterval), TimeUnit.SECONDS.toMillis(writePlayersInterval));
                }

                //periodically restart the file-watchers
                TimerTask fileWatcherRestartTask = new TimerTask() {
                    @Override
                    public void run() {
                        mapUpdateServices.values().forEach(MapUpdateService::close);
                        mapUpdateServices.clear();
                        initMapUpdateTasks();
                    }
                };
                timer.schedule(fileWatcherRestartTask, TimeUnit.HOURS.toMillis(1), TimeUnit.HOURS.toMillis(1));

                // BlueMap for BTA: re-render maps when their world's season changes
                TimerTask colorSeasonTask = new TimerTask() {
                    @Override
                    public void run() {
                        checkColorSeasons();
                    }
                };
                timer.schedule(colorSeasonTask, TimeUnit.SECONDS.toMillis(5), TimeUnit.SECONDS.toMillis(5));

                //update all (non frozen) maps
                Duration fullUpdateInterval = coreConfig.getFullUpdateInterval();
                if (isPositive(fullUpdateInterval)) {
                    renderManager.scheduleRenderTasksNext(maps.values().stream()
                            .filter(map -> pluginState.getMapState(map).isUpdateEnabled())
                            .filter(map -> {
                                Instant nextUpdate = pluginState.getMapState(map).getLastFullUpdate().plus(fullUpdateInterval);
                                Duration delay = Duration.between(Instant.now(), nextUpdate);
                                return !isPositive(delay);
                            })
                            .sorted(Comparator.comparing(bmMap -> bmMap.getMapSettings().getSorting()))
                            .peek(map -> pluginState.getMapState(map).setLastFullUpdate(Instant.now()))
                            .map(map -> MapUpdatePreparationTask.updateMap(map, renderManager))
                            .toArray(RenderTask[]::new));
                }

                // load render-tasks
                Path tasksFile = blueMap.getConfig().getCoreConfig().getData().resolve("tasks.dat");
                if (Files.exists(tasksFile)) {
                    try (InputStream in = Files.newInputStream(tasksFile)) {
                        BlueNBT blueNBT = createRenderTaskBlueNBT();
                        TasksData tasksData = blueNBT.read(in, new TypeToken<>() {});
                        renderManager.scheduleRenderTasks(tasksData.getRenderTasks().stream()
                                .filter(Objects::nonNull)
                                .toArray(RenderTask[]::new)
                        );
                    } catch (Exception ex) {
                        Logger.global.logError("Failed to load tasks.dat!", ex);
                        Files.delete(tasksFile);
                    }
                }

                //watch map-changes
                this.mapUpdateServices = new HashMap<>();
                initMapUpdateTasks();

                //register listener
                serverInterface.registerListener(this);

                //enable api
                this.api = new BlueMapAPIImpl(this);
                this.api.register();

                //start render-manager
                if (pluginState.isRenderThreadsEnabled()) {
                    checkPausedByPlayerCount(); // <- this also starts the render-manager if it should start
                } else {
                    Logger.global.logInfo("Render-Threads are STOPPED! Use the command 'bluemap start' to start them.");
                }

                //done
                loaded = true;
            }
        } catch (ConfigurationException ex) {
            Logger.global.logWarning(ex.getFormattedExplanation());
            throw new IOException(ex);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            Logger.global.logWarning("Loading has been interrupted!");
        } finally {
            loadingLock.unlock();
        }
    }

    public void unload() {
        this.unload(false);
    }

    /** BlueMap for BTA: the region positions of the online players in the world of the given map. */
    private Collection<Vector2i> playerRegions(BmMap map) {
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
     * BlueMap for BTA: gives each BTA map's world its live colour season and re-renders a map (all tiles, normal
     * queue) when the season differs from the one it was rendered with. The rendered season is kept in the plugin
     * state, so a season change while the server was off is caught at the next start.
     */
    private synchronized void checkColorSeasons() {
        checkColorSeasons(false);
    }

    /**
     * A season change marks every chunk of the map as changed (the season is part of the chunk fingerprints, see
     * {@code BtaRenderFingerprintRegion}), so regions are redrawn in the new colours as they're updated: the ones
     * around online players right away (here), the rest with the next full update or when they change. A full redraw
     * of a big map each season (a BTA overworld season lasts about 4.7 hours of server time) would keep the render
     * threads busy most of the time.
     *
     * @param checkPack also compare the resource pack each map was rendered with to the loaded one (at load only:
     *                  the pack doesn't change while loaded). A changed pack re-renders the whole map.
     */
    private synchronized void checkColorSeasons(boolean checkPack) {
        BlueMapService blueMap = this.blueMap;
        RenderManager renderManager = this.renderManager;
        if (blueMap == null || renderManager == null) return;
        try {
            String packId = checkPack ? blueMap.getBtaPackId() : null;
            for (BmMap map : blueMap.getMaps().values()) {
                if (!(map.getWorld() instanceof BtaWorld world)) continue;
                PluginState.MapState state = pluginState.getMapState(map);
                String seasonChange = null, packChange = null;

                BtaColorSeason season = BtaColorSeasons.get(world.getDimension());
                if (season != null) {
                    if (!season.equals(world.getColorSeason())) world.setColorSeason(season);
                    String rendered = state.getBtaColorSeason();
                    if (!season.id().equals(rendered)) {
                        state.setBtaColorSeason(season.id());
                        if (rendered != null) seasonChange = "The season of map '" + map.getId() + "' changed (" +
                                rendered + " -> " + season.id() + ")";
                    }
                }

                // a frozen map keeps its old pack id until it's unfrozen: then it's re-rendered (see takeBtaPackChange)
                if (!state.isUpdateEnabled()) continue;

                if (packId != null) {
                    String rendered = state.getBtaResourcePack();
                    if (takeBtaPackChange(map)) packChange = "The resource pack of map '" +
                            map.getId() + "' changed (" + rendered + " -> " + packId + ")";
                }

                if (packChange != null) {
                    Logger.global.logInfo((seasonChange != null ? seasonChange + "; " : "") + packChange + ", re-rendering it ...");
                    renderManager.scheduleRenderTask(MapUpdatePreparationTask.updateMap(map, TileUpdateStrategy.FORCE_ALL, renderManager));
                } else if (seasonChange != null) {
                    Collection<Vector2i> playerRegions = RenderFocus.getPlayerRegions(map);
                    Logger.global.logInfo(seasonChange + ": redrawing " + (playerRegions.isEmpty() ? "regions as they're updated" :
                            "the areas around players now, the rest as it's updated"));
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
            }
        } catch (RuntimeException ex) {
            Logger.global.logError("Exception trying to check the seasons of the maps", ex);
        }
    }

    /**
     * BlueMap for BTA: records the loaded resource pack as the one the map is rendered with, and returns true if the
     * map was rendered with another one (all of it must then be re-rendered). Used at load and when a map is
     * unfrozen (a frozen map isn't re-rendered, so it keeps the old pack id until then).
     */
    public synchronized boolean takeBtaPackChange(BmMap map) {
        BlueMapService blueMap = this.blueMap;
        if (blueMap == null || !(map.getWorld() instanceof BtaWorld)) return false;
        String packId = blueMap.getBtaPackId();
        if (packId == null) return false;
        PluginState.MapState state = pluginState.getMapState(map);
        BtaPackChange.Action action = BtaPackChange.decide(state.getBtaResourcePack(), packId);
        if (action != BtaPackChange.Action.NONE) state.setBtaResourcePack(packId);
        return action == BtaPackChange.Action.RERENDER;
    }

    public void unload(boolean keepWebserver) {
        loadingLock.interruptAndLock();
        try {
            synchronized (this) {

                RenderFocus.setPlayerRegions(null);
                if (liveUpdateStatsTask != null) liveUpdateStatsTask.cancel(false);
                liveUpdateStatsTask = null;
                LiveUpdateStats.setEnabled(false);

                //disable api
                if (api != null) api.unregister();
                api = null;

                //unregister listeners
                serverInterface.unregisterAllListeners();
                skinUpdater = null;

                //stop scheduled threads
                if (timer != null) timer.cancel();
                timer = null;

                //stop file-watchers
                if (mapUpdateServices != null) {
                    mapUpdateServices.values().forEach(MapUpdateService::close);
                    mapUpdateServices.clear();
                }
                mapUpdateServices = null;

                //save
                save();

                // specifically save empty (disabled) players to the loaded maps
                if (blueMap != null) {
                    for (BmMap map : blueMap.getMaps().values()) {
                        map.savePlayerState();
                    }
                }

                // stop render-manager
                if (renderManager != null){
                    if (renderManager.getCurrentRenderTask() != null) {
                        renderManager.removeAllRenderTasks();
                        if (!renderManager.isRunning()) renderManager.start(1, Thread.NORM_PRIORITY);
                        try {
                            renderManager.awaitIdle(true);
                        } catch (InterruptedException ex) {
                            Thread.currentThread().interrupt();
                        }
                    }

                    renderManager.stop();
                    try {
                        renderManager.awaitShutdown();
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    }
                }
                // BlueMap for BTA: its completed tasks reference the maps (and through them the resource pack), so
                // keeping it until load() replaces it held the old pack while a reload loaded the new one (2x memory)
                renderManager = null;

                // stop webserver
                if (!keepWebserver) {
                    if (webServer != null) {
                        try {
                            webServer.close();
                        } catch (IOException ex) {
                            Logger.global.logError("Failed to close the webserver!", ex);
                        }
                        webServer = null;
                    }

                    if (webRequestHandler != null) {
                        webRequestHandler.close();
                        webRequestHandler = null;
                    }

                    if (webLogger != null) {
                        try {
                            webLogger.close();
                        } catch (Exception ex) {
                            Logger.global.logError("Failed to close the webserver-logger!", ex);
                        }
                        webLogger = null;
                    }
                }

                //close bluemap
                if (blueMap != null) {
                    try {
                        blueMap.close();
                    } catch (IOException ex) {
                        Logger.global.logError("Failed to close a bluemap-service!", ex);
                    }
                }
                blueMap = null;

                // remove file-logger
                Logger.global.remove(DEBUG_FILE_LOG_NAME);

                //clear resources
                pluginState = null;

                //done
                loaded = false;
            }
        } finally {
            loadingLock.unlock();
        }
    }

    public void reload() throws IOException {
        unload();
        load();
    }

    /**
     * {@link #reload()} but without reloading the resourcepack (if it is loaded).
     */
    public void lightReload() throws IOException {
        loadingLock.lock();
        try {
            synchronized (this) {

                if (!loaded) {
                    reload(); // reload normally
                    return;
                }

                // hold and reuse loaded resourcepack
                ResourcePack preloadedResourcePack = this.blueMap.getResourcePack();
                String preloadedBtaPackId = this.blueMap.getBtaPackId();

                unload();
                load(preloadedResourcePack, preloadedBtaPackId);

            }
        } finally {
            loadingLock.unlock();
        }
    }

    public synchronized void save() {
        if (blueMap == null) return;

        if (renderManager != null) {
            BlueNBT blueNBT = createRenderTaskBlueNBT();
            Path file = blueMap.getConfig().getCoreConfig().getData().resolve("tasks.dat");
            TasksData tasksData = new TasksData();
            tasksData.setRenderTasks(renderManager.getScheduledRenderTasks());
            try (FilepartTransaction transaction = FilepartTransaction.create(file)) {
                blueNBT.write(tasksData, transaction.out(), new TypeToken<>() {});
                transaction.commit();
            } catch (Exception ex) {
                Logger.global.logError("Failed to save tasks.dat!", ex);
            }
        }

        if (pluginState != null) {
            try {
                GsonConfigurationLoader loader = GsonConfigurationLoader.builder()
                        .path(blueMap.getConfig().getCoreConfig().getData().resolve("pluginState.json"))
                        .indent(0)
                        .build();
                loader.save(loader.createNode().set(PluginState.class, pluginState));
            } catch (Exception ex) {
                Logger.global.logError("Failed to save pluginState.json!", ex);
            }
        }

        var maps = blueMap.getMaps();
        for (BmMap map : maps.values()) {
            map.save();
        }
    }

    private BlueNBT createRenderTaskBlueNBT() {
        BlueNBT blueNBT = new BlueNBT();
        blueNBT.register(TypeToken.of(TileUpdateStrategy.class), new RegistryAdapter<>(TileUpdateStrategy.REGISTRY, Key.BLUEMAP_NAMESPACE, TileUpdateStrategy.FORCE_NONE));
        blueNBT.register(TypeToken.of(Vector2i.class), new Vector2iAdapter());
        blueNBT.register(TypeToken.of(BmMap.class), new BmMapAdapter(blueMap));

        // a bit of trickery to allow the RenderTaskAdapter to use itself recursively through BlueNBT's default serialization
        RenderTaskAdapter renderTaskAdapter = new RenderTaskAdapter();
        blueNBT.register(TypeToken.of(RenderTask.class), renderTaskAdapter);
        blueNBT.register(
                new TypeToken<>() {},
                new LenientListAdapter<>(blueNBT, TypeToken.of(RenderTask.class), e -> Logger.global.logDebug("Failed to load render-task: " + e))
        );
        renderTaskAdapter.init(blueNBT);

        return blueNBT;
    }

    public void saveMarkerStates() {
        if (blueMap == null) return;

        var maps = blueMap.getMaps();
        for (BmMap map : maps.values()) {
            map.saveMarkerState();
        }
    }

    public void savePlayerStates() {
        if (blueMap == null) return;

        var maps = blueMap.getMaps();
        for (BmMap map : maps.values()) {
            var dataSupplier = new LivePlayersDataSupplier(
                    serverInterface,
                    map.getWorld(),
                    livePlayerInfoTransformer,
                    blueMap.getConfig().getPluginConfig().isHideDifferentWorld()
            );
            try {
                map.getStorage().players().write((Writer writer) -> writer.write(dataSupplier.get()));
            } catch (Exception ex) {
                Logger.global.logError("Failed to save players for map '" + map.getId() + "'!", ex);
            }
        }
    }

    public synchronized void startWatchingMap(BmMap map) {
        stopWatchingMap(map);

        if (blueMap == null) return;

        try {
            MapUpdateService watcher = MapUpdateService.builder()
                    .renderManager(renderManager)
                    .map(map)
                    .lastFullUpdate(pluginState.getMapState(map).getLastFullUpdate())
                    .fullUpdateInterval(blueMap.getConfig().getCoreConfig().getFullUpdateInterval())
                    .regionUpdateCooldown(blueMap.getConfig().getCoreConfig().getUpdateCooldown())
                    .regionCheckInterval(blueMap.getConfig().getCoreConfig().getRegionFileCheckInterval())
                    .onFullUpdate(instant -> pluginState.getMapState(map).setLastFullUpdate(instant))
                    .build();
            watcher.setChecksPaused(checksPaused);
            watcher.start();
            mapUpdateServices.put(map.getId(), watcher);
        } catch (IOException ex) {
            Logger.global.logError("Failed to create update-watcher for map: " + map.getId() +
                    " (This means the map might not automatically update)", ex);
        } catch (UnsupportedOperationException ex) {
            Logger.global.logWarning("Update-watcher for map '" + map.getId() + "' is not supported for the world-type." +
                    " (This means the map might not automatically update)");
        }
    }

    public synchronized void stopWatchingMap(BmMap map) {
        MapUpdateService watcher = mapUpdateServices.remove(map.getId());
        if (watcher != null) {
            watcher.close();
        }
    }

    public boolean flushWorldUpdates(World world) throws IOException {
        var implWorld = serverInterface.getServerWorld(world).orElse(null);
        if (implWorld != null) return implWorld.persistWorldChanges();
        return false;
    }

    @Override
    public void onPlayerJoin(UUID playerUuid) {
        checkPausedByPlayerCountSoon();
    }

    @Override
    public void onPlayerLeave(UUID playerUuid) {
        checkPausedByPlayerCountSoon();
    }

    private void checkPausedByPlayerCountSoon() {
        // check is done a second later to make sure the player has actually joined/left and is no longer on the list
        try {
            timer.schedule(new TimerTask() {
                @Override
                public void run() {
                    checkPausedByPlayerCount();
                }
            }, 1000);
        } catch (IllegalStateException ex) { // Timer is cancelled for some reason
            Logger.global.logWarning("Timer is already cancelled, skipping player-limit checks!");
        }
    }

    /**
     * Pauses the fallback update checks of all maps while no players are online (see pause-checks-while-empty).
     */
    private synchronized void updateChecksPaused() {
        if (blueMap == null || mapUpdateServices == null) return;
        boolean paused = blueMap.getConfig().getPluginConfig().isPauseChecksWhileEmpty() &&
                getServerInterface().getOnlinePlayers().isEmpty();
        if (paused != checksPaused) {
            checksPaused = paused;
            Logger.global.logInfo(paused ?
                    "No players online: pausing background checks for world changes." :
                    "Players online: resuming background checks for world changes.");
        }
        mapUpdateServices.values().forEach(service -> service.setChecksPaused(paused));
    }

    public boolean checkPausedByPlayerCount() {
        updateChecksPaused();

        CoreConfig coreConfig = getBlueMap().getConfig().getCoreConfig();
        PluginConfig pluginConfig = getBlueMap().getConfig().getPluginConfig();

        if (
                pluginConfig.getPlayerRenderLimit() > 0 &&
                getServerInterface().getOnlinePlayers().size() >= pluginConfig.getPlayerRenderLimit()
        ) {
            if (renderManager.isRunning()) renderManager.stop();
            return true;
        } else {
            if (!renderManager.isRunning() && getPluginState().isRenderThreadsEnabled())
                renderManager.start(coreConfig.resolveRenderThreadCount(), coreConfig.getRenderThreadPriority());
            return false;
        }
    }

    public @Nullable World getWorld(ServerWorld serverWorld) {
        String id = World.id(serverWorld.getWorldFolder(), serverWorld.getDimension());
        return getBlueMap().getWorlds().get(id);
    }

    private void initMapUpdateTasks() {
        var maps = blueMap.getMaps();
        if (maps != null) {
            for (BmMap map : maps.values()) {
                if (pluginState.getMapState(map).isUpdateEnabled()) {
                    startWatchingMap(map);
                }
            }
        }
    }

    public boolean isLoading() {
        return loadingLock.isLocked();
    }

}
