# Compute, storage images and voxel lighting

> **Note:** the `run*Smoke` Gradle tasks and the `client/dev` smoke-test classes were removed in commit e481b02. The smoke commands on this page are a record of past validation runs; they no longer exist in `build.gradle`. Check out a commit before e481b02 to run them.

For off-camera loaded-block snapshots, stable blockstate classification and
baked-model occupancy inputs, see [canonical world data](engine-inputs.md).
These inputs complement the original fragment-driven voxel interface below.

Lumen records compute and graphics on Minecraft's native Vulkan command stream.
Packs can allocate 2D/3D storage images, write them from compute or supported
geometry fragments, and sample them in geometry and fullscreen shaders. The
capabilities are `compute_shaders`, `storage_images`, `textures_3d` and
`voxel_lighting`. OpenGL remains inactive. This is a native API for rewritten
shaders, not direct compatibility with Iris compute programs.

```json
"images": {
  "voxel": {
    "format": "R8_UINT", "width": 128, "height": 64, "depth": 128,
    "clearEachFrame": true, "geometryWrites": true
  },
  "lightA": {
    "format": "RGBA16_FLOAT", "width": 128, "height": 64, "depth": 128,
    "persistent": true, "linear": true
  },
  "lightB": {
    "format": "RGBA16_FLOAT", "width": 128, "height": 64, "depth": 128,
    "persistent": true, "linear": true
  }
},
"passes": [
  {
    "name": "floodFill", "compute": "shaders/flood_fill.comp",
    "groups": [16, 8, 16], "iterations": 2,
    "reads": ["voxel", "lightA", "lightB"], "writes": ["lightA", "lightB"]
  }
]
```

Add ordinary fullscreen passes and a presentation target as in format 2. Compute
passes have a `compute` path and no vertex, fragment, inputs or output attachments.
`groups` counts workgroups, not voxels. A shader declaring
`layout(local_size_x=8,local_size_y=8,local_size_z=8) in;` has 512 invocations per
workgroup; the groups above cover 128x64x128 cells. Guard out-of-bounds invocations.
Local sizes must be literal constants and fit the device's limits. Options and
includes work in compute sources through the existing shader preprocessor.

Compute executes at its position in the ordered postprocessing list, after world
and hand draws. Optional `phase: "beforeWorld"` executes in frame preparation,
before world/shadow/geometry draws, in the relative order of beforeWorld passes;
it does not execute a second time in the post list. This allows compute clearing
or seeding before geometry writes, followed by propagation and composition.

Lumen inserts full memory barriers before dispatch, between repeated dispatches,
and before graphics consumers. Images remain in GENERAL layout on the shared
graphics/compute queue, so ownership transfers are unnecessary. Read/write images
are legal, but barriers do not make overlapping invocations race-free. Flood fill
must ping-pong between separate volumes. Use R32_UINT atomics when multiple writers
need deterministic accumulation; R8_UINT is not an atomic image format.

## Images and shader interface

Image names follow the same identifier rules as targets. Supported formats are
R8_UINT, R32_UINT, R32_FLOAT, RGBA8_UNORM, RGBA16_FLOAT and RGBA32_FLOAT. Depth is
optional and defaults to 1 (2D); depth greater than 1 creates a real Vulkan 3D
image, not array layers. Storage images have one mip. `linear: true` selects
linear/trilinear sampling where the device supports it; integer images require
nearest sampling. `texelFetch` always accesses exact cells.

The engine injects these declarations; do not redeclare them:

| Name | Interface |
| --- | --- |
| `LumenImage_voxel` | `uimage3D` for R8_UINT, usable with imageLoad/imageStore |
| `LumenVolume_voxel` | `usampler3D`, usable with texelFetch/texture |
| `LumenImage_lightA` | `image3D` for RGBA16_FLOAT |
| `LumenVolume_lightA` | `sampler3D` |

The same prefixes work for every image name; 2D images use image2D/sampler2D.
Compute `reads` enables readonly images and sampled views; `writes` enables
writeonly images; listing both enables coherent read/write images. Undeclared
compute resources are unavailable. Supported terrain/entity/block-entity/hand
and post fragments can read images. `geometryWrites: true` also enables fragment
stores. It does not introduce new vertex, geometry or shadow-caster shader stages.
Fragment derivatives must be calculated before divergent control flow/discard.

