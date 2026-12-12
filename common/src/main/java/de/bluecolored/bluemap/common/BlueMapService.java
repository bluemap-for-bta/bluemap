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
package de.bluecolored.bluemap.common;

import de.bluecolored.bluemap.common.config.ConfigurationException;
import de.bluecolored.bluemap.common.config.MapConfig;
import de.bluecolored.bluemap.common.config.storage.StorageConfig;
import de.bluecolored.bluemap.common.debug.StateDumper;
import de.bluecolored.bluemap.common.plugin.BtaPackChange;
import de.bluecolored.bluemap.common.plugin.BtaPackSetup;
import de.bluecolored.bluemap.common.plugin.Plugin;
import de.bluecolored.bluemap.core.logger.Logger;
import de.bluecolored.bluemap.core.map.BmMap;
import de.bluecolored.bluemap.core.resources.DefaultBlockstatesConfig;
import de.bluecolored.bluemap.core.resources.pack.PackVersion;
import de.bluecolored.bluemap.core.resources.pack.datapack.DataPack;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.ResourcePack;
import de.bluecolored.bluemap.core.storage.Storage;
import de.bluecolored.bluemap.core.util.FileHelper;
import de.bluecolored.bluemap.core.util.Key;
import de.bluecolored.bluemap.core.world.BlockState;
import de.bluecolored.bluemap.core.world.World;
import de.bluecolored.bluemap.core.world.WorldLoader;
import de.bluecolored.bluemap.core.world.WorldLoaderType;
import de.bluecolored.bluemap.core.world.bta.BtaPlaceholderPack;
import de.bluecolored.bluemap.core.world.bta.BtaRegistry;
import de.bluecolored.bluemap.core.world.bta.BtaResourcePacks;
import de.bluecolored.bluemap.core.world.bta.BtaWorld;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * This is the attempt to generalize as many actions as possible to have CLI and Plugins run on the same general setup-code.
 */
public class BlueMapService implements Closeable {

    // There is no Minecraft client jar to read pack formats from anymore, so the formats are fixed.
    // They only decide which overlays of packs (including BlueMap's resourceExtensions) apply.
    private static final PackVersion RESOURCE_PACK_VERSION = new PackVersion(4, 0); // Minecraft 1.13, the earliest format upstream supported
    private static final PackVersion DATA_PACK_VERSION = new PackVersion(12, 0); // Minecraft 1.19.4, the earliest format upstream supported

    private final BlueMapConfiguration config;
    private final WebFilesManager webFilesManager;

    private ResourcePack resourcePack;
    private BtaResourcePacks.@Nullable Selection btaSelection; // the pack chosen for this service (see selectBtaResourcePack)
    private boolean btaSelectionResolved;
    private @Nullable Map<Path, BtaRegistry> btaRegistries; // loaded once (resource pack selection and placeholder pack)
    private @Nullable String preloadedBtaPackId; // the id of the pack inside a preloaded resource pack
    private Predicate<BmMap> listedMapFilter = map -> true; // see listedMapConfigs
    private BooleanSupplier btaRedrawing = () -> false; // see setBtaRedrawingCheck
    private final Set<String> unlistedMaps = new HashSet<>();
    private boolean webAppSettingsWritten;
    private final Map<String, World> worlds;
    private final Map<String, BmMap> maps;
    private final Map<String, Storage> storages;

    public BlueMapService(BlueMapConfiguration configuration, @Nullable ResourcePack preloadedResourcePack) {
        this(configuration);
        this.resourcePack = preloadedResourcePack;
    }

    public BlueMapService(BlueMapConfiguration configuration) {
        this.config = configuration;
        this.webFilesManager = new WebFilesManager(config.getWebappConfig().getWebroot());

        this.worlds = new ConcurrentHashMap<>();
        this.maps = new ConcurrentHashMap<>();
        this.storages = new ConcurrentHashMap<>();

        StateDumper.global().register(this);
    }

    public WebFilesManager getWebFilesManager() {
        return webFilesManager;
    }

