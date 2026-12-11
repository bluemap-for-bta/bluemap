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
package de.bluecolored.bluemap.common.config;

import de.bluecolored.bluemap.common.BlueMapConfiguration;
import de.bluecolored.bluemap.common.config.storage.StorageConfig;
import de.bluecolored.bluemap.common.serverinterface.ServerWorld;
import de.bluecolored.bluemap.core.BlueMap;
import de.bluecolored.bluemap.core.logger.Logger;
import de.bluecolored.bluemap.core.resources.pack.datapack.DataPack;
import de.bluecolored.bluemap.core.util.FileHelper;
import de.bluecolored.bluemap.core.util.Key;
import de.bluecolored.bluemap.core.world.BlockState;
import de.bluecolored.bluemap.core.world.WorldLoaderType;
import de.bluecolored.bluemap.core.world.bta.BtaRegistry;
import de.bluecolored.bluemap.core.world.bta.BtaWorld;
import lombok.Builder;
import lombok.Getter;
import lombok.NonNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Stream;

@Getter
public class BlueMapConfigManager implements BlueMapConfiguration {

    public static final String CORE_CONFIG_NAME = "core";
    public static final String WEBSERVER_CONFIG_NAME = "webserver";
    public static final String WEBAPP_CONFIG_NAME = "webapp";
    public static final String PLUGIN_CONFIG_NAME = "plugin";
    public static final String MAPS_CONFIG_FOLDER_NAME = "maps";
    public static final String STORAGES_CONFIG_FOLDER_NAME = "storages";

    public static final String MAP_STORAGE_CONFIG_NAME = MAPS_CONFIG_FOLDER_NAME + "/map";

    public static final String FILE_STORAGE_CONFIG_NAME = STORAGES_CONFIG_FOLDER_NAME + "/file";

    // BlueMap for BTA: darkest brightness on the map: twice BTA's own minimum (overworld and Drift 0.05, nether 0.15), so dark places
    // stay readable without going full-bright. The overworld and Drift keep upstream's 0.1, which is already that.
    private static final String NETHER_AMBIENT_LIGHT = "0.3";

    // Fallbacks when the world's bta-registry.json isn't available yet (e.g. the CLI writes its templates before a
    // world is configured). They match BTA 8.0.1's "extended" overworld (sea level 128) and its 256-high nether.
    private static final int DEFAULT_BTA_SEA_LEVEL = 128;
    private static final int DEFAULT_BTA_MAX_Y = 255;
    // BTA's nether roof is solid from about 20 blocks below the top of the world (bedrock in the top 10).
    private static final int NETHER_ROOF_THICKNESS = 20;
    // Like upstream's default of 55 for a sea level of 63: start hiding dark caves a little below sea level.
    private static final int CAVE_REMOVAL_BELOW_SEA_LEVEL = 8;

    private final ConfigManager configManager;

    private final CoreConfig coreConfig;
    private final WebserverConfig webserverConfig;
    private final WebappConfig webappConfig;
    private final PluginConfig pluginConfig;
    private final Map<String, MapConfig> mapConfigs;
    private final Map<String, StorageConfig> storageConfigs;
    private final Path packsFolder;
    private final @Nullable String gameVersion;
    private final @Nullable Path modsFolder;
    private final @Nullable Map<Key, BlockState> defaultBlockStates;

    @Builder
    private BlueMapConfigManager(
            @NonNull Path configRoot,
            @Nullable String gameVersion,
            @Nullable Path defaultDataFolder,
            @Nullable Path defaultWebroot,
            @Nullable Collection<ServerWorld> autoConfigWorlds,
            @Nullable Boolean usePluginConfig,
            @Nullable Boolean isCli,
            @Nullable Path packsFolder,
            @Nullable Path modsFolder,
            @Nullable Map<Key, BlockState> defaultBlockStates
    ) throws ConfigurationException {
        // set defaults
        if (defaultDataFolder == null) defaultDataFolder = Path.of("bluemap");
        if (defaultWebroot == null) defaultWebroot = Path.of("bluemap", "web");
        if (autoConfigWorlds == null) autoConfigWorlds = Collections.emptyList();
        if (usePluginConfig == null) usePluginConfig = true;
        if (isCli == null) isCli = false;
        if (packsFolder == null) packsFolder = configRoot.resolve("packs");

        // load
        this.configManager = new ConfigManager(configRoot);
        this.coreConfig = loadCoreConfig(defaultDataFolder, isCli);
        this.webappConfig = loadWebappConfig(defaultWebroot);
        this.webserverConfig = loadWebserverConfig(webappConfig.getWebroot(), coreConfig.getData());
        this.pluginConfig = usePluginConfig ? loadPluginConfig() : new PluginConfig();
        this.storageConfigs = Collections.unmodifiableMap(loadStorageConfigs(webappConfig.getWebroot()));
        this.mapConfigs = Collections.unmodifiableMap(loadMapConfigs(autoConfigWorlds));
        this.packsFolder = packsFolder;
        this.gameVersion = gameVersion != null ? gameVersion : detectBtaVersion(mapConfigs.values());
        this.modsFolder = modsFolder;
        this.defaultBlockStates = defaultBlockStates;
    }

