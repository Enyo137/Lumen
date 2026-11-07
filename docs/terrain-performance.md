# Full-detail terrain, shaders disabled

These changes preserve chunk meshes, terrain distance and texture detail. They do not add LODs.
The Sodium integrations target the locally supplied Sodium 0.9.2 for Minecraft 26.3.

## Chunk builds and shaders-off dispatch

`LegacyTerrainStamp` keeps primitive scope state in one worker-local object instead of allocating
an object for every submitted quad. Nested calls still restore the previous stamp. The most recent
block state ID is cached per worker. Stamps remain in the mesh so switching shaders on does not
require a full terrain rebuild. Plant classification caches the last block identity and does not
hash positions for non-plants. Diagnostic system-property lookup is moved out of quad submission.

Vanilla and Sodium terrain calls bypass shader wrapper/list construction while no pack renderer is
active. Native pipeline binds avoid source lookup and pass substitution when there are no registered
shader passes and the handle is not owned by Lumen. Backend logical bindings are still cleared on
native draws. Region shadow-batch maps are allocated only when shadows actually request them.

## Prepared region lists

`SodiumTerrainLists` collects nonempty regions during Sodium's existing preparation traversal.
Opaque and translucent pass order is retained exactly; captured translucent order is not reversed
a second time. Membership is rebuilt on every preparation because Sodium can mutate visibility
without replacing the source iterable. Only backing storage is reused. Every native
batch still performs its normal per-frame `prepare`, preserving indirect-buffer ownership and
frame rotation. Empty regions can then be skipped before per-region draw state is bound.

`-Dlumen.terrain.disableDrawLists=true` selects the original lists for comparison.

## Upload scheduling

`SodiumUploadBudgetMixin` changes the existing scheduler's predicted duration allowance from a
minimum of 10 ms to one eighth of the frame-duration estimate, clamped to 0.5–2 ms. Slow frames
cannot create a feedback loop granting progressively more work. Sodium retains its byte budget,
duration estimator, priority queues and unrestricted loading-screen path. Shader-enabled rendering
retains Sodium's original budget.

This is an estimate applied when scheduling work, not a hard cap on actual upload time. Completed
jobs can arrive together, and a single upload cannot be interrupted. Distant chunks can take longer
to appear. `-Dlumen.terrain.disableUploadBudget=true` restores the original allowance.

## Conservative GPU occlusion

The experimental Vulkan terrain query path is disabled by default following reported missing
terrain and flickering. `-Dlumen.terrain.occlusion=true` opts into investigation only; it is not
recommended for normal play. This setting does not affect player occlusion. It supplements Sodium's visibility
graph; it does not replace its asynchronous culling or rebuild scheduling.

The implementation tests at most 16 region boxes per frame, using three fixed query pools. It tests
against solid terrain before cutout geometry and entities can become occluders. Boxes write neither
color nor depth. Fences are polled with zero timeout; no CPU wait or query-result wait flag is used.
An unavailable pool skips testing. Results are held on regions rather than in a per-draw hash map.
Once a stable view has been scanned, it stops submitting query draws.

Results are accepted only for the exact same camera position, projection/model-view product,
world, framebuffer dimensions and region invalidation epoch. Motion, mesh/batch invalidation,
resize and dimension changes fail open. Near-plane-crossing boxes are never rejected by queries.
New queries require three stable frames. This deliberately limits benefit during continuous camera
movement. Transparent terrain is never used as an occluder. Shader packs disable the query path.
Alternate camera views within a frame and unsupported main-target formats also fail open.
Disconnect clears world/region references; pipeline and query pools follow device teardown.

## Validation and reproduction

The tests cover nested worker-local stamps, worker isolation, predicted-budget bounds, cached list
ordering/reuse/invalidation, exact-view invalidation and near-plane rejection. The GPU fixture
checks a visible and hidden box against known depth, then reads back color and depth to verify no
attachment changes. The world fixture compares all 1280 × 720 depth pixels with cached lists and
occlusion disabled versus enabled, before hand depth is cleared.