    public synchronized void createOrUpdateWebApp(boolean force) throws ConfigurationException {
        try {
            WebFilesManager webFilesManager = getWebFilesManager();

            // update web-app files
            if (force || webFilesManager.filesNeedUpdate()) {
                webFilesManager.updateFiles();
            }

            // update settings.json
            Map<String, MapConfig> listedMapConfigs = listedMapConfigs(); // BlueMap for BTA
            if (!config.getWebappConfig().isUpdateSettingsFile()) {
                webFilesManager.loadSettings();
                webFilesManager.addFrom(config.getWebappConfig());
                webFilesManager.addFrom(listedMapConfigs);
            } else {
                webFilesManager.setFrom(config.getWebappConfig());
                webFilesManager.setFrom(listedMapConfigs);
            }
            webFilesManager.setPlayerUpdateInterval(config.getPluginConfig().getPlayerUpdateInterval());
            webFilesManager.setBtaPackLoaded(!isBtaPackMissing());
            webFilesManager.setBtaRedrawing(btaRedrawing.getAsBoolean());
            webFilesManager.saveSettings();
            webAppSettingsWritten = true;

        } catch (IOException ex) {
            throw new ConfigurationException("Failed to update web-app files!", ex);
        }
    }

    /**
     * BlueMap for BTA: decides which loaded maps the web app lists (the plugin sets it from plugin.conf's
     * {@code list-maps}); maps that aren't loaded are listed. Default: all.
     */
    public synchronized void setListedMapFilter(Predicate<BmMap> filter) {
        this.listedMapFilter = filter;
    }

    /**
     * BlueMap for BTA: tells whether the maps are being redrawn with a new resource pack (the plugin sets it), written
     * to the web app's settings. Default: never.
     */
    public synchronized void setBtaRedrawingCheck(BooleanSupplier redrawing) {
        this.btaRedrawing = redrawing;
    }

    /** BlueMap for BTA: writes the web app's settings again, if they were written on load (web app enabled). */
    public synchronized void updateWebAppSettings() throws ConfigurationException {
        if (webAppSettingsWritten) createOrUpdateWebApp(false);
    }

    /** BlueMap for BTA: the maps for the web app's map list, see {@link #setListedMapFilter}. */
    private synchronized Map<String, MapConfig> listedMapConfigs() {
        unlistedMaps.clear();
        Map<String, MapConfig> listed = new LinkedHashMap<>();
        config.getMapConfigs().forEach((id, mapConfig) -> {
            BmMap map = maps.get(id);
            if (map != null && !listedMapFilter.test(map)) unlistedMaps.add(id);
            else listed.put(id, mapConfig);
        });
        return listed;
    }

    /**
     * BlueMap for BTA: writes the web app's settings again once a map left out of its map list is to be listed; open
     * pages show it after a reload.
     */
    public synchronized void updateListedMaps() throws ConfigurationException {
        if (!webAppSettingsWritten) return;
        for (String id : unlistedMaps) {
            BmMap map = maps.get(id);
            if (map != null && listedMapFilter.test(map)) {
                Logger.global.logInfo("The map '" + id + "' is now listed in the web app (open map pages show it after a reload).");
                updateWebAppSettings();
                return;
            }
        }
    }

    /**
     * Gets all loaded maps.
     * @return A map of loaded maps
     */
    public Map<String, BmMap> getMaps() {
        return Collections.unmodifiableMap(maps);
    }

    /**
     * Gets all loaded worlds.
     * @return A map of loaded worlds
     */
    public Map<String, World> getWorlds() {
        return Collections.unmodifiableMap(worlds);
    }

    /**
     * Gets or loads configured maps.
     * @return A map of loaded maps
     */
    public Map<String, BmMap> getOrLoadMaps() throws InterruptedException {
        return getOrLoadMaps(mapId -> true);
    }

    /**
     * Gets or loads configured maps.
     * @param filter A predicate filtering map-ids that should be loaded
     *               (if maps are already loaded, they will be returned as well)
     * @return A map of all loaded maps
     */
    public synchronized Map<String, BmMap> getOrLoadMaps(Predicate<String> filter) throws InterruptedException {
        for (var entry : config.getMapConfigs().entrySet()) {
            if (Thread.interrupted()) throw new InterruptedException();

            if (!filter.test(entry.getKey())) continue;
            if (maps.containsKey(entry.getKey())) continue;

            try {
                loadMap(entry.getKey(), entry.getValue());
            } catch (ConfigurationException ex) {
                ex.printLog(Logger.global);
            }
        }
        return Collections.unmodifiableMap(maps);
    }

