# Removed upstream features

This fork removed parts of BlueMap 5.29 that BTA doesn't need right now. Each section says what the feature did, every place it was wired in, and how to bring it back. The original code is always available at the latest upstream tag merged into this repo, now **`v5.31`** (`git show v5.31:<path>`, or `git checkout v5.31 -- <path>` to restore files; older versions at `v5.29`).

General notes for restoring anything:
- This fork targets **Java 17**. Code restored from `v5.31` may use Java 21+ features. Upstream's style of fixes is described in the "Target Java 17" commit message (`git log --grep "Target Java 17"`). The files were checked at `v5.29`, where (unless noted below) they contained none; upstream changes since then may have added some.
- Keep package names (`de.bluecolored.bluemap.*`) unchanged so diffs against upstream stay small.
- Add the restored feature as a module behind a config option where possible (see `../PLAN.md`, modularity decision).

---

## SQL storage (MySQL / MariaDB / PostgreSQL / SQLite)

**Removed in:** commit "Remove SQL storage".

**What it did:** an alternative to file storage that keeps map tiles and metadata in a database. Users created a storage config with `storage-type: sql`, a JDBC `connection-url`, connection properties (user and password), `max-connections`, an optional custom JDBC driver jar and class, and a compression setting. Maps chose it with `storage: "<config-name>"` in their map config.

**Files removed (restore all from `v5.31`):**
- `core/src/main/java/de/bluecolored/bluemap/core/storage/sql/`: `SQLStorage`, `SQLMapStorage`, `SQLGridStorage`, `SQLItemStorage`, `Database` (connection pool), `PageSpliterator`, and `commandset/` (`CommandSet`, `AbstractCommandSet`, and one SQL dialect class each for `MySQLCommandSet`, `PostgreSQLCommandSet` and `SqliteCommandSet`).
- `common/src/main/java/de/bluecolored/bluemap/common/config/storage/`: `SQLConfig`, `Dialect` (picks a command set from the JDBC URL), `CommandSetProvider`.
- `common/src/main/resources/de/bluecolored/bluemap/config/storages/sql.conf`: the commented example config written on first start.

**Wiring to re-add:**
1. `common/.../config/storage/StorageType.java`: the `SQL` constant (`new Impl(Key.bluemap("sql"), SQLConfig.class)`) and its entry in `REGISTRY`.
2. `common/.../config/BlueMapConfigManager.java`: the `SQL_STORAGE_CONFIG_NAME` constant (`STORAGES_CONFIG_FOLDER_NAME + "/sql"`) and, in `loadStorageConfigs`, the second `Files.writeString(...)` that writes `sql.conf` next to `file.conf` when the storages folder is first created.
3. `common/.../commands/commands/StoragesCommand.java`: the `instanceof SQLConfig` block that prints "Dialect" and "Compression" in `/bluemap storages <id>`, plus its import.
4. `core/build.gradle.kts`: `api ( libs.commons.dbcp2 ) { exclude ( group = "jakarta.transaction", module = "jakarta.transaction-api" ) }`.
5. `gradle/libs.versions.toml`: `commons-dbcp2 = { module = "org.apache.commons:commons-dbcp2", version = "2.14.0" }` (Java 8 bytecode, fine on 17).

**Things to know:**
- JDBC drivers were **not** bundled upstream. The runtime (server) had to provide one, or users pointed the config at a driver jar. On BTA nothing provides drivers, so bundling one (e.g. SQLite) or documenting the driver-jar option would be needed.
- Removed code checked: no Java 21+ features.
- If restored inside the BTA mod jar, also check that dbcp2, commons-pool and commons-logging get renamed when bundled (shading), the same as BlueMap's other libraries.

---

## Addon loader (third-party jar addons)

**Removed in:** commit "Remove addon loader and metrics".

**What it did:** at startup, scanned the `packs/` config folder for `.jar` files that declared themselves as BlueMap addons, worked out a load order from their declared dependencies and loaded them with a combined class loader. Addons then used BlueMapAPI.

**Why removed:** in this fork, optional features are internal modules, and other BTA mods integrate as Fabric mods using BlueMapAPI. A second plug-in system would duplicate Fabric. BlueMapAPI itself is **kept**.

**Files removed:** `common/src/main/java/de/bluecolored/bluemap/common/addons/` (`AddonLoader`, `Addon`, `AddonInfo`, `LoadedAddon`, `CombinedClassLoader`).

