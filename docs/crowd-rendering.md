# Crowd rendering: GPU-instanced players (handoff)

Read this first if you are a new agent picking up the `actorbot-parallel` branch.
Every number below was measured on the owner's machine. Nothing is estimated.

## Goal and ground rules

The owner runs a server (plugin **TotallyNotScripted**, Paper 26.2 with ViaVersion; clients run
**26.3**) that spawns **thousands of "ActorBots"**. These are real server-side players, each with its
**own skin**: the skin pool has 5,498 usernames, so almost every bot's skin is unique. Most carry armour
and a weapon. With ~3,600 bots in view, the client drops to roughly 10–25 FPS.

Rules the owner set, in order:
1. **No visual compromise.** No LOD, no hiding bots, no reduced render distance, no lock-step or shared
   poses. Every bot keeps its exact own animation. Prove equivalence with pixel comparisons, not
   eyeballing.
2. Real players and bots are both fair game (client-side only, no server changes).
3. **It has to work in the owner's real mod set**: Sodium 0.9.3, Sodium Extra, Iris, ImmediatelyFast,
   EntityCulling, Lumen, Flashback and others (profile `%APPDATA%\ModrinthApp\profiles\1.21.8`).
   Sodium and Lumen are currently **disabled** there after a crash (see below).
4. Never report numbers you didn't measure.

## History, briefly

1. **Codex** started a separate mod, **ActorBot Optimiser** (`C:\Users\codaf\Documents\ActorBot Optimiser`),
   that cached poses and reused quaternions. Measured gain: about 2%.
2. **Profiling with JFR** showed the real costs: a single-threaded render thread spending ~52% of the
   frame generating vertices on the CPU (`ModelPart.Cube.compile`, `putBakedQuad`), then copying and
   uploading them (~10%). On top of that, ~3,600 separate draw calls (one per unique skin), where the
   NVIDIA GL driver's per-draw cost became the limit.
3. ActorBot Optimiser grew **CPU-parallel vertex building**. It was byte-identical to vanilla (verified on
   174M vertices) and ~40% faster, **but it shredded the screen in the owner's real setup**. Root cause:
   **Sodium** replaces `ModelPart` rendering with code that uses shared scratch buffers, so calling it
   from worker threads corrupts vertex positions. Bisected by loading the owner's mods one at a time
   with `-Dfabric.addMods`. (An earlier theory that Lumen's render-type tagging changed vertex layouts
   was wrong: `GeometryHooks.tagged()` only re-tags on Vulkan, and the clone reuses the same render state.)
4. The owner then chose **GPU instancing with exact per-bot poses** and asked for it to live in Lumen.
   NPCStudio (`Downloads\NPCStudio-1.3.8-mc26.3-fabric`) was studied as a reference. It draws crowds as
   instanced copies of *one shared pose per variant*, uses texture atlases, and bakes frozen NPCs into
   terrain. We kept instancing and atlases but rejected shared poses (rule 1).

## What is on this branch

All new code lives in `org.enyo.lumen.client.crowd` and `mixin/client/Crowd*`. The shader is
`assets/lumen/shaders/core/crowd_instanced_player.vsh`.

### 1. GPU-instanced player bodies (`InstancedPlayers`, `PlayerMesh`, `SkinAtlas`)
- **Static mesh per model** (`PlayerMesh`): every cube of a `PlayerModel` is uploaded once in
  part-local space (the same `Vertex.worldX/Y/Z`, UV and face normal that `Cube.compile` uses). The part's
  **pose slot** is stored in the `UV2` slot. Slots are assigned by part path (`left_arm/left_sleeve`) and
  shared by every player model, 12 slots max (a model with more parts stays vanilla). Wide and slim are
  separate meshes (keyed by model instance).
- **Per bot per frame**: vanilla `setupAnim` runs as normal. `PlayerMesh.writePose` then walks the part
  tree exactly like `ModelPart.render` (visible, has content, `translateAndRotate`, `skipDraw`) and
  writes each part's 3×4 model matrix, normal matrix and the `trustedNormals` flag into a **pose record**
  (`POSE_STRIDE = 72` texels) in a per-frame pose table (`ActorbotPoses` texel buffer). The instance is
  only a 3-texel header: atlas origin/scale + pose index (`.w`), light/overlay, tint. Hidden parts get zero
  matrices, which makes them degenerate, so nothing is drawn, just as in vanilla.
