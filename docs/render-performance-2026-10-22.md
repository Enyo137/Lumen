# Coverage, shadow preparation, mip demand, and live measurements

> **Note:** the `run*Smoke` Gradle tasks and the `client/dev` smoke-test classes were removed in commit e481b02. The smoke commands on this page are a record of past validation runs; they no longer exist in `build.gradle`. Check out a commit before e481b02 to run them.

This follow-up implements the three fixes requested after the Iris review and
measures allocation and preparation behavior. It preserves the other working-tree
changes. The broader twenty-item status remains in
[the Iris audit](iris-performance-2026-10-21.md); this report supersedes its
per-invocation shadow preparation and broad mip-demand descriptions.

| Requested work | Result |
| --- | --- |
| Close vertex coverage proof gap | Implemented; unit and GPU pixel tests pass |
| Eliminate duplicate shadow preparation | Implemented; live counter changes from two preparations to one per frame |
| Narrow mip demand | Implemented; family-specific demand and compute invalidation tested; no reduction in color-chain count in the two measured packs |
| Measure allocations and preparation scheduling | Completed with live scenes, thread allocation accounting, opt-in scheduling counters, and a diagnostic JFR capture; limitations below |

## Rendering changes

`LegacyFullscreenCoverage` proves only canonical unit-quad vertex projections
over preprocessed tokens. It rejects altered positions, uncertain projection
matrices, conditional/early exits, helper position writes, clipping/culling, and
extra graphics stages. Compiler metadata carries the proof to the per-attachment
preservation decision. Fragment initialization, blend and viewport checks remain
required. Unknown vertex programs retain the copy. Cache version v27 prevents
old translations from silently omitting the new metadata. This deliberately
limited proof is not a general GLSL control-flow analysis.

`SodiumShadowRenderer` retains prepared shadow batches and draw flags between
opaque and translucent shadow draws, then releases the frame's preparation in a
finally block. Scene draw flags are restored after each draw. The manager identity
and invalidation epoch guard reuse; mesh/sort batch invalidation and region deletion
invalidate that epoch. Lists rebuild on invalidation and every new frame. No
cross-frame visibility reuse is assumed. Local Sodium 0.9.2 bytecode confirms
`prepare()` builds all terrain passes, and indirect command storage remains valid
until its frame context rotates. The scene/shadow ownership separation remains.

`LegacyMipDemand` creates immutable, deduplicated input unions for the selected
opaque terrain, translucent terrain, geometry, special geometry, and shadow caster
programs. Special passes include their possible pipeline remappings. Fullscreen
and compute sampling request inputs directly. Native fixed-ABI shadow inputs keep
a conservative union. Shadow depth and color chains become lazy; persistent
previous-frame shadow colors can still be consumed before this frame's shadow
render. Feedback snapshots retain the global first-writer rule: narrowing snapshot
ownership to a single drawing family would break later consumers.

Compute storage bindings now use base-level views without generating a sampled
mip chain. After dispatch, storage-bound inputs conservatively invalidate their
target chains and frozen input state. This also covers writes through aliases or
helper functions; readonly storage bindings can over-invalidate, but cannot leave
stale sampled mips. Existing backend barriers remain in place.

Main implementation files:

- [Coverage proof](../src/client/java/org/enyo/lumen/client/pack/LegacyFullscreenCoverage.java)
- [Mip demand](../src/client/java/org/enyo/lumen/client/pack/LegacyMipDemand.java)
- [Renderer integration](../src/client/java/org/enyo/lumen/client/render/VulkanPackRenderer.java)
- [Sodium shadow preparation](../src/client/java/org/enyo/lumen/client/render/SodiumShadowRenderer.java)
- [Shadow mip lifetime](../src/client/java/org/enyo/lumen/client/render/ShadowRenderer.java)
- [Compute bindings/invalidation](../src/client/java/org/enyo/lumen/client/render/ComputeGraph.java)

## Reproduction and measurement scope

Windows, JDK 25.0.4.1, Minecraft 26.3, Sodium 0.9.2, NVIDIA RTX 3080.
The existing `VegetationSmokeTest` uses a 25 by 32 block platform with grass and
flowers at noon, 1280 by 720, render distance 12, mip level 4, vsync disabled.
Identical static and 60-step yaw routes run at distances 8, 24, 48, and 96.
No settings or effect frequency were reduced for this work. Native
`Lumen-Shadow-Advanced` and `ComplementaryReimagined_r5.9.3.zip` were present in
`run-vegetation-smoke/shaderpacks`.

```powershell
$env:JAVA_HOME='<path-to-jdk-25>'
./gradlew.bat test --console=plain
```

Allocation accounting and counters are opt-in through the vegetation smoke flag.
`ThreadMXBean` measures Java heap bytes allocated on the render thread inside
`GameRenderer.render`; this excludes native allocations and other threads.
`threadMiB/s` covers the whole render thread over the phase, including tick work.
CPU render measurements are wall time around that call, not GPU timestamps or
pure CPU execution time. Interval percentiles are frame intervals. Counter
denominators include the first frame; interval/allocation samples exclude it.
The parser `tools/summarize-render-measurements.ps1` (removed in e481b02) preserved this
distinction. [Raw phase measurements](measurements/render-2026-10-22.csv) include
all 24 phases per run, not only the example below.

The baseline used the pre-fix sources with the same allocation/work counters.
Local source snapshots and complete logs are retained in `.work/oct22-baseline`,
`.work/oct22-baseline.log`, and `.work/oct22-final.log`.

## Before/after observations

Representative fixed 24-block static view; decimal KB, milliseconds. These are
single-run observations, not statistically isolated speedup estimates.

