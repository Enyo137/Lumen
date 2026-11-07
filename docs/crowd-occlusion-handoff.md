# Crowd occlusion culling: handoff (2026-11-06)

Read `docs/crowd-rendering.md` first (all of it), then this. Branch `actorbot-parallel`. Nothing on this
task is committed, and the crowd LOD work from 2026-11-06 isn't either: both are only in the working tree.
**Don't commit and don't install a jar until the owner has verified in game and says so.**

## Status
**Update (later on 2026-11-06):** the owner chose (c), both, culler first. The culler is built
(frozen and not-drawn tiers, record occluders, bobbing, back-off, settings toggle). The first exact
O(N) fixes are in too: replay records go straight into the mapped buffer, the `isEquipped` tick
shortcut, and one visibility test per player. Design, checks and numbers are in
`docs/crowd-rendering.md` sections 6 and 7. Still uncommitted, and no jar is installed. The owner
must verify in game first. Open items: the ~2 ms left from in front at 10k, the remaining tick costs
(`refreshDirtyAttributes`, `ItemStack.matches`, fluids), and the 4,096-skin atlas limit.

The sections below are the Step 0 record.

**Step 0 (measure) is done.** The owner was asked to decide:
- (a) build the culler as designed;
- (b) do the O(N) fixes first (ticks, replay copy, visibility test);
- (c) both, culler first. This was recommended.

## The task (the owner's spec, condensed)
Goal: thousands of ActorBots (real server-side players, unique skins, armour + weapon). On the ground in a
dense crowd, most bots beyond the first rows are hidden. Stop paying for them. The aim is to scale from 2k
toward tens of thousands in view with **no loop over 50 ms** (20 FPS, measured on `Minecraft.runTick`).

Rules, in order:
1. Detail loss is allowed **only while more than 100 other players are in view** (the same gate as
   CrowdLod). Below that, rendering must be pixel-equivalent to vanilla, and the pixel test must keep passing.
2. A wrong "hidden" answer must never show up as a bot popping in or missing. Be conservative.
3. Must work with Sodium 0.9.3, ImmediatelyFast 1.17.1 and EntityCulling 1.11.3. Load them with
   `-Dfabric.addMods`; the jars are in `%APPDATA%\ModrinthApp\profiles\1.21.8\mods`, and copies were in an
   old scratchpad `...\53ad6b81-...\scratchpad\mods`.
