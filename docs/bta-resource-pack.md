# BTA resource pack additions

BlueMap for BTA renders BTA blocks from a resource pack the client mod exports from the running game
(`bluemap-bta-resources-<hash>.zip`). This document describes what the fork adds to BlueMap's resource-pack format for it.
Packs using these additions only work with this fork.

## Pack order

The server (and later the singleplayer host) looks for client-exported packs in the `packs` folder of BlueMap's data
folder (`bluemap-bta/packs/` on a BTA server, the same path the client mod writes to in the game folder):
`bluemap-bta-resources-<hash>.zip`, the hash identifying the pack's content (all files but
`bluemap-bta-extract.json`), so the same blocks
exported again keep the name. For that the export is made
repeatable: lists are written in a fixed order (blocks and jar plants by id), random rolls during a recording start
from a fixed seed, and the client's tick counter (`Minecraft.ticksRan`) reads 0 while a look is recorded, so looks
animated by it (colour cycles, e.g. the Aether's jebber orb) are recorded at their first frame. Looks animated by the
system clock still differ between exports; they rename the pack but draw the same blocks. With several, it loads the
one that fits the BTA maps best (fewest server blocks missing from it, then fewest mods on both sides with different
versions; see `BtaPackCheck`), the newest of equal fits, logs which one it uses and lists the others as
unused (it never deletes them). `BtaResourcePacks`. Pack priority, highest first:

1. Packs in the `packs` folder of the config (`config/bluemap-bta/packs/`, admin overrides)
2. The chosen client-exported pack
3. `defaultBlockstates.zip`, `btaPlaceholders.zip` (flat map colours; the fallback for anything the export misses)
4. `resourceExtensions.zip` (BlueMap's own)

## Pack format

The pack's `bluemap-bta-extract.json` has a `format` number, which must equal `BtaResourcePacks.PACK_FORMAT` (the
exporter's `PackExporter.PACK_FORMAT_VERSION`; both change together whenever the export output changes). A pack with another number
is not used: the server logs "<pack> was exported by another version of the client mod (format X, this server
needs Y): export it again". There is no support for earlier formats.

Format 46 renamed three names in the pack: the file `btaNeighbours.json` is now `btaNeighbors.json`, and the quad key
`hideIfOccupied` and the blockstate key `btaYRotation` are now `hide_if_occupied` and `bta_y_rotation` (the keys the
models' and blockstates' JSON reader expects for these fields).

## Raw-face models (`quads`)

BTA's block renderers draw arbitrary quads: tilted wall torches, sloped rails, randomly offset plants, wire.
Vanilla model `elements` are axis-aligned boxes and can't express these exactly, so the fork adds a `quads` list to
block models. A model may have `elements`, `quads` or both; quads are rendered after the elements.

```json
{
  "textures": { "0": "minecraft:block/torch_coal" },
  "quads": [
    {
      "vertices": [[7, 0, 7, 7, 16], [9, 0, 7, 9, 16], [9, 10, 7, 9, 6], [7, 10, 7, 7, 6]],
      "texture": "#0",
      "cullface": "north",
      "tintindex": 0,
      "light": 14
    }
  ]
}
```

- `vertices`: exactly four corners `[x, y, z, u, v]`. Positions in model units (0–16 is one block), UVs in texture
  units (0–16). The face is visible from the side where the corners run counter-clockwise (right-hand normal), like an
  element face. Quads with a different number of corners are ignored.
- `texture`: texture variable (`#name`) or texture path, as in element faces.
- `cullface` (optional): the face is hidden when the neighbor on that side culls, as in element faces.
- `tintindex` (optional, default -1): 0 or above applies the block colour (`blockColors.json`).
- `light` (optional, default 0): block light the face emits, like an element's `light_emission`.

Lighting, cave removal, ambient occlusion and the low-res map colour work as for element faces; the side the normal
points to most decides which neighbor lights the face. A model whose quads cover all six sides of the block counts
as a full block for occlusion, and culls its neighbors' faces when those quads are fully opaque.

Code: `core/.../resources/pack/resourcepack/model/Quad.java`, `Model.getQuads()`,
`core/.../map/hires/block/ResourceModelRenderer.buildModelQuadResource`.

## Fluids

BTA fluids use BlueMap's liquid renderer (`"renderer": "bluemap:liquid"` in the blockstate variant, model textures
`still` and `flow`), which shapes the surface from the neighboring fluid levels. Two additions make it work for BTA:

