# Crowd rendering: GPU-instanced players (handoff)

Read this first if you are a new agent picking up the `actorbot-parallel` branch.
Every number below was measured on the owner's machine. Nothing is estimated.

## Goal and ground rules

The owner runs a server (plugin **TotallyNotScripted**, Paper 26.2 with ViaVersion; clients run
**26.3**) that spawns **thousands of "ActorBots"**. These are real server-side players, each with its
**own skin**: the skin pool has 5,498 usernames, so almost every bot's skin is unique. Most carry armour
and a weapon. With ~3,600 bots in view, the client drops to roughly 10–25 FPS.

Rules the owner set, in order:
1. **No visual compromise without a crowd.** No LOD, no hiding bots, no reduced render distance, no
   lock-step or shared poses: every bot keeps its exact own animation. Prove equivalence with pixel
   comparisons, not eyeballing.
   **Changed 2026-11-06:** the owner's target is *no frame below 20 FPS with 2,000 moving, fighting
   bots in view*. To get there, detail may be lost on bots the player isn't near or looking at, but
   **only while more than 100 players are in view**. That is the crowd LOD (section 5). Every
   non-LOD path still has to pass the pixel test.
2. Real players and bots are both fair game (client-side only, no server changes).
3. **It has to work in the owner's real mod set**: Sodium 0.9.3, Sodium Extra, Iris, ImmediatelyFast,
   EntityCulling, Lumen, Flashback and others (profile `%APPDATA%\ModrinthApp\profiles\1.21.8`).
   (Sodium and Lumen were disabled there after a crash; as of 2026-11-06 both jars are enabled again.)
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

### 5. Crowd LOD (`CrowdLod`, `CrowdLodExtractMixin`, `CrowdLodSubmitMixin`)
A deliberate visual trade-off (rule 1), on only while **more than 100 other players** were drawn the
previous frame (`-Dlumen.crowd.lodThreshold`), with instancing on and no Lumen pack drawing entities.

- **Tiers**, chosen per player per frame in `LevelExtractor.extractVisibleEntities` (after vanilla's
  visibility test): within 16 blocks (`lodNear`), or within 64 blocks (`lodFocusRange`) and 15° of
  the view direction (`lodFocusDegrees`): **full**, exactly as before. Otherwise re-extracted and
  re-posed every **2nd** frame up to 40 blocks (`lodMid`, `lodMidInterval`), every **4th** beyond
  (`lodFarInterval`), round robin by `(frame + entityId) % interval`, so each frame does an even share.
- **Replay.** On the frames in between, `extractEntity` is skipped: a `Marker` render state stands in,
  and `EntityRenderDispatcher.submit` for it is cancelled. At `finishPrepare`, the bot's instances and
  pose records from its last update (`Snapshot`) are appended again, **moved by how far the bot moved
  relative to the camera** since then. That's a pure translation, because pose matrices are
  camera-relative with the view rotation in `ModelViewMat`. So bots glide smoothly every frame; only
  limbs, light and hurt tint update at the lower rate.
- **Capture.** While a LOD bot is updated, its submits are attributed to it (`SolidSubmissionStageMixin`
  / `TranslucentSubmissionStageMixin` → `CrowdLod.submitted`, models by render state, items by submit
  identity). Its snapshot is valid only if **every** submit was a model or item submit and every one
  was instanced. A cape, trim, shield, fire, glowing outline or similar keeps it on the full path.
- LOD bots (updated or replayed) draw **no name tag, score or blob shadow**, so nothing flickers.
- Snapshots become stale when `ItemMesh` frees its meshes (`ItemMesh.generation`). A stale one is
  skipped for that frame and the bot is updated the next frame.
- Settings: **Player Rendering → Crowd detail reduction** (`playerCrowdLod`, default on),
  `-Dlumen.crowd.disableLod=true` forces it off.