`dispatchInfo` is an injected compute push-constant uvec4: iteration (zero-based),
frame index, iteration count, reserved zero. Alternate lightA/lightB using its
iteration parity. Separate compute passes may instead declare one source and one
destination each. `iterations` defaults to 1 and ranges from 1 to 64.

Compute also receives the existing LumenFrame, LumenPass, LumenCamera and
LumenWorld uniform blocks, automatically declared with the same fields as the
[format 2 ABI](native-pack-format-v2.md). Do not redeclare those blocks in compute
sources. LumenPass describes scene dimensions and pass index (beforeWorld uses -2).
Shadow textures/uniforms and named 2D graph targets are not compute inputs yet.
Native graphics bindings stay in descriptor set 0; Lumen owns storage set 1.
Pack code should use injected names rather than assigning descriptor bindings.

## Persistence and camera alignment

All images start zeroed. Nonpersistent images clear every frame. `persistent:
true` retains contents until reload, resize, reset, world/dimension change or a
camera teleport exceeding 64 units; `clearEachFrame: true` overrides persistence.
Reload and Off retire images, descriptors and pipelines through Minecraft's
deferred destruction queue, after pending GPU work finishes.

An injected `LumenVoxel` block contains `cameraFraction` (fractional camera xyz),
`originDelta` (current floored camera minus previous floored camera xyz), and
`frameInfo` (frame index, history-valid flag, two reserved zeros). Persistent
images survive ordinary camera movement. A temporal flood-fill shader must shift
its previous-volume lookup by originDelta and treat out-of-bounds history as zero;
the engine does not scroll image contents automatically. Check frameInfo.y before
using history after a reset.

`LumenVoxelCoord(cameraRelativePosition, imageSize)` returns a camera-centered
integer cell: floor(position + cameraFraction.xyz) + imageSize/2.
`LumenVoxelInside(cell, imageSize)` checks all three bounds. This works with native
terrain and geometry position varyings. R8_UINT stores eight-bit voxel codes;
remap the stable 24-bit material ID to your chosen voxel code before imageStore.

## Limits and verification

Up to eight images, each dimension 1..2048, share a 1536 MiB nominal allocation
budget. Actual device dimensions, format features, descriptor limits and compute
limits are checked before use. The manifest accepts Solas's 512x256x512 R8_UINT
plus two RGBA16_FLOAT volumes (1088 MiB); the GPU must have sufficient memory.
Large volumes also cost substantial dispatch time. Validation permits at most
16,777,216 workgroups per dispatch and 64 passes. Workgroup-size specialization,
storage buffers, indirect dispatch and async compute queues are not implemented.

[Lumen-Voxels](../examples/Lumen-Voxels/lumen.json) contains 8x8x8 seeding and
six-neighbor colored HDR flood fill. VOLUME shows two lights and a blocking wall;
WORLD uses terrain material IDs to voxelize visible glowstone/solid surfaces and
compose their lighting. This is a small working example, not the original Solas
algorithm. Its fragment voxelization is view-dependent and misses off-camera and
hidden surfaces. Use the new canonical loaded-block volume in `Lumen-Engine`
for off-camera blockstate/model classification, and port Solas's own occupancy
rules rather than depending on visible fragments.

`./gradlew runComputeSmoke` uses an isolated development client. GPU readback
compares all 16,384 voxels and RGB light cells against a CPU reference, checks
graphics sampler3D output, trilinear filtering, R32_UINT atomic increments,
persistence, reset, camera movement/teleport and target resize. A real world checks
terrain fragment stores, colored HDR propagation, resource/pack reload, lamp
removal clearing and Off. Put optional Sodium/Iris JARs in
`run-compute-smoke/mods`. These are small-volume tests; maximum-size performance,
complete Solas visuals and broader gameplay need separate validation.
`runEngineSmoke` separately exercises physical window resizing and a larger
65×65 scene. Production launches never create test worlds.
