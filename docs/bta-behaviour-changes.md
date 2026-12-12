# Changed upstream behaviour

Behaviour of this fork that differs from upstream BlueMap 5.31, apart from BTA world loading
([bta-world-format.md](bta-world-format.md)), the resource-pack additions ([bta-resource-pack.md](bta-resource-pack.md))
and removed features ([removed-features.md](removed-features.md)).

## Live updates

- **Throttle instead of debounce** (`MapUpdateService.updateRegion`). Upstream pushed a region's update back with
  every file change, and BTA saves busy regions every few seconds (`autosaveInterval`), so they never updated. Now
  the first change renders after 1 s, later changes within `update-cooldown` (core.conf, default 10 s) are collected
  into one update when the cooldown ends. Regions within one region of an online player use half the cooldown.
- **One render per region** (`MapUpdateService.scheduleRegionUpdate`). Scheduling a region task cancels that region's
  running task, and a region task records its progress only when it finishes. A new update for a region therefore
  waits until the queued or running task for it is done; the next one then re-renders only the chunks that changed.
- **Content fingerprint** (`BtaRenderFingerprint`, `BtaRenderFingerprintRegion`). BTA re-saves loaded chunks without
  changes; chunks are compared by a hash of what the map shows (ignoring `TicksOnUnload`, `TicksList`, `Entities`),
  so unchanged re-saves don't re-render. Each chunk's fingerprint is kept with the save timestamp it was computed for
  (`BtaFingerprintStore`: in memory for recent regions, and in `<data>/bta-fingerprints/<world>/r.<x>.<z>.bin`,
  8 KB per region), so only chunks BTA saved again are read; upstream only compares timestamps, and without the files
  every chunk of the world would be read and parsed on the first full update after each start.
- **Idle pause** (`plugin.conf` `pause-checks-while-empty`, default true). With nobody online, the periodic full
  update and region-file scan are paused; file-system events are still handled; resuming scans right away.

## Render priority

- **Live updates near players first** (`RenderManager.scheduleRenderTaskPriority`). Live updates of regions within
  one region of an online player (`RenderFocus.isNearPlayer`) are priority tasks: they pause a running task (e.g. a
  full map update) as soon as no render thread is busy with it, run, and the paused task resumes where it stopped.
  Upstream appended them behind a running full update. Live updates farther away join the normal queue, so a burst of
  changes far away (e.g. snowfall) doesn't hold back the ones next to players.
- **Nearest first, re-picked at every switch** (`RenderManager.nextPriorityIndex`). Among waiting priority tasks, the
  next one is a region update in a map with players, nearest a player first, then the others in queue order. A
  normal queued region update a player has come near since is promoted. A running region update near a player isn't
  paused for another. Player positions are cached for a second (`RenderFocus`), so a pick is one pass over the queue.
- **Shorter cooldown near players** (`MapUpdateService.cooldownMillis`): half of `update-cooldown` (5 s by default).
- **Full updates start around players** (`RenderFocus`, `MapUpdateTask.chooseNextSubTask`). Before each region, a full
  update picks the remaining region closest to an online player in the map's world (the plugin provides the
  positions); without players, upstream's order (least recently updated, then distance from 0,0) stays.
- **Opt-in stats** (`LiveUpdateStats`, core.conf `live-update-stats`, default off): one log line every 10 minutes
  with the live updates that changed tiles (time from the change being saved to the map, split into waiting and
  rendering), how often the queue moved a task ahead for players, and (from the server mod) BTA's autosaves.
  Nothing is logged for an interval without map changes or saved player changes (an idle server stays quiet).
  Replaces the earlier debug summary every 5 minutes.

## Seasons

A BTA map's colours follow its world's current season (see [bta-resource-pack.md](bta-resource-pack.md)). The
server samples the season every second and keeps the one each map was rendered with in `pluginState.json`
(`bta-color-context`). An overworld season lasts 14 in-game days, about 4.7 hours of server time, so the whole map is
not redrawn at each change (a big map would be redrawing most of the time). Instead the season is mixed into the
chunk fingerprints (`BtaRenderFingerprintRegion`): after a change every chunk counts as changed, the regions around
online players are updated right away, and the rest is redrawn in the new colours when its region is next updated
(the regular full update, by default daily, or a change there). Far from players the map can show the previous
season for a while. BTA fades between two seasons' colour maps around each change; the map switches once instead. A
season change while the server was off is caught at the next start. `BtaMapChecks.checkColorContexts`.

## Corner shading

Neighbors shade face corners by their occlusion strength (0-1, `occlusionStrength` block property, see
[bta-resource-pack.md](bta-resource-pack.md)) instead of all-or-nothing `occluding`; BTA's leaves shade at 0.8.
Without the property nothing changes.

