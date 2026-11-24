# Lumen

A Fabric client mod for native shader packs on Minecraft 26.3's Vulkan renderer (renderpearl). The `master` branch targets 26.2; see [the 26.3 port notes](docs/minecraft-26.3.md).
The current engine runs ordered fullscreen world passes before the HUD, with MRT,
HDR targets, mipmaps, temporal history, feedback, custom PNG textures, includes,
options/profiles, camera/world uniforms and depth snapshots. Native terrain
fragment overrides can also produce material buffers directly from chunk geometry,
on both vanilla and Sodium Vulkan draw paths. Directional sun/moon shadows render terrain, entities and block entities from an
independent light view, with colored/translucent maps, custom caster programs,
comparison sampling, mipmaps and shadow compute/composite passes.
Native entity, block-entity and first-person hand fragment stages can produce
their own material buffers while retaining Minecraft's animation and draw state.

**Full Solas support is still in development.**
Specialized shadow caster layouts and remaining Iris controls are tracked separately.
Loaded-world blockstate volumes now support off-camera voxelization, baked-model
tangents, animated PBR companions and additional environment inputs. Particle,
cloud and weather programs plus water deformation and layered refraction are
available. See [engine inputs](docs/engine-inputs.md) and the
[Solas source audit and support matrix](docs/solas-vulkan-support.md).
The [original-pack compatibility path](docs/original-pack-compatibility.md) now installs
live terrain, entity, block-entity, hand and shadow factories, with original resource
bindings and scalar custom uniforms. Full Solas visual compatibility remains under validation.

## Build and use

The [engine input reference](docs/engine-inputs.md) documents canonical blockstate
volumes, baked tangents, the environment UBO and special rendering programs.
`./gradlew runEngineSmoke` validates these inputs in a 65×65 world fixture,
including animated PBR uploads, dimensions, jitter and physical window resizing.

Use Java 25 and `./gradlew build` (Windows: `.\gradlew.bat build`). Gradle selects an
installed JDK 25 for its daemon (`gradle/gradle-daemon-jvm.properties`), even when `JAVA_HOME`
points to an older JDK. The installed-pack compatibility audit is opt-in:
`./gradlew test -PpackAuditDirectory=<shaderpacks folder>`. Install
`build/libs/lumen-1.0.jar` with Fabric Loader, Fabric API and Sodium 0.9.2 or newer
for the same Minecraft version. The 26.2 development build uses
`sodium-fabric-0.9.2+mc26.2.jar` from your Downloads folder for compilation and
`./gradlew runClient`. Override its location with `-Psodium_api_jar=<path-to-sodium.jar>`.
Install Sodium as a separate mod in player profiles.

Select Vulkan in Minecraft's video settings and restart. Confirm
`Lumen renderer: backend=Vulkan` in the log; the game can fall back to OpenGL.
Lumen shader packs require Vulkan. On 26.2 the settings UI was verified with Iris
1.11.4 and Sodium 0.9.2 installed together on Vulkan.

Lumen includes particle light caching, faster quad building, and compatible draw
batching with or without a shader pack. Vulkan also batches clears for animated GUI
items when several icons need updating. **Lumen Settings → Particles** lets you
limit quad particle render distance. The default is Unlimited. Fabric rejects
launches that include Lumen with standalone ImmediatelyFast or Particle Core.

`./gradlew runImmediateRenderingSmoke` checks draw boundaries and quad output,
captures animated icons, and logs timings for building 2,048 particle quads. Add
`-PimmediateBaseline` to run the same fixture with the new paths disabled.

Open **Video Settings → Lumen → Shader Packs** in Sodium's sidebar, beneath Iris
when installed. **Pack Settings** provides profiles, boolean toggles and numeric
options; edit values then press **Apply**. **Defaults** and profiles stage changes
until Apply. The pack screen uses a scrolling selection panel with a Shaders toggle,
Open Packs Folder and Apply/Cancel/Done controls. Reload is available through
`/lumen reload`. Press **K** in a world to toggle shaders off or restore the last
selected pack, including its saved options. Rebind **Lumen Shaders → Toggle Shaders**
in Minecraft's Controls screen. The remembered pack survives restarts. Selection is saved
on OpenGL too, but Lumen renders packs only after switching to Vulkan and restarting.