**Replay check:** `./gradlew runCrowdSmoke -PcrowdArgs="-Dlumen.crowd.side=45 -Dlumen.crowd.lodCheck=true"`.
Frozen kit scene. LOD captures every bot, then updates stop (`CrowdLod.testHold`), the camera moves
and turns, and every LOD bot is drawn purely from its replay. Compared with the LOD-off frame (tags
and shadows stripped from every player in both, `testStripAll`). Measured 2026-11-06: 1,806 replayed,
172 full; **0 pixels differ by more than 8/255, max delta 1** (a screen-wide vignette drift, not the
bots); control frames identical. Same result with Sodium + ImmediatelyFast + EntityCulling.

### 6. Crowd occlusion (`CrowdOcclusion`, `OcclusionBuffer`, `CrowdBodyBoxes`, 2026-11-06)
A deliberate visual trade-off under the same gate as LOD (more than 100 other players in view,
instancing on, no Lumen pack drawing entities, never in the shadow pass). Players completely hidden
behind other players' bodies are **frozen** (drawn from their last update, re-posed every 12 frames,
`lumen.crowd.freezeInterval`) or, at 24+ blocks (`occlusionFar`) and deep in the crowd, **not drawn**
(no extraction, no replay, snapshot kept). Hidden players draw no name tag. Never within 8 blocks.

- **Pre-pass** (`CrowdLodExtractMixin`, right before the entity loop, after `Entity.setViewScale`):
  for every player, the LOD path is decided first (`CrowdLod.decide`: full / update / replay), then
  vanilla's visibility test runs once and is cached on the player (the loop reuses it through a wrap
  of `isEntityVisible`; not-drawn players never run it). Visible players within 96 blocks rasterize
  **inner** boxes into a 256-wide CPU depth buffer that stores view depth (not GPU depth):
  from this frame's state for players extracted now (torso, head, legs only when standing still;
  `CrowdBodyBoxes.occluders`), or **from the stored pose record** for players replayed this frame
  (body, head and each leg, exact for any pose; `fromRecord`), since that is what gets drawn. The
  skin body counts at full tint alpha: player bodies use `entityTranslucent`, but vanilla forces
  skin base layers opaque when it loads a skin (`SkinTextureDownloader.processLegacySkin`).
- **Tests:** each player's **outer** box grown by one tick of motion. The body box (0.5 wide,
  up to 2.05) hidden → frozen; the any-pose box (2.0 wide, up to 3.1, a sword swung overhead)
  hidden, also when grown by 1 block / 0.5 up / 2 px, at 24+ blocks → not drawn.
- **Why freezing or skipping hidden players can't break other decisions:** a hidden player's inner
  boxes lie inside its outer box, and every pixel of that box already holds something strictly
  nearer, so its own writes never set any pixel. Any occluder range is therefore safe too.
- **View bobbing** moves the eye after `camera.position()` (it is folded into the projection).
  Only the eye position matters for what hides what, so the pass runs from the real eye: the same
  calls as `GameRenderer.bobView`, inverted (`bobbedEye`, unit-tested against the camera's
  convention). Occluders shrink by 1 mm + 2% of the offset for float error.
- **Back-off:** a pass that hides under 2% of the players it tests (in front of or above a crowd)
  is not repeated for 15 frames. Hiding nothing is always safe.
- Per-player state (snapshot, plan, SCALE attribute instance) lives on the player
  (`CrowdPlayerDataMixin`), not in hash maps; the snapshot map is gone (an epoch drops them all).
- Settings: **Player Rendering → Skip hidden players in crowds** (`playerCrowdOcclusion`, default
  on), `-Dlumen.crowd.disableOcclusion=true`. Works with LOD off too (only the hidden tiers then).

**Checks** (`-Dlumen.crowd.occlusionCheck=true -Dlumen.crowd.side=45`): tags and shadows stripped in
both frames; on vs off must show 0 pixels differing by more than 8/255. Static kit scene from inside
the crowd and from in front, LOD off and on; then the combat scene stopped at 6 points mid-fight
(positions settled, animation partial tick pinned, `CrowdPinPartialTickMixin`), freezing off so
only "not drawn" applies. Measured 2026-11-06: **0 visibly different pixels**; static frames froze
1,390 and left out 1,088 bots, moving frames left out 636 (the vignette drifts by 1–2/255 after a
teleport, so control frames are compared by visible differences). Unit tests: ray-cast property
test of the buffer, box maths against the PoseStack chain, record boxes, shrinking, bobbed eye.

