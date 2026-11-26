# Changed upstream behaviour

Behaviour of this fork that differs from upstream BlueMap 5.29, apart from BTA world loading
([bta-world-format.md](bta-world-format.md)), the resource-pack additions ([bta-resource-pack.md](bta-resource-pack.md))
and removed features ([removed-features.md](removed-features.md)).

## Live updates

- **Throttle instead of debounce** (`MapUpdateService.updateRegion`). Upstream pushed a region's update back with
  every file change, and BTA saves busy regions every few seconds (`autosaveInterval`), so they never updated. Now
  the first change renders after 1 s, later changes within `update-cooldown` (core.conf, default 10 s) are collected
  into one update when the cooldown ends.
- **One render per region** (`MapUpdateService.scheduleRegionUpdate`). Scheduling a region task cancels that region's
  running task, and a region task records its progress only when it finishes. A new update for a region therefore
  waits until the queued or running task for it is done; the next one then re-renders only the chunks that changed.
- **Content fingerprint** (`BtaRenderFingerprint`, `BtaRenderFingerprintRegion`). BTA re-saves loaded chunks without
  changes; chunks are compared by a hash of what the map shows (ignoring `TicksOnUnload`, `TicksList`, `Entities`),
  so unchanged re-saves don't re-render.
- **Idle pause** (`plugin.conf` `pause-checks-while-empty`, default true). With nobody online, the periodic full
  update and region-file scan are paused; file-system events are still handled; resuming scans right away.

## Render priority

- **Live updates near players first** (`RenderManager.scheduleRenderTaskPriority`). Live updates of regions within
  one region of an online player (`MapUpdateService.PRIORITY_REGION_DISTANCE`) are priority tasks: they pause a
  running task (e.g. a full map update) as soon as no render thread is busy with it, run, and the paused task
  resumes where it stopped. Upstream appended them behind a running full update. Live updates farther away join the
  normal queue, so a burst of changes far away (e.g. snowfall) doesn't hold back the ones next to players.
- **Full updates start around players** (`RenderFocus`, `MapUpdateTask.beforeSubTask`). Before each region, a full
  update picks the remaining region closest to an online player in the map's world (the plugin provides the
  positions); without players, upstream's order (least recently updated, then distance from 0,0) stays.
- Debug log: one summary line per map every 5 minutes (live updates done, pauses) when there were any.

## Seasons

A BTA map's colours follow its world's current season (see [bta-resource-pack.md](bta-resource-pack.md)). The
server samples the season every second; when it differs from the one a map was rendered with (kept in
`pluginState.json` as `bta-color-season`), the whole map is re-rendered through the normal queue (live updates
near players still go first). BTA fades between two seasons' colour maps around each change; the map switches once
instead. A season change while the server was off is caught at the next start. `Plugin.checkColorSeasons`.

## Corner shading

Neighbours shade face corners by their occlusion strength (0-1, `occlusionStrength` block property, see
[bta-resource-pack.md](bta-resource-pack.md)) instead of all-or-nothing `occluding`; BTA's leaves shade at 0.8.
Without the property nothing changes.

## Web app and web server