**Wiring to re-add:**
1. `common/.../plugin/Plugin.java` in `load()`: `AddonLoader.INSTANCE.tryLoadAddons(packsFolder);` right after the packs folder is created, plus its import.
2. `implementations/cli/.../BlueMapCLI.java` in `main`: the same call after `Files.createDirectories(packsFolder)`, plus its import.

**Things to know:** removed code checked, no Java 21+ features. The packs folder is still created, because it is also the resource-pack folder.

---

## Usage metrics

**Removed in:** commit "Remove addon loader and metrics".

**What it did:** sent a small report (implementation type, BlueMap version, Minecraft version) to `https://metrics.bluecolored.de/bluemap/` one minute after start and every 30 minutes after that (Plugin), and once per run (CLI). It was controlled by `metrics: true|false` in `core.conf`, and platforms could override it through `Server.isMetricsEnabled()`.

**Why removed:** the endpoint belongs to upstream BlueMap's author; reports from this fork would misrepresent their stats. **Do not restore it pointing at upstream's endpoint.** If this project ever wants its own metrics, design it fresh, opt-in and documented.

**Files removed:** `common/src/main/java/de/bluecolored/bluemap/common/metrics/Metrics.java`.

**Wiring removed:** the `metrics` field in `common/.../config/CoreConfig.java`; the `useMetricsConfig` builder parameter and the `.setConditional("metrics", …)` call in `BlueMapConfigManager`; the `${metrics<< … >>}` block in `config/core.conf`; `Server.isMetricsEnabled()`; the metrics `TimerTask` in `Plugin.load()`; the `Metrics.sendReportAsync` call in `BlueMapCLI`.

---

## Mojang client-jar download, EULA prompt and "Minecraft version"

**Removed in:** commit "Replace Minecraft version with game version, remove Mojang download".

**What it did:** on first load, BlueMap fetched Mojang's version manifest and downloaded the client jar for the configured Minecraft version (or the latest one) into the data folder. That jar was the vanilla resource pack and data pack, and its `pack.mcmeta` decided the resource- and data-pack formats. The download only ran after the user set `accept-download: true` in `core.conf`, which came with the Mojang EULA text. Until then, loading failed with `MissingResourcesException` and a "you must accept the download" warning. The CLI had `-v/--mc-version` to choose the version, and `/bluemap version` printed it.

**Why removed:** BTA isn't modern Minecraft. Its textures and models come from the BTA client, through this project's extractor and resource pack (Phase 4), not from Mojang.

**Files removed:** `core/.../resources/MinecraftVersion.java`, `core/.../resources/VersionManifest.java`, `common/.../MissingResourcesException.java`.