```powershell
./gradlew.bat test
./gradlew.bat runVegetationSmoke -PbenchmarkOcclusion=true -PbenchmarkTerrain=true -PbenchmarkDistances=24 -PbenchmarkRenderDistance=16
./gradlew.bat runVegetationSmoke -PbenchmarkOcclusion=true -PbenchmarkCompareTerrain=true -PbenchmarkTerrain=true -PbenchmarkDistances=24 -PbenchmarkRenderDistance=24 -PbenchmarkSampleTicks=120
```

The comparison loads normal seed-1 terrain and checks distant chunks are resident. It measures
native lists, cached lists and cached lists plus occlusion in forward and reverse order in the
same world. These comparisons retain the other Lumen changes in all variants. They do not isolate
the worker-allocation optimization or establish chunk-loading throughput. Frame interval and
render-thread wall time are not GPU timestamp measurements. No universal FPS or tail-latency
improvement is implied by a successful correctness test.

### Local results (2026-11-06)

These historical measurements used terrain queries that are now disabled by default. They do
not establish the performance or visual correctness of the flicker-fix build. The original query
bounds were incorrect (section index masks mistaken for block dimensions), so these FPS results
must not be used as evidence of a valid occlusion speedup.

RTX 3080, Vulkan, 1280 × 720, normal seed-1 world, 24-chunk distance, 2,071 resident chunks.
Two six-second samples per variant, with the second round in reverse order:

| Variant | Mean FPS, first / second | p99.5 frame ms, first / second |
| --- | --- | --- |
| Native lists | 997 / 819 | 5.384 / 5.537 |
| Cached lists | 1,043 / 887 | 5.760 / 5.384 |
| Cached lists + occlusion | 1,335 / 1,312 | 4.675 / 4.568 |

The native controls drifted during the run. These are observations from one scene, not a general
speedup estimate. The worst-0.5%-frame FPS metric did not improve consistently. The scene looks
across an ocean toward the test platform; it is not a dense mountain/city or long-distance flight
benchmark. Both 16- and 24-chunk runs passed the 921,600-pixel depth comparison. Full logs are in
`.work/terrain-normal2.log` and `.work/terrain-compare24.log` in the development workspace.

Final validation: 258 unit tests, zero failures or errors, one skipped optional test.
The isolated build, shader-enabled terrain smoke suite and Vulkan GPU suite passed.
The 2026-11-07 shaders-off rerun passed query polarity, unchanged query attachments,
the 921,600-pixel world-depth comparison and resource reload (`.work/terrain-final-recheck.log`).
Raw comparison samples are in [the measurement CSV](measurements/terrain-2026-11-06.csv).
The tested JAR is `.work/terrain-artifacts/lumen-1.0.jar`; it was built in an isolated
snapshot to avoid interference from concurrent workspace builds.

### Flicker mitigation (2026-11-07)

After reports of disappearing terrain, terrain queries default to off and prepared draw-list
membership is rebuilt each preparation. Player occlusion is unchanged. The replacement artifact
is `.work/terrain-artifacts/lumen-terrain-flicker-fix.jar`. Build and 268 unit tests completed with
zero failures/errors and one skip. The default configuration passed world-depth parity and reload
in `.work/terrain-flicker-smoke.log`. This does not reproduce or verify the user's exact world.

### Terrain query bounds correction

Sodium's `REGION_WIDTH_M`, `REGION_HEIGHT_M`, and `REGION_LENGTH_M` are index masks
(7, 3, 7), not sizes in metres. Queries now use section counts multiplied by 16, producing
128 by 64 by 128 block bounds before the existing safety expansion. Previously an occluded
corner could incorrectly hide a whole visible region. The GPU regression fixture explicitly
places that corner behind depth while the full region remains visible. Terrain occlusion
remains opt-in; player occlusion is unaffected.

Validation: 269 unit tests, zero failures/errors, one skip; the GPU corner-versus-full-region
regression, 24-chunk world depth parity (921,600 pixels), and reload all passed with terrain
occlusion enabled. Log: `.work/terrain-occlusion-bounds-fix.log`. Artifact:
`.work/terrain-artifacts/lumen-terrain-occlusion-fix.jar`. Enable for testing with the JVM argument
`-Dlumen.terrain.occlusion=true`. The user's affected world has not been reproduced.