## Web app and web server

- **Light curve** (`lightRamp` in the hires and lowres fragment shaders): light levels become brightness through
  BTA's ramp, `(1 - f) / (3f + 1)` with `f = 1 - light / 15` (`WorldTypeOverworld.createLightRamp`), instead of a
  straight line; the map's `ambient-light` is the ramp's minimum (BTA: 0.05, nether 0.15). The day/night blend of
  sun and block light is upstream's. Daylight is unchanged; dim places and night get darker, close to the game.
  New map configs default to twice BTA's minimum, so dark places stay readable without going full-bright: overworld
  and Drift 0.1 (upstream's value), nether 0.3 (upstream: 0.6). Existing map configs keep their value.

- **Web app files re-extracted when the bundled web app changes** (`WebFilesManager`, `.webapp-hash`). Upstream only
  extracted them when `index.html` was missing, so upgrades kept the old web app. Edits to shipped files are
  overwritten; other files are kept.
- **Caching:** `webserver.conf` ships `Cache-Control: no-cache` (revalidate) and map files get ETags (304 when
  unchanged; the storage keeps no modification times, so the ETag is a checksum, computed only for stored files up to
  2 MB, larger ones are streamed without ETag); error responses are `no-store`, so a 404 (e.g. a player head requested before its download finished)
  isn't cached for a day.
- **Web server limits and rolling logs** (`HttpServer`, `HttpConnection`, `SseConnectionManager`, `Logger.file`).
  Upstream serves each connection on a virtual thread; the Java 17 backport uses a thread pool
  (`max-connection-threads`, 256), which about 40 viewers could fill with idle keep-alive connections and live
  streams, leaving new connections queued with nothing in the log. Now: a connection that sends no request for 15 s
  (30 s for its first) is closed, and one whose request takes over 45 s in all, or whose single write blocks over
  30 s, too; at most 128 live (SSE) streams across all maps, further ones get `503` and the web app polls instead;
  at most 128 connections wait for a thread, beyond that they are closed with a warning in the log (once a minute).
  The log files (`core.conf` and `webserver.conf` `log.file`) roll over at 5 MB and keep 3 files, named
  `<file>.0` (newest), `.1`, `.2`.
- **No source maps** in the bundled web app (`vite.config.js`): they were most of its size (about 5 MB).
- **Player markers:** names rendered as text, not HTML; BTA chat colours shown (`Player.getNameColor`, validated
  `#rrggbb`); player heads retried a few times when the skin isn't there yet.
- **`player-update-interval`** (`plugin.conf`, ms, default 1000, min 100): how often player positions are sampled,
  pushed and polled by the web app.

## Maps for new dimensions

Upstream creates map configs only when the `maps/` folder doesn't exist yet. Here every start (and reload) also
creates a map config for each loaded dimension of the server's world that no map config covers (same world folder
and dimension), e.g. one a content mod added later, and logs it. Dimensions listed in `skip-new-dimensions`
(core.conf) are left out, so a deliberately deleted map stays deleted. `BlueMapConfigManager.loadMapConfigs`.

## Which maps the web app lists

BTA generates the area around the world spawn (196 blocks, the spawn point in `level.dat`) in every dimension the
server allows, so upstream would list a small map of a dimension nobody has been to. `plugin.conf` `list-maps` decides
which maps of BTA dimensions the web app lists (`settings.json` `maps`; `BlueMapService.listedMapConfigs`,
`BtaMapChecks.isListed`); the overworld and maps of other worlds are always listed:

- `visited` (default): once a player has been in the dimension. Every 5 seconds `BtaMapChecks.checkMapList` marks the
  maps of the dimensions online players are in (`bta-visited` in `pluginState.json`).
- `explored`: once the dimension has saved chunks outside the spawn area (`BtaWorld.hasChunksOutsideSpawnArea`,
  `BtaSpawnArea`; reads region headers only, of regions not entirely inside the area). Chunks left around an earlier
  spawn point count as explored.
- `always`: upstream's behaviour.

Unlisted maps are still loaded, rendered and watched. Once one is to be listed, `settings.json` is written again
(checked every 5 seconds); open pages show the map after a reload. `/bluemap maps` lists all maps.

## Mod jars not scanned by default

`scan-for-mod-resources` (core.conf) defaults to false (upstream: true). Upstream loads textures and models from the
mod jars in the mods folder, above the other packs, because modern mods ship one jar with their assets on both sides.
The exported pack already holds every installed mod's blocks as BTA draws them, and BTA mods' own models are in BTA's
format, so the jars would only override it with files BlueMap may misread.

