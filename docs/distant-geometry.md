# Distant and retained geometry

> **Note:** the `run*Smoke` Gradle tasks and the `client/dev` smoke-test classes were removed in commit e481b02. The smoke commands on this page are a record of past validation runs; they no longer exist in `build.gradle`. Check out a commit before e481b02 to run them.

## Distant Horizons (original packs)

With Distant Horizons 3.3 installed, DH renders through Blaze3D, so its LOD
vertex and index buffers are Vulkan buffers. When the active original pack
ships `dh_terrain` (and optionally `dh_water`), Lumen draws those buffers with
the pack's own programs, following Iris's DH integration:

- DH keeps LOD loading, generation, buffer upload and frustum culling. Lumen
  replaces only DH's per-frame draw (`LodRenderer`): its clear, terrain, SSAO,
  fog, far fade, TAA and copy into Minecraft's color, plus the vanilla fade.
- `dh_terrain` draws before opaque chunks and `dh_water` (or `dh_terrain`, as
  in Iris) before translucent chunks, into the gbuffers, against a separate
  LOD depth buffer. Water is double-sided and blends unless `blend.dh_water`
  overrides it.
- The vertex ABI matches Iris: camera-relative `gl_Vertex`, LOD color,
  face normal, 0..1 light coordinates with identity texture matrices, and
  `dhMaterialId`. `gl_ModelViewMatrix` is the gbuffer view and
  `gl_ProjectionMatrix` is `dhProjection`.
- While DH rendering is enabled, programs and `shaders.properties` see
  `DISTANT_HORIZONS` and `DH_BLOCK_*`. `dhDepthTex`/`dhDepthTex0` hold all LODs,
  `dhDepthTex1` the LODs before water. `dhProjection`, `dhProjectionInverse`,
  `dhPreviousProjection`, `dhNearPlane`, `dhFarPlane` and `dhRenderDistance` use
  Iris's values. Toggling DH rendering reloads the pack.
- DH's overdraw radius uses Iris's automatic value (0.2) unless configured.

Verified with Solas 3.7b, Complementary Reimagined r5.9.3 and Bliss 2.1.2
(`DistantHorizonsProgramsTest`, and `./gradlew runDistantHorizonsSmoke` on GPU).
Not yet supported: `dh_shadow` (LODs in the shadow map; Bliss's optional
`DISTANT_HORIZONS_SHADOWMAP`), `dh_generic` (DH clouds/beacons are skipped while
a pack draws the LODs), DH block-texture LODs, and DH programs with geometry or
tessellation stages. Packs without `dh_terrain` leave DH to render itself.

## Native packs

Lumen's own pack format follows the separate program/provider design using
native Vulkan resources. It does not generate never-observed server terrain.

An optional `distantTerrain` manifest stage enables rendering before opaque
color/depth capture and before translucent refraction:

```json
"targets": { "distantData": { "format": "RGBA32_FLOAT" } },
"distantTerrain": {
  "fragment": "shaders/distant.frag",
  "outputs": ["distantData"]
}
```

The fragment uses the existing geometry varyings and stage ID 15.
`LumenGeometryPosition` is camera-relative world position;
`LumenGeometryViewPosition` is view position, `LumenGeometryUV` contains the
material ID and native blockstate ID (flat per triangle), and `LumenGeometryColor` contains terrain
map color or provider color. The built-in heightfield normal is world up; a
provider fragment can derive its triangle normal from position derivatives.
An optional `LumenGeometryVertex(vec3)` hook deforms camera-relative vertices.
The distant program has camera/environment uniforms and the pack's storage
image helpers, but no implicit atlas/PBR bindings: providers own their distant
material shading.

The built-in fallback records at most 512 observed chunks, at four-block surface
resolution, amortizing recording to eight chunks per game tick. It draws these
heightfields only after their native chunks unload, within 128 chunks of the
camera. It does not preserve caves, entities, exact full block models, transparent
water layers or an on-disk terrain history. World changes and shader reloads
discard this fallback. Shader packs can apply their own lighting and fog.

The observed-chunk scan uses a circle capped at twelve chunks so it fits the
512-entry cache. It runs when the camera changes chunks, world dirty versions
change, or the previous update budget left pending chunks. Mesh vertices use a
4096-block snapped origin; the vertex shader subtracts the camera's local position.
Camera motion within that origin does not force another mesh upload. Fluid columns
use their actual surface height and fluid block state, including kelp and waterlogged
vegetation, rather than an integer vegetation cap.

`DistantGeometry.register(Provider)` supplies full world-coordinate triangles
from a separate Vulkan-compatible distant renderer. The returned handle removes
the provider when closed. Providers run on the render thread, receive the
current `ClientLevel` and camera, and must provide data for that world only.
Positions must be finite and IDs must fit 24 bits. Providers are collectively
limited to 131,072 triangles per frame; no OpenGL handles are accepted.
There is no automatic Voxy adapter; Distant Horizons is covered above.

Distant pixels beyond the native far plane use a small positive reverse depth
to preserve sky/foreground ordering. Their main scene depth is not suitable for
native projection unprojection. Write `length(LumenGeometryViewPosition)` or
view position to a dedicated target, as the engine example does, and use it for
distant fog, refraction and temporal reprojection. These meshes do not currently
participate in the shadow caster pass.

Canonical voxel volumes independently retain exact previously observed block
snapshots with `materials.worldData.retainUnloaded` (default true), bounded by
`cacheSections` (64–4096, default 512). Attribute bit 5 marks retained cells;
bit 0 still means currently resident. `LumenBlockKnown`, `LumenBlockResident`
and `LumenBlockRetained` distinguish those states. Unknown cells remain zero.
Retained light and blockstates are the last observed values and refresh when
chunks reload. Retention does not enlarge the configured voxel volume.
