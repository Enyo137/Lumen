# Distant vegetation

> **Note:** the `run*Smoke` Gradle tasks and the `client/dev` smoke-test classes were removed in commit e481b02. The smoke commands on this page are a record of past validation runs; they no longer exist in `build.gradle`. Check out a commit before e481b02 to run them.

Sodium remains enabled. These changes do not use Distant Horizons, alter position decoding, disable mipmaps, change global alpha thresholds, or add fragment texture samples.

## Rendering evidence (Minecraft 26.3 / Sodium 0.9.2)

The live flower-field fixture reports oxeye material **packed=5, mipped=true, alpha=HALF**. Material bit zero enables mips and bits one/two encode the cutoff. However, this Sodium version's active `block_layer_opaque.fsh` uses the pipeline `ALPHA_CUTOUT=0.5` define, not `_material_alpha_cutoff`. Do not infer active filtering from `chunk_material.glsl` alone.

`LevelRenderer` creates the terrain sampler with CLAMP_TO_EDGE on U/V, LINEAR minification/magnification, no explicit maximum LOD, and anisotropy 1 unless anisotropic filtering is selected. `u_BlockTex` is the block atlas with that sampler passed through `SodiumWorldRenderer.drawChunkLayer` and `ShaderChunkRenderer`. The fragment uses derivative-driven `sampleNearest`/`textureGrad`, or optional four-tap `sampleRGSS` with `textureLod`. RGSS and anisotropy can still change apparent coverage. Lumen leaves this sampler and its atlas shrink/isolation alone. The bundled oxeye model is `block/cross`, texture `block/oxeye_daisy`; its `.png.mcmeta` explicitly selects `strict_cutout`. Minecraft's mip generator uses its single coverage cutoff (strict-cutout uses 0.3), then alpha scaling and a 0.025 bias. Legacy Lumen programs default to GREATER 0.1, subject to pack overrides. These are different coverage tests.

Filtering/coverage is still a hypothesis for the user's shared visual artifact; an integration test completing does not establish its cause. The source-state stamp is preserved, with the position decoder's masking unchanged. `DistantSurface` is uninvolved.

## Settings

Sodium Video Settings has a **Vegetation** page. The Vulkan Shader Packs page also links it. Settings persist in `config/lumen.properties`:

| Setting | Default | Behavior |
| --- | --- | --- |
| `vegetationCoverage` | `true` | Correct eligible sprite mip alpha during loading. |
| `smallPlantDistance` | `0` | Off. UI choices: 160 (10 chunks), 192 (12 chunks), 256 (16 chunks), 96, 64, 48 blocks; nonzero file values clamp to 48..256. Plants disappear across the following 16-block band. |

Use **Apply and Reload Resources** after editing. The base mip and RGB remain untouched. Correction is per animation frame, within the sprite, and supports replacement resolutions and rectangular frame sheets. It handles binary-alpha AUTO and STRICT_CUTOUT sprites in the small-plant name list. Partially transparent art, nonzero alpha cutoff bias, MEAN/CUTOUT/DARK_CUTOUT strategies, unrelated sprites and arbitrary renamed/modded model textures retain their authored mips. Very small mips cannot encode both fractional coverages; the fallback chooses a conservative alpha cap only if it does not worsen either cutoff error, otherwise mean alpha. Thin stems can disappear once smaller than a texel; base silhouettes are preserved.

The fit integrates bilinear coverage at 0.1 and 0.5 over the full frame, fits a monotonic curve to both targets, and retains it only when it does not worsen either cutoff error against quantized mean alpha. The result is also bounded by the original renderer-generated alpha at each mip texel: the correction cannot add alpha coverage under positive-weight bilinear, trilinear or RGSS filtering. This conservative cap can undershoot target coverage at subtexel scales. This approximates filtering; it does not guarantee identical coverage under every mip blend, RGSS, anisotropy, cutoff, vertex alpha or displaced UV.

## Shader compatibility

Unknown shader packs use **vanilla mip generation**. The atlas is shared, so applying a 0.5 correction indiscriminately to authored alpha is unsafe. Packs may opt into the two-cutoff model in `shaders/shaders.properties`:

```properties
lumen.vegetationCoverage=dual-cutoff
```

This is an author contract: plant alpha must use the standard 0.1/0.5 coverage interpretation, without incompatible opacity modulation, blending, atlas sharing or displacement requirements. Other thresholds and custom alpha semantics must not opt in. Pack selection crossing this compatibility boundary schedules a resource reload to regenerate the atlas; returning to shaders off restores the native correction. This fallback preserves compatibility but **does not fix swelling inside unsupported packs**. No shader-pack alphaTest/material assignments are rewritten.

