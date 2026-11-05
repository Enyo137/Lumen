# Native Vulkan pack benchmarks, 2026-10-26

Target: 32 chunks, 320 average FPS, 200 FPS for the slowest 0.5% of frames.
That is 3.125 ms average and a slowest-tail average below 5 ms. These are
development-client measurements on a Ryzen 7 5800XT / RTX 3080, Java 25,
Minecraft 26.3, Sodium 0.9.2 and Sodium Extra 0.9.4. Original pack archives
run through Lumen's native Vulkan compatibility path, at their default options.

## Changes

- Even-sized color mip reductions use one bilinear sample instead of the
  general integer-weighted area loop. Odd-sized levels retain the area shader.
  A one-texel axis uses clamp-to-edge. Vulkan format support is checked once
  per format; devices without linear filtering retain the area shader.
- Immutable mip render-pass descriptions live with each backing image. They
  follow ping-pong/history image swaps and disappear with the targets on resize.
  Live render passes, command buffers and descriptor allocations are not pooled.
- The isolated benchmark accepts distance, resolution, warmup and sample length,
  logs loaded chunks and effective distance, and supports seeded normal terrain.
  Optional JFR captures run after the timed samples.
- Reports distinguish the mean of the slowest 0.5% from the p99.5 threshold.

No effects, shadow resolutions, render distances or mip levels are reduced.

## Reproduce

Put the three archives in `run-vegetation-smoke/shaderpacks`, then:

```powershell
$env:JAVA_HOME='C:/Users/codaf/.jdks/jdk-25.0.4.1+1'
./gradlew.bat runVegetationSmoke '-PvegetationPacks=ComplementaryReimagined_r5.9.3.zip,Bliss_v2.1.2_(Chocapic13_Shaders_edit).zip,Solas Shader V3.7b.zip' -PbenchmarkRenderDistance=32 -PbenchmarkSampleTicks=600 -PbenchmarkWarmupTicks=200 -PbenchmarkWidth=1920 -PbenchmarkHeight=1080 -PbenchmarkDistances=24 --console=plain
```

Add `-PbenchmarkTerrain=true -PbenchmarkProfile=true` for normal seed-1 terrain
and separate 10-second JFR recordings. Consistent test rules disable mobs,
weather/time progression and structures; this is not a survival-world benchmark.
The small flower platform remains at (0,100,0), with the camera facing it from
24 blocks away. The moving phase repeats a deterministic yaw sweep, not flight
through newly generated chunks. The terrain variant waits for distant cardinal
chunks, then available terrain meshes, before warming up and measuring.

`600` ticks produces approximately 30 seconds per phase; tick overruns can
extend this. Vsync is disabled and Minecraft's maximum FPS option means unlimited.
Screenshots occur outside timing. Render duration is CPU wall time around
`GameRenderer.render`, not total CPU frame time or GPU time. Allocation counters
cover that method on the render thread; intervals include intervening frame work.

The first interval is excluded. Work counters include the first rendered frame.
Tail count is `ceil(samples * .005)`; tail FPS is one billion divided by the
mean of those longest nanosecond intervals. No outliers are removed.

CSV tools: `tools/summarize-frame-benchmarks.ps1` and
`tools/summarize-render-measurements.ps1`. Raw local logs are in `.work/oct26-*`;
committed summaries are under `docs/measurements`.

## Initial controlled fixture

The baseline and optimized flower-field runs both completed all three packs,
both camera phases and resource reload. The optimized shader phases logged
3,725 loaded chunks, 32 chunks configured, Vulkan, and 1920x1080.
The early shaders-off phase still had chunks arriving; do not treat it as a
settled 32-chunk baseline. A thread dump was taken during the first run's
Complementary phase, another reason not to claim a causal FPS change.

Stationary render-thread allocations, decimal KB/frame:

| Pack | Before | After |
| --- | ---: | ---: |
| Complementary Reimagined 5.9.3 | 190.28 | 163.42 |
| Bliss 2.1.2 | 139.01 | 130.83 |
| Solas 3.7b | 171.55 | 149.50 |

Timing varied substantially, including the shaders-off control. The paired runs
establish reduced allocation, not an end-to-end FPS improvement. In the optimized
stationary samples Complementary was 197 FPS, Bliss 183 FPS, and Solas 145 FPS.
None met the average/tail target. Full samples, including moving phases and
poor tails, are retained in the CSVs.

Complementary and Solas generated ten color mip chains/frame; Bliss generated
three. Bliss also copied 141,004,800 preservation bytes/frame. Its source uses
scaled vertex positions for several bloom/volumetric passes, so removing all
preservation copies would be incorrect. Other candidates need per-pass GPU
timing and coverage/output analysis, not simply disabling the copies.

## Iris snapshot reference

The supplied `iris-fabric-1.12.0-snapshot+mc26.3-local` is compiled classes and
resources. `javap` inspection found `SkinRenderType`, `MixinPlayerModel`,
`MixinAvatarRenderer`, and texture transparency tracking. Reloadable images
provide transparency on upload; dynamic textures can be classified lazily.
Unknown or partially translucent pixels keep entity-translucent rendering;
binary-alpha skins use cutout, and fully opaque skins use solid. Both the player
model and first-person arm selection are involved.

This is a useful compatibility reference, but not evidence of a large FPS gain.

Ported as `PlayerSkinRenderType` (2026-10-27). While a pack is active, the player
model and first-person arm choose `entitySolid` for opaque skins, `entityCutout`
for binary alpha, and keep `entityTranslucent` for partial or unknown alpha. In
Lumen this moves opaque skins from `gbuffers_entities_translucent` and
`gbuffers_hand_water` to `gbuffers_entities` and `gbuffers_hand`. Downloaded
skins (`DynamicTexture`) are classified lazily and reclassified after
`upload`/`setPixels`; default and resource-pack skins are classified when
`ReloadableTexture.doLoad` uploads a `textures/entity/player/` image. With no
pack active, vanilla's translucent skin path is unchanged. Not yet verified
in-game against SEUS PTGI, Kappa or Nostalgia.
