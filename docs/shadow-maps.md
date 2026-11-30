# Native Vulkan shadows

> **Note:** the `run*Smoke` Gradle tasks and the `client/dev` smoke-test classes were removed in commit e481b02. The smoke commands on this page are a record of past validation runs; they no longer exist in `build.gradle`. Check out a commit before e481b02 to run them.

Lumen renders resident terrain and independently selected entities/block entities
from the light volume before the main world pass. Both vanilla and Sodium are
supported. Shadow rendering does not load additional chunks. Native entity
animation and block-entity submission are retained; vanilla blob shadows, fire
and glint overlays are excluded from caster rendering.

## Manifest

See the complete runnable [advanced example](../examples/Lumen-Shadow-Advanced/lumen.json).

```json
"shadow": {
  "resolution": 1024, "distance": 96,
  "receiverBias": 0.001, "slopeBias": 1.5, "constantBias": 2,
  "terrain": true, "translucent": true,
  "entities": true, "blockEntities": true, "player": true,
  "moon": true, "depthMipmaps": true,
  "sunPathRotation": 0, "near": 0.1, "far": 384,
  "fov": 0, "interval": 0, "entityDistance": 1,
  "colors": [
    {"format": "RGBA16_FLOAT", "clear": [1,1,1,1], "mipmaps": true},
    {"format": "RGBA16_FLOAT", "clear": [0,0,0,0]}
  ],
  "programs": {
    "terrain": {"vertex": "shaders/caster.vert", "fragment": "shaders/terrain.frag"},
    "entities": {"fragment": "shaders/entity-shadow.frag"},
    "blockEntities": {"fragment": "shaders/block-shadow.frag"}
  }
}
```

Resolution must be a power of two from 128 to 4096; distance is 16 to 256.
Near/far must be positive and ordered. FOV 0 selects orthographic projection;
positive FOV up to 170 degrees selects perspective projection. Interval 0 snaps
light XY to the map texel grid; positive values select a block-sized snap interval.
Entity distance scales the light-volume distance used for entity selection.
Translucent, moon and depth mipmaps default to false; terrain/entities/blockEntities/
player default to true. Near/far default to 0.1 and four times distance.

One to eight color attachments support the native graph's floating/normalized
formats. Each has a clear value, mipmaps flag and `clearEachFrame` (default true).
False retains its contents between frames. Default attachments are two RGBA16_FLOAT
images, cleared to white and zero respectively. Color maps use nearest-surface
replacement; multiple transparent layers are not accumulated automatically.

## Maps and sampling

`ShadowDepth` includes opaque/cutout and enabled translucent casters.
`ShadowOpaqueDepth` is copied after opaque casters and before translucent casters.
Both are D32_FLOAT, **near=0, far/clear=1**, independently of reversed scene depth.
`ShadowColor0` through the configured final attachment expose custom caster MRTs.
The default caster writes black for opaque surfaces and an alpha-weighted texture
tint for translucent surfaces to Color0. Other default outputs are zero.

`ShadowDepthCompare` and `ShadowOpaqueDepthCompare` bind native Vulkan comparison
samplers. Declare `sampler2DShadow` and sample `vec3(uv, receiverDepth)`; comparison
is LESS_OR_EQUAL. Post/composite inputs accept `linear: true` for filtered hardware
comparisons or ordinary texture filtering. Raw depth inputs use `sampler2D` and
permit pack-defined PCF. `depthMipmaps` produces arithmetic 2x2 reductions for both
depth images; color mipmaps use the native color generator.

All maps clear when the light is inactive except explicitly retained color maps.
The directional sun/moon camera is active in the Overworld above the horizon.
Moon selection is optional. Packs can choose projection and deform positions;
other dimension-specific light cameras are not yet exposed.

## Custom caster ABI

Fragments use the terrain or entity/block material ABI, including material IDs,
normal/specular inputs and supported storage image writes. Their color outputs
must match all configured shadow attachments. `LUMEN_SHADOW` is 1 and
`LUMEN_SHADOW_TRANSLUCENT` indicates the current phase in both shader stages.
`LumenShadowPosition` is the deformed camera-relative world position.

An optional vertex source defines this hook:

```glsl
vec3 LumenShadowVertex(vec3 cameraRelativePosition) {
    return cameraRelativePosition;
}
```

It runs after Minecraft's native vertex decoding and animation and before the
light projection. Adapted native attributes/varyings are available to the hook.
This is a native hook ABI, not an Iris/OpenGL vertex shader loader. Includes,
options and profiles work in custom sources. Vertex-stage storage writes are not
supported. See the example caster shaders for displacement and colored outputs.

The 176-byte `LumenShadow` uniform contains two mat4 values (projection and inverse),
then `shadowMapInfo` (resolution, inverse resolution, distance, active),
`shadowLight` (direction toward light, moon flag), and `shadowBias`
(receiver, slope, constant bias, reserved). Matrices transform camera-relative
world positions. Divide by clip W, remap XY from [-1,1] to [0,1], retain Z [0,1].
Outside the map or when inactive, treat receivers as lit.

## Shadow composite and compute stages

Declare `"stage": "shadow"` on ordinary fullscreen or compute passes to execute
in declaration order after caster maps/mipmaps and before main world geometry.
Shadow passes precede post passes and can read shadow maps, textures, history,
persistent targets and preceding shadow outputs. World/hand snapshots are not
available yet. Targets retain the existing ping-pong, MRT and mipmap behavior.
Compute uses the existing images/groups/reads/writes contract and receives
`LumenShadow`; it cannot also declare `beforeWorld`. Storage barriers order caster
fragment writes and shadow compute/composite reads. Compute pass size is the shadow
map size; graphics pass size is its output target size.

## Validation and remaining differences

`runShadowSmoke` requires both basic and advanced world tests to pass. Readback
checks colored red/blue glass, opaque versus translucent depth, off-camera pig
and chest casters, displacement, movement, mip reduction, comparison samplers,
fragment atomics followed by shadow compute, reload, removal, moon lighting and
Off. See [the Iris parity audit](shadow-iris-parity.md) for remaining differences.

Validated on 2026-10-04 with Minecraft 26.2 native Vulkan on an RTX 3080:
81 unit/compiler tests passed; basic and advanced shadow world tests passed
without Sodium and with Sodium 0.9.2 plus Iris 1.11.4. Compute, geometry, PBR,
water, terrain and fullscreen Vulkan regression suites also passed. These tests
validate the documented paths, not complete Iris compatibility or a Solas port.
