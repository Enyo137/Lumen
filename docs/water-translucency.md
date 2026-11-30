# Water and translucent terrain

> **Note:** the `run*Smoke` Gradle tasks and the `client/dev` smoke-test classes were removed in commit e481b02. The smoke commands on this page are a record of past validation runs; they no longer exist in `build.gradle`. Check out a commit before e481b02 to run them.

The dedicated `translucent` program separates water/glass output from opaque
terrain. It preserves native vertex transforms, textures, culling and chunk
visibility on vanilla and Sodium, while providing independent attachment blends,
opaque color/depth inputs and an optional nearest-surface replay. The capabilities
are `translucent_materials`, `water_inputs`, `weighted_transparency` and
`translucent_surface`. Existing `terrain.layers: ["translucent"]` packs retain their
old behavior; use the dedicated API for accumulation and surface material buffers.

```json
"terrain": {
  "fragment": "shaders/opaque.frag",
  "outputs": ["opaqueNormal"], "layers": ["solid", "cutout"]
},
"translucent": {
  "fragment": "shaders/translucent.frag",
  "outputs": ["accumulation", "revealage"],
  "blends": {"accumulation": "add", "revealage": "revealage"},
  "surface": {
    "fragment": "shaders/surface.frag",
    "outputs": ["surfaceNormal", "surfaceMaterial"]
  }
}
```

Declare those names in `targets`. Accumulation normally uses RGBA16_FLOAT or
RGBA32_FLOAT with a zero clear; revealage needs a floating-point target clearing
all channels to one. Surface outputs are authored by the pack. Each program
supports 1..7 additional outputs at locations 1..N; location 0 remains the native
scene attachment. Targets must be full-resolution, nonpersistent, unique and
separate from opaque/geometry outputs. An optional `vertex` defines
`vec3 LumenTerrainVertex(vec3 position)` for displacement while retaining native
vertex decoding/projection; native `main` replacement is rejected.
Do not also enable `translucent` in terrain.layers.

## Layered refraction and underwater optics

`surfaceLayers` selects 1..4 surface replays and requires `surface`. Layer zero
uses the declared surface targets and `TranslucentDepth`. Additional fullscreen
inputs use `layer:<surfaceTarget>:<1..3>` and `TranslucentDepth1` through
`TranslucentDepth3`. Each replay rejects fragments in front of or coincident with
the previous layer, and depth-tests against opaque geometry. Empty layers retain
opaque depth and cleared material outputs. This costs an additional terrain
replay and full-resolution buffers per layer; use fewer layers for lower budgets.

The water example deforms water vertices, composes four refractive layers from
far to near, performs a bounded screen-space refraction search, and applies
Beer–Lambert absorption and Fresnel reflection. It uses eye brightness, night
vision/conduit and lightning inputs for underwater scattering and environmental
response. Held items retain priority through independent hand color/depth.
Refraction remains screen-space and bounded to four layers; off-screen samples,
exact nested-medium thickness and a complete Solas water implementation require
pack-specific work. `runWaterSmoke` checks peeled depth order, opaque occlusion,
water/glass/portal rendering, hand preservation and underwater behavior.

## Drawing and composition

Opaque solid/cutout geometry writes its original outputs. Opaque color/depth are
captured after solid features and before translucent features/terrain. The
accumulation draw depth-tests against the native scene depth without writing it,
so multiple transparent fragments contribute. Scene color writes default to off:
your postprocessing pass must compose the accumulated result. Optional
`sceneWrite: true` preserves native scene blending for packs building diagnostic
buffers; avoid compositing the same transparency twice.

Attachment blend choices:

| Mode | Meaning |
| --- | --- |
| `replace` (default) | No blend; last surviving fragment overwrites |
| `add` | Source plus destination, including alpha |
| `alpha` | Native source-alpha color blending |
| `premultiplied` | Premultiplied source-alpha blending |
| `revealage` | Destination multiplied by (1 - source color), independently per channel |

Different attachments can use different blend states. Lumen enables the Vulkan
independentBlend feature when supported and permits it only during scoped Lumen
Vulkan pipeline construction. Unsupported hardware disables the pack with a
clear error. Standard Minecraft/OpenGL pipeline validation stays active.

For weighted transparency, write `LumenOitAccumulate(color, alpha,
gl_FragCoord.z)` to accumulation and `vec4(alpha)` to revealage. Compose:

```glsl
vec3 transparent = accumulated.rgb / max(accumulated.a, 1e-5);
vec3 composed = transparent * (1.0 - revealage) + background * revealage;
```

This retains HDR intermediates and produces order-independent accumulated color
and transmission. It is weighted blended transparency: refractive/distinct-layer
light transport remains an approximation, not exact depth peeling. Blending
`replace` outputs in accumulation does not capture the nearest surface; use the
surface replay for depth-associated normals/material IDs instead.

## Nearest surface and depth

When `surface` is present, Lumen replays translucent terrain against a separate
D32_FLOAT depth texture initialized from opaque depth. Reverse-Z depth tests and
writes retain the nearest visible translucent surface, with ordinary unblended
surface outputs. Scene and accumulation writes are disabled for that replay.
The extra draw costs one additional translucent-terrain pass.

Fullscreen passes can bind `"SurfaceDepth": "TranslucentDepth"`. This resource
requires a surface program and survives Minecraft's first-person hand-depth
clear. Where no translucent surface survives, its depth equals the original
opaque depth; use a cleared surface coverage/material buffer to distinguish them.
OpaqueDepth remains the depth before transparency. WorldDepth follows native
world rendering and is not interchangeable with TranslucentDepth.