With **Sodium 0.9.3, ImmediatelyFast 1.17.1 and EntityCulling 1.11.3** the check gives the same counts and 0 visibly
different pixels, and the pixel test is unchanged (plain 15 (5), kit 4 (0), mixed 7 (2)). 2k timing with them: inside
15.4 / 14.4 → 13.1 / 13.1 ms loop median, in front 17.8 / 17.6 → 18.1 / 17.5 ms.

&

| Bots, camera | Loop median off → on | Loops over 50 ms off → on |
|---|---|---|
| 2,025 inside | 12.8 → 9.5 ms | 0 → 0 |
| 2,025 in front / raised | 15.7 → 15.3 / 10.9 → 10.8 ms | 0 → 0 |
| 10,000 inside | 52.9 → 43.7 ms | 142, 133 → 26, 22 of ~190 |
| 10,000 in front | 54.0 → 56.1 ms | all → all |

At 10k a pass costs ~8.5 ms (2–3.5 ms at 2k); from in front it runs every 15th frame and hides
nothing, which is the ~2 ms left. The 10k wall is still ticks (below).

### 7. Exact O(N) fixes (2026-11-06)
- **Replays write straight into the mapped pose buffer** (`writeReplayedRecords`): no copy of every
  replayed record into `poseData` first. Same float additions, same bits; LOD replay check unchanged.
- **Tick shortcut** (`CrowdPlayerTickMixin`, `-Dlumen.crowd.disableTickShortcuts=true`, follows the
  master switches): `Player.isEquipped(TURTLE_HELMET)`, asked every tick for every player, checks
  the item before looking up the EQUIPPABLE component (same two pure checks). 10k inside, A/B
  `abTicks`: loop median 48.4 / 46.8 → 45.1 / 44.5 ms, loops over 50 ms 72 / 55 → 38 / 25 (noisy run).
- Not drawn players skip vanilla's visibility test; every other player runs it once (moved, not added).
- Remaining tick costs at 10k (JFR, per `RemotePlayer.tick`): `refreshDirtyAttributes` 14% (something
  dirties an attribute every tick; not found yet), `ItemStack.matches` on the main hand 12%, fluid
  interaction 10%.

### 8. Field fixes from the owner's server (2026-11-07)
Each item was found in a `/lumen record` capture from the owner's real server (2,000+ ActorBots in
trimmed enchanted netherite, real Mojang capes, patterned shields; Vulkan backend; Sodium
0.9.3-beta.3). Every one of them kept **all** bots off the replay path until it was fixed: a bot is
only replayed when every piece it submits was instanced.
- **Adaptive LOD level** (`CrowdBudget`, `CrowdBudgetMixin`): levels 0-6 of LOD tiers chosen from
  each loop's measured work (runTick minus the frame limiter's sleep and, with vsync on, the swap wait).
  The target FPS is a setting (default 60). The controller climbs every 3 frames when work is over 2x the
  target, holds the level when the crowd leaves view, and steps down with a doubling hold.
- **Trims** (`LayerMesh` TRIM, sprite mapping with a separate V scale) and the **trimmed-armour glint**
  (`crowd_instanced_glint.vsh`), drawn after all armour batches like vanilla's order groups.
- **Capes** (`PlayerCapeModel`: player skeleton plus `body/cape`; `POSE_PARTS` 13), bound like armour.
- **Shields** (`ShieldModel`, `POSE_PARTS` 15): base (`ENTITY_SOLID[_GLINT]`), banner pattern layers
  (`BANNER_PATTERN`, translucent, one batch per layer, layer index from consecutive same-pose pattern
  submits), glint (`GLINT`, MAPPED_GLINT). Every shield is submitted with the shared `Unit` state, so
  owners are keyed by **submit** (`CrowdLod.MODEL_OWNERS`), and a shield's layers share one record
  (`LayerPose`). Only shields submitted by a player entity are taken (`isPlayerShield`).
