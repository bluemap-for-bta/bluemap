# BTA resource pack additions

BlueMap for BTA renders BTA blocks from a resource pack the client mod exports from the running game
(`bluemap-bta-resources-<hash>.zip`). This document describes what the fork adds to BlueMap's resource-pack format for it.
Packs using these additions only work with this fork.

## Pack order

The server (and later the singleplayer host) looks for client-exported packs in BlueMap's data folder (`bluemap-bta/`
on a BTA server): `bluemap-bta-resources-<hash>.zip`, the hash identifying the exporter version, mods, block textures
and video settings it was made with (`bta-extracted.zip`, the earlier name, still counts). With several, it loads the
one that fits the BTA maps best (fewest server blocks missing from it, then fewest mods on both sides with different
versions; see `BtaExtractedPackCheck`), the newest of equal fits, logs which one it uses and lists the others as
unused (it never deletes them). `BtaResourcePacks`. Pack priority, highest first:

1. Packs in the `packs` folder of the config (admin overrides)
2. The chosen client-exported pack
3. `defaultBlockstates.zip`, `btaPlaceholders.zip` (flat map colours; the fallback for anything the export misses)
4. `resourceExtensions.zip` (BlueMap's own)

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
- `cullface` (optional): the face is hidden when the neighbour on that side culls, as in element faces.
- `tintindex` (optional, default -1): 0 or above applies the block colour (`blockColors.json`).
- `light` (optional, default 0): block light the face emits, like an element's `light_emission`.

Lighting, cave removal, ambient occlusion and the low-res map colour work as for element faces; the side the normal
points to most decides which neighbour lights the face. A model whose quads cover all six sides of the block counts
as a full block for occlusion, and culls its neighbours' faces when those quads are fully opaque.

Code: `core/.../resources/pack/resourcepack/model/Quad.java`, `Model.getQuads()`,
`core/.../map/hires/block/ResourceModelRenderer.buildModelQuadResource`.

## Fluids

BTA fluids use BlueMap's liquid renderer (`"renderer": "bluemap:liquid"` in the blockstate variant, model textures
`still` and `flow`), which shapes the surface from the neighbouring fluid levels. Two additions make it work for BTA:

- **Level from metadata:** a block state without a `level` property takes its fluid level from `meta` (BTA: 0 =
  source, 1–7 = flowing, 8 and up = falling). `BlockState.getLiquidLevel()`.
- **Fluid groups:** `blockProperties.json` accepts `"fluid": "<group>"`. Blocks with the same group form one body of
  liquid: no faces between them and a shared surface. BTA's still and flowing water are separate blocks, so the
  exporter gives both the same group (one group per fluid material). Without a group, upstream's rule applies
  (`minecraft:water`/waterlogged, or the same block ID). `LiquidModelRenderer.isSameLiquid`.

The exporter takes the textures from what BTA draws on a lone source block: top face = `still`, side face = `flow`.

## Neighbour rules (`btaNeighbours.json`)

BTA saves no connection state: fences, panes, redstone wire, snowy grass, rope, fire on walls and connected glass
ask the world about their neighbours while drawing. The exporter finds out generically which neighbour positions a
block's model reads (reads for lighting and for hiding faces don't count), sorts every block state into groups by
the picture it produces at each of those positions (group 0: what an empty position looks like), and renders every
combination. The blockstate gets one variant per combination, keyed by a made-up property `n`:

```
"n=<meta class>.<group>.<group>..."   (one group per position, in the rule's order)
```

`assets/<ns>/btaNeighbours.json` tells the renderer how to build that value from the real neighbours:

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
- `groups`: per position, the group of each neighbour block: one number for all its meta values, or a list by meta
  (past the end: 0). Blocks not listed are group 0.

Packs higher in the order win per block. A variant the table can't produce falls back to the blockstate's `""`
variant (the block alone). `BtaNeighbourRules`, `BlockStateModelRenderer.renderModel`.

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

The season comes from the live world (`BtaWorld.getColorSeason`, set by the server); without it (CLI), the
dimension's map is used. `BtaColorizerCalculator`, `BtaColorSeason`.

## Corner shading (`occlusionStrength`)

BTA darkens the corners of a face by averaging how strongly the neighbouring cells shade (its
`getAmbientOcclusionStrength`: 1 for opaque cubes, 0.8 for leaves with the Tree Shadows video setting on, 0 for glass
and most non-cubes). `blockProperties.json` accepts `"occlusionStrength": <0-1>` for such partial casters; BlueMap's
corner test adds the neighbours' strengths instead of counting occluding neighbours. Without it, a block shades with 1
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
only turns models drawn entirely by a tile entity, when every corner of the turned copy matches the recording within
1/100 model unit. `BtaVariantRotationTest`.

## Saved tile entity data (`btaBlockEntities.json`)

Some blocks look the way their tile entity's saved data says: a statue's pose, a spawner's mob, a sign's picture.
The server keeps each chunk's `TileEntities` (`BtaChunk.getBtaTileEntity`), and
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
- `default`: used when there is no tile entity, the field is missing, or its value isn't in `values` (the values the
  export recorded).

The block's blockstate is then a multipart one keyed by `meta` and these properties. A field that only adds to the
look (a sign picture) is a part of its own; a field that changes it (a statue pose, a spawner mob) has a whole model
per value:

```json
{"when": {"meta": "0|16|32", "pose": "3"}, "apply": {"model": "...statue_stone_lower/3"}},
{"when": {"meta": "0|16|32", "picture": "6"}, "apply": {"model": "...sign_post_planks_oak/6", "y": 22.5}}
```

Packs higher in the order win per block. Changed tile entity data re-renders the chunk (the render fingerprint counts
`TileEntities`). `BtaBlockEntityRules`, `BlockStateModelRenderer.renderModel`, `BtaBlockEntityRulesTest`.
