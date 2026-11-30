# Canonical world data and environment inputs

> **Note:** the `run*Smoke` Gradle tasks and the `client/dev` smoke-test classes were removed in commit e481b02. The smoke commands on this page are a record of past validation runs; they no longer exist in `build.gradle`. Check out a commit before e481b02 to run them.

`examples/Lumen-Engine` demonstrates loaded-world voxel seeds, blockstate IDs,
baked model lookup, environment inputs and the particle/cloud/weather stages.
It is an engine fixture, not a Solas conversion.

Optional mandatory capability names are `canonical_blocks`, `blockstate_material_ids`,
`baked_model_tangents`, `animated_pbr_textures`, `environment_inputs`,
`particle_stages`, `cloud_stages`, `weather_stages`, `vertex_displacement` and
`layered_refraction`. Declare only those your pack actually requires.

## Off-camera blocks

```json
"materials": {
  "resourceTextures": true,
  "entries": {},
  "blocks": {
    "minecraft:oak_log": 500,
    "minecraft:oak_log[axis=x]": 501,
    "minecraft:torch": 701
  },
  "worldData": {
    "width": 32, "height": 32, "depth": 32,
    "bakedModels": true, "updateTicks": 1
  }
}
```

The grid follows the floored camera position. Each axis supports 8..128 cells,
with at most 1,048,576 cells total. Snapshots run before `beforeWorld` compute
passes, independently of camera visibility. They read resident client chunks;
they never load chunks. `updateTicks` supports 1..20. Moving to a different camera
block, changing dimension, or reloading models forces an update.

Selectors validate block names, state properties and values. The most specific
matching selector wins; equally specific conflicting rules fail explicitly.
Pack IDs are stable, unsigned 24-bit values. Native runtime state IDs are
session data and must not be persisted between game versions.

| Read-only engine image | Format and meaning |
| --- | --- |
| `lumen_blocks` | R32_UINT, native blockstate ID |
| `lumen_materials` | R32_UINT, pack blockstate material ID, zero if unmapped |
| `lumen_attributes` | R32_UINT, resident/air/solid/fluid/emitter flags in bits 0..4; retained unloaded flag in bit 5; emission in 8..11; block light in 12..15; sky light in 16..19 |
| `lumen_quads` | R32_UINT, first model quad in low 24 bits, quad count in high 8 bits |
| `lumen_quad_data` | Optional 1024×1024 RGBA32_FLOAT baked model table |

Missing cells have zero attributes. Resident air has bits 0 and 1 set. Use that
distinction when shifting or propagating voxel lighting. Native fluid cells are
classified even though their meshes do not use baked block models.

Engine images are available to fragment and compute programs through storage
helpers. They cannot be written by packs. `lumen_` image names and
`_lumen_layer_` target names are reserved.

`LumenBlockState`, `LumenBlockMaterial` and `LumenBlockAttributes` take grid
coordinates. `LumenBlockCenter` returns the camera-relative cell center.
`LumenBlockCoord(position, normal)` selects the cell just inside a surface.
`LumenBakedTangent(block, position, uv, tangent, normal)` matches actual baked
quad triangles and UVs. `LumenResolveBlock(position, normal, uv, block, tangent,
bakedNormal)` also searches adjacent cells for offset/overhanging models.
Both lookup functions return false when no baked surface matches; callers must
provide a derivative or material-specific fallback for fluids and custom meshes.

The model table uses Minecraft's seeded model selection and model offsets.
Each quad occupies seven texels: four position.xyz/UV.u values, four UV.v values,
tangent.xyz/handedness, and normal.xyz. Tangents derive from actual baked UVs,
including rotations and mirroring. These are not a MikkTSpace implementation.
The table supports at most 255 quads per selected model and 149,796 total quads;
capacity exhaustion produces an error. Full snapshots and model lookup have a
CPU/upload cost; start with 32³ and measure before increasing the volume.

## Environment UBO

Existing `LumenWorld` is unchanged. Geometry/fullscreen shaders may declare:

```glsl
layout(std140) uniform LumenEnvironment {
    vec4 biomeInfo, heldItems, potionInfo, eyeBrightness;
    vec4 centerDepth, lightningInfo, lightningPosition;
    vec4 dimensionInfo, visionEffects, playerInfo;
};
```

Compute shaders receive this declaration automatically at set 0, binding 5.
The block is 160 bytes.