**What replaced it:**
- `BlueMapConfiguration.getMinecraftVersion()` and `Server.getMinecraftVersion()` became `getGameVersion()`. It is used only for logging and `/bluemap version` ("Game: …", or "unknown" when not set). The config-manager builder parameter `minecraftVersion` became `gameVersion`. The CLI currently doesn't set it; the BTA server will (Phase 3).
- `BlueMapService` loads resources only from its pack roots: the `packs/` folder, mod jars, `defaultBlockstates.zip` and `resourceExtensions.zip`. Pack formats are fixed constants `RESOURCE_PACK_VERSION = 4` and `DATA_PACK_VERSION = 12` (upstream's earliest supported). They only decide which overlays apply. **Pending:** revisit them together with the BTA block namespace decision (Phase 2).
- Removed config: the `acceptDownload` field in `CoreConfig` and the EULA/`accept-download` block in `core.conf`. Removed CLI option: `-v/--mc-version`. Removed handlers: the `MissingResourcesException` catch blocks in `Plugin.load()` and `BlueMapCLI.main`.

**Things to know:** with no pack in `packs/`, BlueMap now starts and renders everything with missing textures instead of refusing to start. The "BTA resource pack missing" notice now exists: console warning, `/bluemap` status line and a web app card, see "Missing resource pack notice" in [bta-behaviour-changes.md](bta-behaviour-changes.md).

---

## Entity rendering (disabled, code kept)

**Changed in:** commit "Disable entity render pass".

**What it does:** a second hires render pass that loads entities from 1.17+ `entities/` region files and draws them with JSON entity models (`entitystates`).

**Why disabled:** BTA worlds have no `entities/` region files; BTA stores entities inside chunk NBT, the Beta way. The pass would find nothing.

**State:** only the registration was removed. `RenderPassType.ENTITIES` still exists, but it is not in `RenderPassType.REGISTRY`, which `HiresModelManager` iterates. All entity code (`core/.../map/hires/entity/`, `core/.../world/mca/entity/`, the entity-state resources) is untouched.

**To re-enable:** add `ENTITIES` back to `REGISTRY`. For BTA you also need the world loader to provide entities from chunk NBT through `World.iterateEntities`, plus entity models for the BTA entities you want drawn (paintings and flags are likely candidates). Also remove `"Entities"` from `BtaRenderFingerprint.IGNORED_KEYS` (`core/.../world/bta/`): live updates ignore entity changes while the pass is disabled, so without that change moved or new entities would not update the map.

---

## Anvil (modern Minecraft) world loading

**Removed in:** commit "Remove Anvil world loading".

**What it did:** `WorldLoaderType.ANVIL` / `MCAWorld` loaded modern worlds (1.13+): chunk readers per data version (`Chunk_1_13`, `_1_15`, `_1_16`, `_1_18` with paletted sections via `PackedIntArrayAccess`), numeric legacy biomes (`LegacyBiomes`, also `DataPack.getBiome(int)`), dimension types from `level.dat`/`world_gen_settings.dat`, block entities (signs, banners, skulls) and entity chunks from `entities/` region files. It used BlueNBT with the adapters in `world/mca/data`.

**Why removed:** this fork only renders BTA worlds (`WorldLoaderType.BTA`, `core/.../world/bta/`).

**Files removed:** `core/.../world/mca/{chunk,data,entity,blockentity}/`, `MCAUtil`, `MCAWorld`, `PackedIntArrayAccess`.

**Kept (used by the BTA loader):** `ChunkGrid`, `ChunkLoader`, `MCAWorldRegionWatchService`, `region/MCARegion` (reads `.mcr` too) and `region/RegionType`. The `.mca` region type was dropped from the registry, so the only type is `MCR`, which is also the default.

**Rewired:** `Server.getServerWorld` and `BlueMapWorldImpl.getSaveFolder` use `BtaWorld`; the debug command no longer shows "data-version"; the default loader (`MapConfig.loader`, `ConfigManager` serializer default) is `bluemap:bta`.

**To restore:** bring back the files above from `v5.31`, add `ANVIL` to `WorldLoaderType.REGISTRY` and `MCA` to `RegionType.REGISTRY`, and re-add the `MCAWorld` branches in the four places listed. Check the restored code for Java 21+ features (it was converted to Java 17 before removal, see the "Target Java 17" commit).

---

## HTML in player names (web app)

**Changed in:** commit "Show player names as text, optionally coloured".

**What it did:** the web app inserted a player's name into the map label with `innerHTML`, so a `PlayerDisplayNameProvider` registered through BlueMapAPI could return HTML (e.g. coloured or formatted names).

**Why removed:** BTA nicknames are chosen by players, so treating them as HTML would let any player inject markup or script into every map viewer's browser. The label now uses `textContent`. Colour comes from `Player.getNameColor()` (sent as `nameColor` in `players.json`, `#rrggbb` only).

**To restore:** switch `PlayerMarker.updateFromData` back to `innerHTML`, but only for names from a trusted provider; never for BTA nicknames.


---

## GitHub automation (release build, Docker image, CodeQL, Dependabot, issue templates)

**Changed in:** commit "CI: tests only; issues go to bluemap-bta".

**What it did:** upstream's `.github/` folder built the release jars for every platform and pushed a Docker image to the repository's container registry on every push (`workflows/build.yml`), ran GitHub's CodeQL code scanning (`workflows/codeql.yml`), let Dependabot open dependency-update pull requests (`dependabot.yml`), and sent issue reporters to BlueMap's Discord and contribution guide (`ISSUE_TEMPLATE/`, `CONTRIBUTING.md`).

**Why removed:** this fork's jars are built in the `bluemap-bta` repository, which includes the fork (its CI builds and drafts releases); a Docker image of the BlueMap CLI isn't something this fork publishes; CodeQL's automatic build can't build the fork alone (it needs BlueNBT next to it); dependency updates are made by hand, per BTA version; and problems with this fork must not go to upstream BlueMap.

**Now:** `workflows/build.yml` runs `spotlessCheck` and the core and common tests on every push and pull request, with the BlueNBT fork checked out next to the fork. `ISSUE_TEMPLATE/config.yml` points to `bluemap-for-bta/bluemap-bta`'s issues. The translation checker (`workflows/translation-checker.yml`) is upstream's, unchanged.

**To restore:** `git checkout v5.31 -- .github/`, then remove the Docker job (or point it at a registry you own) and adjust the build job to check out BlueNBT next to the fork, as the current `build.yml` does.