Early alpha rejection is a separate optimization. A strict straight-line grammar recognizes one existing texture sample followed by an RGB expression and unchanged sampled alpha. It inserts the authored comparison after that sample and retains the late test. It accepts only known pure math builtins, rejects unexpanded macros/includes, helper calls, additional texture reads, derivatives, control flow, alpha changes and side effects, and skips extended geometry/tessellation paths. Complex shaders retain the compatibility path. No generic second atlas sample is injected.

## Culling and attributes

Only named small flowers, short grass and fern qualify; leaves, crops, double plants and other blocks do not. Build-time classification uses five spare material bits (marker plus position hash). Existing state stamps, material cutoff/mipmap bits, light and animation attributes are retained. Public native-pack terrain flags expose only Sodium's original three bits.

Native Sodium rejects eligible vertices before its lightmap sample; Lumen terrain and shadow adapters also reject after authored position transforms. Rejected primitives have zero-area homogeneous positions, avoiding rasterization rather than relying on fragment discard. Vertex and draw submission costs remain. The static block hash distributes thresholds over 16 blocks, with no time noise, per-frame world scans, extra vertex storage, or distance-triggered chunk rebuilds. Distance is an approximation using undeformed camera-relative vertices; the transition can differ within a plant's width. It is spatial staggering, not temporal hysteresis. Legacy packs containing geometry/tessellation stages retain full plants in both visible and shadow passes, avoiding asymmetric removal. Native and ordinary legacy shadow adapters use the main camera distance, not light-space distance.

Quad reconstruction is generated for requested tangent, midpoint and center fields. Normals and material/state reconstruction are preserved. No baked attribute buffer is introduced. Lumen compiles with shaderc optimization level zero. The test compiler retained tangent work in the full fixture: 2,569 SPIR-V words versus 1,891 without tangent reconstruction. A driver may already eliminate some of this work. This measures code size, not GPU instructions executed or FPS.

## Reproduction and validation

`gradlew.bat runVegetationSmoke` creates an isolated seeded flat world, a fixed 25x32 flower/short-grass field at (0,100,0), and cameras 8/24/48/96 blocks from its front. It captures stationary and moving views, exercises a resource reload, requires Sodium, rejects DH and asserts oxeye correction actually ran. The fixture requests 12 chunks on client and server so distant cameras retain the field.

Optional properties:

```text
-PvegetationMips=0
-PvegetationCoverage=false
-PsmallPlantDistance=48
-PvegetationPacks=Lumen-Terrain,MakeUp-UltraFast-9.5g.zip
```

Put requested packs in `run-vegetation-smoke/shaderpacks` first. Shipped shader archives are never edited. Opt-in declarations used for testing belong only in isolated copies. Logs include actual oxeye materials, summed correction call elapsed time (including worker scheduling), and per-view mean/p95 frame intervals plus CPU render durations after settling. They are not GPU timestamps. Compare identical camera, sampler, mip count, resolution, pack and hardware; do not include chunk arrivals, compilation, reloads or screenshot readbacks in steady-state claims. Run Gradle builds and clients sequentially: recompiling shared class directories while a client is running invalidates its results.

For diagnostic mip comparisons change Minecraft mipmap levels and reload; restore the matched baseline afterwards. A Lumen-removed run requires a separate profile because this fixture is supplied by Lumen. Visual motion quality, pack-specific shadows, high-resolution/animated resource packs and driver-dependent filtering need manual comparison beyond the automated assertions.

## Executed checks — 17 October 2026

The full Gradle build passed: 234 tests, no failures, one skip. Focused regression checks cover coverage at both cutoffs, conservative alpha bounds, RGB/base preservation, rectangular frame sheets, repeatability, partial-alpha fallback, explicit pack opt-in, settings persistence, early-rejection translation/compilation and unsafe-shader fallbacks. Adapter tests compile the reconstructed geometry; native culling is stripped before pack adaptation so authored vertex work receives complete inputs.

The isolated RTX 3080 / Vulkan / Minecraft 26.3 / Sodium 0.9.2 client completed stationary and moving-camera scenes at all four distances, with DH absent:

| Recorded run | Coverage | Culling | Mips | Result |
| --- | --- | --- | --- | --- |
| Native baseline | off | off | 4 | Scene and reload PASS |
| Native bounded coverage | on | off | 4 | Scene, actual oxeye correction and reload PASS |
| Native + opted-in Lumen-Terrain + unmodified MakeUp UltraFast 9.5g | on where compatible | 48–64 blocks | 4 | Scene, shader/shadow execution and reload PASS |
| Native filtering diagnostic | off | off | 0 | Scene and reload PASS; GPU atlas view asserted to contain exactly one mip level before every view |