    private synchronized void loadMap(String id, MapConfig mapConfig) throws ConfigurationException, InterruptedException {
        String name = mapConfig.getName();
        if (name == null) name = id;

        Path worldFolder = mapConfig.getWorld();
        Key dimension = mapConfig.getDimension();

        // if there is no world configured, we assume the map is static, or supplied from a different server
        if (worldFolder == null) {
            Logger.global.logInfo("The map '" + name + "' has no world configured. The map will be displayed, but it will not be updated by this bluemap instance!");
            return;
        }

        // if there is no dimension configured, we assume world-folder is actually the dimension-folder and convert (backwards compatibility)
        if (dimension == null) {
            worldFolder = worldFolder.normalize();
            if (worldFolder.endsWith("DIM-1")) {
                worldFolder = worldFolder.getParent();
                dimension = DataPack.DIMENSION_THE_NETHER;
            } else if (worldFolder.endsWith("DIM1")) {
                worldFolder = worldFolder.getParent();
                dimension = DataPack.DIMENSION_THE_END;
            } else if (
                    worldFolder.getNameCount() > 3 &&
                    worldFolder.getName(worldFolder.getNameCount() - 3).toString().equals("dimensions")
            ) {
                String namespace = worldFolder.getName(worldFolder.getNameCount() - 2).toString();
                String value = worldFolder.getName(worldFolder.getNameCount() - 1).toString();
                worldFolder = worldFolder.subpath(0, worldFolder.getNameCount() - 3);
                dimension = new Key(namespace, value);
            } else {
                dimension = DataPack.DIMENSION_OVERWORLD;
            }

            Logger.global.logInfo("The map '" + name + "' has no dimension configured.\n" +
                    "Assuming world: '" + worldFolder + "' and dimension: '" + dimension + "'.");
        }

        if (!Files.isDirectory(worldFolder)) {
            throw new ConfigurationException(
                    "'" + worldFolder.toAbsolutePath().normalize() + "' does not exist or is no directory!\n" +
                    "Check if the 'world' setting in the config-file for that map is correct, or remove the entire config-file if you don't want that map.");
        }

        String worldId = World.id(worldFolder, dimension);
        World world = worlds.get(worldId);
        if (world == null) {
            WorldLoader worldLoader = mapConfig.getLoader(); // TODO: the world-loader is not reflected in the world-id (-> separate world configs?)

            try {
                Logger.global.logDebug("Loading world " + worldId + " ...");
                if (worldLoader == WorldLoaderType.BTA) {
                    // the BTA loader takes its registry file from the map config, which WorldLoader has no access to
                    BtaWorld.setFingerprintFolder(config.getCoreConfig().getData().resolve("bta-fingerprints"));
                    world = BtaWorld.load(worldFolder, dimension, mapConfig.getBtaRegistry());
                } else {
                    List<Path> worldPacks = worldLoader.worldDataPacks(worldFolder, dimension);
                    DataPack dataPack = loadDataPack(worldPacks);
                    world = worldLoader.loadWorld(worldFolder, dimension, mapConfig.getDimensionType(), dataPack); // TODO: the dimension-type is not reflected in the world-id (-> separate world configs?)
                }
                worlds.put(worldId, world);
            } catch (IOException ex) {
                throw new ConfigurationException("Failed to load world " + worldId + "!", ex);
            }
        }

        Storage storage = getOrLoadStorage(mapConfig.getStorage());

        try {

            Logger.global.logInfo("Loading map '" + id + "'...");
            BmMap map = new BmMap(
                    id,
                    name,
                    world,
                    storage.map(id),
                    getOrLoadResourcePack(),
                    mapConfig
            );
            maps.put(id, map);

            // load markers
            map.getMarkerSets().putAll(mapConfig.parseMarkerSets());

        } catch (IOException | ConfigurationException ex) {
            throw new ConfigurationException("Failed to load map '" + id + "'!", ex);
        }
    }

    public synchronized Storage getOrLoadStorage(String storageId) throws ConfigurationException, InterruptedException {
        Storage storage = storages.get(storageId);

        if (storage == null) {
            try {
                StorageConfig storageConfig = getConfig().getStorageConfigs().get(storageId);
                if (storageConfig == null) {
                    throw new ConfigurationException("There is no storage-configuration for '" + storageId + "'!\n" +
                            "You will either need to define that storage, or change the map-config to use a storage-config that exists.");
                }

                Logger.global.logInfo("Initializing Storage: '" + storageId + "' (Type: '" + storageConfig.getStorageType().getKey() + "')");

                storage = storageConfig.createStorage();
                storage.initialize();
            } catch (Exception ex) {
                ConfigurationException confEx = new ConfigurationException(
                        "Failed to load and initialize the storage '" + storageId + "'!",
                        ex
                );

                if (storage != null) {
                    try {
                        storage.close();
                    } catch (Exception closeEx) {
                        confEx.addSuppressed(closeEx);
                    }
                }

                throw confEx;
            }

            storages.put(storageId, storage);
        }

        return storage;
    }