Menu selection saves the pack without starting GPU compilation. Joining a world
or server opens Lumen's shader loading screen first, then continues the join when
preparation finishes. **Cancel · Join without shaders** turns shaders off
and continues immediately; Escape has the same effect. The server connection starts
after preparation, so shader compilation cannot consume its connection timeout.

Shader changes and reloads after joining use the compiling screen too. It appears
before GPU work, shows progress and an estimated remaining time, and lets you
cancel to continue without shaders. Server keep-alive and ping replies continue
on the network thread during compilation. A single driver call can briefly pause
the animation; the estimate updates between compilation batches.

Dimension variants share compatible render targets, shadow maps, static textures
and PBR companions to reduce VRAM while retaining prepared shaders. Equivalent
native graphics pipelines are compiled once. Persistent Vulkan driver caches and
graphics/compute SPIR-V caches accelerate subsequent loads automatically; changing
the GPU or driver safely rebuilds the driver cache. Shader quality settings are
preserved. See [performance details](docs/performance.md).

In a world, `/lumen select Lumen-Example` enables a small color adjustment.
`Lumen-Graph-Test` is an intentionally artificial diagnostic pack exercising the
format 2 graph. Both install into `shaderpacks` on first launch, without
overwriting existing folders. The new `Lumen-Terrain` example demonstrates geometry
HDR, normal, albedo, light and depth buffers; use its profiles to inspect them.
No example is enabled automatically.

`Lumen-Shadows` is a directional terrain shadow example. Select it through the
pack UI or `/lumen select Lumen-Shadows`; its LIGHTING, VISIBILITY and DEPTH
profiles show lighting, the shadow mask and the raw map. See
[the shadow manifest and uniform ABI](docs/shadow-maps.md) for caster limits.

`Lumen-Shadow-Advanced` demonstrates colored glass, entity/block-entity casters,
custom vertex deformation, shadow MRTs, mipmaps, hardware comparisons and shadow
compute/composite stages. NORMAL and DISPLACED profiles exercise custom casters.
See the [Iris shadow comparison](docs/shadow-iris-parity.md) for remaining work.

`Lumen-Geometry` demonstrates entity, block-entity and hand material stages.
Its STAGES profile shows entities red, block entities green and the hand blue.
See [the geometry stage API and limits](docs/geometry-stages.md).

`Lumen-PBR` demonstrates stable material IDs, normal/specular companions and
UV-derived tangent frames across all four geometry stages. Its profiles inspect
IDs, normals, raw specular channels and tangents. See [the PBR interface](docs/pbr-materials.md).

`Lumen-Voxels` demonstrates compute-based colored HDR flood fill using a real
R8_UINT voxel volume and two RGBA16_FLOAT 3D light volumes. VOLUME shows lights
and an occluding wall; WORLD voxelizes visible terrain/glowstone fragments.
See [compute and voxel lighting](docs/compute-voxel-lighting.md) for the ABI and limits.

`Lumen-Water` demonstrates water/glass weighted transparency, separate nearest
surface depth/materials, refraction, absorption, Fresnel and underwater attenuation.
See [water and translucent materials](docs/water-translucency.md) for the native API.

Place folder or ZIP packs directly in `shaderpacks`. Commands:

- `/lumen list`, `/lumen select <folder or ZIP name>`, `/lumen off`
- `/lumen reload`, `/lumen status`, `/lumen capabilities`
- `/lumen options`, `/lumen option <name> <value>`, `/lumen profile <name>`

Pack names can contain spaces without quotes. Selection and per-pack options
persist in `config/lumen.properties`. Invalid shaders disable the renderer;
fix the pack and reload. Reload retires only Lumen pipelines through Minecraft's
deferred destruction and uses unique shader identifiers.

