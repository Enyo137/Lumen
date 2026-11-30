# Original Iris pack compatibility

> **Note:** the `run*Smoke` Gradle tasks and the `client/dev` smoke-test classes were removed in commit e481b02. The smoke commands on this page are a record of past validation runs; they no longer exist in `build.gradle`. Check out a commit before e481b02 to run them.

Lumen now detects an original `shaders/` pack in a folder or ZIP when `lumen.json`
is absent. A ZIP may contain one enclosing pack folder. Pack files are read into
memory and never rewritten. Malformed native manifests are still reported as
native manifest errors.

This is an incremental compatibility implementation. Original Solas programs now
run through the live Vulkan geometry, shadow and post-processing adapters. This
does not certify visual parity with Iris or support for every optional profile.

The expanded folder audit covers all 36 original archives in the supplied shaderpacks
directory, using their default settings in the Overworld, Nether and End. It
checks translated SPIR-V and native pass sources without changing archive bytes.
The separate live matrix checks activation, world submissions and GPU image
readback. SDR presentation uses normalized RGBA8, matching framebuffer clamping;
readback does not establish finite intermediate floating-point buffers or visual
parity. Screenshots still need visual comparison before claiming full parity.

### Earlier verification (ten-pack inventory)

An earlier Vulkan/Sodium run passed all 30 archive/dimension combinations:
BadApple 5.0, Bliss 2.1.2, Body Camera 1.6.1, Complementary Reimagined and
Unbound 5.9.3, Insanity 1.650, Lumina Event Horizon 1.3.9, Photon 1.3b,
Solas 3.7b and Spooklementary 2.0.4. Archive SHA-256 hashes were unchanged.
The retained full report is `.work/pack-runtime-matrix-full.txt`; the log is
`.work/pack-runtime-matrix10.log`. These are default-setting activation and
finite-image checks, not pixel-parity certification. Screenshot review still
shows optical differences in water, clouds and lighting, including Photon and
Spooklementary.
Photon's initial cloud checkerboard clears in the extended 40-tick settling
capture; its water optics still differ visibly. Short startup captures should
not be used alone to classify temporal accumulation as a rendering failure.
That earlier `test build` passed 166 tests with no failures, including its
folder source audit; access-widener validation also passed. The Vulkan fixture
and extended Photon run passed separately. Logs are `.work/pack-final-build.log`,
`.work/fullscreen-coordinates-gpu-check.log` and `.work/photon-temporal-matrix.log`.

### Expanded inventory verification

The current 36-pack inventory requires 108 archive/dimension checks. The earlier
ten-pack results above do not establish support for the expanded inventory.
Current reports are `.work/pack-compatibility-audit.txt` (source compilation) and
`.work/pack-runtime-matrix.txt` (live GPU checks). Interrupted runs are retained
as `.work/pack-source-audit-v12-partial.txt` and
`.work/pack-runtime-matrix-v3-partial.txt`; neither is a completed certification.

The completed `test build` passed 213 tests with no failures, including
all 108 original-archive source checks (`.work/continued-full-build-v12.log`).
An additional ordinary vertex/fragment interface audit passed 1,801 distinct
program pairs across those 108 pack/dimension configurations
(`.work/continued-ordinary-interface-audit.txt`).
Normal-altitude GPU checks now cover all 108 unique archive/dimension pairs.
The interrupted first segment and completed continuation are retained as
`.work/continued-visual-matrix-v2-partial.txt` and
`.work/continued-visual-matrix-v3-full.txt`. Their deduplicated report, including
the later depth rechecks, is `.work/continued-original-pack-matrix-final.txt`.
These checks exercise the live pipeline and final-image readback; they do not
certify appearance, intermediate floating-point buffers or every pack option.

Lumen no longer installs bundled tester packs during startup. Test instances
use isolated options with master volume zero and `lumen.backgroundTest=true`;
the window mixin suppresses the GLFW show operation before the window can appear.

The expanded adapter supports 32 logical color targets, up to eight attachments
per draw, separate opaque/translucent attachment groups, typed integer outputs,
relative storage images and buffers, initialized storage buffers, and mutable
image views that preserve integer/float bit representations. Compute compilation
uses heap buffers for large sources. Properties and options are preprocessed
across dimension folders, and common subgroup and trinary operations are mapped
to Vulkan-compatible GLSL. These changes improve shared engine behavior rather
than modifying individual shader archives.

