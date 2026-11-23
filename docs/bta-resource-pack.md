# BTA resource pack additions

BlueMap for BTA renders BTA blocks from a resource pack the client mod exports from the running game
(`bta-extracted.zip`). This document describes what the fork adds to BlueMap's resource-pack format for it.
Packs using these additions only work with this fork.

## Pack order

The server (and later the singleplayer host) looks for `bta-extracted.zip` in BlueMap's data folder
(`bluemap-bta/` on a BTA server). Pack priority, highest first:

1. Packs in the `packs` folder of the config (admin overrides)
2. `bta-extracted.zip` (exported by the client mod)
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