- **Shared poses** (2026-11-05): an armour piece is a `PlayerModel` posed by the same `setupAnim` from the
  same render state, on identical initial part poses (checked once per mesh pair, `sharesPoseWith`), so it
  reads its body's record instead of posing itself. That also needs the same state object and a bit-equal
  submit pose, otherwise it gets its own record. Posing is deferred to `finishPrepare`
  (`resolvePoses`), so group order doesn't matter. In the kit scene all 13,960 armour pieces share
  (3,490 records instead of 17,450). `-Dlumen.crowd.verifyPoses=true` re-poses every shared piece with its
  own model and compares bit for bit (the pixel test fails on any mismatch).
- **Parallel posing** (`PoseWorkers`): with 256+ records, `setupAnim` + `writePose` run on up to 6 worker
  threads plus the render thread. Each worker poses its own copy of each model (same cubes and initial
  poses; `visible`/`skipDraw` re-synced from the original before each job). `ModelPart.render` is never
  called, so Sodium's shared scratch buffers aren't involved. `verifyPoses` also recomputes everything
  serially and compares. `-Dlumen.crowd.disableParallelPoses=true` turns it off (for a mod whose
  `setupAnim` hook isn't thread-safe).
- **Upload**: one `MappableRingBuffer` (usage `TEXEL | MAP_WRITE`, format `RGBA32_FLOAT`) per batch,
  written during preparation (never inside a render pass). Translucent instances are sorted
  back-to-front (stable).
- **Draw**: one `drawIndexed(indexCount, instances)` per (kind × mesh). The pipeline is the
  **vanilla** entity pipeline (`ENTITY_SOLID`/`ENTITY_CUTOUT`/`ENTITY_TRANSLUCENT`) cloned with only the
  vertex shader swapped and an `ActorbotInstances` texel buffer added. The vertex shader reproduces
  `entity.vsh` outputs exactly, including BufferBuilder's snorm8 normal truncation.
  - Solid and cutout are drawn at the end of `PreparedFrame.executeSolid`. Translucent is drawn right
    after the first translucent-models phase in `executeTranslucent` (`CrowdPreparedFrameMixin`).
- **Skin atlas** (`SkinAtlas`): 4096×4096 with 4,096 64×64 slots, filled GPU-to-GPU. Slots are reclaimed
  when a skin's `GpuTexture` is closed.
  - **Minecraft 26.3 bug:** the GL backend's `copyTextureToTexture` blits with `(width, height)` as the
    *end* corner, so any copy to a non-zero destination is stretched. We copy texture → staging buffer
    → atlas (`copyTextureToBuffer` + `copyBufferToTexture`) instead.
  - Skin textures lack `USAGE_COPY_SRC`; `CrowdTextureCopySourceMixin` adds that one bit to
    `DynamicTexture`/`ReloadableTexture`.
- **Eligibility** (anything else stays fully vanilla): exactly `PlayerModel.class`, one `Sampler0`
  texture that is 64×64 RGBA8, a vanilla entity solid/cutout/translucent pipeline, no decal or UV
  mapping, translucent only without "improved transparency" (OIT), and **no Lumen pack drawing entities**
  (`GeometryHooks.active(ENTITY | ENTITY_TRANSLUCENT)`, which also covers the shadow pass).
  `CrowdModelFeatureRendererMixin` removes accepted submits from the group; the rest go through
  `prepareModel` in their original order (it runs inside `FeatureStageMixin`'s per-stage split).

### 1b. Instanced armour and held items (`InstanceMesh`, `ItemMesh`, `CrowdItemFeatureRendererMixin`)
- **Armour.** In 26.3 player armour models are themselves `PlayerModel`s (`ArmorModelSet.bake(...,
  part -> new PlayerModel(...))`), one per slot with fixed part visibility, so they reuse `PlayerMesh`.
  Accepted pipelines: `ARMOR_CUTOUT_NO_CULL` and `ARMOR_CUTOUT_NO_CULL_GLINT`. In 26.3 glint is fused into
  the armour draw (entity shader with `GLINT`), so enchanted armour is one draw too. Armour textures are
  shared, so they are bound directly (header origin 0, scale 1, no atlas), one batch per render type.
  - Trims are a coplanar decal (`ARMOR_DECAL_CUTOUT_NO_CULL`, depth EQUAL, with a UV mapping) and stay
    vanilla. A state with **any** trimmed piece keeps all its armour vanilla, because otherwise the
    armour would be drawn after its trim. This is conservative and could be narrowed per slot.
  - Batches are kept in submit order (`LinkedHashMap`), so dyed leather's base and overlay layers
    (coplanar, LEQUAL) are drawn in vanilla's order.
- **Held items.** `ItemFeatureRenderer` submits in `THIRD_PERSON_{RIGHT,LEFT}_HAND` whose baked quad
  list uses one cutout item render type (`ITEM_CUTOUT` or `ITEM_CUTOUT_GLINT`), with no light emission
  and foil `NONE`/`STANDARD`. Each such list becomes an `ItemMesh` (cached by list identity: the baked
  `ItemQuads.solid()` lists are stable). Per instance: pose and normal matrix, light, overlay, tint
  colours. Shader: `crowd_instanced_item.vsh` (mirrors `item.vsh`). Translucent, special-foil,
  outline, emissive, multi-render-type, GUI and first-person items stay vanilla.
- Instance arrays are pooled per batch key across frames (they were regrown from zero every frame,
  which was ~4% of the frame), and opaque batches upload with one bulk copy.

### 2. GL redundant-state filter (`CrowdGlRenderPassMixin`)
Within one render pass, re-setting the same pipeline, index buffer or uniform no longer re-dirties
state. Vanilla re-issues ~10 identical GL binds per draw. This measured **−7 ms/frame** (30 → 23 ms) with
3,600 per-skin draws in ActorBot Optimiser, and was pixel-identical. It is OpenGL only: it targets
`GlRenderPass` and does nothing on Vulkan.

### 3. Name-tag attribute cache (`CrowdNameTagAttributeMixin`, `CrowdAttributeCacheMixin`)
`LivingEntityRenderer.extractNameTags` looks up two `AttributeInstance`s per entity per frame via a
hash map, which was ~4% of a frame from cache misses. `AttributeMap` never removes or replaces
instances and `LivingEntity.attributes` is final, so the instances are cached per entity. Values are
still read live.

### 4. Players hide name tags behind them (`NameTagOcclusion`, `CrowdNameTagOcclusionMixin`)
A deliberate visual change the owner asked for (2026-11-06). Vanilla submits a non-sneaking player's tag
twice: an opaque, depth-tested text copy, and a faint copy with a dark background in the *see-through*
phase. That phase is drawn last, in its own pass, with no depth test, so a tag shows through any player
in front of it. Just moving the see-through phase earlier doesn't work: players *behind* a tag would then
be drawn over its background.

What it does instead: in `LevelRenderer.executeSeeThrough`, before its pass, every instanced batch is
drawn again into a private `D32_FLOAT` target. The see-through pass is then wrapped (`RenderPass` is an
interface), and `TEXT_SEE_THROUGH`/`TEXT_GRAYSCALE_SEE_THROUGH` are swapped for copies with
`core/text_player_occluded.fsh`. That shader drops a tag pixel only where a player is nearer than the tag
*and* the player is what the scene shows there (its depth equals the main depth). Tags still show
through walls, water and glass as in vanilla, and tags in front of a player still draw over it.
**26.3 depth is reversed** (near = 1, far = 0, clear 0, `GREATER_THAN_OR_EQUAL`). The first try cleared
to 1.0 and nothing was drawn.

Limits: only instanced players occlude (needs instancing on; not with a Lumen pack drawing entities, and
not players that fall back to vanilla). The pixel-equivalence test runs with it off. `checkNameTagOcclusion`
puts the camera at chest height and checks that on vs off differ (14,322 px). Images of both are in
`lumen.crowd.out`, and inspection confirmed front-row faces are cleared while tags over sky stay. Cost:
kit, alternating rounds in one run (`-Dlumen.crowd.abNameTags=true`): off 57.7 / 47.5 / 83.7 / 44.7 ms,
on 55.2 / 53.0 / 49.1 / 47.5 ms. No difference shows above the noise (the owner's own game was running).

### Switches
In game: Lumen settings → **Player Rendering** (Sodium's Video Settings sidebar, the "Players"
button on the shader pack screen, or the button on the OpenGL "switch to Vulkan" screen). Four
toggles, all on by default, saved in `lumen.properties` (`playerInstancing`, `playerGlStateDedup`,
`playerNameTagCache`, `playerNameTagOcclusion`) and live from the next frame. Name-tag occlusion can be
forced off with `-Dlumen.crowd.disableNameTagOcclusion=true`; parallel posing with `-Dlumen.crowd.disableParallelPoses=true`.

`-Dlumen.crowd.disable=true` forces everything off regardless of the saved settings. Individual
switches: `-Dlumen.crowd.disableInstancing`, `-Dlumen.crowd.disableGlDedup`,
`-Dlumen.crowd.disableAttributeCache` (`CrowdOptions`, mutable at runtime for A/B tests). A forced-off
toggle shows "OFF (launch option)" and can't be changed in the page.

Distance check: `./gradlew runCrowdSmoke -PcrowdArgs="-Dlumen.crowd.distanceCheck=true -Dlumen.crowd.side=4"`
puts one player at each of 16 distances from 16 to 810 blocks with render distance 32 and entity
distance 500%, waits for terrain out to 32 chunks, and checks that instancing draws exactly the
players vanilla's rule (`Entity.shouldRender` plus a drawn section) accepts, and that the frame
matches vanilla's. Measured 2026-11-05: 13 of 16 drawn (out to 520 blocks; 600+ is beyond 32
chunks) in both modes, 0 of 409,920 pixels different, without mods and with Sodium +
ImmediatelyFast + EntityCulling. The test must call `options.broadcastOptions()` after setting the
render distance, or the integrated server keeps sending only the old radius.

Players removed by a server (out of its entity tracking range, or logging off) are logged to
`latest.log` as `[lumen_players] Server removed player <name> at <d> blocks ...`. If they always
vanish at the same distance, that's the server's player tracking range (Spigot/Paper
`entity-tracking-range.players` in `spigot.yml`, also capped by the server view distance), not the
client.

Settings check: `./gradlew runCrowdSmoke -PcrowdArgs="-Dlumen.crowd.settingsCheck=true -Dlumen.crowd.side=12"`
presses the toggle, checks `lumen.properties`, and checks the instance count drops to 0 and returns.
With Sodium loaded it also checks the sidebar page opens it.

## Test harness: `./gradlew runCrowdSmoke`
`client/dev/CrowdSmokeTest` spawns a 60×60 grid of client-side `CrowdBenchPlayer`s (`RemotePlayer`
subclass), each with its **own** tinted Steve skin (3,600 `DynamicTexture`s), in spectator mode at a
fixed camera.
- **Pixel equivalence:** time is frozen, bots are frozen (`CrowdFreezeAnimationMixin` pins `ageInTicks`,
  because `tickCount` advances outside `tick()`, and `settle()` copies current values into the previous
  ones). The test waits until two consecutive vanilla frames are identical, then compares vanilla vs
  optimised. It logs `PIXELS ...` and writes `build/crowd-screens/diff-*.png`. It fails if more than
  0.5% of pixels differ by more than 8/255 (`-Dlumen.crowd.maxBadPermille`).
- **A/B timing:** alternating vanilla/optimised rounds; `CrowdFrameTimerMixin` times `Minecraft.renderFrame`.
- Options via `-PcrowdArgs="-Dlumen.crowd.rounds=2 -Dlumen.crowd.skipPixels=true ..."`:
  `scenes=plain,kit` (benchmark), `pixelScenes=plain,kit,mixed` (pixel test), `side`, `ticks`, `mode=optimised` (profile one mode), `skip`, `debug` (dumps the
  atlas and the first instance's data).
- Scenes: `plain` (no gear), `kit` (diamond/netherite full set + sword), `mixed` (rotating per bot:
  enchanted diamond, dyed leather + axe, netherite with a trimmed chestplate, partial gold + bow,
  turtle helmet + chainmail + trident, iron with an enchanted helmet; some shields and totems in the
  off-hand). The test sets glint speed to 0 so glint frames are deterministic.
- JFR is the profiler of choice (`-XX:StartFlightRecording=...`). On 26.3 the render thread is named `main`
  in the owner's client and `Render thread` under `runCrowdSmoke`.
  **Also read native samples** (`jdk.NativeMethodSample`): GPU/driver stalls only show up there. The
  first `DynamicGpuDataStorageMapped.writeData` map of a frame blocks when the GPU is behind.
- Loading the owner's real mods: `-Dfabric.addMods=<jar>;<jar>`. Copy `.disabled` jars somewhere first.

## Measured results (3,600 bots, 854×480, RTX 3080, Ryzen 7 5800XT)

### Shared poses + parallel posing (2026-11-05, no Sodium)
Pixel test with `verifyPoses`: plain 15 (4), kit 1 (1), mixed 4 (2), identical to before, and 0 pose
mismatches (shared vs own, parallel vs serial). Optimised mode only, median per round.

**The second scene of a session is consistently slower in every build**, e.g. parallel kit was 29 ms first
and 44 ms second, and parallel mixed was 56 ms first and 95–110 ms second. Not investigated (GC, driver, or
the test's equip step). So each scene is compared only when it runs first:

| Scene (run first) | Old build | Shared poses, serial | Shared + parallel |
|---|---|---|---|
| kit, 3 rounds | 43.6 / 45.6 / 85.4 (avg 58.2) | 42.8 / 47.8 / 37.1 (avg 42.6) | **27.9 / 30.5 / 29.8 (avg 29.4)** |
| mixed, 6–8 rounds | avg 71.1 (63.1–82.6) | avg 67.3 (58.4–80.0) | **avg 57.2 (53.8–61.6)** |

Mixed gains less because its trimmed armour, shields and totems stay vanilla.

With **Sodium 0.9.3, ImmediatelyFast 1.17.1 and EntityCulling 1.11.3**: pixels plain 15 (5), kit 4 (0),
mixed 7 (2), identical to the earlier mod-set run, 0 pose mismatches. Kit (first, 3 alternating rounds):
vanilla 257.0 ms, optimised **39.4 ms** (44 / 41 / 33), down from 54.4 ms (earlier session, 2 rounds).

### Earlier
Pixel equivalence with bodies, armour and held items instanced (2026-11-05, no Sodium): **plain
15 of 409,920 differ (4 by more than 8/255), kit 1 (1), mixed 4 (2)**: float rounding at a few edges.
Bodies-only instancing earlier: plain 15 (4), kit 0; the same held with Sodium loaded. The new
armour/item path has also been pixel-tested with Sodium, ImmediatelyFast and EntityCulling (below).

Bodies + armour + items (`runCrowdSmoke`, medians averaged over 3 alternating rounds, same run):

| Scene | Vanilla | Optimised | Instances/frame |
|---|---|---|---|
| kit | 124.0 ms | **55.3 ms** | 20,940 |
| mixed | 158.2 ms | **72.4 ms** | 19,691 |

With **Sodium 0.9.3, ImmediatelyFast 1.17.1 and EntityCulling 1.11.3** loaded (`-Dfabric.addMods`, jars
copied from the owner's profile), 2 rounds:

| Scene | Instancing off | Instancing on | Pixels differing (visible) |
|---|---|---|---|
| plain | not timed | not timed | 15 (5) |
| kit | 231.6 ms | **54.4 ms** | 4 (0) |
| mixed | 256.3 ms | **72.2 ms** | 7 (2) |

The instancing-off frame is much slower with these mods than without (kit 231.6 vs 124.0 ms) and has
not been investigated. Instancing bypasses that path, so the optimised time barely changes.
**Sodium Extra 0.9.6 could not be loaded**: it needs Fabric Loader ≥ 0.20.1 and the dev environment
uses 0.19.5. Iris is not in the owner's profile. Flashback was not loaded. Still untested: Lumen with
a shader pack, and Vulkan.

Intermediate step, armour only (separate run): kit 105.7 → 76.1 ms, mixed 141.4 → 115.1 ms. Vanilla
itself varied between runs (kit 105.7 vs 124.0 ms with no vanilla-path change), so compare within a
row, not across runs.

Earlier measurements:

| Setup | Scene | Vanilla | Optimised |
|---|---|---|---|
| Lumen branch, no shader pack (`runCrowdSmoke`) | plain | 49.3 ms | **30.3 ms** |
| Lumen branch, no shader pack | armour + sword | 112.7 ms | **95.8 ms** |
| ActorBot Optimiser, no Sodium (includes CPU-parallel path) | plain | 42.8 ms | 19.1 ms |
| ActorBot Optimiser, no Sodium | armour + sword | 79.2 ms | 43.3 ms |
| ActorBot Optimiser, Sodium loaded (parallel path off) | plain | 36.3 ms | 30.0 ms |
| ActorBot Optimiser, Sodium loaded | armour + sword | 74.4 ms | 58.6 ms |

Notes:
- Vanilla is **slower with Lumen loaded** (49 vs ~35–42 ms plain). Lumen's per-entity hooks
  (`EntityStageMixin`, submission tracking, `FeatureStageMixin` splits) cost real time at this scale. Worth profiling.
- Several setups plateau at **~30 ms** in the plain scene regardless of CPU savings. The render thread then
  blocks in the first transform-UBO map of the frame, meaning it's waiting on the GPU or driver. Sodium
  reports `NVIDIA_THREADED_OPTIMIZATIONS_BROKEN` on this machine, so driver work may be on the render
  thread. Unexplained so far.

## Not ported (still in ActorBot Optimiser, `src/client/java/.../ParallelVertices.java` etc.)
- **CPU-parallel model/item vertex building** with reserve-then-fill direct writes. Unsafe with Sodium,
  so it's left out on purpose. Instancing armour and items should replace it.
- **Parallel staging upload** (`StagedVertexBufferMixin`): byte-identical (verified on 120 full
  uploads) and Sodium-independent, worth −5 ms or more at high vertex counts. A good candidate to port, but it needs
  the worker pool (`ParallelVertices.parallelFor`).
- The byte-level verifiers (`ParallelVertices.verifyModel`/`verifyCaptured`, upload verify) are the
  model for future equivalence checks.

## Next steps, in priority order
1. **Finish the mod-set test**: Sodium + ImmediatelyFast + EntityCulling pass (see results). Sodium
   Extra needs a Fabric Loader bump in `gradle.properties` (0.19.5 → ≥ 0.20.1); ask the owner first.
   Then try Flashback, and a real-world test on the owner's server. Also profile the optimised kit frame again. Before items were instanced, the remaining costs were
   `tryAccept` (setupAnim + part matrices, ~25%) and a per-vertex Lumen hook,
   `BufferBuilder.localvar$...$lumen$sourceState` (~8% self), which costs on every vanilla vertex.
   Possible follow-ups: instance trims (decal pipeline with depth EQUAL, drawn after their armour
   batch), shields and other special-renderer items, and narrow the trim rule per slot.
2. **Shader-pack-aware instancing.** Right now instancing switches off whenever a Lumen pack draws
   entities. To keep it on, clone **Lumen's pack entity pipeline** (what `RenderTypeStageMixin.lumen$prepared`
   swaps in) with a pack-compatible instanced vertex stage, including material IDs and the shadow
   pass. Vulkan has not been tested at all. The shader is plain renderpearl GLSL (SPIR-V
   compiled), so it should work, but verify it.
3. **Full mod-set test** before the owner field-tests anything: Sodium, Sodium Extra, Iris,
   ImmediatelyFast, EntityCulling and Lumen together, using the pixel test and the benchmark. The owner
   was burned once by a jar that only passed vanilla tests.
4. Investigate the ~30 ms plateau (driver threading or a GPU stall), and Lumen's own per-entity
   overhead.
5. Smaller items:
   - Skins whose pixels change in place keep stale atlas texels. Hook `DynamicTexture.upload` (Lumen
     already does in `PlayerSkinDynamicTextureMixin`).
   - With more than 4,096 distinct skins visible, extras fall back to vanilla. Add atlas pages.
   - Translucent instances sort among themselves, not interleaved with other translucent entities.
   - Atlas slots have no padding, so UVs exactly on a skin's edge could sample a neighbouring slot
     (not observed in tests).
   - OIT ("improved transparency") keeps translucent skins vanilla.

## Owner preferences learned in this session
- Wants results measured and proven, with no invented numbers or promises.
- Prefers ambitious fixes ("there must be a way"), but correctness in their real mod set comes first.
- Keep the owner's uncommitted work safe: the `26.3` branch has a WIP checkpoint commit (`be39472`).
  This branch builds on it.