| Metric | Shaders off before / after | Native before / after | Complementary before / after |
| --- | --- | --- | --- |
| Render Java KB/frame | 25.16 / 24.95 | 81.07 / 77.90 | 189.65 / 175.67 |
| Mean render CPU wall ms | 0.287 / 0.135 | 0.742 / 0.354 | 1.098 / 0.794 |
| p95 render CPU wall ms | 0.576 / 0.180 | 1.321 / 0.542 | 2.142 / 1.016 |
| Mean frame interval ms | 1.032 / 0.561 | 1.269 / 1.045 | 2.611 / 2.536 |
| p95 frame interval ms | 3.461 / 1.242 | 2.462 / 1.928 | 3.836 / 3.443 |
| Whole render-thread MiB/s | 37.95 / 64.97 | 71.08 / 82.95 | 74.65 / 71.62 |
| Shadow preparations/frame | 0 / 0 | 2 / 1 | 2 / 1 |
| Color mip chains/frame | 0 / 0 | 2 / 2 | 10 / 10 |

The native observation is 3.17 KB/frame lower; Complementary is 13.98 KB/frame
lower. Exact eliminated preparation counts are stronger evidence than timing:
the shaders-off control also changed substantially, and the runs occurred several
hours apart. Higher frame throughput can increase allocation per second despite
lower allocation per frame. No FPS gain or GPU frame-time reduction is established.
Preservation-copy bytes were zero for these packs in both runs; the partial-quad
GPU fixture, rather than these scenes, exercises the coverage repair. The mip
counter counts generated color chains, not shadow depth passes or GPU time.

An earlier updated run (`.work/oct22-updated.log`) showed native intervals around
11 ms and Complementary intervals around 60–94 ms. It was incomplete and included
a 60-second JFR recording; the slowdown began before attachment, so JFR alone
does not explain it. A clean unprofiled rerun returned to the ranges above. Its
cause was not isolated; this report excludes that run from the before/after table
and does not claim the variance is fixed.

## Preparation scheduling and allocation hotspots

The opt-in `TranslationTimings` records actual submitted-to-start queue time,
worker service wall time, peak concurrent tasks, and the enclosing translation
span. It does not change the bounded, windowed scheduler or move GPU creation
off the render thread.

Complementary warm translation cache, final unprofiled run:

| Dimension | Tasks | Span ms | Sum queue ms | Sum worker ms | Peak workers |
| --- | --- | --- | --- | --- | --- |
| Overworld | 64 | 74.28 | 4.07 | 253.01 | 8 |
| Nether | 64 | 59.67 | 1.29 | 141.09 | 7 |
| End | 64 | 48.67 | 1.59 | 95.23 | 8 |

All three dimension renderers preloaded in 14,272 ms; the subsequent preparation
completion reported 75 ms. The session reused 1,465 shader binaries and compiled
zero. Translation spans therefore explain only a small part of warm end-to-end
preload time. Queue sums overlap and must not be added to the wall span.

The earlier run with the new v27 translation cache cold reported translation spans
1,751.61 / 1,178.39 / 1,268.12 ms, worker sums 8,788.49 / 5,772.03 / 6,416.39 ms,
and peak eight workers in each dimension. That run had JFR active and warm
downstream caches; it is not a fully cold preparation benchmark. Baseline
translation reporting was missing, so no scheduling speedup comparison is claimed.

The mixed render/preparation JFR capture (`.work/oct22-live-allocations.jfr`)
contains 5,689 allocation samples. Sampled sites include renderpearl
`VulkanCommandEncoder.createRenderPass`, array copying, collection creation,
string conversion, and regex compilation. It mixes steady rendering with pack
translation and contains an oversized initial sampling weight; whole-recording
percentages are not reliable steady-frame allocation shares. Use the exact
thread-counter measurements above for bytes/frame. This capture identifies where
to investigate, not ownership-safe pooling opportunities by itself.

Next applicable alternatives are to measure render-pass descriptor/list creation
separately inside renderpearl, and profile warm renderer creation before changing
translation scheduling. Replacing all-of window waits with a bounded rolling
queue could reduce tail idle time on cold translation, but these aggregate
measurements do not isolate that benefit. No speculative scheduler rewrite or
backend object pooling is included.

## Validation and limits

- Final `test runVulkanSmoke runVegetationSmoke`: successful, 4m36s.
- Unit suite: 244 reported cases, zero failures/errors, one skipped opt-in audit.
  Added coverage-proof, mip-family fallback/deduplication, and shadow epoch/owner/
  frame-lifetime tests.
- New GPU pixel fixture: left-half vertex coverage preserves the untouched right
  half; compute writes invalidate previously generated sampled mips; repeated
  frames and resize pass at 32 and 64 pixels wide.
- Existing Vulkan smoke passed shared target/history retirement, legacy compute,
  feedback, depth conversion, geometry/tessellation, recompilation/resize,
  Sodium multi-draw and indirect origins, and Solas wind math checks.
- Native and Complementary live scenes, both camera routes, pack switching, and
  resource reload passed. Representative Complementary screenshots before/after
  were inspected: actual field/sky/hand rendering, no loading overlay. This is
  not an exhaustive pixel-parity claim for temporal or animated content.
- Final shutdown logged a swapchain-out-of-date exception after the smoke PASS
  marker while closing the window; Gradle completed successfully. No claim of
  an entirely warning-free log is made.
- `git diff --check` passed. Khronos validation was unavailable in the local setup
  described by the prior audit; GPU smoke/readback is not synchronization validation.
- No GPU timestamp comparison, total VRAM measurement, full Solas scene check,
  Distant Horizons run, low-sun/voxelization matrix, or cancellation stress run
  was performed for this follow-up. Earlier advanced-shadow compatibility issues
  in the Iris audit remain unresolved; this work does not claim to fix them.