- **Level from metadata:** a block state without a `level` property takes its fluid level from `meta` (BTA: 0 =
  source, 1–7 = flowing, 8 and up = falling). `BlockState.getLiquidLevel()`.
- **Fluid groups:** `blockProperties.json` accepts `"fluid": "<group>"`. Blocks with the same group form one body of
  liquid: no faces between them and a shared surface. BTA's still and flowing water are separate blocks, so the
  exporter gives both the same group (one group per fluid material). Without a group, upstream's rule applies
  (`minecraft:water`/waterlogged, or the same block ID). `LiquidModelRenderer.isSameLiquid`.

The exporter takes the textures from what BTA draws on a lone source block: top face = `still`, side face = `flow`.

## Neighbor rules (`btaNeighbors.json`)

BTA saves no connection state: fences, panes, redstone wire, snowy grass, rope, fire on walls and connected glass
ask the world about their neighbors while drawing. The exporter finds out generically which neighbor positions a
block's model reads (reads for lighting and for hiding faces don't count), sorts every block state into groups by
the picture it produces at each of those positions (group 0: what an empty position looks like), and renders every
combination. The renderer makes up a block state from the real neighbors (the block's own meta class and one group per
position), and the blockstate has a variant per model (see the model tables below).
`assets/<ns>/btaNeighbors.json` describes how:

```json
{
  "minecraft:block/fence_planks_oak": {
    "positions": [[-1, 0, 0], [0, 0, -1], [0, 0, 1], [1, 0, 0]],
    "metaClasses": [0, 0, 1],
    "groups": [{"minecraft:block/planks_oak": 1, "some:block": [0, 1, 1]}, {}, {}, {}]
  }
}
```

- `positions`: offsets from the block.
- `metaClasses` (optional): the block's own meta values by look (missing: class 0, also past the end).
- `groups`: per position, the group of each neighbor block: one number for all its meta values, or a list by meta
  (past the end: 0). Blocks not listed are group 0.

Packs higher in the order win per block. A variant the table can't produce falls back to the blockstate's `""`
variant (the block alone). `BtaNeighborRules`, `BlockStateModelRenderer.renderModel`.

**Model tables:** a variant per combination would get big. Redstone wire has over a million
combinations, which took more than a gigabyte of server memory. The exporter therefore writes the model of every
combination as a table in the rule, and the blockstate only gets one variant per model, keyed `m=<model index>`:

```json
"tableClasses": [0, 3],
"groupCounts": [2, 3, 3],
"table": {"bits": 16, "data": "<base64>"}
```

- `tableClasses`: the meta classes the table covers, in its order (without `metaClasses`, every meta uses the first).
- `groupCounts`: the number of groups per position.
- `table`: unsigned little-endian values of `bits` (16 or 32) bits, the model index at
  `classIndex * combinations + combination`. `combinations` is the product of `groupCounts`, and `combination` the
  positions' groups in mixed radix, the first position least significant.

A state the table can't resolve (unknown meta class, group out of range) gets `m=-1`, which falls back to the `""`
variant.

**Compacted tables:** with `clusters`, the table is indexed by classes instead of groups. Each
cluster is a set of positions whose groups together only matter through a few classes:

```json
"clusters": [{"positions": [0, 1, 2], "classCount": 3, "classes": [[0, 1, 2, 1, ...], ...]}, ...]
```

