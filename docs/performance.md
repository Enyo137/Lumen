# Rendering and dimension preparation

> **Note:** the `run*Smoke` Gradle tasks and the `client/dev` smoke-test classes were removed in commit e481b02. The smoke commands on this page are a record of past validation runs; they no longer exist in `build.gradle`. Check out a commit before e481b02 to run them.

For shaders-off, full-detail terrain work, see [terrain performance](terrain-performance.md):
worker allocation reductions, cached Sodium pass lists, bounded upload scheduling and conservative
GPU occlusion, with local measurements and disable switches.

The [2026-10-21 Iris performance audit](iris-performance-2026-10-21.md) records
all twenty comparison candidates, expression measurements, GPU checks and
unresolved validation/backend limitations. It does not claim a game FPS gain.

When Minecraft loses window focus (including Alt+Tab), Lumen caps rendering at
60 FPS to leave more CPU/GPU time for other applications. Lower user limits and
Minecraft's stricter minimized/AFK limits still apply. Returning focus restores
the normal frame limit automatically without changing the saved video setting.
World and shader resources stay loaded for a smooth return to the game.

Selecting a pack from the menu saves the selection without compiling it. Joining
a world or server opens a dedicated loading screen. Pack reads and translation run
on a worker; GPU compilation begins after two rendered loading-screen frames and
advances in batches with a 25 ms work budget per loading-screen tick (previously
4 ms, which left the render thread idle most of the time). Compute pipelines are
also prepared individually. The progress bar includes a percentage,
elapsed time and an approximate remaining time. Cancel or
Escape turns shaders off and continues the join. Multiplayer connection setup is
held until preparation finishes, before any network connection starts.

Selection, settings, command reloads and the toggle key use the same compilation
screen when already connected. World drawing is suspended behind its opaque
background, while game ticks and ordinary packet processing continue. During
loading, real server keep-alive and ping challenges are echoed on the network
thread without waiting for rendering or window-event polling. No synthetic
keep-alives are sent, and world packets retain Minecraft's normal processing.
Old dimension GPU resources are retired before replacements are allocated.

Preparing an original shader pack loads its Overworld, Nether and End variants
before joining. This includes translated pack data, fullscreen and known vanilla
terrain and geometry pipelines, static textures and currently loaded PBR companions.
Terrain pipeline templates are also prepared for the cached dimensions when the
terrain renderer supplies them. Shader binary and translation disk caches still
accelerate subsequent loads.

Dimension changes reuse the prepared renderer without reading the pack directory
again. Returning to a dimension also reuses its render targets, snapshots and shadow
resources. Temporal history, setup passes and world material data reset on entry;
departed world references are released while GPU resources remain available.
The renderer cache holds at most four dimensions. Reloading, changing options,
selecting another pack or turning shaders off closes the old cache.

Compiled shaders stay available for each cached dimension. Compatible writable
color targets, history images, depth snapshots and shadow attachments now share
backing GPU images within one pack selection. Each renderer retains its own views,
ping-pong indices, uniforms and resource bindings. Dimension entry resets temporal
and persistent shadow history, preventing an outgoing dimension's image from
appearing in the incoming one. Incompatible dimensions, formats, sizes and mip
counts get separate allocations. Independent renderers outside the dimension
cache also remain isolated. The final owner releases each shared allocation.

Static PNG/raw textures are shared by content and texture configuration. Matching
PBR companion maps and their animation state are prepared once per selection;
atlas replacement invalidates their shared preparation. Dimension-specific world
material/storage volumes remain separate. Logs report avoided duplicate target
bytes and reused texture/PBR counts; these are allocation estimates, not measurements
of total driver VRAM.

This trades additional preparation time and RAM/VRAM for less work at portals.
Window-dependent targets and shadow attachments are allocated during preparation;
resizing the window reallocates targets on the next frame.
New custom dimensions prepare on demand. Destination chunks, entities and their
material volumes cannot be prepared before Minecraft supplies them. Chunk loading,
world generation, driver work and new resource textures can still cause stalls.
No render distances, shader effects, shadow resolutions or texture quality are
reduced by these optimizations.

## Driver caches and equivalent pipelines

Lumen passes a persistent Vulkan pipeline cache to graphics and compute pipeline
creation, including its Sodium terrain variants. Driver cache snapshots live in
`cache/lumen/driver-mc26.3-v1`. The key includes GPU vendor/device, driver version
and Vulkan cache UUID. Files have a checksum and validated Vulkan header and are
bounded to 256 MiB. Missing, damaged, incompatible or unwritable caches fall back
to ordinary compilation. GPU snapshots are taken on the render thread; atomic
disk writes run on a worker. Preparation completion and device shutdown save the
cache. A first load or driver change still needs driver compilation.

Graphics pipelines with identical code, defines, vertex formats, binding layouts,
storage/mesh layouts, color/depth state and geometry/tessellation stages reuse one
native compiled object. Logical pipelines remain distinct, so the current
dimension supplies its own storage and mesh descriptors. Reference counting also
protects shared native pipelines during individual retirement and cache clearing.
The existing SPIR-V disk cache now covers compute shaders as well as graphics.