Dimension folders select complete program sets, rather than filling missing
programs from the root. This follows [Iris's dimension loading implementation](https://github.com/IrisShaders/Iris/blob/26.1/common/src/main/java/net/irisshaders/iris/shaderpack/ShaderPack.java).
Dimensions without overrides use the wildcard base (normally `world0` when
present). Relative and absolute includes still resolve within the original pack.
Default color attachment formats follow Iris's RGBA8 defaults, including its
RGBA32F upgrade when `gdepth` requires precision in the second color target.

Recent compatibility additions include stage-specific geometry attachments,
modern named fragment outputs, implicit Iris line inputs, separate shadow caster
programs, setup/begin passes, vector custom uniforms, and raw 1D/2D/3D textures.
Shader storage images retain their authored dimensions and integer formats.
Modern tangent/material attribute declarations use the same native mesh decoder
as their older `attribute` declarations. Renderer flags that collide with authored
identifiers are isolated after native vertex decoding. Alpha-test `false` follows
Iris's disabled-test behavior.

Fullscreen legacy texture aliases bind color target zero, matching Iris's default
fullscreen texture unit. Default clears use the current fog color for target zero,
white for target one, and zero for the remaining targets unless the pack authors
an override. Legacy `gcolor`, `gdepth`, `gnormal`, `composite` and `gaux` buffer
directives map to the corresponding `colortex` targets, including persistent
exposure buffers. Modern named fragment outputs retain authored alpha handling;
their lighting or data channels do not receive the legacy output-alpha discard.

Current screenshot review confirms the MakeUp exposure and I Like Vanilla
fullscreen texture fixes. RenderPearl's missing opaque geometry was traced to
deferred passes sampling depth before the world snapshot existed. Opaque depth
is now captured for original depth inputs even without an explicit `depthtex1`
request. The GPU regression fixture checks both `depthtex0` and `depthtex2` at
that stage (`.work/continued-deferred-depth-gpu-fixture.log`); RenderPearl and
春 passed a six-combination recheck (`.work/continued-deferred-depth-pack-recheck.txt`).
Geometry stages initialize omitted fragment inputs at every vertex emission.
Terrain `at_midBlock.w` carries the stamped source block's actual emission level,
verified with stone, glowstone, torch and missing-state GPU samples.

Authored world fragment depth writes convert back to native reversed depth;
conservative greater/less qualifiers reverse with that conversion. Shadow depth
and declarations without writes retain their existing behavior. An isolated Iris
reference task captures the same scene with OpenGL for targeted visual review:
`runPackReferenceSmoke`, report `.work/pack-iris-reference-matrix.txt`, screenshots
`run-pack-reference-smoke/screenshots`. The fragment-depth fix corrected
Pegasus's object occlusion. Water color still differs from Iris. Ordinary geometry
programs now use the same interface linker as extended graphics stages, preserving
the full location width of material interface blocks and keeping entity overlays
outside them. This restored Reverie's pig and chest material colors; its dark
lighting and cloud/reflection placement still require investigation. Both differences
also reproduce with Minecraft's standard renderer, without Sodium
(`.work/continued-standard-renderer-recheck.log`). Successful compilation or
readback must not be presented as visual parity.

Storage image-view caching uses weak identity keys. This avoids repeatedly hashing
every program and uniform during draw preparation while keeping expired packs
collectible.

When a pack has no `lib/common.glsl`, property preprocessing also uses the selected
dimension's expanded shader settings. Derived program conditions now resolve from
the same definitions as the shaders, while retaining options declared in other
programs. The inventory comparison changed conditions in Reverie, E-LITE and
AstraLex (`.work/continued-derived-condition-differences.txt`). This enables
Reverie's indirect lighting pass instead of reading its uninitialized buffers.

Original fullscreen passes draw four indexed vertices with position/UV corners
`(0,0), (1,0), (1,1), (0,1)`, preserving vertex IDs 0 through 3. This matches
[Iris's fullscreen quad](https://raw.githubusercontent.com/IrisShaders/Iris/26.1/common/src/main/java/net/irisshaders/iris/pathways/FullScreenQuadRenderer.java)
and preserves authored clip-space scaling: shrinking an oversized triangle would
otherwise write outside the intended rectangle. Native fullscreen passes retain
their triangle geometry.

Missing fragment varyings receive the typed zero initialization used by Iris's
compatibility transformer. Modern scalar, vec2 and vec3 fragment outputs retain
their authored types and are copied into the native color attachments. Dimensions
without a shadow program bind cleared depth and color fallback textures, including
comparison samplers. Original text programs can use biased font sampling for both
grayscale and color glyphs.
Fullscreen vertices use Iris's 0..1 position convention and orthographic
compatibility projection, so explicit `gl_Vertex.xy * 2 - 1` and `ftransform()`
produce the same coverage and texture coordinates. The GPU fixture checks those
coordinates against fragment positions across every pixel at two widths.

Validation commands are `gradlew.bat test`, `gradlew.bat runVulkanSmoke`, and
`gradlew.bat runPackMatrixSmoke -PmatrixSodium`. The last command uses an isolated
test profile and the supplied Sodium jar. Reports are written to
`.work/pack-compatibility-audit.txt` and `.work/pack-runtime-matrix.txt`.
For temporal diagnostics, `-PmatrixSettleTicks=40` extends the settling period.
`-PmatrixDirectory=<folder>` restricts that diagnostic to archives copied into
a separate folder; omit it for the complete installed-archive check.

## Implemented and tested

- Original fullscreen vertex/fragment programs, GLSL 130 compatibility syntax,
  `ftransform`, legacy varyings, texture functions, and fragment outputs.
- Absolute and relative includes, conditional preprocessing, active DRAWBUFFERS,
  native floating-point render targets and multipass feedback.
- Scalar `uniform.float/int/bool` and `variable.*` expressions, dependencies,
  lazy conditions, cycle checking and per-expression smoothing. Values are evaluated
  once per frame and uploaded to a shared Vulkan uniform buffer. Smoothing uses
  the same one-tenth fade half-life as the supplied Iris expression implementation.
- Buffer format directives (including directives in block comments), persistent
  buffers via `colortexNClear=false`, mipmap allocation/generation, pass flip
  overrides, option-based root program enable conditions, PNG sampler overrides
  and noise textures for the supported fullscreen path.
- Native camera/world/frame uniforms for supported fullscreen programs, including
  OpenGL projection/depth conversion. Unsupported uniform names/resources produce
  an explicit error; they do not receive invented defaults.
- Original shader option declarations, constant options, inherited profiles,
  discrete choices, `screen.*` hierarchies, column counts and English labels.
- Iris-style transparent selection/settings panels, scrolling, a shader toggle,
  submenu navigation, and Apply/Cancel/Done. Settings can be inspected before the
  selected pack is loaded. Failed pack compilation preserves the active renderer
  and saved pack selection.
- A bounded metadata cache invalidated by file changes and explicit reload.
- Dimension-specific program selection (`world0`, `world-1`, `world1`), with
  root-program fallback, correct relative/absolute includes and separate cache
  entries. Dimension-qualified enable conditions and conditional properties use
  the selected options and dimension.
- Original compute programs with explicit `workGroups`, storage images and their
  sampler aliases. Image clear/persistence flags and conditional voxel sizes are
  retained. Prepare runs before world draws, deferred runs once after opaque
  capture, and shadow-composite passes have the shadow stage.
- Separate original shadow view/projection matrices, native night-vision and
  darkness intensities, cloud height and End-flash position/intensity. Original
  center-depth smoothing operates on converted depth rather than world distance.
- Native mesh storage-buffer reads derive quad normals, UV midpoints, centers
  and tangent handedness. A Vulkan readback fixture checks sliced vertex buffers.
  The original vertex wrapper retains waving and shadow distortion and converts
  the resulting clip depth for world or shadow draws. Original blockstate/item/
  entity mapping files are parsed against installed registries.
- A section-based GPU blockstate classifier covers loaded render-distance terrain
  independently of the lighting volume. Uniform sections use one ID; mixed sections
  pack two IDs per word and upload changed sections. The world compute test reads
  stone, glowstone and state-qualified water IDs through the actual GPU lookup,
  including a section three chunks away, fractional camera coordinates and a dirty update.
- Entity, block-entity and hand submission scopes retain mapped IDs through feature
  grouping, including separate held-item scopes. Live legacy pipeline selection
  consumes these IDs and caches pipelines per stage and material.
- The entity vertex adapter preserves pose transforms and authored normals. The
  fragment adapter maps original DRAWBUFFERS to native attachments and presentation
  color. Unused shared attachments are declared for native reflection; pipelines
  disable their writes. These adapters are installed in the live factories.
- Scene terrain uses the live native/Sodium view while retaining original vertex
  deformation and jitter. Original clip outputs are converted to Vulkan; fragment
  depth is exposed in the OpenGL convention. Shadow vertices retain their original clip
  convention for custom distortion. Render-stage constants match Iris phase IDs.
- Geometry resource planning retains geometry-only buffers, original sampler
  aliases, stage-specific PNG overrides and shadow sampler routing. Plans remain
  available for inspection while unsupported packs are blocked from activation.

The Vulkan smoke test renders an unchanged GLSL 130 pack, reads every pixel back,
checks multipass feedback and OpenGL depth conversion, and repeats at two sizes
and after reload. It also checks runtime scalar custom uniforms and a disabled
buffer flip, prepare/deferred image writes and native quad attributes. The in-game UI test opens the original Solas menu and Water
submenu alongside installed Iris and Sodium.

## Standard macros and extensions

Iris's environment macros are detected at load time instead of being fixed:
`MC_VERSION` comes from the running game (26.3 is `260300`), the OS macro from the
platform (`MC_OS_MAC_VK` on macOS, as Iris uses on Vulkan), and `MC_GL_VENDOR_*` /
`MC_GL_RENDERER_*` from the Vulkan device. The renderer is matched on the device name;
Iris matches Vulkan's driver string, which begins with a version number and never
matches. `MC_GL_VERSION` stays 460 and `MC_GLSL_VERSION` is 450.

Iris feature flags follow Iris's `ShaderPack`: each flag in `iris.features.optional`
that Lumen implements becomes `#define IRIS_FEATURE_<flag>` ahead of every program, and a
flag in `iris.features.required` that Lumen does not implement blocks activation with the
flag named. Implemented: `SSBO`, `CUSTOM_IMAGES`, `COMPUTE_SHADERS`, `ENTITY_TRANSLUCENT`,
`BLOCK_EMISSION_ATTRIBUTE`, `PER_BUFFER_BLENDING`, `SEPARATE_HARDWARE_SAMPLERS`,
`HIGHER_SHADOWCOLOR`, and `TESSELATION_SHADERS` (either spelling) when the GPU has
tessellation. Not implemented, so packs keep their fallbacks: `FADE_VARIABLE` (chunk-fade
attribute), `REVERSED_CULLING`, `CAN_DISABLE_WEATHER`. Before this, no feature macro was
defined, so Complementary, Bliss, Bloop, BSL, Photon, Solas, Mellow and others ran their
no-custom-images / no-emission-attribute paths. `IRIS_TAG_SUPPORT` is 2 (`%tag` and
`%tag:prop=value` in block.properties; `%tag` in item and entity.properties) and
`IRIS_HAS_TRANSLUCENCY_SORTING` is defined (Sodium and vanilla sort translucent terrain;
Complementary otherwise drops fancy glass). `IRIS_HAS_CONNECTED_TEXTURES` is defined when
Continuity is installed, exactly as Iris does; packs then skip their own connected-glass
imitation (`-Dlumen.connectedTexturesMacros=true` selects those branches offline; the four
installed packs that use it compile). `IRIS_INLINE_GLINT` is deliberately undefined on 26.2:
it belongs to Minecraft 26.3's inline glint pipelines (`ITEM_CUTOUT_GLINT`,
`ENTITY_SOLID_GLINT` and others) and Iris defines it only on its 26.3 branch. 26.2 draws glint
only as the separate `GLINT` pass, so packs use `gbuffers_armor_glint`; defining the macro here
would add glint inside the item program on top of that pass. The 26.3 line needs Iris's
`GlintTransformer` contract instead: `mc_hasGlint()`, and `mc_sampleGlint()` returning
`glintAlpha * texture(glintTexture, iris_glintCoord).rgb`, with the coordinate from the texture
matrix applied to UV0, or UV3 for the special glint pipelines.

Iris uniforms added from an installed-pack scan of uniforms that were silently zero:
`playerLookVector`, `playerBodyVector`, `cloudTime` (vanilla's cloud scroll in blocks,
`(gameTime mod 102400 + partialTick) * 0.03`), `biome`, `biome_category`,
`biome_precipitation`, `temperature`, `rainfall` (previously custom-expression inputs only),
`fogMode` (GL_LINEAR) and core-profile `normalMatrix`. The first three and `fogMode` are also
custom-expression inputs. Names the scan found that Iris itself leaves unset (Voxy's `vx*`
matrices without Voxy, pack-private names) keep OpenGL's zero initialization.

The folder audit skips `dh_*` programs: they compile only while DH renders, through the DH
adapter that supplies `dhMaterialId` and the DH macros, and `DistantHorizonsProgramsTest`
covers them there. Compiling them raw reported hundreds of false failures.

`MC_GL_<extension>` macros are defined only for extensions the device can execute:
GLSL 4.50 core extensions always, float16/int8/int16/int64, 8/16-bit storage, int64
atomics, typeless image loads, scalar layouts and subgroup operations when the GPU
supports them (all of these device features are enabled when available). Iris defines
every extension glslang knows, which lets packs select paths the GPU cannot run.
Matching `#extension` directives in active preprocessor branches are kept (as
`enable`) and moved after `#version`; unknown, `disable` and `warn` directives are
dropped, as all of them were before.

## Original Solas V3.7b

The supplied source is used directly for compiler tests. Includes and default
conditional branches are translated and compiled to SPIR-V. The current local
validation compiles 133 original stage files across the Overworld, Nether and End. A successful compiler
test verifies syntax and shader-stage compilation; it does not verify the native
vertex streams, descriptor bindings, draw order or appearance.

Live original-program integration now includes:

1. Original geometry vertex programs connected to Minecraft/Sodium vertex streams,
   using the implemented GPU blockstate classifier and per-draw entity/hand scopes. The native
   mesh decoder and original vertex/fragment wrappers are installed in the live factories.
2. Its custom shadow renderer integration, including dimension program selection,
   voxel image bindings, original sampler routing and MRT draw-buffer/blending behavior.
3. Scalar and vector custom expressions and additional environment input names.
   Built-in matrix components can be used in expressions. Authored `mat2`, `mat3`
   and `mat4` custom uniforms and variables use the same per-frame expression
   evaluator, with column-major std140 uploads.
4. Buffer/pass rules: custom clear colors, viewport scaling and original
   geometry/deferred resource feedback. Conditional storage definitions, deferred
   stage timing and dimension program selection are implemented.
5. An isolated original-Solas world test, including GPU terrain-depth checks,
   day/night screenshots and reload. Visual parity, water, temporal effects, PBR
   and flood-light quality still require further validation.

A pack requesting an unsupported expression, storage declaration or uniform receives
an activation diagnostic. Original Solas can now activate through the live factories;
activation alone does not establish visual parity. Native packs retain their existing path.

Native geometry, shadow and distant vertex hooks now receive the existing storage
descriptor set. Vertex-stage storage atomics are enabled when supported by the GPU.
The advanced shadow fixture writes an image from terrain/entity/block-entity
caster vertices and consumes it from shadow compute. Original `voxel_img` image
declarations and aliases now use that storage binding path. This does not yet
prove Solas voxel lighting quality in a world. Its original caster factory and material
classifier are now connected; voxel seeding and flood-light appearance need visual validation.

## Geometry, tessellation and matrix uniforms

Original program discovery includes `.gsh`, `.tcs` and `.tes`, alongside `.vsh`,
`.fsh` and `.csh`, in root and dimension folders. Options, includes and enable
conditions apply to every stage. Tessellation requires both control and evaluation
programs; incomplete chains are reported as activation blockers.

The Vulkan adapters connect extra stages to fullscreen, terrain, entity, hand and
shadow pipelines. Extra stages share the native uniform/sampler descriptor layout
and the pack's storage-image set. Geometry and tessellation features are enabled
only when the physical device supports them, and an unsupported GPU receives a
compilation diagnostic. Native triangle draws become three-control-point patches;
line and point draws use two and one control points respectively. Arbitrary
four-control-point input patches and adjacency mesh generation are not implemented.
The tessellation domain uses OpenGL's lower-left origin to preserve authored winding.

Interstage linking accounts for matrix columns, authored arrays, interface blocks
with different instance names, and tessellation per-patch/per-vertex inputs.
Engine-owned entity overlay and boat coverage inputs are forwarded through the
stage chain. World/shadow clip-depth conversion runs in the last position-producing
stage; geometry emission restores the authored position after each converted emit.

Custom `uniform.mat2`, `uniform.mat3`, `uniform.mat4` and corresponding `variable.*`
definitions accept diagonal scalar constructors, explicit column-major scalar
elements, vector columns, and copies of named custom or built-in matrices. Matrix
constructor copies can select or extend a matrix's upper-left portion, following
GLSL identity-fill rules. Scalar component references use `name.column.row`.
Each std140 matrix column occupies 16 bytes, including mat2/mat3 padding. General
matrix arithmetic and non-square custom matrices are outside this expression subset.

`runVulkanSmoke` includes exact image readbacks for geometry-only, tessellation-only
and five-stage fullscreen programs, matrices and textures referenced only by extra
stages, resize, pipeline-cache clearing, reload and shader toggling. An additional
native entity-mesh fixture covers engine overlay forwarding and final-stage depth.
These controlled tests do not certify compatibility with every Iris/OptiFine pack;
original buffer objects and other unsupported pack inputs still produce diagnostics.

## Terrain stability and idle work

The bundled Engine example disables temporal jitter because its post pass does
not resolve temporal samples. The jitter ABI remains available to packs with an
actual temporal resolve and is still tested in the Engine GPU fixture.

Distant meshes use a 4096-block snapped origin and subtract the camera's local
position on the GPU. Identical meshes are not uploaded again on each frame.
Observed terrain updates retain an eight-chunk budget and follow the configured
render distance, up to 128 chunks, with a 65,536-chunk retention budget. Fluid surfaces use their
actual height and fluid block state, so kelp and waterlogged plants do not become
solid heightfield caps. Demonstration water waves fade from 32 to 96 blocks.
Their world phase is reduced before adding local coordinates, preserving vertex
fractions at large world coordinates instead of recombining high/low positions.

With shaders Off, feature grouping and entity-stage scopes are bypassed and world
cache dirty tracking stops. Active terrain/entity/shadow pipeline compilation is
reused until Minecraft clears its native pipeline cache. These remove identified
sources of work; the reported 500-to-100 FPS regression is not yet measured in
the user's running profile.

## Validation commands

`gradlew test` runs native and compatibility tests. Tests using the local original
Solas folder skip when it is absent; generic compatibility fixtures are always
run. `gradlew runVulkanSmoke` checks actual Vulkan output and requires both native
and legacy GPU success markers. `gradlew runGuiSmoke` checks the menu. It optionally
copies the original pack into the isolated test directory from
`-PsolasSource=<folder>` or the user's Downloads folder; the source is untouched.

`gradlew runSolasSmoke` runs the unchanged original pack in an isolated Vulkan
world, checks substantial opaque terrain depth and finite/nonblank final color,
and saves day, night and shaders-Off screenshots. It also verifies reload and
live terrain/entity/hand pipeline creation, a half-block camera movement, mob
death, and an Overworld/Nether/End dimension round trip. It checks conversion of
native reversed depth to the original pack's depth convention on the GPU.

`gradlew runSolasReference` runs the same scene with Iris and OpenGL in a separate
directory. Its screenshots provide a visual reference; passing either task does
not establish image parity or cover all optional pack features.

Original block classification uses a world-aligned section ring and incremental
uploads. Dense storage grows when needed within the GPU's maximum image size;
uniform sections avoid dense allocation. Waterlogged blocks retain separate
block and fluid material IDs. Fluid atlas UVs identify water and lava surfaces,
which receive authored fluid normals and tangents. Native material world-data
dimensions may be configured up to 512 per axis, subject to the existing total
volume limit of 1,048,576 blocks. Large voxel storage images still require
substantial GPU memory and compute time. These limits are deliberately finite.

Terrain meshes now carry their source blockstate into the original geometry and
shadow programs. This prevents a neighbouring plant's material ID from applying
wind displacement to hay, buttons or other rigid geometry. Sodium's compressed
position words carry the state in unused bits; vanilla uses the unused high light
bytes, which Vulkan shaders mask before evaluating light. Vertex positions, UVs
and all eight bits of each light value are preserved. The state is resolved through
a pack-specific GPU table, so pack changes do not require rebaking IDs. Unstamped
geometry and registry states outside the 16-bit stamp range retain the spatial
lookup fallback; fluids keep their separate classification path.

Dimension option values normalize equivalent numeric choices (such as `1.50`
and `1.5`), preventing an original Solas dimension transition from disabling the
pack. Common particle, item and glint programs are warmed during pack startup.
This avoids their first-use compilation at mob death; frame-time performance in
the user's larger world remains unmeasured.

Original entity, block-entity and held-item IDs now use immutable per-draw uniforms,
so changing materials reuses the same geometry and shadow pipelines. Common world
layouts are compiled during startup, excluding GUI fonts and irrelevant hand
layouts. The Solas world test changes five held items and introduces three new mob
types, asserting that neither action adds a geometry or shadow pipeline.

Original sky programs cover native sky discs, sunrise/sunset, stars, sun, moon and
End sky passes. Native color modulation is retained. Original shadow cameras use
Iris's rotations, signed orthographic near plane and interval translation; custom
programs retain their authored distortion. Runtime depth readback confirms caster
meshes write finite shadow depths, but does not prove the final lighting matches Iris.
Grayscale fonts use red-channel coverage, conditional text layouts avoid absent
light attributes, and omitted alpha-test settings receive original program defaults.
The world test includes a four-line sign during movement.

Startup preparation now drains its queued batches before presenting the first
original-pack world frame. The last displayed frame remains frozen during loading,
instead of presenting unshaded gameplay. Bounded upload batches are submitted while
loading; temporal inputs and before-world compute advance once for that frame.
Original geometry, shadow and material inputs must be ready before original-pack
rendering starts. Common programs and mapped draw-ID buffers are prepared ahead of
use, and identical shader code shares compiled modules across draw-state variants.
Material streaming visits at most 256 sections and classifies at most eight dense
sections per frame, batching image transfers. Camera and temporal-history resets
retain world material pages. Material pages and native dynamic-uniform storage have
startup reserves; mesh descriptors reuse backing buffers across draw slices.
Image-copy metadata uses a bounded native heap allocation of 256 records, rather
than placing every dirty row on LWJGL's thread-local stack. The material GPU proof
uploads 4,160 separate regions and reads pixels across batch boundaries and at the
end, covering the large dirty-row case that caused `Out of stack space`.

PBR companion textures are queued outside draw calls, and companion atlas images
are allocated only when companion assets exist. Newly requested textures use fallback
inputs until preparation finishes. Individual shader compilation or large texture
preparation can still exceed a frame budget; these changes do not establish zero
stutter or measured frame-time improvements in a larger world.
Queued PBR requests retain their original view and skip lazy, released or replaced
views without invoking the throwing `getTextureView()` accessor. A later draw-time
request can prepare the replacement. The Solas regression registers an uninitialized
texture and releases an initialized view between enqueue and processing.

Identical geometry/shadow variants reuse adapted shader source as well as reflected
interfaces and compiled native modules. Source caches belong to the renderer's
generation, so reloads do not reuse obsolete resources. Closing pack and option
menus applies staged changes, including Escape; invalid options keep the menu open.
Applying unchanged options or selecting the existing cached pack preserves the live
renderer instead of triggering another full shader load.
Changed options reuse the already validated pack for activation, avoiding a second
parse of every original shader immediately after saving the settings. Adapted vertex
source is replaced when its underlying Minecraft resource source changes.

Stamped kelp in an exposed water block clamps its top vertices below the source-water
surface in both geometry and shadow adapters. The GPU material proof checks the
kelp flag; the Solas water fixture includes exposed kelp. The world regression also
covers rapid camera turns without additional geometry or shadow pipeline creation.

The matched Iris screenshots still show lighting, shadow and optical differences. These are a
known visual-compatibility gap despite passing pipeline, terrain-depth and color
checks. The live mesh ABI uses cached regular descriptors at set 2, preserving
Minecraft's push descriptors at set 0; closed-buffer bindings retire after GPU use.

Loading now shares expanded includes within each option selection and caches translated
programs under `cache/lumen/translated-v1`. Translation keys include the fully expanded,
option-selected source and shader stage. GLSL changes invalidate those entries automatically;
changes to the translator itself require a cache-version bump.

Native graphics modules and terrain-interface reflection share a persistent SPIR-V cache
under `cache/lumen/spirv-mc26.3-v1`. Cached bytes are copied into a new module before native
rebinding; storage reflection and explicit fragment output locations are restored on hits.
Changed source/defines/stage cause misses. Both caches validate checksums, use atomic writes,
fall back to normal compilation on damaged/unwritable entries, and prune old data. Generated
image aliases and extended vertex attributes have deterministic order across JVM launches.
The first encounter with an uncached variant still needs shader and driver compilation.

Original 3D texel fetches now check actual texture dimensions and mip levels, including
fetches inside sampler-parameter functions. Out-of-volume reads return zero. Solas's
flood-fill neighbor clamps previously allowed reads outside the volume's shorter Y axis;
undefined values could contaminate persistent lighting. The GPU fixture checks valid
volume reads and zero results for negative coordinates and the first invalid Y coordinate.
The cold-join smoke mode selects Solas before creating the world, checks the first prepared
GPU image, and then exercises all three dimensions. This is a controlled fixture, not a
reproduction or certification of the user's multiplayer scene.

October 6 loading verification: 170 tests passed, all 60 installed pack/dimension source
checks passed, the GPU bounds/storage/MRT fixture passed, and Solas passed cold join plus
all three dimensions with Sodium. A fresh JVM reused 404 Overworld shader modules with
zero compilation misses during preparation. Its measured preparation phase took 6,041 ms,
versus 33,669 ms for the uncached final adapter; Nether/End preparation took 4,778/4,573 ms.
These are preparation-phase timings, not total Minecraft launch times. In isolated source
loading probes, Solas went from 9.724 s uncached to 2.619 s with the translation cache;
Complementary Unbound went from 13.392 s to 3.435 s. Reports are in
`.work/loading-full-suite-summary.json`, `.work/loading-final-gpu-build.log`,
`.work/solas-loading-restart.log`, and `.work/load-persistent-serial.log`.

Terrain animation classification now requires the quad's source-blockstate stamp.
Unstamped solid meshes use the unmapped material ID (-1); a guessed quad centroid
can no longer borrow an adjacent plant's ID. This applies to terrain and shadow
adapters. Sodium stamps the renderer's source blockstate at quad submission,
with the scope restored even if encoding fails. Fluid faces retain their separate
sprite/fluid classification.
The registry regression checks the authored IDs for both halves of lilacs,
sunflowers, rose bushes, peonies, tall grass and large ferns, and checks every
state of logs, walls, hay bales, buttons and grass blocks against plant IDs.
The GPU fixture also invokes the injected Sodium encoder and runs Solas's
unchanged wind function over 24 times: plant roots stay fixed, shared half seams
match, and the tested solid blockstates have no wind displacement. These controlled
checks do not establish visual parity in every multiplayer scene.

Quad attribute reads now use the actual draw's first/base vertex as their origin.
Minecraft's staged buffer mixes vertex formats and aligns each draw to one vertex,
not four vertices. Rounding an absolute vertex index down to a multiple of four
could read the previous draw for entity UV midpoints, tangents and centers; camera
movement changes the staging order. Indexed and direct draw hooks supply the
origin alongside the buffer slice offset. Sodium's end-allocated shared arenas
do not guarantee four-vertex alignment: arena capacity is buffer bytes divided by
vertex stride. Its vertex pulling now uses Vulkan's per-command base vertex,
including direct multi-draw and indirect batches, without splitting the batches.
Minecraft already requires and enables the shader draw parameters feature.
GPU regressions render both triangles at base vertex 7 through both batch paths;
the old absolute lookup fails while the corrected material IDs, normals and UV
midpoints match throughout the quad. The entity regression compares the old and corrected
lookup on an indexed ENTITY-format mesh at base vertex 5 with unrelated preceding
vertices; the old UV midpoint/center are 0.25 instead of the required 0.5/1.0.

Original water programs also receive an engine-owned boat exclusion mask. It uses
the submitted boat pose and current camera projection/view, including interpolation,
turning and rocking. Only atlas water sprites are excluded inside the native
water-patch footprint; glass, lava and portal surfaces keep their authored behavior.
Submerged boats retain underwater rendering. Pose storage grows with the submitted
boat count up to the device image limits. The development boat fixture disables
Minecraft's native patch at submission and compares the flooded control with the
engine mask, then rows and turns while checking Solas's water-mask buffer. No
shaderpack source edits are required.