- **Light curve** (`lightRamp` in the hires and lowres fragment shaders): light levels become brightness through
  BTA's ramp, `(1 - f) / (3f + 1)` with `f = 1 - light / 15` (`WorldTypeOverworld.createLightRamp`), instead of a
  straight line; the map's `ambient-light` is the ramp's minimum (BTA: 0.05, nether 0.15). The day/night blend of
  sun and block light is upstream's. Daylight is unchanged; dim places and night get darker, close to the game.
  New map configs default to twice BTA's minimum, so dark places stay readable without going full-bright: overworld
  and Drift 0.1 (upstream's value), nether 0.3 (upstream: 0.6). Existing map configs keep their value.

- **Slice slider (prototype)** (Settings → "Slice (prototype)" → "Hide above Y"): hides hires geometry above a chosen height, to look into enclosed spaces (`sliceY` uniform in `MapViewer`, discard in `HiresFragmentShader`). Low-res tiles aren't cut; caves removed by `remove-caves-below-y` stay removed; not saved in the user settings.
- **Web app files re-extracted when the bundled web app changes** (`WebFilesManager`, `.webapp-hash`). Upstream only
  extracted them when `index.html` was missing, so upgrades kept the old web app. Edits to shipped files are
  overwritten; other files are kept.
- **Caching:** `webserver.conf` ships `Cache-Control: no-cache` (revalidate) and map files get ETags (304 when
  unchanged); error responses are `no-store`, so a 404 (e.g. a player head requested before its download finished)
  isn't cached for a day.
- **Player markers:** names rendered as text, not HTML; BTA chat colours shown (`Player.getNameColor`, validated
  `#rrggbb`); player heads retried a few times when the skin isn't there yet.
- **`player-update-interval`** (`plugin.conf`, ms, default 1000, min 100): how often player positions are sampled,
  pushed and polled by the web app.

## Maps for new dimensions

Upstream creates map configs only when the `maps/` folder doesn't exist yet. Here every start (and reload) also
creates a map config for each loaded dimension of the server's world that no map config covers (same world folder
and dimension), e.g. one a content mod added later, and logs it. Dimensions listed in `skip-new-dimensions`
(core.conf) are left out, so a deliberately deleted map stays deleted. `BlueMapConfigManager.loadMapConfigs`.

## Mod jars not scanned by default

`scan-for-mod-resources` (core.conf) defaults to false (upstream: true). Upstream loads textures and models from the
mod jars in the mods folder, above the other packs, because modern mods ship one jar with their assets on both sides.
The exported pack already holds every installed mod's blocks as BTA draws them, and BTA mods' own models are in BTA's
format, so the jars would only override it with files BlueMap may misread.

## Resource pack check

On load, the client-exported pack (the best fit of the `bluemap-bta-resources-<hash>.zip` files, see
[bta-resource-pack.md](bta-resource-pack.md)) is compared with the BTA maps' registries (`BtaExtractedPackCheck`): server blocks the
pack doesn't cover (drawn as flat colours) and mods installed on both sides with different versions are logged as
warnings (`java` and `fabricloader` ignored, client-only mods not compared).

## Missing resource pack notice

When there are BTA maps and no client-exported pack was selected, the maps are drawn with the generated placeholder
colours, and the admin is told in three places (`BlueMapService.isBtaPackMissing`):

- **Console:** a WARNING at load and reload with the three setup steps (install the exporter mod in a BTA client, copy
  `bluemap-bta/bluemap-bta-resources-<hash>.zip` to the server's `bluemap-bta/` folder, run `/bluemap reload`). A light
  reload keeps the loaded resources and doesn't repeat it.
- **`/bluemap` status:** a line "the map uses placeholder colours" with a short pointer to the steps.
- **Web app:** the root `settings.json` has `"btaResourcePack": true|false` (false only in this case; it is true when a
  pack is loaded, and an older `settings.json` without the field counts as true). The web app then shows a card over the
  map with the steps. The map stays usable underneath. The card shows on every page load until a pack is installed;
  Close hides it for that page view only. Text: `btaPack.*` in `lang/en.conf` (other languages fall back to English).
  The flag lives in `WebFilesManager`'s settings, so every settings.json write (startup, reload, API changes) carries
  the current value, whatever order the files and the resources are prepared in.

## Automatic redraw when the pack changes

Each BTA map stores in `pluginState.json` the pack it was rendered with (`btaResourcePack`: the pack's file name, or
`none` for placeholders), like `btaColorSeason` for the season. At load and reload (`Plugin.checkColorSeasons`), a
map whose stored value differs from the loaded pack is re-rendered completely through the normal queue (live updates
near players still go first) and one INFO line per map is logged. Installing the pack, replacing it with a newer
export, or removing it all trigger it. A stored value of null (maps from before this existed, and new maps) is just
recorded, with no re-render: a new map renders fully anyway. If the season and the pack both changed, the map is
re-rendered once. The stored value is updated when the re-render is scheduled, as for the season; a frozen map
records the value without re-rendering. The decision is `BtaPackChange.decide`.