## Resource pack check

On load, the client-exported pack (the best fit of the `bluemap-bta-resources-<hash>.zip` files, see
[bta-resource-pack.md](bta-resource-pack.md)) is compared with the BTA maps' registries (`BtaPackCheck`): server blocks the
pack doesn't cover (drawn as flat colours) and mods installed on both sides with different versions are logged as
warnings (`java` and `fabricloader` ignored, client-only mods not compared). A pack whose `format` isn't
`BtaResourcePacks.PACK_FORMAT` was made by another version of the client mod: it is not used (a warning asks for a new
export).

## Missing resource pack notice

When there are BTA maps and no client-exported pack was selected, the maps are drawn with the generated placeholder
colours, and the admin is told in three places (`BlueMapService.isBtaPackMissing`):

- **Console:** a WARNING at load and reload with the three setup steps (install the exporter mod in a BTA client, copy
  `bluemap-bta/packs/bluemap-bta-resources-<hash>.zip` to the server's `bluemap-bta/packs/` folder, run `/bluemap reload`). A light
  reload keeps the loaded resources and doesn't repeat it.
- **`/bluemap` status:** a line "the map uses placeholder colours" with a short pointer to the steps.
- **Web app:** the root `settings.json` has `"btaPackInstalled": true|false` (false only in this case; it is true when a
  pack is loaded). The web app then shows a card over the
  map with the steps. The map stays usable underneath. The card shows on every page load until a pack is installed;
  Close hides it for that page view only. Text: `btaPack.*` in `lang/en.conf` (other languages fall back to English).
  The flag lives in `WebFilesManager`'s settings, so every settings.json write (startup, reload, API changes) carries
  the current value, whatever order the files and the resources are prepared in.

## Automatic redraw when the pack changes

Each BTA map stores in `pluginState.json` the pack it was rendered with (`bta-pack-id`: the pack's file name, or
`none` for placeholders), like `bta-color-context` for the season. At load and reload (`BtaMapChecks.checkPackChange`), a
map whose stored value differs from the loaded pack is re-rendered completely through the normal queue (live updates
near players still go first) and one INFO line per map is logged. Installing the pack, replacing it with a newer
export, or removing it all trigger it. A stored value of null (maps from before this existed, and new maps) is just
recorded, with no re-render: a new map renders fully anyway. If the season and the pack both changed, the map is
re-rendered once. Packs are named by a hash of their content (see the exporter), so re-exporting the same blocks
(e.g. after adding a client-only mod) keeps the name and causes no re-render. The stored value is updated when the re-render is scheduled, as for the season; a frozen map
keeps its value until it is unfrozen, and is re-rendered then. The decision is `BtaPackChange.decide`.

While such a redraw runs, the admin and visitors are told, since the map shows flat colours where it isn't redrawn yet:
one INFO line with the number of maps and what to expect (or, if the pack was removed, that they're redrawn in
placeholder colours), a "redrawing N maps" line in `/bluemap`, and a small notice in the web app (not when the pack was
removed: the setup card shows then) (`settings.json` `"btaRedrawing": true`, `BtaRedrawNotice.vue`; closable, shown on each page load). A map
counts as redrawing from the pack change until no forced update of it is queued or running (`bta-redrawing` in
`pluginState.json`, so it survives restarts; checked every 5 seconds, `BtaMapChecks.checkRedraws`); then the console
says the redraw is finished and `settings.json` is written without the flag. The task that prepares a redraw isn't
saved in `tasks.dat`, so a reload right after a pack change used to drop the redraw while the map already recorded the
new pack; now a map still flagged at load with no forced update queued gets its redraw scheduled again
(`BtaMapChecks.resumeRedraws`), and redraws that finished are unflagged on unload so they aren't repeated.

## Memory

- **Reload:** `Plugin.unload` drops the render manager, whose completed tasks referenced the old maps and with them
  the old resource pack; upstream kept it until the new one was created, so a reload held two packs at once.
- **Chunk cache:** BTA saves raw block arrays (12 KB per section). `BtaChunk` keeps a section's blocks as a palette
  with one byte per block when it has at most 256 different states (nearly always), and light arrays that hold one
  value throughout as just that value, so cached chunks are several times smaller.
- **Sign text and flag pattern models** (`BtaBlockEntityRules`): built per distinct text or pattern, cached for at
  most 256 entries and 2 minutes unused (before: up to 4096 per rule, kept until cleared). The flag cache key now
  holds the whole pattern; a hash alone could have given two different flags the same picture.
- **NBT:** a single list or array in chunk data may hold at most 2^20 entries, so a corrupt chunk can't allocate much.