4. Never report an unmeasured number. Measure the whole loop and count loops over 50 ms. Say how noisy a
   run was (the owner's Minecraft may be running) and compare A/B rounds within one run.

Design (the owner's, refined):
- CPU software depth buffer, filled on the worker threads (`PoseWorkers`).
- Occluders are **inner** boxes of near, visible bots: torso and head, plus legs as one box only when
  standing. Never arms or gaps.
- Occludees are **outer** boxes enlarged by their motion.
- The result must be known **before extraction**.
- Tiers, plugged into CrowdLod:
  - within ~8 blocks: never culled or frozen;
  - hidden, close or mid: **frozen** (keep drawing the LOD replay, re-pose every 8–16 frames);
  - hidden, far and deep: **not drawn** (no extract, no replay; keep the snapshot).
- Hidden bots draw no name tag.
- Must be cheap and early-out when looking down on a crowd.
- Never in the shadow pass or with a Lumen pack drawing entities.

Tests required:
- existing: pixel test (plain 15 (4), kit 1 (1), mixed 4 (2)), lodCheck, settingsCheck, distanceCheck,
  `./gradlew test`, with and without the mod set;
- new, frozen ground-level scene: culling on vs off, 0 visibly different pixels;
- new, moving variant: no frame may show a bot missing that the no-culling frame shows (deterministic
  replay or a GPU depth-readback check);
- new, A/B timing culling off/on at 2k and 10k: median, p99, max, loops over 50 ms,
  `CrowdFrameTimer.slowest()`;
- screenshots on and off from the ground.

Deliverables:
- code in `org.enyo.lumen.client.crowd` and `mixin/client/Crowd*`;
- a Player Rendering toggle (saved in `lumen.properties`, default on) and
  `-Dlumen.crowd.disableOcclusion=true`;
- `docs/crowd-rendering.md` updated with design, tests and results;
- a short summary for the owner;
- `./gradlew build -x test`; back up `mods\lumen-1.0.jar` to
  `%APPDATA%\ModrinthApp\profiles\1.21.8\lumen-backups\` (**not** inside `mods`), then install.

## Code written so far (count-only: it classifies, never hides)
- `client/crowd/OcclusionBuffer.java`
  - MC-free depth buffer that stores **view depth w** (distance along forward, +inf = empty), so 26.3's
    reversed GPU depth doesn't apply.
  - Conservative raster: convex hull of the 8 projected corners; only pixels whose whole square is inside;
    writes the box's farthest w.
  - `hidden()`: every pixel of the padded screen rect must be strictly nearer than the box's nearest w;
    near-plane or off-buffer counts as visible.
  - Thread-safe raster by row bands.
- `client/crowd/CrowdBodyBoxes.java`
  - Inner torso, head and legs boxes, following vanilla's chain: rotY(180−bodyRot), scale(−1,−1,1),
    scale 0.9375, translate(0,−1.501,0), then the part pivot and ZYX rotation, in 1/16 units.
  - The torso is shrunk to tolerate the ±0.2 rad attack-swing twist.
  - `OUTER_*` = any-pose box (±2.0 wide, y −0.3..3.1).
- `client/crowd/CrowdOcclusion.java`
  - The pre-pass, called from `CrowdLodExtractMixin` HEAD after `CrowdLod.beginExtract`.
  - Runs only with `-Dlumen.crowd.occlusionCount=true` and `CrowdLod.crowded()`.
  - Gathers occluders (standard-pose players passing vanilla `isEntityVisible`, within 96 blocks) and
    occludees (beyond 8 blocks).
  - Tests three box variants (REACH = any pose, IDLE = not swinging or using an item, BODY = no item reach)
    plus a "deep" variant grown by 1 block / 0.5 y / +2 px.
  - Keeps stats per distance band, and can copy the buffer for dumping.
- `CrowdLod`: added `crowded()` (instancing on, over threshold, no Lumen pack; true even with LOD off).
- `PoseWorkers`: added `parts()` and `split(IntConsumer)`.
- `CrowdSmokeTest` options:
  - `lumen.crowd.cameras=raised,ground,inside`. Ground = eye 1.62, 10 blocks in front of the first row.
    Inside = between rows 5 and 6.
  - `lumen.crowd.skins=N` (skin pool; the atlas holds 4,096), `lumen.crowd.renderDistance`,
    `lumen.crowd.entityDistance`.
  - Occlusion stats logged per round; buffer PNG and screenshot dumps go to `build/crowd-screens`.
- Test: `src/test/java/org/enyo/lumen/client/crowd/OcclusionBufferTest.java`, 5 tests, all pass.
  - The ray-cast property test: 60 random scenes, 3,000 rays per hidden box, no wrongly hidden box.
  - The box maths is checked against the JOML/PoseStack chain.
- The pixel test still passes after these changes (plain 15 (4), kit 1 (1), mixed 4 (2), 0 pose
  mismatches).

## Measured (2026-11-06; owner's Minecraft not running; 2 rounds per configuration in one run)
Hidden counts are LOD off, so formula occluders are exact.

| Bots | Camera | Hidden, REACH box | Hidden, BODY box | Coverage |
|---|---|---|---|---|
| 2,025 | raised | 0 | 0 | 5–7% |
| 2,025 | ground, in front | 0 | 0 | 4–7% |
| 2,025 | inside | 554–968 of ~1,745 | 903–1,209 | 39–51% |
| 10,000 | ground / raised | 0 | 0 | 4% / 7% |
| 10,000 | inside | 5,070–7,104 of ~9,540 | 6,617–7,737 | 35–50% |

- Deep beyond 24 blocks (REACH), 10k inside: 1,509–5,840.
- **Why 0 from in front:** from eye height, an occludee's head and helmet (~2.05 high) can only be covered
  by occluder heads at less than half its distance, and heads are narrow (0.4 inner) with gaps between
  them. An unsafe experiment that counted arms as occluders still hid only 0–25. Arms aren't the limit.
- **Count pass cost:** 1.3–2.8 ms at 2k, 7–10 ms at 10k. It must get much cheaper: cap occluders, test
  one box, skip `isEntityVisible`.

10k, LOD on, combat, 4,000 skins (`-Xmx6G -Dlumen.crowd.side=100 -Dlumen.crowd.skins=4000
-Dlumen.crowd.renderDistance=10 -Dlumen.crowd.entityDistance=2.5`): frame median 33–37 ms, **loop median
54–57 ms, 158–160 of 160 loops over 50 ms**, ticks ~20–28 ms per loop, LOD capture+replay 3.9–5.2 ms.
JFR on the render thread (named **"main"** in this run):

| Share | What |
|---|---|
| 36.4% | `Minecraft.tick`: `RemotePlayer.tick` 19.7% (interpolation 8.0%, `baseTick` 5.9%, `refreshDirtyAttributes` 2.8%, `isEquipped` 2.8%, `updateFluidInteraction` 2.0%), CrowdCombat (bench packets) 5.1% |
| 25.2% | `prepareFrame`: `captureAndReplay` 8.2% (self), `tryAccept` 6.3%, `resolvePoses` 2.8% |
| 13.2% | `submitEntities` |
| 10.9% | `CrowdLod.extract` (`extractEntity` 8.1%) |
| 8.1% | `isEntityVisible` (`shouldRender` 4.8%, frustum 3.0%) |

Native samples were small, so the GPU is not the limit.

Expected gain (estimate, not measured):
- 2k: small (LOD already meets the target); zero from in front or above.
- 10k inside: ~5–20 ms off 57 ms, still above 50 because of ticks.
- 10k in front or above: 0.

## Design conclusions to carry forward
1. **Not drawn** must use the REACH (any-pose) box: a raised sword behind the crowd really is visible.
   **Frozen** may use the BODY box (an error is only a stiff bot).
2. **Any occluder range is safe.** The occluder that sets a pixel's depth can never itself be hidden: its
   own outer box would need something strictly nearer at that pixel. So undrawn bots never remove an
   occluder that another hidden bot relied on. Range is now 96.
3. **Replayed bots** (LOD replays and frozen bots) are drawn in an old pose. Their occluder boxes must come
   from the snapshot's pose records plus the replay offset (exact), not from current entity state.
   Full/updated bots use the formula (current state, exact).
4. Move the per-bot LOD and occlusion decision into the pre-pass (before the extract loop). That lets
   not-drawn bots skip `isEntityVisible`, which is Sodium's `shouldRender`. Count culled bots in the
   >100 gate, or the gate will oscillate.
5. Occludee eligibility excludes:
   - glowing bots (outline shows through others);
   - passengers, fall-flying, spin-attack, swimming, dying;
   - scale > 1;
   - upside-down names (`AvatarRenderer.isPlayerUpsideDown`).

   Occluders also exclude invisible, spectator, crouching (STANDING only), frozen-shaking and
   scale ≠ 1 bots. Legs only when `walkAnimation.speed(pt) < 0.005`.
6. Hidden bots lose name tags that vanilla shows above the crowd. The owner accepted "hidden bots draw no
   name tag", but mention it again.
7. The 10k walls beyond culling:
   - ticks;
   - `captureAndReplay` copy (write straight into the mapped buffers);
   - `isEntityVisible` for all bots;
   - the skin atlas at 4,096 (the owner's pool is 5,498, so it needs pages);
   - real packet decode, which isn't in the bench.

## Commands
```
./gradlew test --tests "org.enyo.lumen.client.crowd.*"
./gradlew runCrowdSmoke -PcrowdArgs="-Dlumen.crowd.skip=true -Dlumen.crowd.verifyPoses=true"      # pixel test
# Step 0 counts, 2k:
./gradlew runCrowdSmoke -PcrowdArgs="-Dlumen.crowd.skipPixels=true -Dlumen.crowd.side=45 -Dlumen.crowd.scenes=combat,kit -Dlumen.crowd.cameras=ground,inside,raised -Dlumen.crowd.mode=optimised -Dlumen.crowd.noLod=true -Dlumen.crowd.rounds=1 -Dlumen.crowd.occlusionCount=true"
# 10k: add -Xmx6G -Dlumen.crowd.side=100 -Dlumen.crowd.skins=4000 -Dlumen.crowd.renderDistance=10 -Dlumen.crowd.entityDistance=2.5
# JFR: add -XX:StartFlightRecording=filename=<windows path>.jfr,settings=profile
```

## Environment notes
- No Python on this machine; use sed/awk or the Edit tool.
- Decompile MC classes: unzip from
  `~/.gradle/caches/fabric-loom/minecraftMaven/net/minecraft/minecraft-merged-deobf/26.3/minecraft-merged-deobf-26.3.jar`,
  then run `java -jar ~/.gradle/caches/modules-2/files-2.1/org.vineflower/vineflower/1.10.1/*/vineflower-1.10.1.jar <classes> <out>`.
- JFR: `jfr print --events jdk.ExecutionSample --stack-depth 80 x.jfr`, then aggregate per thread with awk.
- A backup of the working tree from the start of the session (`worktree.patch` and `untracked.tar`) was in
  the old session scratchpad `...\ee45e644-...\scratchpad\backup`. That folder may not survive.
- The working tree also holds other uncommitted work (`render/Terrain*`, `Sodium*` mixins) that is not
  part of this task. Don't touch it.

## Next steps if the owner says build
1. Restructure CrowdLod: a pre-pass decides each bot's tier (full / update / replay / frozen / not drawn)
   before the extract loop. `extract()` just reads that decision.
2. Occluders from snapshot records for replayed bots. Optimise the pass: occluder budget, one box per tier,
   early-out by coverage.
3. Frozen tier: interval 8–16, BODY box. Not-drawn tier: REACH box, deep, beyond 24 blocks; skips
   `isEntityVisible` and the replay.
4. Self-check (debug): after posing, verify that each formula occluder lies inside the real part's pose
   record.
5. Settings toggle `playerCrowdOcclusion` (default on) and `-Dlumen.crowd.disableOcclusion=true`.
6. Tests: frozen on/off pixel equality from inside the crowd; the moving variant; A/B timing
   (`abOcclusion`) at 2k and 10k, with and without the mod set; screenshots.
7. Docs, jar backup and install, summary for the owner. No commit.