    private CoreConfig loadCoreConfig(Path defaultDataFolder, boolean isCli) throws ConfigurationException {
        Path configFile = configManager.resolveConfigFile(CORE_CONFIG_NAME);
        Path configFolder = configFile.getParent();
        String separator = getSeparator(defaultDataFolder.getFileSystem());

        if (!Files.exists(configFile)) {
            try {
                FileHelper.createDirectories(configFolder);
                Files.writeString(
                        configFile,
                        configManager.loadConfigTemplate(CORE_CONFIG_NAME)
                                .setVariable("timestamp", LocalDateTime.now().withNano(0).toString())
                                .setVariable("version", BlueMap.VERSION)
                                .setVariable("data", formatPath(defaultDataFolder))
                                .setVariable("implementation", "bukkit")
                                .setVariable("render-thread-count", Integer.toString(suggestRenderThreadCount()))
                                .setVariable("default-thread-priority", String.valueOf(Thread.NORM_PRIORITY))
                                .setConditional("update-interval-u-flag", isCli)
                                .setVariable("logfile", formatPath(defaultDataFolder.resolve("logs").resolve("debug.log")))
                                .setVariable("logfile-with-time", formatPath(defaultDataFolder.resolve("logs")) + separator + "debug_%1$tF_%<tH-%<tM-%<tS.log")
                                .build(),
                        StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING
                );
            } catch (IOException | NullPointerException ex) {
                Logger.global.logWarning("Failed to create default core-configuration-file: " + ex);
            }
        }

        return configManager.loadConfig(CORE_CONFIG_NAME, CoreConfig.class);
    }

    /**
     * determine render-thread preset (very pessimistic, rather let people increase it themselves)
     */
    private int suggestRenderThreadCount() {
        Runtime runtime = Runtime.getRuntime();
        int availableCores = runtime.availableProcessors();
        long availableMemoryMiB = runtime.maxMemory() / 1024L / 1024L;
        int presetRenderThreadCount = 1;
        if (availableCores >= 6 && availableMemoryMiB >= 4096)
            presetRenderThreadCount = 2;
        if (availableCores >= 10 && availableMemoryMiB >= 8192)
            presetRenderThreadCount = 3;
        return presetRenderThreadCount;
    }

    private WebserverConfig loadWebserverConfig(Path defaultWebroot, Path dataRoot) throws ConfigurationException {
        Path configFile = configManager.resolveConfigFile(WEBSERVER_CONFIG_NAME);
        Path configFolder = configFile.getParent();
        String separator = getSeparator(defaultWebroot.getFileSystem());

        if (!Files.exists(configFile)) {
            try {
                FileHelper.createDirectories(configFolder);
                Files.writeString(
                        configFile,
                        configManager.loadConfigTemplate(WEBSERVER_CONFIG_NAME)
                                .setVariable("webroot", formatPath(defaultWebroot))
                                .setVariable("logfile", formatPath(dataRoot.resolve("logs").resolve("webserver.log")))
                                .setVariable("logfile-with-time", formatPath(dataRoot.resolve("logs")) + separator + "webserver_%1$tF_%<tH-%<tM-%<tS.log")
                                .build(),
                        StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING
                );
            } catch (IOException | NullPointerException ex) {
                Logger.global.logWarning("Failed to create default webserver-configuration-file: " + ex);
            }
        }

        return configManager.loadConfig(WEBSERVER_CONFIG_NAME, WebserverConfig.class);
    }