See [format 2 and the uniform ABI](docs/native-pack-format-v2.md), the
[complete graph example](examples/Lumen-Graph-Test/lumen.json), and the still
supported [format 1](docs/native-pack-format.md). See the
[terrain manifest and fragment ABI](docs/terrain-materials.md).

See [dimension preloading and rendering performance](docs/performance.md) for
cache behavior, loading/memory tradeoffs and measured verification results.

## Verification

`./gradlew runKeyBindingsSmoke` creates an isolated world and checks the default K
binding through Minecraft's key mapping handler, shader off/on restoration,
suppression while menus are open, and rebinding.

`./gradlew runGuiSmoke` opens an isolated Vulkan client and checks the sidebar,
pack selection, profiles, invalid-input rejection, defaults, reload, Off and return
navigation. Add Iris to `run-gui-smoke/mods` to test it alongside Sodium.
Screenshots and logs
are saved beneath `run-gui-smoke`.

`./gradlew build` runs automated tests covering native/legacy parsing, custom expressions, validation, include
and option handling, jitter, geometry interfaces, and compilation to SPIR-V through Minecraft's
Vulkan GLSL compiler.

`./gradlew runVulkanSmoke` starts an isolated development client with Vulkan
selected and exits after GPU readback. OpenGL fallback or missing success markers
fail the task. It checks the original color/depth example plus HDR preservation,
MRT, mips, temporal history, feedback, resize invalidation, settings reload and
world-depth preservation across a simulated hand-depth clear. Logs are in
`run-vulkan-smoke/logs/latest.log`.

`./gradlew runTerrainSmoke` creates a real test world and reads terrain HDR,
normal, albedo/light and depth buffers. It checks solid/cutout draws, native water
passthrough, render-target resize, clearing, settings, pack/resource reload and
invalid geometry shader recovery. The current terrain checks passed on the RTX
3080 both without Sodium and with Sodium 0.9.2+mc26.2. This is a controlled flat
world test; broader gameplay, physical window resize, jitter and full Solas
rendering still need validation. See the terrain document for details.

`./gradlew runShadowSmoke` checks real shadow depth and receiver GPU output,
off-camera terrain casters, reload, changing geometry and nighttime clearing.
See the shadow document for the test procedure and limitations.

`./gradlew runGeometrySmoke` checks real entity, chest, held-item and empty-hand
material output, shared MRT targets, settings, pack/resource reload, render-target
resize, removal clearing and Off. See the geometry document for stage limits.

`./gradlew runComputeSmoke` verifies complete 3D volumes against a CPU flood-fill
reference, compute/graphics barriers, HDR, trilinear sampling, 2D image atomics,
persistence/reset, camera movement, resize, real geometry stores, reloads and lamp
removal. It also reads original blockstate IDs through the GPU section table,
including distant loaded blocks and changed sections. Add Iris to `run-compute-smoke/mods`
to test it alongside Sodium.

`./gradlew runWaterSmoke` checks HDR blend order, real overlapping water/glass,
transmission, nearest depth/normals, opaque occlusion, optics/underwater, reload,
resize, hand/item priority, animated nether portals, clearing and Off.
Add Iris to `run-water-smoke/mods` to test it alongside Sodium.

`./gradlew runPbrSmoke` verifies real Vulkan material IDs, exact raw texture
channels, tangent frames including mirrored/degenerate UVs, resource companions,
reloads, profiles, held chest, resize and Off. Add Iris to `run-pbr-smoke/mods` to
test it alongside Sodium.

## References

The supplied Iris and Sodium folders contain compiled classes/resources, not
source checkouts. No Iris or Sodium implementation was copied into Lumen.
The original Solas folder is untouched. Its metadata inventory is reproducible
with `tools/audit-solas.ps1`; this does not translate the shader implementation.

Iris upstream: https://github.com/IrisShaders/Iris