- `positions`: indices into `positions`; every position is in exactly one cluster.
- `classes[classIndex][assignment]`: the class of the cluster's groups (`assignment` is its positions' groups in mixed
  radix, the first position least significant), per meta class, as in `tableClasses`.
- `combinations` is then the product of the `classCount`s, and `combination` the clusters' classes in mixed radix
  (the first cluster least significant).

Redstone wire: its 12 positions are four sides (below, level, above), each only "not connected", "flat" or
"climbing" per power level, so the table has 81 entries per power level instead of 104,976 (1,296 instead of
1,679,616; about 3 KB instead of 4.5 MB of JSON). How the exporter gets there:

- **BTA's own redstone wire** (in every pack) skips most of the rendering: the classes of each side are found against
  the other sides' representatives until nothing changes, and only those combinations are rendered (27,216 instead
  of 1.68 million; `NeighborTable.refine`). This relies on BTA's wire depending on each side alone, which was
  checked against its full table for BTA 8.0.1: every one of the 1.68 million combinations matches. Its grouping
  still renders every power level (an unpowered wire reacts to powered and unpowered neighbors differently).
- **Every other block** (mods included) has all combinations rendered, as nothing can be assumed about it. The
  finished table is then compacted exactly (`NeighborTable.factor`: clusters are merged while that makes the table
  smaller, and the result is checked against every entry); if nothing is gained, the plain table is written.

**Thin fences** (`"thinFence": true`; BTA's panes: paper wall, chainlink and steel fence, and mod blocks drawn with
`BlockModelGenericFenceThin`) also depend on blocks further away: a straight piece gets a post when any block of the
same kind in its vertical run isn't straight, and a side shows its "top" look unless the same block above connects
that way as well. The positions are then the four sides (a neighbor in a group other than 0 connects), and the state
is made with BTA's rule (`BlockLogicFenceThin.shouldDrawColumn`, `BlockModelGenericFenceThin`) as properties
`north`/`east`/`south`/`west` (`none`, `top`, `side`) and `post` (`true`/`false`). The exporter writes a multipart
blockstate with the pieces: the post, and per side its top and side look.

Blockstates with many variants keyed by one property are looked up by value (`Variants`, from 16 variants on)
instead of being tested one by one; the first variant of a value still wins, as in upstream's scan.

## Colours by climate and season (`@bta:`)

`blockColors.json` accepts `@bta:<colorizer>[/<noise>]` for BTA's colorizer blocks (grass, leaves, water, moss, ...):

- The colour map is `minecraft:colormap/<colorizer>/<file>` (exported from the client's textures, so texture packs
  count), with `<file>` the first that exists of: the world's current season (e.g. `overworld_fall`), the world
  type's own map (`hell`, `winter`), the dimension (`overworld`, `nether`, `drift`), `default`. Same order as BTA's
  `Colorizer`.
- It is looked up with the block column's temperature and humidity from the chunk (`TemperatureMap`,
  `HumidityMap`), with BTA's (and Minecraft's) colour map formula. No blending between columns.
- Noise (optional): `tallgrass` and `fall_leaves` reproduce BTA's `BlockColorTallGrass` and `BlockColorLeavesOak`
  offsets with BTA's own noise (provided by the server). BTA 8.0.1 doesn't use them for any block; they are there for
  mods that do.
- `water` on a retro world type stays uncoloured, as in BTA.

The season comes from the live world (`BtaWorld.getColorContext`, set by the server); without it (CLI), the
dimension's map is used. `BtaColorizerCalculator`, `BtaColorContext`.

## Corner shading (`occlusionStrength`)

BTA darkens the corners of a face by averaging how strongly the neighboring cells shade (its
`getAmbientOcclusionStrength`: 1 for opaque cubes, 0.8 for leaves with the Tree Shadows video setting on, 0 for glass
and most non-cubes). `blockProperties.json` accepts `"occlusionStrength": <0-1>` for such partial casters; BlueMap's
corner test adds the neighbors' strengths instead of counting occluding neighbors. Without it, a block shades with 1
if it is `occluding`, else 0 (upstream behaviour). `BlockProperties.getOcclusionStrength`, `ResourceModelRenderer.testAo`.