    private WebappConfig loadWebappConfig(Path defaultWebroot) throws ConfigurationException {
        Path configFile = configManager.resolveConfigFile(WEBAPP_CONFIG_NAME);
        Path configFolder = configFile.getParent();

        if (!Files.exists(configFile)) {
            try {
                FileHelper.createDirectories(configFolder);
                Files.writeString(
                        configFile,
                        configManager.loadConfigTemplate(WEBAPP_CONFIG_NAME)
                                .setVariable("webroot", formatPath(defaultWebroot))
                                .build(),
                        StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING
                );
            } catch (IOException | NullPointerException ex) {
                Logger.global.logWarning("Failed to create default webapp-configuration-file: " + ex);
            }
        }

        return configManager.loadConfig(WEBAPP_CONFIG_NAME, WebappConfig.class);
    }

    private PluginConfig loadPluginConfig() throws ConfigurationException {
        Path configFile = configManager.resolveConfigFile(PLUGIN_CONFIG_NAME);
        Path configFolder = configFile.getParent();

        if (!Files.exists(configFile)) {
            try {
                FileHelper.createDirectories(configFolder);
                Files.writeString(
                        configFile,
                        configManager.loadConfigTemplate(PLUGIN_CONFIG_NAME)
                                .build(),
                        StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING
                );
            } catch (IOException | NullPointerException ex) {
                Logger.global.logWarning("Failed to create default webapp-configuration-file: " + ex);
            }
        }

        return configManager.loadConfig(PLUGIN_CONFIG_NAME, PluginConfig.class);
    }

    private Map<String, MapConfig> loadMapConfigs(Collection<ServerWorld> autoConfigWorlds) throws ConfigurationException {
        Map<String, MapConfig> mapConfigs = new HashMap<>();

        Path mapConfigFolder = configManager.getConfigRoot().resolve(MAPS_CONFIG_FOLDER_NAME);

        if (!Files.exists(mapConfigFolder)){
            try {
                FileHelper.createDirectories(mapConfigFolder);
                if (autoConfigWorlds.isEmpty()) {
                    Path worldFolder = Path.of("world");
                    Files.writeString(
                            configManager.resolveConfigFile(MAPS_CONFIG_FOLDER_NAME + "/overworld"),
                            createOverworldMapTemplate("Overworld", worldFolder,
                                    BtaWorld.DIMENSION_OVERWORLD, BtaWorld.DIMENSION_OVERWORLD, 0).build(),
                            StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING
                    );
                    Files.writeString(
                            configManager.resolveConfigFile(MAPS_CONFIG_FOLDER_NAME + "/nether"),
                            createNetherMapTemplate("Nether", worldFolder,
                                    BtaWorld.DIMENSION_NETHER, BtaWorld.DIMENSION_NETHER, 100).build(),
                            StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING
                    );
                    Files.writeString(
                            configManager.resolveConfigFile(MAPS_CONFIG_FOLDER_NAME + "/drift"),
                            createDriftMapTemplate("Drift", worldFolder,
                                    BtaWorld.DIMENSION_DRIFT, BtaWorld.DIMENSION_DRIFT, 200).build(),
                            StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING
                    );
                } else {
                    // make sure overworld-dimensions come first, so they are the ones where the
                    // dimension-key is omitted in the generated map-id
                    List<ServerWorld> overworldFirstAutoConfigWorlds = new ArrayList<>(autoConfigWorlds.size());
                    overworldFirstAutoConfigWorlds.addAll(autoConfigWorlds);
                    overworldFirstAutoConfigWorlds.sort(Comparator.comparingInt(w ->
                            DataPack.DIMENSION_OVERWORLD.equals(w.getDimension()) ? 0 : 1
                    ));

                    Set<String> mapIds = new HashSet<>();
                    for (var world : overworldFirstAutoConfigWorlds) writeMapConfig(world, mapIds);
                }
            } catch (IOException | NullPointerException ex) {
                throw new ConfigurationException("BlueMap failed to create default map-configuration-files in\n" +
                        mapConfigFolder.toAbsolutePath().normalize() + "\n" +
                        "Check if BlueMap has the permission to create and read from this folder.",
                        ex);
            }
        }

        Set<String> loadedFiles = new HashSet<>();
        loadMapConfigFiles(mapConfigFolder, mapConfigs, loadedFiles);

        // BlueMap for BTA: dimensions that appeared since (e.g. added by a mod) get a map of their own, unless listed
        // in core.conf's skip-new-dimensions
        Set<String> mapIds = new HashSet<>(mapConfigs.keySet());
        boolean added = false;
        for (var world : autoConfigWorlds) {
            Path worldFolder = world.getWorldFolder().toAbsolutePath().normalize();
            boolean mapped = mapConfigs.values().stream().anyMatch(m -> m.getWorld() != null
                    && m.getWorld().toAbsolutePath().normalize().equals(worldFolder)
                    && world.getDimension().equals(m.getDimension()));
            if (mapped || coreConfig.getSkipNewDimensions().contains(world.getDimension().getFormatted())) continue;
            // a world folder no map uses yet (e.g. the server's level-name changed) is not a new dimension: say so
            boolean newFolder = mapConfigs.values().stream().noneMatch(m -> m.getWorld() != null
                    && m.getWorld().toAbsolutePath().normalize().equals(worldFolder));
            try {
                String id = writeMapConfig(world, mapIds);
                added = true;
                if (newFolder) {
                    Logger.global.logWarning("New world folder '" + worldFolder.getFileName() + "' (did the server's " +
                            "level-name change?): created the map '" + id + "' (maps/" + id + ".conf) for its " +
                            world.getDimension().getFormatted() + "; it will be rendered like the others, which takes " +
                            "render time and disk space. Maps of other world folders stay and keep their tiles. " +
                            "To not get this map, delete that file.");
                } else {
                    Logger.global.logInfo("New dimension " + world.getDimension().getFormatted() + ": created the map '" + id +
                            "' (maps/" + id + ".conf); it will be rendered like the others, which takes render time and disk space. " +
                            "To not get a map for it, delete that file and add the dimension to skip-new-dimensions in core.conf.");
                }
            } catch (IOException ex) {
                Logger.global.logWarning("Failed to create a map for the new dimension " + world.getDimension().getFormatted() + ": " + ex);
            }
        }
        if (added) loadMapConfigFiles(mapConfigFolder, mapConfigs, loadedFiles);

        return mapConfigs;
    }

