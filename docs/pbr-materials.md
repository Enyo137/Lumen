# Stable materials and PBR inputs

> **Note:** the `run*Smoke` Gradle tasks and the `client/dev` smoke-test classes were removed in commit e481b02. The smoke commands on this page are a record of past validation runs; they no longer exist in `build.gradle`. Check out a commit before e481b02 to run them.

Declare `material_ids`, `pbr_textures` and `tangent_frames` in `requires` as needed.
Terrain and entity/block-entity/hand fragments receive the helpers below.

```json
"materials": {
  "resourceTextures": true,
  "entries": {
    "minecraft:block/quartz_block_top": {
      "id": 101, "normal": "normal", "specular": "specular"
    },
    "minecraft:textures/entity/pig/pig_temperate.png": { "id": 201 }
  }
}
```

`normal` and `specular` reference names in the pack's `textures` object. IDs are
explicit integers from 1 to 16777215; zero means unmapped. Entries may share an ID.
IDs survive options, reloads and atlas rearrangement. Selectors are namespaced:
atlas entries use sprite names, standalone textures use full texture resource
identifiers. These are texture/material IDs, not blockstate or entity-type IDs.

With `resourceTextures: true` (default), absent explicit maps come from active
resource packs as `_n.png` and `_s.png` siblings. For example, `minecraft:block/stone`
uses `textures/block/stone_n.png`. Explicit pack maps take precedence. Maps must
match the albedo aspect ratio and are resampled to its current resolution. Atlas
companions use actual sprite UV interiors and rebuild on resource reload.

| Fragment helper | Result |
| --- | --- |
| `uint LumenMaterialId(vec2 uv)` | Exact 24-bit ID without interpolation |
| `uint LumenMaterialFlags(vec2 uv)` | Bit 0 normal present; bit 1 specular present |
| `vec4 LumenSampleNormal(vec2 uv)` | Raw linear RGBA normal channels |
| `vec4 LumenSampleSpecular(vec2 uv)` | Raw linear RGBA specular channels |
| `vec3 LumenSurfaceNormal(vec3 position)` | Derivative face normal |
| `vec4 LumenTangentData(vec3 position, vec2 uv, vec3 normal)` | Unit tangent xyz, handedness w (+1/-1) |
| `mat3 LumenTangentFrame(vec3 position, vec2 uv, vec3 normal)` | Orthonormal T/B/N columns |
| `vec3 LumenDecodeNormalXYZ(vec4 texel)` | RGB decoding and normalization |
| `vec3 LumenDecodeNormalXY(vec4 texel)` | RG decoding, reconstructed positive Z |

Use the albedo UV for all three textures and position/normal in the same space.
Calculate derivatives before divergent branches or discard. Mirrored UVs preserve
handedness; degenerate UVs receive a finite fallback. Transform decoded normals
using `normalize(LumenTangentFrame(position, uv, normal) *
LumenDecodeNormalXYZ(LumenSampleNormal(uv)))`. Check presence flags first. Missing
maps supply a flat RGB normal and zero specular channels. Without `materials`,
helpers return ID/flags zero and defaults without companion allocations.

Channels remain RGBA8_UNORM without sRGB conversion or an imposed PBR convention.
Decode Solas/LabPBR masks in the shader. Fullscreen passes sample the material
buffers written by geometry stages; helpers are injected into geometry fragments.

Animated atlas companions follow the native albedo frame order, individual frame
durations and interpolation. Companion sheets use whole albedo-sized frame cells
and must contain every referenced frame. Static higher-resolution companions keep
their original aspect ratio and are resampled. Resource reload rebuilds animations.

Blockstate IDs and actual baked-model tangents are available through the optional
[canonical world-data API](engine-inputs.md). Derivative tangents remain useful
for fluids, entities and custom meshes without a matching baked block surface.

Companion mip chains are enabled by default. `materials.mipmaps` and
`materials.linear` control mip generation and filtering; material IDs remain
nearest-sampled at level zero. `materials.textureFormat` accepts `raw` (default)
or `labpbr`. LabPBR specular mip reduction follows Iris's categorical metal,
porosity/subsurface and emission rules, selects integer mip levels, and disables
frame interpolation for specular categories. Normal channels use linear data
averaging, preserving auxiliary channels. Atlas gutters are padded at every
animated mip level; native atlas mip counts and animation clocks are retained.
Independent high-resolution maps and MikkTSpace tangents remain future work.
GPU companions have
a 512 MiB allocation budget; invalid/oversized assets disable the pack with an error.

[Lumen-PBR](../examples/Lumen-PBR/lumen.json) provides lighting and material/normal/
specular/tangent inspection profiles. Its lighting is a diffuse demonstration,
not a full PBR BRDF or Solas conversion. `runPbrSmoke` verifies real Vulkan output
across all four stages, exact raw channels, orthonormal frames, mirrored/degenerate
UVs, resource companions, reloads, profiles, held chest, target resize and Off.
`runEngineSmoke` additionally checks native animated normal/specular uploads,
baked-model surface matching and physical window resizing.