| Field | x / y / z / w |
| --- | --- |
| biomeInfo | category bitmask / base temperature / precipitation enabled / valid world |
| heldItems | native main item ID / off item ID / main emission / off emission |
| potionInfo | effect bitmask / night vision amplifier+1 / darkness amplifier+1 / blindness seconds |
| eyeBrightness | raw block / raw sky / smoothed block / smoothed sky, normalized 0..1 |
| centerDepth | raw reversed depth / reconstructed distance / smoothed distance / valid sample |
| lightningInfo | sky flash ticks / active flash / rain / thunder |
| lightningPosition | nearest resident bolt camera-relative xyz / bolt present |
| dimensionInfo | dimension ID / camera fluid / far plane / valid world |
| visionEffects | fire resistance / water breathing / conduit power / nausea |
| playerInfo | health / absorption / air supply / underwater |

Biome bits 0..9 are ocean, river, beach, forest, taiga, jungle, badlands,
mountain, Nether and End. Potion bits 0..11 are night vision, blindness,
darkness, fire resistance, water breathing, conduit, nausea, poison, glowing,
levitation, speed and slowness. Convert float bitmask fields to uint before
testing bits. Custom dimensions retain the existing dimension ABI.

Held emission uses block items' default light emission, plus lava buckets.
This is an input for pack lighting; it does not modify Minecraft's light engine.
Item runtime IDs are not stable pack material IDs. Eye and depth smoothing use
an exponential 0.5-second time constant and reset with temporal history.
Center depth is an asynchronous one-pixel world-depth readback, before the hand,
and arrives on a later frame. Check its validity; it is not a synchronous query.

## Special programs and deformation

`particles`, `clouds` and `weather` accept the same fragment/output declarations
as `entity`. They retain native transforms, textures, light coordinates and blend
state while attaching independent diagnostic/material outputs. Clouds are
generated native vertices, not a terrain mesh. Layouts lacking normals/UVs use
zero normal/UV and a default light coordinate. Use derivative normals where needed.
`LUMEN_GEOMETRY_TEXTURED` distinguishes color-only layouts; do not sample an
unbound native texture in that branch. `LUMEN_GEOMETRY_PORTAL` identifies native
end-portal layouts for a pack's specialized projected-texture program.

An optional `vertex` source defines `vec3 LumenTerrainVertex(vec3 position)` or
`vec3 LumenGeometryVertex(vec3 position)`. It returns a displaced position; native
vertex decoding and projection remain in charge. Replacing native `main` is
rejected. Terrain displacement works on both vanilla and Sodium. World-data
storage helpers are currently fragment/compute inputs, not vertex inputs.

## Validation

`runEngineSmoke` builds a 65×65 scene and reads back off-camera state IDs,
emitter removal/flood fill, baked surface matching, environment inputs, animated
normal/specular uploads, temporal jitter and dimension transitions. It also
exercises resource reload and window resizing. Fabric's test window hook must
call `framebufferSizeChanged()` after resizing to invalidate Vulkan's swapchain.
This test correction does not add a runtime GPU wait to Lumen.

The larger fixture also changes the canonical and lighting grids to 64³ and
checks complete image readbacks. One measured run with Sodium/Iris installed
scanned 21,504 resident cells in about 3.1 ms at 32³, and 151,552 resident cells
in about 18.9 ms at 64³. These include snapshot recording/upload work and are
single-run CPU timings, not total frame times. These are pre-cache measurements.
The section cache now reuses unchanged 16-cubed snapshots and skips stationary
scans/uploads when no relevant section changed. The same stationary 64-cubed
fixture reports zero snapshot work after warmup. Changed sections rebuild their
4096 cells; camera movement copies cached sections into the centered GPU grid.
`updateTicks` still bounds refresh frequency, and initial recording/upload cost
and full GPU image memory remain proportional to volume size.

Before-world compute programs may declare `onWorldDataChange: true` to rebuild
seeds only after canonical updates or history resets. Their outputs must be
persistent and must not clear each frame. The engine example uses this for
seeding and continues flood-fill propagation every frame. Programs that depend
on animated emitters, held lights, weather or time should continue running each
frame unless their pack implements its own invalidation.

Results on the RTX 3080 test machine are fixture measurements, not a maximum
volume or broad hardware performance guarantee. Retained unloaded snapshots and
a distant provider stage are described in [distant geometry](distant-geometry.md).
Automatic Distant Horizons/Voxy integration, arbitrary replacement vertex layouts
and pack-specific Solas propagation algorithms remain separate work.

The expanded GPU fixture also checks actual glint, spider-eye, beacon and
block-breaking pipelines, provider mesh pixels, storage helpers in the distant
fragment, animated companion pixels at every mip level, and last-observed
data after a native chunk drop. One run retained 5,376 canonical cells and drew
32 distant triangles from the unloaded chunk. These are controlled fixtures,
not a guarantee of coverage for every mod's custom renderer.