    /** Writes a map config for the world's dimension (id unique among {@code mapIds}, which it is added to); returns the id. */
    private String writeMapConfig(ServerWorld world, Set<String> mapIds) throws IOException {
        Path worldFolder = world.getWorldFolder().normalize();
        Key dimension = world.getDimension();
        Key dimensionType = world.getDimensionType().orElse(dimension);

        String dimensionName = dimension.getNamespace().equals("minecraft") ?
                dimension.getValue() : dimension.getFormatted();

        // find unique map id
        String id = sanitiseMapId(worldFolder.getFileName().toString()).toLowerCase(Locale.ROOT);
        if (mapIds.contains(id))
            id = sanitiseMapId(worldFolder.getFileName() + "_" + dimensionName).toLowerCase(Locale.ROOT);
        int i = 1;
        String uniqueId = id;
        while (mapIds.contains(uniqueId))
            uniqueId = id + "_" + (++i);
        mapIds.add(uniqueId);

        Path configFile = configManager.resolveConfigFile(MAPS_CONFIG_FOLDER_NAME + "/" + uniqueId);
        String name = worldFolder.getFileName() + " (" + dimensionName + ")";
        if (i > 1) name = name + " (" + i + ")";

        ConfigTemplate template = switch (world.getDimension().getFormatted()) {
            case "minecraft:overworld" -> createOverworldMapTemplate(name, worldFolder, dimension, dimensionType, i - 1);
            case "minecraft:the_nether", "minecraft:nether" -> createNetherMapTemplate(name, worldFolder, dimension, dimensionType, i - 1 + 100);
            case "minecraft:the_end" -> createEndMapTemplate(name, worldFolder, dimension, dimensionType, i - 1 + 200);
            case "minecraft:drift" -> createDriftMapTemplate(name, worldFolder, dimension, dimensionType, i - 1 + 200);
            default -> createOverworldMapTemplate(name, worldFolder, dimension, dimensionType, i - 1 + 300);
        };

        Files.writeString(
                configFile,
                template.build(),
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING
        );
        return uniqueId;
    }

    private void loadMapConfigFiles(Path mapConfigFolder, Map<String, MapConfig> mapConfigs, Set<String> loadedFiles) throws ConfigurationException {
        try (Stream<Path> configFiles = Files.list(mapConfigFolder)) {
            for (var configFile : configFiles.toArray(Path[]::new)) {
                if (!configManager.isConfigFile(configFile)) continue;
                if (!loadedFiles.add(configFile.getFileName().toString())) continue;
                String id = sanitiseMapId(configManager.getConfigName(configFile));

                if (mapConfigs.containsKey(id)) {
                    throw new ConfigurationException("At least two of your map-config file-names result in ambiguous map-id's!\n" +
                            configFile.toAbsolutePath().normalize() + "\n" +
                            "To resolve this issue, rename this file to something else.");
                }

                try {
                    MapConfig mapConfig = configManager.loadConfig(configFile, MapConfig.class);
                    mapConfig.checkLegacy();
                    mapConfigs.put(id, mapConfig);
                } catch (ConfigurationException ex) {
                    throw new ConfigurationException("Failed to load map-config:\n" +
                            configFile.toAbsolutePath().normalize(),
                            ex);
                }
            }
        } catch (IOException ex) {
            throw new ConfigurationException("BlueMap failed to read your map configuration from\n" +
                            mapConfigFolder.toAbsolutePath().normalize() + "\n" +
                            "Check if BlueMap has the permission to create and read from this folder.",
                    ex);
        }
    }