    public Map<String, Storage> getLoadedStorages() {
        return Collections.unmodifiableMap(storages);
    }

    public @Nullable ResourcePack getResourcePack() {
        return resourcePack;
    }

    public synchronized ResourcePack getOrLoadResourcePack() throws ConfigurationException, InterruptedException {
        if (resourcePack == null) {
            if (Thread.interrupted()) throw new InterruptedException();

            Deque<Path> packRoots = getPackRoots();
            logBtaResourcePack();

            try {
                ResourcePack resourcePack = new ResourcePack(RESOURCE_PACK_VERSION);
                resourcePack.loadResources(packRoots);
                this.resourcePack = resourcePack;
                this.webFilesManager.setBtaPackLoaded(!isBtaPackMissing());
            } catch (IOException | RuntimeException e) {
                throw new ConfigurationException("Failed to parse resources!\n" +
                        "Is one of your resource-packs corrupted?", e);
            }
        }

        return this.resourcePack;
    }

    public synchronized DataPack loadDataPack(List<Path> worldPacks) throws ConfigurationException, InterruptedException {
        if (Thread.interrupted()) throw new InterruptedException();

        Deque<Path> packRoots = getPackRoots(worldPacks);

        try {
            DataPack datapack = new DataPack(DATA_PACK_VERSION);
            datapack.loadResources(packRoots);
            return datapack;
        } catch (IOException | RuntimeException e) {
            throw new ConfigurationException("Failed to parse resources!\n" +
                    "Is one of your resource-packs corrupted?", e);
        }
    }

    private synchronized Deque<Path> getPackRoots(Path... additionalRoots) throws ConfigurationException, InterruptedException {
        return getPackRoots(List.of(additionalRoots));
    }

    private synchronized Deque<Path> getPackRoots(Iterable<Path> additionalRoots) throws ConfigurationException, InterruptedException {
        @Nullable Path packsFolder = config.getPacksFolder();
        @Nullable Path modsFolder = config.getModsFolder();

        try {
            FileHelper.createDirectories(packsFolder);
        } catch (IOException ex) {
            throw new ConfigurationException(
                    "BlueMap failed to create this folder:\n" +
                            packsFolder + "\n" +
                            "Does BlueMap have sufficient permissions?",
                    ex);
        }

        if (Thread.interrupted()) throw new InterruptedException();

        Deque<@NotNull Path> packRoots = new LinkedList<>();

        // load from pack folder
        if (packsFolder != null && Files.isDirectory(packsFolder)) {
            try (Stream<Path> packFiles = Files.list(packsFolder)) {
                packFiles
                        .sorted(Comparator.reverseOrder())
                        .forEach(packRoots::add);
            } catch (IOException e) {
                throw new ConfigurationException("Failed to access packs folder.", e);
            }
        }

        // add additional roots
        additionalRoots.forEach(packRoots::add);

        // load from mods folder
        if (config.getCoreConfig().isScanForModResources() && modsFolder != null && Files.isDirectory(modsFolder)) {
            try (Stream<Path> packFiles = Files.list(modsFolder)) {
                packFiles
                        .filter(Files::isRegularFile)
                        .filter(file -> file.getFileName().toString().endsWith(".jar"))
                        .forEach(packRoots::add);
            } catch (IOException e) {
                throw new ConfigurationException("Failed to access packs folder.", e);
            }
        }

        // BlueMap for BTA: the pack exported by the client mod (real models and textures). It ranks above the
        // generated placeholder pack, which stays as the fallback for anything the export doesn't cover.
        BtaResourcePacks.Selection btaPack = selectBtaResourcePack();
        if (btaPack != null) packRoots.add(btaPack.pack());

        Path defaultBlockstatesPack = updateDefaultBlockstatesPack();
        if (defaultBlockstatesPack != null) packRoots.add(defaultBlockstatesPack);

        Path btaPlaceholderPack = updateBtaPlaceholderPack();
        if (btaPlaceholderPack != null) packRoots.add(btaPlaceholderPack);

        packRoots.add(updateResourceExtensionsPack());

        return packRoots;
    }

