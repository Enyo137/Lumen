# Native Vulkan pack format 2

The [water/translucency extension](water-translucency.md) adds dedicated
translucent terrain shaders, independent blends, opaque inputs and nearest-surface depth.

The [compute/storage extension](compute-voxel-lighting.md) adds ordered compute
passes, 2D/3D integer and floating-point storage images, and geometry image stores.

The optional [materials/PBR extension](pbr-materials.md) supplies stable
texture/sprite IDs, normal/specular companions and tangent-frame helpers to
terrain and entity/block-entity/hand fragment stages.

Put a folder or ZIP directly inside `shaderpacks`. Its root contains
`lumen.json`. Existing format 1 packs remain supported. This format executes
ordered fullscreen passes after the world, before the HUD. It does not execute
Iris GLSL compatibility programs. The optional [terrain extension](terrain-materials.md)
adds fragment overrides to chunk geometry before these postprocessing passes.
The optional [shadow extension](shadow-maps.md) renders terrain, entities and
block entities into sun/moon depth and color maps before world drawing, with
custom caster programs and ordered shadow compute/composite stages.

Fragment MRT outputs must declare literal consecutive locations, starting at
zero, e.g. `layout(location=0) out vec4 scene;`. Lumen preserves these explicit
locations instead of Minecraft's reflection-order renumbering, so assignment
order cannot swap attachments. Use distinct names and one scalar/vector output
per location; macro-valued locations and output arrays are not supported by this
location-preservation path.

The complete runnable manifest and shaders are in
[Lumen-Graph-Test](../examples/Lumen-Graph-Test/lumen.json). This is a diagnostic
fixture, not a Solas port.

## Manifest

Required fields: `formatVersion: 2`, `backend: "vulkan"`, `targets`, `passes`,
and `present` (a target written by a pass). Required `name` is the display name.
Optional `requires` lists mandatory capabilities; unknown capabilities reject
the pack instead of silently skipping its effects.

Supported capabilities: `postprocessing`, `multipass`, `mrt`, `hdr`, `history`,
`mipmaps`, `custom_textures`, `includes`, `options`, `camera_uniforms`,
`world_uniforms`, `depth_snapshots`, `temporal_jitter`, `terrain_materials`.

Each target declares `format`: `RGBA8_UNORM`, `RGBA16_UNORM`, `RGBA16_FLOAT`,
`RGBA32_FLOAT`, `RG11B10_FLOAT`, `R16_FLOAT`, `RG16_FLOAT`, `R32_FLOAT`, or
`RG32_FLOAT`. Default size is the scene resolution. Use `scale` (greater than
zero, at most 2), or paired fixed `width` and `height` (1–16384), not both.
Scaled dimensions round down, with a minimum of one pixel.

Target flags `history`, `persistent`, and `mipmaps` default false. `clear` is
four finite numbers, default zero. Working images clear each frame unless
persistent. All images clear on allocation, reload, or history invalidation.
History allocates an additional image containing the previous completed frame;
it stays unchanged during the current graph. Current-frame feedback uses separate
working images automatically, including when a pass reads and writes one target.