### Parallel compilation

Like Iris on Vulkan, GLSL is compiled ahead of the render thread on a worker pool
(half the cores, at most eight; each worker owns its shaderc compiler). Composite,
compute, geometry and shadow-caster programs submit their stages as soon as they
are known; geometry and shadow programs also translate their original-pack sources
on the pool, which was the largest render-thread cost for big packs. The render
thread then links finished modules, joining any compile still in flight; identical
sources compile once even while pending. Compute SPIR-V is now optimized for
performance with a per-thread compiler, matching Iris.

Solas V3.7b, three dimensions, same machine and driver cache: 27.9 s cold / 27.2 s
warm before, 9.5 s cold / 8.9 s warm after (418 of 448 new binaries compiled on
workers). Pack reading and translation (about 3.7 s) still run on one worker.
Sampler/image declaration extraction in the compatibility bridge uses one bounded
scan instead of rescanning large expanded sources.

### Validation of shared resources and driver caching

The full suite passed 191 tests using a fixed archive fixture containing Bliss
2.1.2, Complementary Reimagined/Unbound 5.9.3 and Solas 3.7b. Select this audit
fixture with `-PpackAuditDirectory=<directory>`; other unit tests still run normally.
The shader compatibility audit otherwise scans the local installed pack directory.
An initial wider audit encountered unsupported programs/functions in other locally
installed packs; those packs are outside this validation fixture.

The Vulkan smoke test checks shared target/history identity, separate ping-pong
state, isolation at different sizes and across independent domains, and survival
after one owner closes. It also requires native pipeline reuse and verifies GPU
output after retirement, resizing and clearing the device cache. PBR and loading
smokes passed, including animated/resource companions, resource reload, cancel,
and real network-thread keep-alive/ping replies.

On the RTX 3080 with Sodium 0.9.2, the actual Complementary archives passed all
six dimension GPU checks on cold and warm launches. Both packs avoided approximately
421 MiB of duplicate target allocation during three-dimension preparation, reused
four static textures and two PBR sets. The session reused 498 equivalent native
graphics pipelines. Solas passed its full world/dimension smoke, including LOW and
MEDIUM water, reload, movement, mob death and day/night; its preparation avoided
approximately 184 MiB of duplicate targets and reused two textures/two PBR sets.

| Three-dimension preparation | Cold Lumen driver cache | Populated driver cache |
| --- | ---: | ---: |
| Reimagined 5.9.3 | 58.8 s | 43.4 s |
| Unbound 5.9.3 | 51.4 s | 45.1 s |

These are local end-of-preparation log timings, not a controlled benchmark or an
FPS/total-VRAM measurement. SPIR-V/translation caches were already populated;
the cold launch also overlapped the CPU unit suite. Results depend on hardware,
driver, resolution, options and available cache data. The first 64 MiB driver-cache
limit was too small for both Complementary packs; the final limit is 256 MiB.
Their combined snapshot was 93,853,384 bytes, and a fresh Vulkan launch successfully
loaded its payload before passing all six GPU checks again. Representative
Overworld screenshots were inspected for active water/cloud rendering.

Steady rendering caches immutable input/feedback lookups, skips whole-graph
compilation checks within a valid device cache generation, avoids depth-sampler
regular expressions, and reuses environment and dirty-section upload buffers.
Option discovery scans shared include text once and avoids retaining a separate
fully expanded copy of every program solely to discover metadata.

`runSolasSmoke` checks GPU output through dimension changes and verifies renderer
identity on return visits. Logs report total dimension preloading time and the
renderer-switch time. Switch timings exclude Minecraft's loading and the first
destination frame; they are not end-to-end portal latency or FPS benchmarks.

`runShaderLoadingSmoke` checks deferred menu selection and unchanged options,
preparation before join, cancellation with no late renderer installation, the
multiplayer connection gate and a real singleplayer load. Individual driver
compilation calls cannot be interrupted; cancellation takes effect between batches.
The test also changes shaders inside a world, checks visible progress and cancel,
and sends keep-alive/ping challenges through the live local connection while the
client thread is blocked. Both replies must leave on the network thread. A single
driver call can still pause the animation; the ETA is an estimate, not a deadline.

Legacy depth inputs now use nearest sampling, while temporal color inputs retain
linear filtering. This prevents interpolated depth from creating false surfaces
for depth reconstruction, ambient occlusion and reprojection. Bliss 2.1.2 was checked
in the Vulkan fixture; the reported severe full-screen noise has not yet been
reproduced, so this sampling correction is not a verified fix for that report.

## Verification (2026-10-07)

