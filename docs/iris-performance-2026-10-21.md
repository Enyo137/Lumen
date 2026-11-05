# Iris comparison implementation audit (2026-10-21)

This audit preserves the pre-existing uncommitted Minecraft 26.3, vegetation,
pipeline, and rendering work. No resolution, distance, quality, or update-rate
setting was reduced. A status of **blocked** below means the requested stronger
optimization is not implemented, not that performance work is complete.

## Reproduction and baseline

Workspace: `C:/Users/codaf/Documents/Lumen`. JDK:
`C:/Users/codaf/.jdks/jdk-25.0.4.1+1`. Baseline HEAD:
`45a3bd35e37b86a17b297ab67da6b18180949bde`, plus the user's existing working tree.
There was no applicable `AGENTS.md` in the workspace or its ancestors.
The initial `gradlew test` baseline succeeded with up-to-date outputs
(`.work/iris-baseline-tests.log`); this was not a fresh test execution. The first
forced suite, after early edits, completed 235 cases without failures (the opt-in
pack audit was skipped; `.work/iris-stage2-tests.log`). It is stage validation,
not a pristine baseline run. No matched full-game performance baseline was
captured. The expression source was initially unmodified, so the standalone HEAD
comparison below does provide a reproducible before/after evaluator baseline.

Reference bytecode came from the supplied unpacked Iris 1.12.0-b3 build,
the actual Sodium 0.9.2+mc26.3 jar, and Loom's Minecraft 26.3 client jar.
`javap -c -p` captures are `.work/iris-shadow-culling.txt`,
`.work/iris-frame-uniforms.txt`, `.work/iris-sodium-region-lists.txt`,
`.work/iris-sodium-renderer.txt`, and `.work/iris-renderpearl-encoder.txt`.
Old decompiled files in `.work` were not treated as authoritative for this version.

Run Gradle builds and clients sequentially: they share class output directories.
An overlapping build caused one invalid smoke launch (`PbrAtlasAccessor` missing).
The shadow profile also initially selected OpenGL; the Vulkan rerun is the
relevant check. Isolated test options were corrected without changing user profiles.

## All twenty candidates