    private synchronized Path updateResourceExtensionsPack() throws ConfigurationException {
        Path resourceExtensionsFile = config.getCoreConfig().getData().resolve("resourceExtensions.zip");

        try {
            Files.deleteIfExists(resourceExtensionsFile);
            FileHelper.createDirectories(resourceExtensionsFile.getParent());
            URL resourceExtensionsUrl = Objects.requireNonNull(
                    Plugin.class.getResource("/de/bluecolored/bluemap/resourceExtensions.zip")
            );
            FileHelper.copy(resourceExtensionsUrl, resourceExtensionsFile);
        } catch (IOException ex) {
            throw new ConfigurationException(
                    "Failed to create resourceExtensions.zip!\n" +
                            "Does BlueMap has sufficient write permissions?",
                    ex);
        }

        return resourceExtensionsFile;
    }

    /**
     * BlueMap for BTA: the client-exported pack to load (best fit for the BTA maps, then newest), or null. Chosen
     * once per service, so the pack that is loaded, logged and reported to the web app and the plugin state is
     * always the same one.
     */
    private synchronized BtaResourcePacks.@Nullable Selection selectBtaResourcePack() {
        if (!btaSelectionResolved) {
            Path folder = BtaResourcePacks.folder(config.getCoreConfig().getData());
            // created up front, so the admin finds the folder the setup steps name
            if (hasBtaMaps()) {
                try {
                    FileHelper.createDirectories(folder);
                } catch (IOException ex) {
                    Logger.global.logWarning("Failed to create " + folder + ": " + ex);
                }
            }
            btaSelection = BtaResourcePacks.select(folder, loadBtaRegistries().values());
            btaSelectionResolved = true;
        }
        return btaSelection;
    }

    /** BlueMap for BTA: true if any configured map is a BTA map. */
    public boolean hasBtaMaps() {
        for (MapConfig mapConfig : config.getMapConfigs().values()) {
            if (mapConfig.getLoader() == WorldLoaderType.BTA && mapConfig.getWorld() != null) return true;
        }
        return false;
    }

    /** BlueMap for BTA: which client-exported pack the maps are drawn with, see {@link BtaPackChange#packId}. */
    public synchronized String getBtaPackId() {
        if (preloadedBtaPackId != null) return preloadedBtaPackId;
        BtaResourcePacks.Selection selection = selectBtaResourcePack();
        return BtaPackChange.packId(selection == null ? null : selection.pack().getFileName().toString());
    }

    /** BlueMap for BTA: for a preloaded resource pack (light reload), the id of the pack it was loaded with. */
    public synchronized void setPreloadedBtaPackId(@Nullable String id) {
        this.preloadedBtaPackId = id;
    }

    /** BlueMap for BTA: true if there are BTA maps and they are drawn with the generated placeholder colours. */
    public boolean isBtaPackMissing() {
        return hasBtaMaps() && BtaPackChange.PLACEHOLDER_PACK_ID.equals(getBtaPackId());
    }

    /**
     * BlueMap for BTA: logs which client-exported pack is used, warns if it doesn't fit the blocks and mods of the
     * BTA maps, and lists packs that aren't used (the admin may delete them; BlueMap never does).
     */
    private void logBtaResourcePack() {
        BtaResourcePacks.Selection selection = selectBtaResourcePack();
        if (selection == null) {
            if (hasBtaMaps()) logBtaPackMissing();
            return;
        }
        Logger.global.logInfo("Using the BTA resource pack " + selection.pack().getFileName());
        for (String warning : selection.result().warnings()) Logger.global.logWarning(warning);
        // packs that can't be used were warned about already
        List<String> names = new ArrayList<>();
        for (Path unused : selection.unused()) {
            if (!selection.warned().contains(unused)) names.add(unused.getFileName().toString());
        }
        if (!names.isEmpty()) {
            Logger.global.logInfo("Not used (a worse fit or older; delete them if you don't need them): " +
                    String.join(", ", names));
        }
    }

    private void logBtaPackMissing() {
        Logger.global.logWarning(BtaPackSetup.consoleWarning());
    }

