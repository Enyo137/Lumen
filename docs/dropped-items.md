# Dropped-item rendering

> **Note:** the `run*Smoke` Gradle tasks and the `client/dev` smoke-test classes were removed in commit e481b02. The smoke commands on this page are a record of past validation runs; they no longer exist in `build.gradle`. Check out a commit before e481b02 to run them.

Lumen reduces the number of decorative model copies submitted by Minecraft's
`ItemEntityRenderer`. This works with shaders disabled and in multiplayer; no
server installation is needed.

| Camera distance | Maximum visual copies per dropped stack |
| --- | --- |
| Under 8 blocks | Vanilla |
| 8–12 blocks | 2 |
| 12 blocks or more | 1 |

Outlined items keep vanilla detail. Empty and single-copy states are unchanged.
The reduction applies only while submitting a dropped item, then restores the
render state in a `finally` block. Inventories, held items, item frames and other
users of Minecraft's shared item-cluster drawing helper are unaffected.
Distant piles look less dense; individual entities remain visible and continue
bobbing, rotating and receiving lighting normally. Shadow passes that use the
item renderer get the same distance-based reduction.

For a full stack normally drawn with five copies, this removes 60% of copies at
medium distance and 80% at far distance. These are geometry workload reductions,
not FPS claims. The optimisation does not reduce entity extraction or simulation
cost, and does not help single-copy items or piles viewed within 8 blocks.

Set JVM argument `-Dlumen.disableDroppedItemLod=true` to restore vanilla detail.

## Investigation

The local Minecraft 26.3 bytecode shows that `ItemEntityRenderer.submit` submits
the same resolved model repeatedly according to `ItemClusterRenderState.count`.
This is avoidable work once those copies become small on screen.

`ItemEntity.tick` already skips many movement updates for stationary grounded
items (with staggered four-tick checks). Merge searches run every 40 ticks when
remaining in the same block, or every two ticks when crossing block boundaries;
full stacks are excluded. Changing those schedules needs dedicated simulation
profiling and regression coverage for water streams, hoppers and moving blocks.
This change leaves pickup, merging, despawn, collision and stack size untouched.

## Validation

Run `gradlew test --tests '*DroppedItemDetail*'` for distance boundaries, outlined
items, the disable switch, and restoration after a failed submission.

Run `gradlew runDroppedItemSmoke` for a real Minecraft A/B workload. It spawns
1,024 full stacks, alternating stone and diamonds, 14 blocks ahead of the camera
in a temporary test world with shaders off. Four sampling windows alternate
vanilla and reduced detail. The test verifies submitted copy totals and all
1,024 stack sizes, logging nanoseconds per entity submission as a diagnostic.
This timer excludes extraction, deferred mesh preparation, GPU execution and
server ticking, so it must not be interpreted as total frame time or FPS.

### Local result (2026-10-23)

Focused unit tests and the OpenGL, shaders-off live stress test passed.
All 1,024 entities retained stacks of 64 through the four sampling windows.

| Sample | Detail | Copies per submission | CPU submission ns/entity |
| --- | --- | --- | --- |
| 1 | Vanilla | 5 | 1,754 |
| 2 | Reduced | 1 | 1,061 |
| 3 | Vanilla | 5 | 1,791 |
| 4 | Reduced | 1 | 1,197 |

The paired samples show approximately 33–40% less CPU time in the measured
submission method and exactly 80% fewer visual copies. These are short diagnostic
samples, not an isolated hardware benchmark. The integrated server also logged
tick delays during this workload; simulation remains a separate optimisation
target. Vulkan and shader shadow passes were not runtime-tested in this pass.

Next profiling targets are nearby piles, individual unstackable items, and mixed
partial stacks that cannot merge. These stress different costs; reducing distant
visual copies does not solve all large-item workloads.
