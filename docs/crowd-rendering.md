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
  part-local space (the same `Vertex.worldX/Y/Z`, UV and face normal that `Cube.compile` uses). The part
  index is stored in the `UV2` slot. Wide and slim are separate meshes (keyed by model instance).
- **Per bot per frame**: vanilla `setupAnim` runs as normal. `PlayerMesh.writeParts` then walks the part
  tree exactly like `ModelPart.render` (visible, has content, `translateAndRotate`, `skipDraw`) and
  writes each part's 3×4 model matrix, normal matrix and the `trustedNormals` flag. A per-instance header
  holds atlas slot, light, overlay and tint. Layout: `HEADER = 3` texels + `6` per part, stride 81 for
  players. Hidden parts get zero matrices, which makes them degenerate, so nothing is drawn, just as in
  vanilla.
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

### Switches
`-Dlumen.crowd.disable=true` disables everything. Individual switches:
`-Dlumen.crowd.disableInstancing`, `-Dlumen.crowd.disableGlDedup`, `-Dlumen.crowd.disableAttributeCache`
(`CrowdOptions`, mutable at runtime for A/B tests).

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
  `scenes=plain,kit`, `side`, `ticks`, `mode=optimised` (profile one mode), `skip`, `debug` (dumps the
  atlas and the first instance's data).
- JFR is the profiler of choice (`-XX:StartFlightRecording=...`). On 26.3 the render thread is named `main`.
  **Also read native samples** (`jdk.NativeMethodSample`): GPU/driver stalls only show up there. The
  first `DynamicGpuDataStorageMapped.writeData` map of a frame blocks when the GPU is behind.
- Loading the owner's real mods: `-Dfabric.addMods=<jar>;<jar>`. Copy `.disabled` jars somewhere first.

## Measured results (3,600 bots, 854×480, RTX 3080, Ryzen 7 5800XT)
Pixel equivalence for instancing: **plain scene, 15 of 409,920 pixels differ, 4 by more than 8/255**
(float rounding at a few edges). **Kit scene, 0 differ.** The same holds with Sodium loaded.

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
1. **Instance armour and held items.** These are what's left in the kit scene. Armour uses
   `HumanoidArmorModel`-style models through `HumanoidArmorLayer`/`EquipmentLayerRenderer` with
   *shared* textures (no atlas needed; batch per texture). Trims and glint are extra layers. Swords are
   static `BakedQuad` lists from `ItemFeatureRenderer`, so instance per quad list with a per-instance
   pose. The same eligibility discipline applies: anything unusual stays vanilla.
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