Mipmaps regenerate after each writer. Each level is an exact box reduction of the previous one,
including odd sizes (the same area weights as Iris's Vulkan mip shader). Rectangular chains stop when the smaller
dimension reaches one, matching Minecraft's texture dimension API. Sample
explicit levels with `textureLod`. Formats must also be supported by the device.

Each pass declares `name`, `vertex`, `fragment`, ordered `outputs`, and named
`inputs`. `stage`, if present, must be `"post"`. GLSL output location 0 maps
to the first output, location 1 to the second, etc. MRT outputs must have equal
dimensions. A named target must have a previous writer before reading it, unless
it is persistent. History reads require a target with `history: true`.

Input values can be strings, or `{ "source": "bloom", "linear": true }`.
Nearest filtering is the default for render targets. Sources are:

| Source | Contents |
| --- | --- |
| `SceneColor` | Main world color at postprocessing time, including hand |
| `SceneDepth`, `WorldDepth` | World depth captured before hand depth clearing |
| `WorldColor` | World color captured before hand rendering |
| `OpaqueColor`, `OpaqueDepth` | Snapshot after solid features |
| `HandDepth` | Main depth at postprocessing time |
| `HandColor` | Scene color immediately after native hand rendering, before screen effects |
| Target name | Latest current-frame value |
| `history:name` | Previous completed frame |
| `texture:name` | Static PNG asset |

Snapshots reflect vanilla depth writes; these are not promises of Iris
`depthtex0/1/2` semantics. Vulkan depth is reverse-Z: zero represents far/sky.
Use inverse projection for reconstruction rather than treating depth as distance.
Gameplay rejects a required snapshot if its capture hook did not run.

`textures` entries declare `path` to a PNG and optional `linear`/`repeat` flags.
Paths must stay inside the pack. PNGs are uploaded as RGBA8. Storage-image and
3D compute resources use the [voxel API](compute-voxel-lighting.md); native atlas
companions use the [PBR API](pbr-materials.md). Optional distant programs and
provider meshes use the [distant geometry API](distant-geometry.md).

`present` is copied or sampled into the main color image. The engine does not
automatically tone map. Write the desired display color yourself. Float targets
retain HDR generated by pack passes and optional terrain material passes, but
vanilla scene color already arrives as RGBA8. The terrain extension can produce
unclamped terrain lighting in a separate attachment; a complete HDR world path
covering all later geometry remains future work.

Limits: 32 targets, 32 static textures, 64 passes, 8 outputs per pass, 16 MiB per
asset, 64 MiB total custom image bytes, 1 MiB per source, 4 MiB expanded shader,
32 include levels, and an estimated 2 GiB render-target allocation ceiling.

## GLSL and settings

Use `#version 450`, explicit locations, named `sampler2D` inputs, and `std140`
uniform blocks. Minecraft compiles these to SPIR-V and supplies Vulkan bindings.
The fullscreen vertex shader in the example supplies `LumenUV` at location 0.

`#include "lib/file.glsl"` resolves relative to the including file;
`#include "/shaders/lib/file.glsl"` resolves from the pack root. Angle brackets
also work. Traversal outside the pack and cycles are rejected. Include files
must not contain `#version`. Includes expand before GLSL conditional evaluation,
so an inactive conditional's include must still exist.

`options` maps macro names to `{type, default, min?, max?}`. Types are `bool`,
`int`, or `float`; numeric limits are optional. Validated defines are injected
after `#version`, together with `LUMEN_NATIVE 1`. Boolean macros are always
defined to 0 or 1: use `#if OPTION`, not `#ifdef OPTION`. Reserved `gl_` and
`LUMEN_` option names are rejected. `profiles` maps profile names to option maps.
Settings persist per pack and recompile on change.

Commands: `/lumen options`, `/lumen option GAIN 0.5`, `/lumen profile DEFAULT`,
`/lumen capabilities`, `/lumen reload`, `/lumen off`.

## Uniform ABI

Optional `entity`, `blockEntity` and `hand` blocks add native geometry fragment
stages with scene-color and material outputs. See the
[geometry stage manifest and fragment interface](geometry-stages.md).

Copy the exact ordered declarations from
[uniforms.glsl](../examples/Lumen-Graph-Test/shaders/lib/uniforms.glsl).
Blocks are provided to every pass. Matrices are column-major. Camera view
matrices contain rotation; use the camera position and delta for translation.

| Block/member | Meaning |
| --- | --- |
| `LumenFrame.resolution` | Main scene dimensions |
| `elapsedSeconds` | Seconds since this renderer was created |
| `reserved` | Zero |
| `LumenPass.outputInfo` | Output width, height, reciprocal width, reciprocal height |
| `passInfo` | Zero-based pass index, frame index, history validity (0/1), zero |
| `LumenCamera.projection`, `inverseProjection` | Current world projection and inverse |
| `viewRotation`, `inverseViewRotation` | Current camera rotation and inverse |
| `previousProjection`, `previousViewRotation` | Previous completed frame's matrices |
| `cameraPosition`, `previousCameraPosition` | World positions, w=1 |
| `cameraPositionHigh`, `cameraPositionLow` | Position split at 4096-unit boundaries, w=0 |
| `cameraDeltaAndHistory` | Current minus previous position, history validity |
| `jitterAndPrevious` | Current xy and previous zw jitter in pixels |
| `LumenWorld.clocks` | Elapsed seconds, delta seconds (capped at 1), game ticks modulo 24000, game ticks divided by 24000 |
| `atmosphere` | Rain, thunder, wetness with 10-second exponential smoothing, dimension ID |
| `skyAngles` | Sun, moon, star angles in radians; moon phase ordinal |
| `skyColor` | Sky RGB, star brightness |
| `fogColor` | Extracted fog RGBA |
| `fogDistances` | Environment start/end, render start/end |
| `sunDirection` | World direction (-sin(angle), cos(angle), 0), w=0 |
| `environment` | Near plane 0.05, far plane, camera fluid, reverse-Z flag 1 |

Dimension IDs: overworld 0, nether -1, end 1, other 2. Fluid IDs: air 0,
water 1, lava 2, powder snow 3. Game ticks are not solar time/day; Minecraft
26.2 exposes independently controlled sky angles. Additional Solas environment
and entity state is not yet implemented.

`temporalJitter: true` applies an eight-sample Halton sequence to the world
projection and restores it afterward. Captured matrices include that jitter.
History invalidates on resize, reload, world/dimension change, or camera movement
over 64 units in one frame. Check validity before sampling history. Jitter and
world capture hooks still require validation in real gameplay; current GPU tests
exercise synthetic scenes and depth snapshots.