| # | Status | Implementation or concrete limitation |
|---|---|---|
| 1 | Blocked; conservative alternative implemented | Honor `shadow.culling=false` for arbitrary terrain/entity bounds. Keep existing region broad phase and conservative legacy horizontal range otherwise. Iris's `createShadowFrustum` explicitly selects distance-only culling for detected voxelization and `DISTANCE`; advanced and safe-zone variants depend on receiver matrices and pack policy. Lumen lacks a proven displacement bound and complete voxelization/receiver policy. No receiver-plane rejection was enabled on arbitrary pack vertices. Low-sun/voxelized advanced-culling parity is unproven. |
| 2 | Implemented; integration limited | Region-owned shadow batch maps, existing mesh/sort invalidations applied to both domains outside shadow rendering, region deletion frees shadow batches. Shadow visibility invalidations affect the active domain only. Save/restore renderer-wide `shouldDraw` flags. Remove scene `prepareChunkRendering()` rebuilds. Shadow batches are cleared each invocation, so no cross-frame shadow batch validity is assumed. |
| 3 | Implemented | Sodium and vanilla accepted caster sections are built once per frame and reused for opaque/translucent draws. Retain list/scratch storage; prune unloaded Sodium regions; release references on renderer close. Re-scan every opaque phase; no cross-frame visibility reuse. |
| 4 | Implemented | One MRT pass selects world/hand reverse-Z depth and writes both raw and legacy `1-depth` results. Raw depth still has a `SceneDepth` consumer, so removing it would be incorrect. Standalone conversions, opaque/world snapshots, and DH conversions remain independent. |
| 5 | Implemented conservative subset | Gbuffer passes flush the union of target inputs their possible pipelines can bind, rather than every allocated target. DH uses its selected program inputs. Fullscreen/compute input resolution, feedback preservation, stale-image flags, and pre-history mip generation remain. A shared world pass can switch pipelines, so this is deliberately a union, not fragment-only reflection. Shadow-depth mip requirements remain pack-wide. |
| 6 | Repository duplicates removed; backend precision blocked | Actual Vulkan encoder emits `ALL_COMMANDS` / `MEMORY_READ|MEMORY_WRITE` global barriers after transfers and render passes. Remove three immediately redundant leading barriers in ComputeGraph's begin-frame clears/full uploads/region uploads, relying on the immediately preceding backend writeToBuffer barrier; retain their trailing dependencies. Fused depth and pooled immutable material initialization also reduce operations that trigger barriers. Public encoder has no resource/stage/access/layout barrier API; precise backend barriers remain an external limitation. No backend interception or command-encoder-reuse claim. |
| 7 | Already safe for the identified hazard | `writeToBuffer` copies caller bytes into `VulkanTransientMemory.uploadStaging` before return. GPU copies execute in queue order with backend barriers; transient allocation and destruction are submit-retired. Lumen does not directly overwrite mapped GPU-visible frame data. Iris also uses `writeToBuffer`, but retires its destination slots through `RenderBackend.retire`. A destination ring could avoid write-after-read serialization with narrower backend dependencies; under the current global barriers its benefit is unmeasured. Extra rings were not added. |
| 8 | Implemented | Bind definition references to indexed nodes after parsing, primitive result/state arrays, reusable frame, precomputed uniform/component slots, direct std140 packing. Keep lazy branches, alphabetical uniform evaluation, external-input evaluation behavior, shared random dependencies, smooth state, conversions, IEEE values, cycle/depth checks, and reset behavior. Smooth state still uses its sparse map. Public map-returning evaluator remains available. |
| 9 | Implemented conservative subset | Classify external inputs at preparation, gate shadow transforms, projection/inverse work, celestial vectors, biome lookup, lightning scan, camera/fog/sky vectors and lighting queries. Reuse matrix scratch/maps. Preserve previous-view/projection updates for requested previous-frame inputs. Dependency demand includes lazy branches and unused declarations conservatively; environment ABI calculation is still shared and not wholly demand-driven. |
| 10 | Implemented | Bounded, renderer-owned pass staging allocation, initialized alignment padding, reuse across table resets, native memory freed on close. Existing immediate writes for new/overflow slots remain. Backend synchronous CPU staging copy makes reuse safe. |
| 11 | Implemented | Prepare sorted material IDs in sealed pages of at most 256 aligned immutable records. Bind stable 16-byte slices. Growth adds pages; never rewrite old records. Unknown late IDs keep immutable single-buffer fallback, including inside open passes. Close each allocation once using backend retirement. Alignment can increase requested payload relative to packed 16-byte records; no total-VRAM saving is claimed. |
| 12 | Implemented conservative subset | Skip begin-frame clears following a full reset of the same targets. Single shadow images are cleared once rather than clearing two unused ping-pong images. Existing legacy next-image clear elision remains. Arbitrary partial/blended/discard/persistent first writes still require clears; a general first-use attachment-load planner is not implemented. |
| 13 | Implemented narrow proven allocation reduction | Shadow color targets never flip or use history/next as distinct storage. Allocate one image per shadow color instead of two, including storage-enabled shadow images. Keep scene ping-pong/history and dimension sharing. A broader native geometry-only single-image trial was reverted after inconsistent PBR GPU validation; no broader target/alias savings are claimed. Added cumulative requested-image-payload accounting, not driver VRAM accounting. |
| 14 | Implemented conservative subset | Translator supplies initialized-output metadata by location; cache schema bumped. Preservation planned per attachment instead of reverse-matching generated initializer spelling. Discard/sample-mask hazards, typed wrapper outputs, missing metadata, blend directives, partial viewports, and extra graphics stages retain copies. Fullscreen color states write all channels. Explicit flips remain unchanged. No arbitrary vertex-program coverage proof is claimed. |
| 15 | Blocked by unresolved ownership/consumer contract | `render()` presents then retains the named result for `targetTexture`, readback, dimension resources and later frame consumers. Scene color is externally owned/resized. Redirecting a pass alone leaves the named image stale or introduces untracked aliases in cached bindings. No direct presentation path was enabled without a complete alias/lifetime contract; existing copy/format-conversion fallback remains. |
| 16 | Implemented; PBR and animated mip checks pass | Reuse mip and gutter NativeImages, skip repeated static-companion uploads and LabPBR discrete specular frames when only interpolation fraction changes. Additional scratch budget capped at 16 MiB per PBR set, with temporary allocation fallback. Release cached images on reload/close. Existing normal interpolation, LabPBR categorical filtering, gutters and timing remain CPU-exact. No GPU interpolation was substituted. |
| 17 | Implemented conservative subset | Legacy packs skip asynchronous one-pixel readback when neither shader uniform metadata nor CPU expression dependencies request `centerDepthSmooth`. Native packs retain readback until complete environment-block usage reflection exists. Keep CPU smoothing and world/reset semantics; GPU-only smoothing was not substituted. |
| 18 | Already satisfied for legacy; native blocked | `LegacyMaterialVolume` already uses world-aligned ring lookup coordinates, retained section pages, versioned lighting/state data and dirty runs. `BlockVolume` caches section snapshots but still relocates/uploads dense images after an origin move. Its shaders address a linear volume and baked ranges; toroidal addressing needs a coordinated ABI change, while overlap-copy slabs need additional safe image storage and measured transfer tradeoffs. Native movement optimization is not implemented. |
| 19 | Implemented targeted subset | Reuse fullscreen input-view arrays with the pass plan, caster lists and visibility backups, default clear vectors, pass staging, expression storage and matrix scratch. Broader descriptor/binding and environment allocation work remains. No claim of zero per-frame allocation. |
| 20 | Implemented bounded translation overlap | Expand includes serially in the existing coherent snapshot, translate independent programs on the existing compiler pool in windows bounded by worker count, collect results/errors deterministically. In-flight cache requests deduplicate; concurrent write bookkeeping is atomic. Cancel remaining window futures on failure; already running CPU work can finish. GPU creation remains render-thread-only. Repository-wide dimension loads remain serialized by `ShaderPackRepository.load`; no nested dimension worker waits were introduced. |