    /** The registries of all BTA maps, by registry file; files that fail to load are skipped (the map reports it). */
    private synchronized Map<Path, BtaRegistry> loadBtaRegistries() {
        if (btaRegistries != null) return btaRegistries;
        Map<Path, BtaRegistry> registries = new LinkedHashMap<>();
        for (MapConfig mapConfig : config.getMapConfigs().values()) {
            if (mapConfig.getLoader() != WorldLoaderType.BTA || mapConfig.getWorld() == null) continue;
            Path registryFile = BtaRegistry.resolvePath(mapConfig.getWorld(), mapConfig.getBtaRegistry());
            if (registries.containsKey(registryFile)) continue;
            try {
                registries.put(registryFile, BtaRegistry.load(registryFile));
            } catch (IOException ex) {
                // the map itself will fail to load with this error, no need to report it twice
                Logger.global.logDebug("Skipping BTA registry: " + ex);
            }
        }
        return btaRegistries = registries;
    }

    /**
     * Writes the BTA placeholder pack (blocks drawn in their map colours) for the registries of all BTA maps.
     * Returns null if there are no BTA maps or none of their registry files could be loaded.
     */
    private synchronized @Nullable Path updateBtaPlaceholderPack() throws ConfigurationException {
        Path placeholderPackFile = config.getCoreConfig().getData().resolve("btaPlaceholders.zip");
        Map<Path, BtaRegistry> registries = loadBtaRegistries();

        try {
            Files.deleteIfExists(placeholderPackFile);
            if (registries.isEmpty()) return null;
            BtaPlaceholderPack.write(placeholderPackFile, registries.values());
            return placeholderPackFile;
        } catch (IOException ex) {
            throw new ConfigurationException(
                    "Failed to create btaPlaceholders.zip!\n" +
                            "Does BlueMap have sufficient write permissions?",
                    ex);
        }
    }

    private synchronized @Nullable Path updateDefaultBlockstatesPack() throws ConfigurationException {
        Path defaultBlockstatesFile = config.getCoreConfig().getData().resolve("defaultBlockstates.zip");
        Map<Key, BlockState> defaultBlockStates = config.getDefaultBlockStates();

        if (defaultBlockStates != null) {
            try {
                Files.deleteIfExists(defaultBlockstatesFile);
                FileHelper.createDirectories(defaultBlockstatesFile.getParent());

                // group by namespace, so each namespace gets its own defaultBlockstates.json
                Map<String, Map<Key, BlockState>> defaultBlockStatesByNamespace = new HashMap<>();
                for (Map.Entry<Key, BlockState> entry : defaultBlockStates.entrySet()) {
                    defaultBlockStatesByNamespace
                            .computeIfAbsent(entry.getKey().getNamespace(), unused -> new HashMap<>())
                            .put(entry.getKey(), entry.getValue());
                }

                try (
                        ZipOutputStream zipOut = new ZipOutputStream(new BufferedOutputStream(Files.newOutputStream(defaultBlockstatesFile)));
                        Writer writer = new OutputStreamWriter(zipOut, StandardCharsets.UTF_8)
                ) {
                    for (Map.Entry<String, Map<Key, BlockState>> namespaceEntry : defaultBlockStatesByNamespace.entrySet()) {
                        zipOut.putNextEntry(new ZipEntry("data/" + namespaceEntry.getKey() + "/defaultBlockstates.json"));
                        DefaultBlockstatesConfig blockstatesConfig = new DefaultBlockstatesConfig();
                        blockstatesConfig.load(namespaceEntry.getValue());
                        blockstatesConfig.save(writer);
                        zipOut.closeEntry();
                    }
                }
            } catch (IOException ex) {
                throw new ConfigurationException(
                        "Failed to create defaultBlockstates.zip!\n" +
                                "Does BlueMap have sufficient write permissions?",
                        ex);
            }
        }

        return Files.exists(defaultBlockstatesFile) ? defaultBlockstatesFile : null;
    }

    public BlueMapConfiguration getConfig() {
        return config;
    }

    @Override
    public void close() throws IOException {
        IOException exception = null;

        for (Storage storage : storages.values()) {
            try {
                if (storage != null) {
                    storage.close();
                }
            } catch (IOException ex) {
                if (exception == null) exception = ex;
                else exception.addSuppressed(ex);
            }
        }

        if (exception != null)
            throw exception;
    }

}