The exporter writes `occluding` and `occlusionStrength` from BTA's strength, and `"ambientocclusion": false` on the
models of blocks whose faces BTA doesn't shade (light sources, plants, rails, ...; found by rendering the block with
opaque blocks at its edges and checking whether any corner gets darker).

## Variant rotation at any angle

A blockstate variant's `x`, `y` and `z` may be any angle, not only multiples of 90 (upstream BlueMap already applied
them as a rotation matrix; the fork relies on it and tests it). Signs and statues turn in 22.5 degree steps, so the
exporter writes one model and turns it per meta:

```json
"meta=1": { "model": "bluemap-bta:extracted/minecraft/block/statue_stone_lower/0", "y": 22.5 }
```

`y` turns clockwise seen from above, around the block's centre: x' = x cos y - z sin y, z' = x sin y + z cos y
(block units, centre 0.5). Lighting and face culling of a turned face use the nearest of the six sides. The exporter
only turns models drawn entirely by a block entity, when every corner of the turned copy matches the recording within
1/100 model unit. `BtaVariantRotationTest`.

## Saved block entity data (`btaBlockEntities.json`)

Some blocks look the way their block entity's saved data says: a statue's pose, a spawner's mob, a sign's picture.
The server keeps each chunk's `TileEntities` (`BtaChunk.getBtaBlockEntity`), and
`assets/<ns>/btaBlockEntities.json` names the saved fields that change a block's look:

```json
{
  "minecraft:block/statue_stone_lower": {
    "fields": [{"property": "pose", "path": "Pose", "default": "0", "values": ["0", "1", "2", "3", "4", "5", "6", "7", "8"]}]
  }
}
```

- `property`: the block state property the value becomes (next to `meta`).
- `path`: where the value is saved: keys separated by dots; `Key[Name=Value]` picks the first compound in the list
  `Key` whose `Name` is `Value` (e.g. `Armor[Slot=0].id`). Whole numbers are read as decimal text, strings as they
  are.
- `default`: used when there is no block entity, the field is missing, or its value isn't in `values` (the values the
  export recorded).
- Several paths joined with `+` (`"PlantedId+PlantedData"`, `"item.id+item.Damage"`) make one value, the parts
  joined with `/` (a missing later part counts as 0). A joined value the export didn't record falls back to the first
  part with the others 0 (a tool's durability damage doesn't change its look), then to the default.

The block's blockstate is then a multipart one keyed by `meta` and these properties. A field that only adds to the
look (a sign picture) is a part of its own; a field that changes it (a statue pose, a spawner mob) has a whole model
per value. Each part is listed once: the facing is applied to all of a block's parts by meta
(`bta_y_rotation`: angle to meta values), and a part that is the same for several looks lists all their meta values
(no `meta` at all when it applies to every one):

```json
{
  "bta_y_rotation": {"22.5": "1|17|33", "45.0": "2|18|34"},
  "multipart": [
    {"when": {"pose": "3"}, "apply": {"model": "...statue_stone_lower/3"}},
    {"when": {"meta": "0|1|2|16|17|18", "picture": "6"}, "apply": {"model": "bluemap-bta:extracted/shared/40"}}
  ]
}
```