    private Map<String, StorageConfig> loadStorageConfigs(Path defaultWebroot) throws ConfigurationException {
        Map<String, StorageConfig> storageConfigs = new HashMap<>();

        Path storageConfigFolder = configManager.getConfigRoot().resolve(STORAGES_CONFIG_FOLDER_NAME);

        if (!Files.exists(storageConfigFolder)){
            try {
                FileHelper.createDirectories(storageConfigFolder);
                Files.writeString(
                        configManager.resolveConfigFile(FILE_STORAGE_CONFIG_NAME),
                        configManager.loadConfigTemplate(FILE_STORAGE_CONFIG_NAME)
                                .setVariable("root", formatPath(defaultWebroot.resolve("maps")))
                                .build(),
                        StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING
                );
            } catch (IOException | NullPointerException ex) {
                throw new ConfigurationException("BlueMap failed to create default storage-configuration-files in\n" +
                                storageConfigFolder.toAbsolutePath().normalize() + "\n" +
                                "Check if BlueMap has the permission to create and read from this folder.",
                        ex);
            }
        }


        try (Stream<Path> configFiles = Files.list(storageConfigFolder)) {
            for (var configFile : configFiles.toArray(Path[]::new)) {
                if (!configManager.isConfigFile(configFile)) continue;
                String id = configManager.getConfigName(configFile);

                StorageConfig storageConfig = configManager.loadConfig(configFile, StorageConfig.Base.class); // load superclass
                storageConfig = configManager.loadConfig(configFile, storageConfig.getStorageType().getConfigType()); // load actual config type

                storageConfigs.put(id, storageConfig);
            }
        } catch (IOException ex) {
            throw new ConfigurationException("BlueMap failed to read your map configuration from\n" +
                            storageConfigFolder.toAbsolutePath().normalize() + "\n" +
                            "Check if BlueMap has the permission to create and read from this folder.",
                    ex);
        }

        return storageConfigs;
    }

    private String sanitiseMapId(String id) {
        return id.replaceAll("\\W", "_");
    }

    private ConfigTemplate createOverworldMapTemplate(String name, Path worldFolder, Key dimension, Key dimensionType, int sorting) throws IOException {
        return configManager.loadConfigTemplate(MAP_STORAGE_CONFIG_NAME)
                .setVariable("name", name)
                .setVariable("sorting", "" + sorting)
                .setVariable("world", formatPath(worldFolder))
                .setVariable("dimension", dimension.getFormatted())
                .setConditional("display-dimension-type", !dimension.equals(dimensionType))
                .setVariable("dimension-type", dimensionType.getFormatted())
                .setVariable("sky-color", "#7dabff")
                .setVariable("void-color", "#000000")
                .setVariable("ambient-light", "0.1")
                .setVariable("remove-caves-below-y", Integer.toString(btaCaveRemovalY(worldFolder, dimension)))
                .setConditional("remove-nether-ceiling", false);
    }

    private ConfigTemplate createNetherMapTemplate(String name, Path worldFolder, Key dimension, Key dimensionType, int sorting) throws IOException {
        return configManager.loadConfigTemplate(MAP_STORAGE_CONFIG_NAME)
                .setVariable("name", name)
                .setVariable("sorting", "" + sorting)
                .setVariable("world", formatPath(worldFolder))
                .setVariable("dimension", dimension.getFormatted())
                .setConditional("display-dimension-type", !dimension.equals(dimensionType))
                .setVariable("dimension-type", dimensionType.getFormatted())
                .setVariable("sky-color", "#290000")
                .setVariable("void-color", "#150000")
                .setVariable("ambient-light", NETHER_AMBIENT_LIGHT)
                .setVariable("remove-caves-below-y", "-10000")
                .setConditional("remove-nether-ceiling", true)
                .setVariable("nether-ceiling-min-y", Integer.toString(btaRoofMaxY(worldFolder, dimension) - NETHER_ROOF_THICKNESS))
                .setVariable("nether-ceiling-max-y", Integer.toString(btaRoofMaxY(worldFolder, dimension)));
    }

