# Minecraft 26.3 port notes

> **Note:** the `run*Smoke` Gradle tasks and the `client/dev` smoke-test classes were removed in commit e481b02. The smoke commands on this page are a record of past validation runs; they no longer exist in `build.gradle`. Check out a commit before e481b02 to run them.

The `26.3` branch targets Minecraft 26.3, whose Vulkan backend moved from
`com.mojang.blaze3d.vulkan` into the renderpearl API (`com.mojang.renderpearl`).
`master` stays on 26.2. Dependencies: Fabric API 0.161.0+26.3, optional
Sodium 0.9.2+mc26.3 and Distant Horizons 3.3.3 (26.3 build).

## What changed in Minecraft, and how Lumen handles it

**Shared world pass.** 26.3 draws terrain, entities, block entities, particles
and translucent geometry into one render pass. Lumen programs write different
G-buffer attachments per category, so `WorldRenderPass` stands in for world passes
that target the main color buffer while a Lumen frame is active. It classifies each
bound pipeline (terrain, geometry stage, special stage or vanilla), and when the
category changes it closes the inner pass and opens that category's Lumen pass.
Targets are loaded rather than cleared, and bound uniforms, vertex/index buffers
and scissor are replayed. Iris's 26.3 Vulkan backend switches attachments the
same way. Between inner passes nothing is open, so mid-frame work such as opaque
capture can call `WorldRenderPass.suspend()`.

**No buffer writes inside a pass.** Uniform uploads (`FrameUniforms.updatePass`,
shadow caster uniforms) run before the pass is created.

**Lumen builds its own Vulkan pipelines.** 26.3 removed the unlinked shader module
and the pipeline accessors Lumen used. `LumenPipelineBuilder` compiles GLSL
with Lumen's shaderc instance (`LumenShaderCompiler`), links stage interfaces by name,
reflects descriptors with SPIRV-Cross, and creates the `VkPipeline` (push descriptors
for set 0, storage set 1, mesh set 2). `NativePipelines` compiles on the shader pool
and shares identical native pipelines across logical ones. `RenderSystemPipelineMixin`
serves them through `RenderSystem.getCompiledPipeline`.

**Winding.** Minecraft's pipelines treat clockwise triangles as front facing
(its projection flips Y). Lumen's pipelines must match. Counter-clockwise
inverted `gl_FrontFacing`, flipping derived surface normals (voxel lookups
landed in the air block) and culling the wrong faces.

**Fused glint.** Enchantment glint is now a `GLINT` define on item and entity
pipelines instead of a separate draw (only patterned shields and trimmed armor still
use `pipeline/glint`). For packs with a `glint` stage, `GeometryRenderPassMixin`
replays each fused-glint draw with a glint program: glint UVs (`texCoordGlint`),
`GlintSampler` as `LumenGeometryTexture`, the glint blend and depth-equal testing.
The pack sees the same separate glint draw it saw on 26.2. Original (OptiFine-format)
packs do not get the replay yet, so their glinted items render without glint.

**Order-independent transparency.** 26.3 can draw translucency through an OIT path
that bypasses pack programs. While a pack is active, Lumen forces classic transparency
(`GameRendererMixin.useImprovedTransparency`).

**Hand and HUD.** Hand depth is cleared in `render3dHud`. Lumen captures the world
just before that clear, and the hand renderer is now `FirstPersonHandsAndItemsRenderer`.

**Sodium 0.9.2+mc26.3** draws into the pass it is given. Lumen's proxy and shadow
pass substitute its terrain programs, and `SodiumTerrainMixin` only prepares those
programs, keeps translucency replay and disables block-face culling for shadow casters.

## Validation

See the commit history on the `26.3` branch for the smoke suites run against each
change. The `run<Name>Smoke` tasks were removed in e481b02; check out an earlier commit to run them.
