# Entity, block-entity and first-person hand stages

> **Note:** the `run*Smoke` Gradle tasks and the `client/dev` smoke-test classes were removed in commit e481b02. The smoke commands on this page are a record of past validation runs; they no longer exist in `build.gradle`. Check out a commit before e481b02 to run them.

Format 2 packs can replace fragments for three independently tagged geometry
stages. Minecraft still builds and animates the meshes and supplies its native
vertex transform, textures, depth state, culling and scene-color blending.
Lumen preserves stage provenance through deferred batching: identical native
render types used by an entity and a chest cannot merge into one pack stage.
Special models held in first person remain `hand` geometry.

```json
"requires": ["entity_stages", "block_entity_stages", "hand_stages"],
"entity": {"fragment": "shaders/entity.frag", "outputs": ["material", "normal"]},
"blockEntity": {"fragment": "shaders/block_entity.frag", "outputs": ["material", "normal"]},
"hand": {"fragment": "shaders/hand.frag", "outputs": ["material", "normal"]}
```

Each stage is optional and can use a different fragment or share a source.
`outputs` is optional: an empty list modifies scene color only. Declare each
additional output in `targets`; it must have full scene resolution and cannot
be persistent. Up to seven additional outputs are supported. Location 0 is
Minecraft's scene color, locations 1 onward correspond to `outputs` in order.
Use consecutive literal `layout(location = N)` declarations. Shader output
count and varying names are validated before opening its GPU draw pass.

Geometry attachments are cleared at frame start, can be shared with other
geometry stages, and can feed post passes without a fullscreen producer. HDR,
history and generated mipmaps follow the existing target API. Additional
attachments overwrite at drawn pixels; scene color retains native blending.
Transparent material-buffer composition is the pack author's responsibility.

## Fragment interface

Declare only the inputs used by the fragment. Lumen exports exactly that
interface, avoiding location changes caused by unused native varyings.

| Input | Type | Meaning |
| --- | --- | --- |
| `LumenGeometryPosition` | `vec3` | Native posed position before `ModelViewMat`; world geometry is camera-relative, hand geometry follows the native hand pose |
| `LumenGeometryViewPosition` | `vec3` | Position after the draw's native model-view transform |
| `LumenGeometryNormal` | `vec3` | View-space transformed vertex normal for entity/item meshes; zero for the block vertex ABI, which has no normal attribute |
| `LumenGeometryUV` | `vec2` | Native texture coordinates, including applicable texture transforms |
| `LumenGeometryColor` | `vec4` | Raw vertex tint and alpha, before directional/lightmap lighting |
| `LumenGeometryLight` | `vec2` | Normalized, clamped block/sky lightmap coordinates |
| `LumenGeometryOverlay` | `vec4` | Sampled native damage/overlay color; `(0,0,0,1)` when absent |

`uniform sampler2D LumenGeometryTexture` aliases the native `Sampler0` material
texture. The native `Sampler2` lightmap is available on non-emissive pipelines;
guard it with `#ifndef EMISSIVE`. Damage overlay uses
`mix(overlay.rgb, albedo.rgb, overlay.a)`. The pack is responsible for alpha
discard, lighting and fog. Native defines such as `ALPHA_CUTOUT`, `EMISSIVE`,
`NO_OVERLAY` and `APPLY_TEXTURE_MATRIX` are retained when present.

Additional defines:

- `LUMEN_GEOMETRY_STAGE`: entity 1, block entity 2, hand 3.
- `LUMEN_GEOMETRY_BLOCK_ABI`: 1 for the block vertex layout, otherwise 0.
- `LUMEN_NATIVE`: 1, plus validated pack option defines.

`LumenFrame`, `LumenPass`, `LumenCamera` and `LumenWorld` are available using the
[existing uniform ABI](native-pack-format-v2.md). Geometry pass indices are -2,
-3 and -4 respectively; terrain remains -1. `LumenCamera` always describes
the world camera, including in hand fragments. For the actual draw projection,
including the separate hand FOV, the native binding is:

```glsl
layout(std140) uniform Projection { mat4 ProjMat; };
```

Native vertex projection already uses this binding. The hand follows Minecraft's
separate depth clear and projection. World depth is captured before the hand;
postprocessing and the HUD keep their existing order. If the pack configures
shadows, these geometry fragments can sample `ShadowDepth` and `LumenShadow`.
This supplies receivers; entity and block-entity casters use the independent
[shadow renderer](shadow-maps.md).

## Scope and example

The adapters support Minecraft's entity/item/block layouts and native particle,
cloud, weather, beacon, lightning, position/color, position/texture/color, text
and end-portal layouts in their supported world passes. Outline targets and
glint retain their native programs. Unrecognized layouts remain native.
Color-only layouts require `LUMEN_GEOMETRY_TEXTURED` branches around both texture
declarations and samples. End portals need a pack's projected-texture handling;
layout interception alone does not recreate their original fragment program.
Optional deformation hooks preserve native vertex decoding and projection;
arbitrary vertex replacement and entity-type IDs are not implemented.
See [engine inputs](engine-inputs.md) for special stages and hooks.
Storage-image reads/writes are available through
[the compute/storage interface](compute-voxel-lighting.md). Stable texture/sprite
material IDs, normal/specular companions and derivative tangent frames are
available through [the PBR interface](pbr-materials.md).

Select **Lumen-Geometry** through the pack screen or
`/lumen select Lumen-Geometry`. LIGHTING shows simple native-texture/lightmap
lighting; STAGES shows entities red, block entities green and hand blue;
NORMALS and ALBEDO inspect its shared material buffers. The original Solas pack
is untouched; this example demonstrates the API for a native rewrite.

`./gradlew runGeometrySmoke` creates an isolated Vulkan world with a pig and
chest, checks stage IDs through GPU readback, then exercises held items, the
empty hand, a held chest, profiles, pack/resource reload, render-target resize,
geometry removal, invalid-stage recovery and Off. It also reads albedo, HDR
normals and depth to validate the material attachments. These checks passed on
an RTX 3080 with vanilla Vulkan and with Sodium 0.9.2 plus Iris 1.11.4 installed.
Optional Sodium/Iris JARs can be placed in
`run-geometry-smoke/mods`. Screenshots and logs are saved there. This controlled
test does not establish compatibility with every entity renderer or mod.

Additional optional stages are `glint` (7), `damagedBlock` (8), `eyes` (9),
`beaconBeam` (10), `lightning` (11), `entityTranslucent` (12),
`blockEntityTranslucent` (13) and `handTranslucent` (14). They use the same
geometry varyings and output declarations. Specific special programs take
precedence over the general entity/block-entity/hand program; otherwise native
fallback behavior is retained. Native blend functions, depth comparison,
vertex formats and texture transforms remain attached to their pipelines.
`runEngineSmoke` checks enchanted-hand glint, spider eyes, a working beacon,
block-breaking overlays and color-only lightning. Outline targets still use
Minecraft's native outline renderer.