A value of an added field can also change the block's own model: a mod's block model may read
the block entity (the Aether draws a jar's dirt as Aether dirt when the plant is an Aether plant). The base part then
lists the values it applies to, and each other look of the block gets a part listing its values:

```json
{"when": {"meta": "1", "plant": "0/0|310/0|311/0|..."}, "apply": {"model": "...jar_glass/1"}},
{"when": {"meta": "1", "plant": "10021/0|10020/0|..."}, "apply": {"model": "...jar_glass/2"}}
```

Listing values covers every saved value: the map only knows the recorded values and the default (see above). The
export only looks for this when drawing the block's model asks for its tile entity; BTA's own models don't.

A painted sign post (16 facings x 16 colours) has 60 parts instead of 11,520, a statue 486 instead of 7,776. The
fork turns a part after its own transform (`Variant.rotatedY`, cached per angle). Blockstates with many parts (from
32) are indexed by the property whose largest set of candidate parts is smallest (a flower jar: `plant`), so a block
only tests the parts that can match (`Multipart`); parts keep their order.

A rule may also have `attachments`: things drawn from saved data that aren't a fixed set of looks. Kinds:

- **Model at a transform** (no `type`; a statue's held item): `path` (and optionally `variantPath`) pick the model
  from `models` (`"<value>/<variant value>"` first, then `"<value>"`); the first of `transforms` whose `when` matches
  the block's properties gives the placement, a 4x4 row-major `matrix` in block units (any affine transform, e.g.
  the hand's pose and the block's turn).

  ```json
  {"path": "HeldItem.id", "variantPath": "HeldItem.Damage",
   "models": {"16547": "bluemap-bta:extracted/shared/12", "51/3": "bluemap-bta:extracted/shared/40"},
   "transforms": [{"when": {"meta": "0|16", "pose": "4"}, "matrix": [-1, 0, 0, 0.12, 0, 0, 1, 0.75, 0, 1, 0, 0.63, 0, 0, 0, 1]}]}
  ```

- **Text** (`"type": "text"`; sign text): the saved strings at `lines` are laid out with the font from
  `btaFont.json` (below), centred as BTA does (minus half the width, the width rounded up), and placed by the matching
  transform's per-line map from font units to block units (`lines`: row-major 3x3, x, y and translation for each
  block coordinate; null for a line that has no place). Colour: `colors[<saved value at colorPath>]`, or `glowColors`
  and full light when the value at `glowPath` is set; with `"glowOutline": true` glowing text is outlined (BTA's
  Fancy text outline setting, the exporting player's choice).
- **Pixels** (`"type": "pixels"`; flag patterns): the byte array at `path` holds a `width` x `height` image, `bits`
  per pixel, low bits first. Palette index 0 is empty; index i is the item in slot i-1 of the list `paletteList`
  (`paletteSlotKey`, `paletteIdKey`, `paletteDamageKey`): if it is item `paletteItem`, the colour is
  `colors[<damage>]`. `surfaces` (by the value at `switchPath`, `switchDefault` when missing; `"<meta>|<value>"` for a meta value whose look differs, e.g. a flag hung on a wall, tried first) are the quads the image
  covers, each `{"corners": [[x, y, z, u, v] x4]}` (block units, texture coordinates 0-1 over the image). Each run of
  equal pixels in a row becomes a quad in `texture` (white), coloured, just in front of the surface.

Text and pixel models are built when a block is rendered and kept in a small cache. `BtaBlockEntityRules`,
`BtaBlockEntityRulesTest`.

Packs higher in the order win per block. Changed block entity data re-renders the chunk (the render fingerprint counts
`TileEntities`). `BtaBlockEntityRules`, `BlockStateModelRenderer.renderModel`, `BtaBlockEntityRulesTest`.

## Retro world types (`<id>.retro`)

In worlds of a retro type (BTA's `minecraft:overworld.retro`, the Aether's retro type), a block model can draw the
old look: it asks `BlockModel.isRetro()`. BTA 8.0.1's own retro looks are blocks of their own (`leaves_oak_retro`,
`grass_retro`), exported like any block; mods use `isRetro()` (the Aether's dungeon doors switch to retro textures).
The export answers `isRetro()` itself (whatever world the player is in), notes which blocks asked, and draws those again with yes. A block whose
retro look differs is written a second time as a block of its own, under its id + `.retro`
(`aether:block/door_dungeon_bronze.retro`): blockstate, models, colours, properties, neighbor and block entity rules, the same
formats as any block. The neighbor tables of a retro block still name the neighbors by their own ids.

The server knows a world's type (`BtaColorContext.retro`, sampled from the live world). In a retro world,
`BlockStateModelRenderer.renderModel` swaps a block's state for its `.retro` one (`ResourcePack.getBtaRetroState`:
same properties, cached; a block without one stays as it is) before the neighbor and block entity rules. A mod model
that checks the world type in its own way, not through `isRetro()`, isn't covered. `BtaRetroStateTest`.