- **Vulkan crash fix:** instancing runs only inside `LevelRenderer.render` (`CrowdLevelRenderMixin`).
  GUI item icons prepare frames of their own, and rotating our ring buffers there throws "Cannot wait on
  a fence for the current submit" on Vulkan (OpenGL allows it). **Bench on Vulkan too**: set
  `preferredGraphicsBackend:"vulkan"` in `run-crowd-smoke/options.txt`.
- **Flick-back stutter:** the crowd gate used last frame's count, so the first frame back was fully
  vanilla, and snapshots were dropped whenever the crowd left view. Now a crowd counts as in view for
  3 s of wall time after it was last seen if more than 100 players are loaded (`lumen.crowd.keepMillis`).
  Snapshots are kept, and stale ones refresh in turn plus at most 150 per frame (`lumen.crowd.staleUpdates`).
- **Spawners:** client spawner ticks tested every player (`hasNearbyAlivePlayer`). Now an exact
  16-block column grid built once per block-entity tick (`NearbyPlayers`).
- **Visibility test renderer:** the test reuses one avatar renderer instead of resolving each player's
  skin every frame (`CrowdVisibilityRendererMixin`; the culling box doesn't depend on the model).
- **endPrepare** clears identity maps only when non-empty (ImmediatelyFast prepares animated GUI items
  many times a frame, and `IdentityHashMap.clear` zeroes the whole table).
- **Multi-core copies:** replay (two passes: slot assignment, then copy on the pose workers), replayed
  pose records and instance uploads (`PoseWorkers.splitRange`).
- **Crowd name tags:** optional (setting, default off). Each tag cost ~1 ms at 2k, which the owner judged too much.
- **Diagnostics:** `/lumen record [s]` writes a JFR file to `lumen-profiles/` and logs `[lumen_crowd_stats]`
  once a second (paths taken, adaptive level, what kept bots off the replay path).
- **Settings:** Mod Menu opens `LumenSettingsScreen` (Shader Packs, Player Rendering, Terrain,
  Vegetation). Player Rendering has every crowd switch, target FPS, crowd size and the tag distance.

Bench (Vulkan, 2,025 fighting bots like the server: trims, capes, patterned shields, owner's mods,
2560x1440; `-Dlumen.crowd.capes=true -Dlumen.crowd.shields=true`, scene `trimcombat`): shields
vanilla 86-89 ms per loop (0 replayed, reproducing the field) → 10-13 ms. With the camera flicking 180°
every second (`-Dlumen.crowd.flick=true`): 42-49 loops over 50 ms → 0, worst loop 98-121 → 25-33 ms.
The field went from ~13 FPS with 0 replayed to 10-26 ms of work per frame with 1,100-2,100 replayed.

**Open:** `lodCheck` (side=45) shows 2,237 visibly different pixels in a few bots. The old replay
loop gives the same result, so the cause predates the 2026-11-07 parallel work. Bisect it.
Bots on fire (FlameFeatureRenderer) still can't be replayed.

### Switches
In game: Lumen settings → **Player Rendering** (Sodium's Video Settings sidebar, the "Players"
button on the shader pack screen, or the button on the OpenGL "switch to Vulkan" screen). Five
toggles, all on by default, saved in `lumen.properties` (`playerInstancing`, `playerGlStateDedup`,
`playerNameTagCache`, `playerNameTagOcclusion`, `playerCrowdLod`) and live from the next frame. Name-tag occlusion can be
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

- `combat` scene (2026-11-06): kit, plus `CrowdCombat` drives every bot each tick through the
  entry points the server's packets use (`moveOrInterpolateTo` around a small circle at sprint
  speed, `lerpHeadTo`, `swing` every 8 ticks, `animateHurt` every 30), so walking limbs,
  interpolation, swings and hurt tint are live. Use `side=45` for 2,025 bots.