Selected 8-, 24- and 96-block screenshots were inspected. They show nearby plants retained and distant plants removed while ground remains, in native and MakeUp rendering. The coverage-only image differs only slightly from the stock baseline; this fixture **does not establish that the user's swelling artifact is cured or that mip coverage is its sole cause**. Moving-camera views were exercised and captured, but no frame-by-frame motion-quality certification was performed. Final adapter compatibility guards have regression/compilation coverage; the complete shader visual matrix was not repeated after those guards.

Measured load work in the bounded native run was **65.4 ms summed elapsed inside correction calls across initial loading and a reload**, over eligible sprites (eight oxeye mip levels processed across those loads). This is neither complete texture-load wall time nor steady-state frame cost. Chunk-build cost was not separately quantified.

The bounded native 96-block stationary sample recorded 4,789 frames with mean interval **0.623 ms**, p95 **1.154 ms**, and CPU-side render-call elapsed **0.146 ms**. These are diagnostic samples from a tiny synthetic scene, not GPU timestamp measurements. Native baseline runs suffered different chunk/server pacing, and the initial MakeUp matrix hit the background frame limiter; those comparisons cannot support an FPS speedup claim. The fixture now refreshes input activity for each measurement phase. **No reliable FPS gain is established.** SPIR-V size reduction remains the measured attribute-generation result.

The client logged a Vulkan swapchain-out-of-date exception after its PASS marker and `Stopping!`; Gradle returned success. No equivalent exception occurred during the captured scene checks. This shutdown behavior was recorded rather than treated as visual validation.

Runtime checks did not cover OpenGL, RGSS/anisotropy variants, actual animated/high-resolution resource packs, every shader pack, or a Lumen-removed baseline. Animated/frame isolation has automated CPU coverage. UI options compile and settings persistence is tested; the new page was not manually clicked through. Unknown shader packs deliberately retain vanilla mips, and packs with geometry/tessellation stages retain full plants in both visible/shadow passes. Full shader-specific shadow parity and the original user's resource-pack scene remain unverified.

Local capture evidence for this workspace: [stock native, 24 blocks](../.work/vegetation-baseline/screenshots/0002_vegetation-off-24-still.png), [bounded coverage, 24 blocks](../.work/vegetation-coverage/screenshots/0002_vegetation-off-24-still.png), [native culling, 96 blocks](../.work/vegetation-corrected-cull48/screenshots/0006_vegetation-off-96-still.png), and [MakeUp culling, 96 blocks](../.work/vegetation-corrected-cull48/screenshots/0022_vegetation-MakeUp_UltraFast_9_5g_zip-96-still.png). Logs and the mipmaps-off captures are alongside them under `.work/vegetation-*`. The final focused run passed all 29 selected tests after the safety guards and configuration updates.

## Sodium Extra launch regression (2026-10-19)

The native vegetation source hook previously used a cancellable `@Inject` at
`ShaderManager.Configs.getShader` RETURN. Even with culling off, setting the
unchanged vertex return value cancelled the method before Sodium Extra's return
modifier ran. Sodium Extra 0.9.4 then added fragment fog inputs at locations 4/5
without the matching vertex outputs. This reproduced the reported
`solid_terrain` missing-output-at-location-5 launch failure with only Lumen,
Sodium 0.9.2 and Sodium Extra installed. The later missing-source messages are
subsequent fallback failures, not missing files in the Sodium JAR.

The hook now uses MixinExtras `@ModifyReturnValue`, allowing the native source
transformations to compose. The vegetation integration scene also checks that
both stages retain Sodium Extra's planar and cylindrical fog varyings when that
mod is present. This regression requires a mixed-mod runtime check; source-only
culling tests did not exercise the cancelling injection.

Executed regression checks: the unchanged hook reproduced the exact location-5
error in `.work/sodium-extra-before.log`. With the composable hook,
`runVegetationSmoke -PsmallPlantDistance=0` passed, and
`runVegetationSmoke -PsmallPlantDistance=160 -PvegetationPacks=Lumen-Terrain,MakeUp-UltraFast-9.5g.zip`
passed with Sodium Extra 0.9.4 left in the isolated profile's mods directory.
These exercised shaders off, native and legacy packs, stationary/moving cameras,
and resource reload. Logs: `.work/sodium-extra-fixed-off.log` and
`.work/sodium-extra-fixed-on.log`. This validates the reproduced integration
failure; it is not a test of every mod in the installed Modrinth profile.