    private int btaCaveRemovalY(Path worldFolder, Key dimension) {
        BtaRegistry.DimensionInfo info = btaDimension(worldFolder, dimension);
        return (info != null ? info.getOceanY() : DEFAULT_BTA_SEA_LEVEL) - CAVE_REMOVAL_BELOW_SEA_LEVEL;
    }

    private int btaRoofMaxY(Path worldFolder, Key dimension) {
        BtaRegistry.DimensionInfo info = btaDimension(worldFolder, dimension);
        return info != null ? info.getMaxY() : DEFAULT_BTA_MAX_Y;
    }

    /** The dimension in the world's registry file; {@link BtaRegistry#load} reuses the parsed file while it is unchanged. */
    private static BtaRegistry.@Nullable DimensionInfo btaDimension(Path worldFolder, Key dimension) {
        try {
            return BtaRegistry.load(BtaRegistry.resolvePath(worldFolder, null)).getDimension(dimension);
        } catch (IOException ex) {
            return null;
        }
    }

    /** The game version for logs and the version command, taken from the first BTA map whose registry loads. */
    private static @Nullable String detectBtaVersion(Collection<MapConfig> mapConfigs) {
        for (MapConfig mapConfig : mapConfigs) {
            if (mapConfig.getLoader() != WorldLoaderType.BTA || mapConfig.getWorld() == null) continue;
            try {
                return "Better than Adventure! " + BtaRegistry.load(BtaRegistry.resolvePath(mapConfig.getWorld(), mapConfig.getBtaRegistry())).getGameVersion();
            } catch (IOException ignored) {}
        }
        return null;
    }

    // BTA's sky-island dimension: open sky, no floor
    private ConfigTemplate createDriftMapTemplate(String name, Path worldFolder, Key dimension, Key dimensionType, int sorting) throws IOException {
        return configManager.loadConfigTemplate(MAP_STORAGE_CONFIG_NAME)
                .setVariable("name", name)
                .setVariable("sorting", "" + sorting)
                .setVariable("world", formatPath(worldFolder))
                .setVariable("dimension", dimension.getFormatted())
                .setConditional("display-dimension-type", !dimension.equals(dimensionType))
                .setVariable("dimension-type", dimensionType.getFormatted())
                .setVariable("sky-color", "#7dabff")
                .setVariable("void-color", "#7dabff")
                .setVariable("ambient-light", "0.1")
                .setVariable("remove-caves-below-y", "-10000")
                .setConditional("remove-nether-ceiling", false);
    }

    private ConfigTemplate createEndMapTemplate(String name, Path worldFolder, Key dimension, Key dimensionType, int sorting) throws IOException {
        return configManager.loadConfigTemplate(MAP_STORAGE_CONFIG_NAME)
                .setVariable("name", name)
                .setVariable("sorting", "" + sorting)
                .setVariable("world", formatPath(worldFolder))
                .setVariable("dimension", dimension.getFormatted())
                .setConditional("display-dimension-type", !dimension.equals(dimensionType))
                .setVariable("dimension-type", dimensionType.getFormatted())
                .setVariable("sky-color", "#080010")
                .setVariable("void-color", "#080010")
                .setVariable("ambient-light", "0.6")
                .setVariable("remove-caves-below-y", "-10000")
                .setConditional("remove-nether-ceiling", false);
    }

    public static String formatPath(Path path) {
        // normalize path
        path = Path.of("")
                .toAbsolutePath()
                .relativize(path.toAbsolutePath())
                .normalize();
        String pathString = path.toString();

        String formatted = pathString;
        String separator = FileSystems.getDefault().getSeparator();

        // try to replace separator with standardized forward slash
        if (!separator.equals("/"))
            formatted = pathString.replace(separator, "/");

        // sanity check forward slash compatibility
        if (!Path.of(formatted).equals(path))
            formatted = pathString;

        // escape all backslashes
        formatted = formatted.replace("\\", "\\\\");

        return formatted;
    }

    public static String getSeparator(FileSystem fs) {
        String separator = fs.getSeparator();
        if (separator.equals("/")) return separator;

        try {
            if (fs.getPath("separator", "check").equals(fs.getPath("separator/check"))) return "/";
        } catch (InvalidPathException ignore) {}

        return separator;
    }

}
