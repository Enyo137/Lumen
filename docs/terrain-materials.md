# Native Vulkan terrain materials

> **Note:** the `run*Smoke` Gradle tasks and the `client/dev` smoke-test classes were removed in commit e481b02. The smoke commands on this page are a record of past validation runs; they no longer exist in `build.gradle`. Check out a commit before e481b02 to run them.

Lumen's `terrain_materials` capability adds pack-authored fragment shading to
actual chunk geometry. It works with Minecraft 26.3's vanilla Vulkan terrain
renderer and the Sodium 0.9.2+mc26.3 renderer. Sodium remains optional.
Entity, block-entity, hand and shadow geometry have separate stage APIs.

Try `/lumen select Lumen-Terrain`. This bundled example outputs terrain HDR,
geometry normals, tinted albedo, light coordinates/material flags, and reverse-Z
depth. Its lighting is a demonstration, not Solas lighting. Inspect the buffers
with `/lumen profile NORMALS`, `ALBEDO`, `LIGHTMAP`, or `HDR`; restore the scene
with `/lumen profile LIGHTING`. Change brightness with `/lumen option EXPOSURE 2`.

## Manifest extension

Format 2 accepts one optional `terrain` object:

```json
"terrain": {
  "fragment": "shaders/terrain.frag",
  "outputs": ["terrainHdr", "terrainNormal", "terrainAlbedo", "terrainLight", "terrainDepth"],
  "layers": ["solid", "cutout"]
}
```

Add `terrain_materials` to `requires`. Outputs refer to existing `targets`.
They must have default full scene size, `scale: 1`, no fixed dimensions, and
`persistent: false`. Between one and seven additional attachments are allowed,
subject to the GPU's attachment limit. History and mipmaps are supported: mips
regenerate before postprocessing and history saves after the complete graph.
These targets count as producers for ordered postprocessing input validation.

Location zero is always Minecraft's existing scene-color attachment, with its
native blend state and format. Locations one onward correspond to the listed
additional targets and overwrite without blending. Declare output variables in
location order: Minecraft's current SPIR-V compiler renumbers reflected outputs.
The fragment must declare exactly one scene output plus every terrain output.
Use a float for an R target, a vec2 for RG, and a vec4 for RGBA.

Layers are `solid`, `cutout`, and optionally `translucent`. The default is solid
and cutout. Disabled layers run their original shaders and cannot write material
attachments. Enabled translucent layers preserve native scene blending, but
additional material outputs still overwrite. Use the dedicated
[water/translucent API](water-translucency.md) for independent accumulation,
transmission, nearest-surface material buffers and opaque refraction inputs.
This terrain example intentionally leaves water on its native path.

Targets clear before the world each frame, so empty terrain regions never retain
old geometry. Every terrain batch writes the same current working images; normal
post-pass feedback ping-pong remains available afterward. Scene depth testing,
depth writes, culling, vertex formats, topology, and batching stay native.

## Fragment inputs

Lumen obtains the live renderer's vertex shader from Minecraft's resource manager
and wraps its native main function. Geometry positioning, section transforms,
Sodium compressed decoding and push constants are preserved. The pack supplies
the fragment, not a replacement vertex transform in this milestone.

Declare whichever of these varyings your fragment needs:

```glsl
in vec3 LumenTerrainPosition;
in vec2 LumenTerrainUV;
in vec4 LumenTerrainColor;
in vec2 LumenTerrainLight;
flat in uint LumenTerrainFlags;
uniform sampler2D LumenBlockAtlas;
uniform sampler2D LumenLightmap;
```

| Input | Contents |
| --- | --- |
| `LumenTerrainPosition` | Camera-relative world position before view rotation; derive face normals/tangents using derivatives |
| `LumenTerrainUV` | Block atlas UV, including Sodium's texture shrink/bias |
| `LumenTerrainColor` | Native vertex tint/shading; includes baked lighting/AO effects, not an untouched physical albedo |
| `LumenTerrainLight` | Normalized block/sky lightmap coordinates |
| `LumenTerrainFlags` | Sodium's raw renderer material bits, or zero on vanilla; **not a block/item/entity ID** |
| `LumenBlockAtlas` | Native block color atlas with native terrain sampler |
| `LumenLightmap` | Minecraft's lightmap texture |

The sampler aliases resolve to native binding names automatically. All four
[Lumen uniform blocks](native-pack-format-v2.md#uniform-abi) are also available.
Terrain `LumenPass.passInfo.x` is -1; dimensions describe the full terrain output.
The world projection includes Minecraft's bobbing and portal transforms.
Includes and option defines work as in postprocessing. `LUMEN_LAYER_CUTOUT`
and `LUMEN_LAYER_TRANSLUCENT` are 0/1 macros. Native `ALPHA_CUTOUT` is retained
when the original pipeline defines it; the authored fragment must implement
discard where appropriate. It also owns fog, fade, color conversion and lighting.

The adapter reflects the compiled fragment's actual inputs and exports exactly
that interface from the vertex stage. Unsupported varyings and incorrect output
counts fail before creating the terrain render pass, preventing silent location
mismatches. Resource reload rebuilds against the current live native sources.

## HDR and depth composition

Additional float attachments retain radiance above one from geometry shading.
Minecraft's main scene attachment remains RGBA8 so later vanilla entities, sky,
particles, hand and menus can continue rendering through their existing paths.
Location zero must contain the desired scene color; the example tone maps its
demonstration radiance there while retaining unclamped radiance in `terrainHdr`.
This is terrain HDR, not a complete HDR world framebuffer.

The example stores `gl_FragCoord.z` in a separate R32_FLOAT attachment. Its
inspection pass compares that against captured world depth and preserves hand
pixels, avoiding overlays on geometry with differing later depth. This is a
diagnostic guard, not full entity/transparency composition: later draws without
depth writes cannot be identified by a depth comparison alone.

Stable texture/sprite IDs, normal/specular companions and derivative tangent
frames are available through [the PBR interface](pbr-materials.md).
`LumenTerrainFlags` remains raw renderer flags; use `LumenMaterialId(uv)` for
pack-assigned sprite IDs. Blockstate IDs and baked-model tangents are available
through [canonical world data](engine-inputs.md).
Normals in this terrain example are derivative face normals.

## Verification

`./gradlew runTerrainSmoke` creates a test world with solid terrain, leaves and
water on Vulkan. It reads actual terrain MRT images and checks HDR above one,
unit normals, albedo/light/depth data, sky-facing clears, render-target resize,
profiles, pack/resource reload and recovery from intentionally invalid geometry
GLSL. It saves a normals screenshot in `run-terrain-smoke/screenshots`.
The run is opt-in and development-only; production launches never create worlds.

The test refreshes its own fixture in its isolated run directory. To test Sodium,
put its original mod JAR in `run-terrain-smoke/mods`; leave that directory without
Sodium for vanilla. The test does not ship or install Sodium for users.
The final checks passed locally on the RTX 3080 on both paths.

Fabric's harness virtualizes window resize events. The resize check changes
Minecraft's main render target directly, leaving the physical swapchain alone;
`runEngineSmoke` separately exercises physical window resize with swapchain
invalidation, baked data and temporal history active.