- **Whole-loop timing:** besides `renderFrame`, `CrowdFrameTimerMixin` times `Minecraft.runTick`
  (packets + client ticks + frame, what the FPS counter sees) and logs p99, max, loops over 50 ms,
  and the six slowest loops split into ticks / frame / GC. `abLod=true` alternates LOD off/on with
  instancing on; `noLod=true` keeps it off; `shots=true` saves a LOD-on and LOD-off frame per scene.
  **Note:** `renderFrame` includes the frame limiter's sleep, and Minecraft's AFK limiter (30 FPS after
  a while without input) used to cap later rounds. The bench now sets the inactivity limit to
  "minimized".

## Measured results (3,600 bots, 854×480, RTX 3080, Ryzen 7 5800XT)

### Crowd LOD, combat scene (2026-11-06, 2,025 fighting bots, kit, 854×480)
Whole loop = `runTick` (packets, ticks, frame). The owner's own Minecraft was running alongside in
every run, so runs vary a lot. Compare rows within a run.

| Run | Mode | Render median | Loop median | Loop p99 | Loop max | Loops > 50 ms |
|---|---|---|---|---|---|---|
| First, no mods | vanilla | 79–80 ms | 85–87 ms | 130–152 ms | 135–168 ms | all |
| First, no mods | instancing | 31 ms | 33–36 ms | 54–77 ms | 68–109 ms | 4–24 / ~220 |
| A/B, no mods (3 rounds each) | instancing | 25–29 ms | 28–33 ms | 47–111 ms | 60–134 ms | 2–31 / ~300 |
| A/B, no mods | **instancing + LOD** | **14–17 ms** | **16–19 ms** | **30–43 ms** | **34–64 ms** | **0, 2, 0 / ~550** |
| LOD only, quieter machine, no mods (4 rounds) | instancing + LOD | 13.6–15.2 ms | 14.8–16.7 ms | 29–36 ms | 36–49 ms | 0 / ~610 |
| A/B, Sodium + IF + EC (3 rounds) | instancing | 37–42 ms | 41–47 ms | 101–120 ms | 117–133 ms | 70–96 / ~235 |
| A/B, Sodium + IF + EC | **instancing + LOD** | 22–26 ms | **25–29 ms** | 86–138 ms | 97–162 ms | 16–59 / ~340 |
| LOD only, Sodium + IF + EC, JFR on (2 rounds) | instancing + LOD | 14.7–15.3 ms | 16.3–17.1 ms | 29–50 ms | 64–120 ms | 1, 13 / ~1,400 |

LOD last frame: about 160 full, 680 updated, 1,160 replayed. Capture and replay cost 0.94–1.01 ms per
frame. The slow loops are inside the frame, not ticks (3–17 ms) or GC (0 ms in almost all). With
the mod set, two runs of the same build disagree by 2× on the tail (p99 86–138 vs 29–50 ms),
probably from the owner's game competing for the CPU. That needs a run on a quiet machine before
any conclusion. Remaining per-frame costs (JFR, LOD on): feature preparation and `tryAccept`, entity
extraction for full/updated bots, Sodium's `shouldRender` frustum test for all 2,000, and client ticks
(about 8% of the render thread, per tick; equipment and attribute checks per bot).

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
0. **Crowd LOD follow-ups (2026-11-06).** Target: no frame below 20 FPS with 2,000 fighting bots.
   Met in the bench without mods (0–2 loops over 50 ms per ~550). With Sodium + IF + EC, one run
   met it and one didn't. Re-measure on a quiet machine (owner's game closed), then on the owner's
   server. Ideas, roughly by expected gain: write replays straight into the mapped pose and instance
   buffers (saves a 2.3 MB copy, part of the ~1 ms capture/replay); a cheaper visibility test for
   replayed bots (Sodium's `shouldRender` wrapper runs for all 2,000); an adaptive tier controller
   driven by frame time, so slower machines and mod sets back off further; and tick LOD (risky:
   interpolation and swing/hurt timers count per tick).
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