The export always draws Fancy leaves, whatever the player's Leaves Quality setting.

## Font (`btaFont.json`)

`assets/<ns>/btaFont.json` is the game's font for text on the map (the exporting player's Font setting), from the
highest-priority pack that has one:

```json
{"pages": ["bluemap-bta:block/te/font/0", ...], "chatColors": ["#ffffff", ...],
 "chars": {"65": [6, 0, 5, 0, 8, 1, 1.625, 4, 5, 0], "32": [4]}}
```

Per character code: the advance, then (if it has a glyph) the glyph rectangle relative to the pen (`x0 x1 y0 y1`,
font units, y down), its texture coordinates (`u0 u1 v0 v1`, 0-16) and the page, then (if present) the same eight
values for its outline on `outlinePage`. Layout follows BTA: `§0`-`§f` chat colours, `§<rrggbb>`, `§l` bold
(advance + 1, glyph drawn twice half a unit apart), `§p` outline, `§o` italic (BTA's shader quad, twice the glyph
plus 1 unit before and 2 after, leans from +1 unit at its top to -1 at its bottom), `§n` underline (the unit below
the glyph) and `§m` strikethrough (the unit above its middle), both across the shader quad in the glyph's colour on
the `white` texture, `§k` scrambled (frozen: each character replaced by a drawable one picked by a random
sequence seeded with the line's text, advancing by the original's width rounded up, as BTA), `§r` reset, `§+`/`§-`
push/pop.

Outlines are baked by the export as BTA's font shader draws them: each glyph's pixels grown by 2 texels in every
direction (5x5), each glyph in its own slot of one texture; the map draws that quad (1 font unit larger on each side)
just behind the glyph in a quarter of its colour.
Characters the export didn't include (BTA's unicode fallback font) are skipped. The pages are kept when the pack's
textures are filtered. `BtaFont`, `BtaFontTest`.

## Quad colour

A raw-face quad may have `"color": "#rrggbb"`, multiplied onto its texture (and onto the block colour if it is
tinted). Used for text and pixel quads, and for faces a model colours itself (vertex colour: redstone power, a mod's hand-made shading), on the masked overlay where BTA's tint mask is partial. `Quad.getColorR/G/B`, `ResourceModelRenderer.buildModelQuadResource`.

A quad may instead (or as well) have `"colorizer": "<name>"` (and optionally `"climate": [temperature, humidity]`,
default `[1.0, 0.7]`): it is coloured from that colour map at that fixed climate in the world's current season, as
BTA colours items such as grass and leaves (held by statues). `BtaColorizerCalculator.getColorAt`.

## Previews of blocks to place (`hide_if_occupied`)

A raw-face quad may have `"hide_if_occupied": [dx, dy, dz]` (model space, in blocks, turned with the variant): it is
drawn only while the block at that offset is air. The exporter sets it on faces a tile entity renderer draws
see-through outside its own block, e.g. Catalyst's preview of the blocks a multiblock still needs (the game draws a
piece only where its block is missing; where a different block stands it draws a red one, which the map leaves out).
See-through drawing keeps its opacity: the texture is copied with its alpha scaled (`<texture>_a<alpha>`).
`ResourceModelRenderer.buildModelQuadResource`. Reading that far also needed `BlockNeighborhood` to tell a block a
multiple of its cache size away from the block itself (upstream only read close neighbors).