## Measured results

For the three removed ComputeGraph barriers, there is no intervening GPU command
after `writeToBuffer`'s full queue barrier (the optional descriptor update is a
host operation). The backend barrier covers prior readers and writers and the
staging-buffer write before clear/copy. Storage images stay in `GENERAL`; their
existing initialization transitions and trailing full barriers are unchanged.
Buffer/image retirement and readback callbacks are unchanged. Remaining compute
iteration barriers already use compute-stage shader read/write dependencies.

`tools/benchmark-legacy-expressions.ps1` compiles the unchanged baseline expression
file from HEAD and the current file separately, with the same synthetic workload.
Each process warms 200,000 evaluations, then measures 200,000. Three fresh JVMs
per version, JDK 25, fixed 256 MiB heap, allocation via ThreadMXBean:

| Metric | Before | After |
|---|---:|---:|
| Allocated bytes/evaluation | 4,952 in all runs | 24 in all runs |
| ns/evaluation | 2,491.1 / 2,444.5 / 2,548.9 | 318.7 / 284.6 / 291.0 |

Final-source log: `.work/iris-expression-final.log`. The script pins the baseline
revision by default and accepts `-BaselineRevision` for other comparisons.
This is synthetic evaluator evidence,
not frame time or a claim about how much time actual packs spend on expressions.
The remaining allocation includes stateful smoothing storage. Timings include
ordinary JVM/OS variation and are not JMH results.

Allocation topology changes: each shadow color loses one full image/mip chain;
the GPU fixture asserts a 32x24 RGBA8 single target requests 3,072 image payload
bytes rather than the former 6,144. For a 1024-square RGBA8 nonmipped shadow
color the removed payload is 4,194,304 bytes. These describe actual API image
counts/payload, not total VRAM, driver allocation granularity, or peak device use.
Raw depth allocation count is unchanged because both conventions are consumed.

No controlled game CPU/GPU timing, frame percentile, allocation-rate recording,
cold/warm preparation comparison, copied-byte trace, batch-rebuild counter trace,
or total-VRAM measurement was obtained. Existing log preparation timings from
different cache states are not presented as before/after measurements.

## Validation and remaining risks

