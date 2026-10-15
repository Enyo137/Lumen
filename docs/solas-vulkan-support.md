# Solas V3.7b Vulkan port support

Lumen now supplies a native postprocessing graph and a terrain fragment/material
path for a rewritten Solas. **Full Solas rendering is not implemented yet.**
The supplied original pack remains untouched. Its live geometry, shadow and post
programs can now run through Lumen's compatibility adapter; visual parity is still
being validated. See [original-pack integration](original-pack-compatibility.md).

The source audit found 29 program files and 100 uniform names, including optional
integration programs. [The inventory](solas-source-inventory.json) records
program outputs, uniforms, image declarations, formats, profiles, and assets.
It is metadata, not a copy of the original shader implementation.

| Solas requirement found in source | Lumen status |
| --- | --- |
| Deferred/composite chains and named buffers | Implemented for fullscreen passes |
| DRAWBUFFERS with multiple outputs | Implemented native MRT, up to eight outputs |
| R11F_G11F_B10F, RGBA16, RGB16F-style storage | Native RG11B10_FLOAT, RGBA16_UNORM, RGBA16_FLOAT; RGB expands to RGBA where needed |
| Persistent colortex2/4/5, temporal feedback | Persistent targets, previous-frame images, safe current-frame feedback implemented |
| Mipmapped colortex0/1/6, reduced-resolution bloom | Implemented mip generation and scaled targets |
| Noise and Milky Way PNG assets | Static PNG upload, filtering and repeat implemented |
| Source includes, options and profiles | Native declarations and validated macro injection implemented |
| Camera matrices, previous frame, positions, jitter | Implemented ABI; engine world tests exercise jitter, dimensions, reload and physical resize |
| Rain, thunder, wetness, sky, fog, dimension and fluid | Baseline uniforms implemented; additional Solas state remains |
| World/opaque/hand depth distinctions | Opaque and world captures plus independent nearest-translucent depth implemented; water/glass GPU tests verify opaque occlusion and depth survival across hand rendering |
| Terrain/entity/block/hand/water gbuffers | Native geometry stages plus dedicated translucent terrain, independent MRT blends, weighted composition, opaque refraction inputs and four-layer nearest-surface replay, additional translucent geometry and specialized glint/eyes/beacon/crumbling/lightning stages implemented; complete Solas optics remain |
| Geometry color, normals, light coordinates and depth | Terrain and entity/block-entity/hand examples expose tinted albedo, normals, light coordinates and depth; geometry stage adapters cover native entity/item/block vertex layouts |
| Material IDs, tangent basis, normals/specular atlases, PBR masks | Stable texture/sprite and blockstate IDs, filtered normal/specular mip chains, Iris-compatible LabPBR categorical filtering, animated mip uploads, derivative and baked-model tangents implemented; MikkTSpace and independent high-resolution companions remain |
| Shadow depth/color maps, shadow cameras and geometry draws | Dual sun/moon depth maps, colored/translucent maps, terrain/entity/block-entity casters, custom fragments/deformation, shadow composites/compute, mipmaps and comparison samplers implemented; specialized caster layouts and remaining Iris controls are tracked in the shadow audit |
| R8UI voxel image, two RGBA16F 3D flood-fill volumes | Real R8_UINT and RGBA16_FLOAT 3D images, persistence, nearest/trilinear sampling and camera-origin ABI implemented |
| Compute dispatch and image load/store voxel lighting | Native compute pipelines, 8x8x8 dispatch, barriers, ping-pong flood fill, fragment stores and loaded-world off-camera blockstate/model snapshots implemented |
| Biome flags, held items/lights, potion effects, lightning, eye brightness, center-depth smoothing | Separate 160-byte environment UBO implemented; held emission covers block items and lava buckets; center depth is asynchronous |
| Particles, clouds, weather, color-only translucent layouts | Native stage interception and geometry adapters implemented; packs select the appropriate textured/color-only branches |
| Unloaded and distant terrain | Cached last-observed block snapshots, a bounded visited-terrain heightfield fallback and a Vulkan triangle-provider stage implemented; automatic Distant Horizons/Voxy adapters and distant shadow casters remain separate work |
| Water displacement, layered refraction, underwater optics | Native/Sodium vertex hooks, up to four peeled surfaces, screen-space ray search, absorption/Fresnel and environment-aware underwater example implemented; full Solas algorithms still require porting |
| Distant Horizons and Voxy paths | Not implemented; optional later integration |
| Graphical pack/options selection | Sodium sidebar and vanilla Video Settings entry; pack selection, profiles, bool/numeric options, defaults, reload, Off and packs folder |

## Next engine work

1. Port and validate Solas's material and special-rendering programs using
   [the engine input ABI](engine-inputs.md). Terrain can produce HDR material
   buffers; the main world color attachment still uses vanilla RGBA8.
2. Complete specialized shadow caster layouts and remaining Iris controls. Core
   colored/entity/custom-program paths now work; see [shadow rendering](shadow-maps.md)
   and the [Iris shadow comparison](shadow-iris-parity.md).
3. Translate Solas's voxel occupancy and emission rules using canonical loaded
   blockstate data. Compute/storage/3D infrastructure
   supports Solas's 8x8x8 groups and configured volumes up to 512x256x512.
   Translate and validate its temporal propagation and camera-shift rules; test
   maximum-size performance. See [compute and voxel lighting](compute-voxel-lighting.md).
4. Map Solas's environment/material conventions to the native ABI rather than
   assuming game ticks equal solar time. Add any pack-specific item emission rules.
5. Validate a native Solas port in an actual world across dimensions, water,
   weather, hand rendering, world changes, resize and resource reload, with and
   without Sodium. Add optional distant-renderer integration after the core works.

Full Solas packs must declare their actual mandatory capabilities. Complete world
geometry replacement remains unsupported and rejected if required;
do not remove those requirements merely to make a manifest load. A postprocessing
subset can use the supported graph today.

Regenerate the audit with PowerShell:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File tools/audit-solas.ps1 -SourceDirectory 'C:\Users\codaf\Downloads\Solas Shader V3.7b'
```

## Evidence and limits

Automated parsing and SPIR-V tests cover the native graph. Real Vulkan GPU
readback with Sodium 0.9.2 checks HDR preservation, MRT, mip sampling, temporal
history, feedback, resize invalidation, options/profile reloads and preservation
of captured world depth across a simulated hand-depth clear. These checks use
synthetic scenes. A separate world test now verifies actual solid/cutout terrain
material buffers with vanilla and Sodium, including resource reload and invalid
shader recovery. See [terrain support and test limits](terrain-materials.md).
The native geometry world test additionally reads entity, block-entity and hand
stage IDs, albedo, HDR normals and depth, and checks held items, a held chest,
the empty hand, clearing and invalid-stage recovery. It passed on vanilla Vulkan
and with Sodium 0.9.2 and Iris 1.11.4 together; see
[geometry stage support and test limits](geometry-stages.md).