Composition runs after first-person rendering. Bind `"HandDepth": "HandDepth"`
and preserve `SceneColor` wherever hand depth is greater than zero, before water
composition or underwater attenuation. Hand depth has its own projection and
cannot be compared numerically with opaque/translucent world depth. The example
does this for all profiles, preserving the empty hand and held items. It also
binds `HandColor`, captured immediately after native hand rendering, and
`WorldColor`, captured immediately before it. Pixels changed by the hand are
preserved even for translucent held items that do not write depth. This comparison
happens before screen effects, so later effects cannot incorrectly mask the
whole water scene. The policy retains native foreground color; refraction through
translucent held objects against the newly composed water is not reconstructed.

All accumulation, revealage and surface outputs clear every frame. Resize,
reload, invalid shaders and Off follow the existing renderer lifecycle. Data and
depth belong to one renderer/frame; do not retain diagnostic GPU handles after
resize or reload.

## Water fragment interface

Both programs use the [terrain varyings](terrain-materials.md) and
[material/PBR helpers](pbr-materials.md). Stable texture/sprite IDs can identify
water_still/water_flow and stained-glass materials. Additional injected uniforms:

| Name/helper | Meaning |
| --- | --- |
| `sampler2D LumenOpaqueColor` | Captured opaque background, linear sampling |
| `sampler2D LumenOpaqueDepth` | Captured reverse-Z depth, nearest sampling |
| `LUMEN_TRANSLUCENT_SURFACE` | 0 in accumulation; 1 in surface replay |
| `LumenUnproject(uv, depth, inverseProjection)` | Reconstruct view position from Vulkan depth (0..1) |
| `LumenBeerLambert(absorption, distance)` | RGB exponential attenuation |
| `LumenWaterFresnel(cosTheta, f0)` | Schlick Fresnel term |
| `LumenOitWeight(alpha, reverseDepth)` | Bounded demonstration weighting |
| `LumenOitAccumulate(color, alpha, reverseDepth)` | Weighted premultiplied color/alpha |

These helpers are injected into the dedicated translucent fragments; do not
redeclare the samplers. Include the normal Lumen uniform blocks for resolution,
inverseProjection, viewRotation, clocks and environment. The world ABI's
environment.z is camera fluid (water=1), enabling underwater composition.
Screen UV is gl_FragCoord.xy/resolution. Depth zero is background/sky; avoid
unprojecting it as a finite opaque surface. A refracted sample whose opaque depth
lies in front of the water surface should fall back to the original UV to reduce
foreground edge leaks. PBR normal maps and derivative tangent frames remain
available for authored water/glass materials.

## Example and validation limits

[Lumen-Water](../examples/Lumen-Water/lumen.json) demonstrates tinted glass,
animated water normals, depth-derived absorption, Fresnel reflection, refraction
with foreground-depth rejection and underwater attenuation. Profiles WATER,
LAYERS, SURFACES, NORMALS and DEPTH inspect the result. DIAGNOSTIC disables optics
for reproducible constant-alpha water/glass tests. Nether portals use ID 300 and
retain their native animated color/alpha instead of receiving glass refraction.
Unclassified translucent sprites likewise retain texture alpha and color.
No vertex displacement or full
Solas water implementation is included.

`runWaterSmoke` compares HDR/add/revealage blending in both draw orders, then
renders a real pool and overlapping stained-glass walls. GPU readback verifies
material IDs, multiplicative transmission, multi-layer coverage, separate opaque
buffers, nearest depth/normals, opaque occlusion, optics depth inputs and camera
fluid state. It also checks resource/pack reload, target resize, underwater
rendering, empty-hand/sword/both-hand/translucent-item priority, purple portal texture animation,
clearing after looking away and Off. The test fixture adds readback outputs for
the pre-composition color and hand depth; the shipped pack does not allocate them.
Optional Sodium/Iris JARs go in
run-water-smoke/mods; test worlds are development-only.

The expanded test passed on the RTX 3080 with Minecraft 26.2's vanilla Vulkan
renderer and with Sodium 0.9.2 + Iris 1.11.4 installed together (2026-10-04).
All 74 automated tests and the PBR, geometry, terrain, shadow and compute GPU
regressions also passed. Existing installed example folders are not overwritten:
use the updated `examples/Lumen-Water` or the packaged water ZIP for these fixes.

The dedicated accumulation/replay covers chunk terrain. Particle, weather,
cloud and additional entity programs can write separate material buffers while
retaining native composition. Their relative ordering against accumulated
terrain is approximate. Screen-space refraction cannot reveal off-screen or
occluded geometry; the opaque capture contains one depth layer. Colored/translucent
shadow transmission uses the separate shadow API. Physical resize and a larger
scene are exercised by `runEngineSmoke`; broad hardware performance and complete
Solas visuals remain separate validation/work.

The four refraction passes now bind `NextSurfaceDepth`: the farthest layer uses
opaque depth, and the other layers use the next peeled depth image. Optical
travel is bounded by that next layer, and ray intersection uses its depth while
sampling the already-composed farther layers. This preserves foreground
rejection and hand priority while avoiding opaque-only thickness estimates
for every water/glass layer. The method remains screen-space and four-layer
bounded; unknown off-screen color cannot be reconstructed by this shader.
