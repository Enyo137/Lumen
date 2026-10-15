# Native pack format, version 1

Place a folder or ZIP directly in the game's `shaderpacks` directory.
The manifest must be at the pack root, including inside ZIP files:

```text
My-Pack/
  lumen.json
  shaders/
    final.vert
    final.frag
```

```json
{
  "formatVersion": 1,
  "name": "My Pack",
  "backend": "vulkan",
  "finalPass": {
    "vertex": "shaders/final.vert",
    "fragment": "shaders/final.frag"
  }
}
```

Shader paths use forward slashes relative to the manifest. Parent traversal,
absolute paths and paths outside the pack are rejected. Each source/manifest is
limited to 1 MiB. UTF-8 is used for manifests and GLSL. Includes and external
textures are not supported in version 1; shader sources must be self-contained.

## Shader interface

Use Vulkan GLSL `#version 450`, `main` entrypoints, explicit stage locations,
uniform blocks and sampler declarations. Minecraft's Vulkan compiler compiles
the source into SPIR-V and binds resources by their declared names. It remaps
descriptor bindings internally; pack authors should not depend on the final
numeric descriptor assignments.

| Name | GLSL declaration | Input |
| --- | --- | --- |
| `SceneColor` | `sampler2D` | Completed world color, after vanilla world post effects |
| `SceneDepth` | `sampler2D` | Raw world depth, before the HUD depth clear |
| `LumenFrame` | `std140` uniform block | 16 bytes, layout below |

```glsl
layout(set = 0, binding = 0) uniform sampler2D SceneColor;
layout(set = 0, binding = 1) uniform sampler2D SceneDepth;
layout(std140, set = 0, binding = 2) uniform LumenFrame {
    vec2 resolution;       // framebuffer width and height in pixels
    float elapsedSeconds; // elapsed real time since pack renderer creation
    float reserved;       // zero; reserved for future use
};
```

Resources may be unused, but additional samplers/uniform blocks are unsupported.
All shader inputs/outputs between stages must have matching names as well as
compatible types, because the game's compiler links them by name.

The vertex shader generates three vertices using `gl_VertexIndex`. No vertex
buffers are bound. The fragment shader writes a single RGBA8 color output at
location 0. Depth testing, depth writing, culling and blending are disabled for
the final pass.

For unfiltered framebuffer input use:

```glsl
ivec2 pixel = clamp(ivec2(gl_FragCoord.xy), ivec2(0), ivec2(resolution) - 1);
vec4 scene = texelFetch(SceneColor, pixel, 0);
float depth = texelFetch(SceneDepth, pixel, 0).r;
```

This avoids importing OpenGL framebuffer orientation assumptions. Depth is raw
reverse-Z data: zero is far/sky, with larger values nearer the camera. It is not
linear distance; camera matrices/near-plane uniforms are not provided yet.

The pass samples the main framebuffer and renders into a separate image. Its
result is copied back to the main color image. Original depth remains available
to the game, and subsequent HUD/menu rendering is unaffected by the pack.

## Lifetime and reload

Packs are read into memory and their files/archives are closed before GPU work.
Resolution changes recreate the output texture. `/lumen reload` re-reads sources
and creates uniquely identified pipelines, retiring only Lumen's old pipelines
through Minecraft's deferred GPU destruction. A game resource reload triggers recompilation of Lumen's pipeline
using its own sources on the next world frame.

Invalid GLSL or rendering failures disable Lumen's pass and log the error. Use
`/lumen status` to see the problem, fix the pack and `/lumen reload` to retry.