| Check | Result / evidence |
|---|---|
| Final ordinary unit suite | 240 cases, zero failures, one skipped opt-in audit; `build/test-results/test` and `.work/iris-retained-validation.log` |
| Retained Vulkan smoke | PASS: native/legacy, fused hand/world selection (empty hand and positive hand depth), single-image payload assertion, compute, feedback, temporal history, resize, retirement, mesh stamps and extra graphics stages |
| Retained PBR smoke | PASS: native material IDs including held sword/chest, companions, tangent basis, resource/pack reload, profiles, resize and Off |
| Retained compute smoke | PASS: R8_UINT / 3D RGBA16_FLOAT, CPU-reference flood fill, geometry writes, barriers, HDR, reload and light removal; `.work/iris-compute-final.log` |
| Engine smoke | Full PASS in `.work/iris-verification-rerun.log`: baked/cached voxel data, animated/interpolated companion mip GPU readbacks, dirty updates, environment, special stages, jitter, reload, dimensions and physical resize. Later retained rerun passed animation/voxel checks but hung during world disconnect; render thread in `IntegratedServer.halt`, server/test threads in Fabric phasers, shader workers idle. Isolated client stopped; `.work/iris-engine-threads.txt` preserves the dump. Do not count that rerun as a full pass. |
| Loading smoke | PASS: progress, deferred preparation, cancellation, connection gating, real keep-alive/ping replies; `.work/iris-remaining-gpu.log` |
| Complementary 5.9.3 + Sodium | Six live GPU readback checks PASS across Reimagined/Unbound and all three dimensions; `.work/pack-runtime-matrix.txt` |
| Shadow smoke | Off-screen roof/removal/profile/reload/night/Off PASS; advanced red-glass coverage fails in optimized and shadow-control configurations |
| Solas / DH | Solas non-finite output and DH closed vertex buffer fail in optimized and conservative control configurations. Controls preserved in `.work/iris-solas-control.log`, `.work/iris-dh-control.log`, `.work/iris-pbr-control.log`; control setup in `.work/iris-control.ps1` |
| Source audit | Bliss passes; raw offline DH sources in Complementary/Solas fail missing bridge inputs. The audit as a whole fails; `.work/pack-compatibility-audit.txt` |
| Diff hygiene | `git diff --check` passes; unrelated working-tree changes remain |

Focused expression/shader/PBR/shadow tests passed after the initial changes.
The Vulkan native/legacy smoke passed with compute, history, resize, pipeline
retirement, mesh attributes, exact source-state stamps, and geometry/tessellation
stages. The off-screen roof shadow test passed, including removal, reload,
profiles, night clearing and Off. Shader loading passed visible progress,
cancellation, multiplayer gating and network-thread keep-alive/ping checks.

The native debug shadow screenshot was inspected and shows the expected shadow
shape. The advanced shadow fixture fails red-glass coverage (red=0); the same failure
occurs with scene/shadow isolation, caster reuse and single shadow images disabled.
This is not a full advanced-shadow validation. Solas reports non-finite output
in both optimized and conservative control configurations. PBR initially missed
its held-item ID; the control passed. The optimized rerun passed after equipping
items through the integrated server instead of a client-only inventory assignment.
An intermittent held-ID failure also occurred during the reverted broader native
single-image trial; no causal performance or correctness conclusion is drawn from
that trial. The retained configuration's final PBR check passes.
DH initially failed a closed vertex-buffer check. These failures must not be
reported as passing visual parity or compatibility.

The opt-in four-pack source audit passed Bliss's three dimensions, but found
raw DH sources in both Complementary packs and Solas missing DH bridge
uniforms/constants/attributes in the offline audit path. The ordinary suite skips
that installation-dependent audit. The six Complementary live GPU dimension
checks passed separately. Their inspected Overworld screenshot captured the
resource-reload overlay, so it is not evidence of visual parity.

`vulkaninfo --summary` listed overlay/vendor layers but no
`VK_LAYER_KHRONOS_validation`; Khronos GPU/synchronization validation was unavailable.
The existing frontend API checks still ran. No reference-image parity,
low-sun camera-route comparison, or GPU performance capture has been claimed.

Main code: `LegacyExpressions`, `LegacyCustomUniforms`, `FrameUniforms`,
`SodiumShadowRenderer`, `SodiumShadowBatchMixin`, `SodiumDrawFlagsAccessor`,
`ShadowRenderer`, `NamedTarget`, `LegacyDrawInputs`, `PbrTextures`, `PbrMipmaps`,
`LegacyShaderCompiler`, `LegacyProgramCache`, `LegacyPack`, `VulkanPackRenderer`,
`ComputeGraph`, and `GpuResourceDomain`. The tests and benchmark are repository-owned; `.work`
contains local logs/control scripts and is not part of the deliverable source.

Useful source links: [expressions](../src/client/java/org/enyo/lumen/client/pack/LegacyExpressions.java),
[renderer graph](../src/client/java/org/enyo/lumen/client/render/VulkanPackRenderer.java),
[shadow batches](../src/client/java/org/enyo/lumen/mixin/client/SodiumShadowBatchMixin.java),
[upload dependencies](../src/client/java/org/enyo/lumen/client/render/ComputeGraph.java),
[PBR staging](../src/client/java/org/enyo/lumen/client/render/PbrTextures.java),
[benchmark](../tools/benchmark-legacy-expressions.ps1).