The shader-loading build passed all 183 tests, and `runVulkanSmoke` passed its native graph,
HDR/history, resize/recompilation, original GLSL and graphics-stage GPU checks.
`runShaderLoadingSmoke` passed both reading-stage and partial GPU cancellation,
deferred menu options, multiplayer gating and a real singleplayer load. The Bliss
2.1.2 cold-join matrix passed: its three dimensions finished preparation before
the integrated server started, with finite GPU output in each dimension. This
run reused 4,218 shader binaries and compiled no new binaries; this does not mean
the driver did no pipeline work or that the severe noise report was reproduced.
The extended Solas smoke test passed on the RTX
3080 Vulkan backend with Sodium 0.9.2 and Iris 1.11.4 installed. All five dimension
switches reused a renderer and logged less than 1 ms for the switch itself; the
subsequent material-preparation loop took 5–11 ms. Three-dimension preparation
took 17.5–20.3 seconds with populated caches in the final run; an earlier run
took 49.5 seconds on its first selection. These are observations from the controlled smoke
world, not a before/after FPS comparison or a guarantee of stutter-free travel.

## Inventory and container rendering

GUI rendering now clears completed world submission provenance and bypasses
world geometry tagging and shader-pass lookup for item/entity previews. The scope
is restored in a `finally` block. This removes unnecessary world bookkeeping from
inventory previews without changing the shader quality of the world behind them.

`runSolasSmoke -PcontainerSmoke` renders a creative inventory and a populated
54-slot chest at 1920x1080, checks that GUI submissions do not leak into the next
world frame, captures screenshots and reports frame intervals and CPU timings.
The local test did not reproduce the reported severe FPS drop. Before the change,
mean inventory/chest intervals were 10.42/10.59 ms; after, 10.19/9.77 ms. These short
runs vary with GPU load and are not a reliable percentage-improvement benchmark.
The GUI CPU portion remained below 0.3 ms in both runs. Container backgrounds use
the native unblurred path; disabling the menu blur did not establish a benefit.

The container change passed all 184 unit tests, the Vulkan GPU smoke test and
the full Solas world/dimension smoke test. Inventory and chest screenshots were
also inspected for intact icons and world output.

## Compilation screen and connection verification

The responsive loader passed the 185-test unit suite. Its final build passed
`runShaderLoadingSmoke`, including native chat submission, compilation after
joining, cancellation, and real off-thread keep-alive/ping responses while the
client thread was blocked. `runVulkanSmoke` and the full Solas smoke test passed
after compute compilation was split into individual steps. Solas profile changes
used the visible compilation screen, and its world output and cached dimension
returns remained valid. These local transport checks do not exercise every
remote server plugin's custom idle policy.

## Complementary 5.9.3 missing-biome compatibility

Custom-expression `BIOME_*` constants resolve through the current world's biome
registry. Biomes absent from that registry now resolve to -1, which cannot match
a registered biome. Before a world exists, the current biome uses a distinct -2
sentinel. The name-to-ID cache resets when the registry changes, preserving
server-specific biome numbering. This fixes Complementary disabling itself on
`BIOME_SULFUR_CAVES` when connecting to a server whose registry lacks that biome.

The actual Reimagined and Unbound 5.9.3 archives passed all six pack/dimension GPU
checks through the compilation-screen path. Their Overworld screenshots were
inspected for visible shader output, including water and clouds. The cold Reimagined
load completed before the integrated server started. This checks runtime output,
not visual parity with Iris or every remote server's registry.

Pack parsing runs below normal thread priority. GPU loading batches temporarily
use normal priority and restore Minecraft's render-thread priority afterward.
Native driver calls can still block an individual loading-screen update; cold
pipeline preparation remains expensive for these packs.

The final Complementary fix build passed all 186 unit tests and the extended
shader-loading smoke test, including cancellation and live network-thread replies.

## Long render distances: conservative caster broad phase

Sodium shadow collection now tests each resident region's full bounds against the
existing caster volume before reading its 256 section flags. Rejected regions
allocate no caster list; intersecting regions allocate a list only on the first
accepted section. This reduces CPU collection work when terrain render distance
extends well beyond the pack's shadow volume, particularly above ten chunks.
It does not shorten the authored shadow distance or reuse scene visibility:
off-screen casters remain eligible, including legacy packs' conservative vertical
range. It changes neither chunk meshes nor rebuild scheduling. Existing Sodium
scene frustum/occlusion culling remains responsible for opaque terrain visibility.

The Vegetation page now offers 160, 192 and 256 block starting distances (10, 12
and 16 chunks), followed by the existing shorter presets. OFF remains the default;
160 is the first enabled preset. Removal is distributed over the following 16
blocks using the existing stable block hash. Apply and Reload Resources to use
new values. This selective vertex-stage optimization saves raster/fragment work,
not terrain draw submissions or vertex fetches. It preserves the existing pack
compatibility and shadow safeguards. No general distant leaves/crops/terrain
removal is enabled.

Validation for this follow-up: automated native and legacy camera tests enumerate
region/section bounds at positive, negative and fractional camera coordinates,
checking that hierarchical rejection never loses an accepted leaf section and
that distant regions are rejected. Live scenes above ten chunks and matched GPU
frame-time measurements have not been run for this follow-up; no FPS gain or
visual parity is claimed.

The [2026-10-22 follow-up](render-performance-2026-10-22.md) records the coverage proof, single shadow preparation per frame, narrower mip demand, live allocation measurements, and preparation scheduling evidence.
