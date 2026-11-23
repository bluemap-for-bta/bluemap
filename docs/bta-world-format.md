# BTA 8.0.1 world format (as read by `core/.../world/bta/`)

Everything below was verified against BTA 8.0.1's code (`net.minecraft.core.world.chunk.*`, `com.mojang.nbt.tags.*`) and a real world. Re-check it when BTA updates.

## Layout
- `world/level.dat`: GZIP NBT with seed, spawn, time and game rules. It does **not** record which numeric ID is which block.
- `world/dimensions/<id>/dimension.dat`: contains `WorldType` (e.g. `minecraft:overworld.extended`).
- `world/dimensions/<id>/region/r.<x>.<z>.mcr`: McRegion container, the same layout as Anvil `.mca` (4 KiB location and timestamp tables; per chunk an int length, then a compression byte: 1 gzip, 2 zlib). Read with BlueMap's `MCARegion` through `RegionType.MCR`.
- Dimension IDs: 0 overworld, 1 nether, 2 drift. Their names, heights and world types come from the registry export, not from the save.

## NBT dialect (`BtaNbtReader`)
- Tag IDs 0–10 are the same as vanilla. **11 = short[], 12 = double[], 13 = long[]**, and there is no int[].
- For 11/12/13 the int length prefix is big-endian but the **elements are little-endian** (BTA writes them through a little-endian `ByteBuffer`).

## Chunk (Level.Version = 3)
- `Level`: `xPos`, `zPos`, `TerrainPopulated` (byte), `HeightMap` short[256], `TemperatureMap`/`HumidityMap` double[256], `Registries.Biomes` (biome key → chunk-local ID), `TileEntities`, `Entities`, `TicksList`, and `Sections`.
- `Sections[]`: `yPos` (section index, 16 blocks tall), plus optional `Blocks` short[4096] (unsigned block ID), `Data` byte[4096] (metadata), `SkyLight`/`BlockLight` byte[2048] (nibbles; even index in the low 4 bits), and `BiomeMap` byte[512]. Missing arrays mean all zero. This includes light: BTA's `ChunkSection` returns 0 for both light layers when it has no light data. So a nether chunk without lava has no light arrays at all, and an underground overworld section has no `SkyLight`. BTA saves all 16 sections, even empty ones.
- `TerrainPopulated` = 0 chunks have complete terrain but no decoration yet. They can sit inside explored areas, so the loader renders them.
- Block/data/light index inside a section: `y*256 + z*16 + x`. Biome index: `(y>>3)*256 + z*16 + x` (one biome per column for each 8-block half of the section), decoded through the chunk's `Registries.Biomes`.

## Block identity
- Numeric IDs are assigned in code (mods may assign them per server). The `registry-export` module of the BlueMap for BTA mod (`workspace/bluemap-bta`) writes them to `config/bluemap-bta/bta-registry.json` (format: `bluemap-bta/registry-export/FORMAT.md`).
- Inside BlueMap a block is BTA's own NamespaceID plus metadata, e.g. `minecraft:block/wool` with `meta=5`. ID 0 is air, and IDs missing from the registry become `bluemap:missing`.

## Saving behaviour (affects live updates)
- BTA autosaves every `autosaveInterval` seconds (`server.properties`, 5 on the test server), writing up to `maxChunksSavedPerAutosave` chunks. It also rewrites chunks whose blocks didn't change: on an idle server, resaved chunks differed only in `TicksOnUnload` (the world time). Each save updates the chunk's timestamp in the region header and the region file's modification time.
- So the region file of a loaded area changes every few seconds, and timestamps don't mean "content changed". The loader reports a content hash instead of the timestamp to the update logic (`BtaRenderFingerprint`, ignoring `TicksOnUnload`, `TicksList` and `Entities`), and the fork's `MapUpdateService` throttles instead of waiting for files to go quiet.

