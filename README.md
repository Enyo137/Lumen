# Lumen

A Fabric client performance mod for Minecraft 26.2 (with a 26.3 port tracked in [docs/minecraft-26.3.md](docs/minecraft-26.3.md)) built to raise FPS, eliminate frame-time spikes, and reduce input latency alongside Sodium. Lumen also includes an in-development Vulkan shader pack engine.

## Input Latency & Frame Pacing

- **Instant Input**: Vanilla Minecraft only processes key and mouse presses (attack, use, pick block, hotbar, drop, swap hands, inventory, chat, perspective) on the 20 Hz client tick, adding up to 50 ms of latency. Lumen handles presses on the first rendered frame after they arrive, using the current frame's crosshair target, while keeping held-button repeats, mining progress, and movement tick-aligned. Configure via `instantInput=false` in `config/lumen.properties` or `-Dlumen.input.tickAligned=true`.
- **500 FPS Framerate Ceiling**: Raises the Max Framerate slider from vanilla's 250 FPS cap to 500 FPS (in 10 FPS steps, plus Unlimited) so high-refresh-rate monitors (e.g., 320 Hz / 360 Hz / 480 Hz) can be matched directly.
- **Stutter Diagnostics**: Automatically logs frames over `stutterLogMs` (default `50` ms, `0` to disable) in `latest.log` with a per-phase breakdown and likely cause (GC pauses, shader pipeline compiles, GPU/driver waits, client ticks, packet/chunk bursts, or OS scheduling).
- **In-Game JFR Profiling**: `/lumen record [seconds]` captures a Java Flight Recorder profile (default 30 s, 5–300 s) for diagnosing frame-time bottlenecks.

## FPS & Rendering Optimizations

All performance settings are accessible under **Video Settings → Lumen** (in Sodium's sidebar) or via Mod Menu, and persist in `config/lumen.properties`.

### Terrain & CPU (with Sodium)
- **Spread Chunk Uploads**: Budgets predicted terrain upload time to 0.5–2 ms per frame instead of 10+ ms, smoothing out frame spikes while loading chunks.
- **Faster Terrain Draw Lists**: Tracks non-empty terrain regions during frame preparation so empty regions are skipped, especially effective at high render distances.
- **Experimental Terrain Occlusion**: Optional Vulkan occlusion testing for hidden solid terrain batches while the camera is still (`Terrain → Terrain occlusion`).
- **Ryzen X3D V-Cache Pinning (Windows)**: On dual-CCD AMD Ryzen X3D processors, optionally pins the Minecraft process to the V-Cache CCD (`Terrain → CPU cores`).

### Large-Crowd Player Rendering
Designed to keep frame times smooth even with hundreds or thousands of players in view:
- **GPU-Instanced Players**: Batches player bodies, armor, armor trims, capes, shields, held items, and glint into instanced draws once enough players are in view.
- **Parallel Posing**: Computes player model animations and part matrices across worker threads.
- **Crowd LOD & Occlusion**: Reduces animation update rates and skips distant name tags/shadows in dense crowds, and freezes or culls players completely hidden behind other players.
- **Name-Tag Occlusion & Attribute Caching**: Hides see-through name tags behind instanced player bodies and caches entity attribute lookups.
- **Tick & Collision Shortcuts**: Fast paths for per-player equipment checks, client spawner proximity checks, and entity interpolation collision scans.

### Particles, Entities, GUI & Vegetation
- **Immediate Rendering & Particles**: Particle light caching, faster quad building, compatible draw batching, batched Vulkan clears for animated GUI item icons, and a configurable quad particle render distance (**Lumen Settings → Particles**). Fabric rejects launches combining Lumen with standalone ImmediatelyFast or Particle Core.
- **Dropped Item LOD**: Reduces visual stack copies on distant dropped items without affecting gameplay or item simulation.
- **Distant Vegetation**: Coverage-preserving mipmaps for small plants (swapped in-place without a full resource reload) and an optional small-plant distance limit (**Lumen Settings → Vegetation**).

## Vulkan Shader Packs (In Development)

Lumen also contains an experimental native Vulkan shader pack engine and an Iris/OptiFine compatibility layer (still under active development and not the primary focus of the mod).

- Open **Video Settings → Lumen → Shader Packs**, or place folder/ZIP packs in `shaderpacks` and use `/lumen select <name>`, `/lumen off`, `/lumen reload`, `/lumen options`, or press **K** (rebindable under **Controls → Lumen Shaders**).
- Requires Minecraft's **Vulkan** graphics backend; shader compilation runs behind a cancelable loading screen with persistent SPIR-V and driver pipeline caches.
- Bundled example packs (`Lumen-Example`, `Lumen-Terrain`, `Lumen-Shadows`, `Lumen-Shadow-Advanced`, `Lumen-Geometry`, `Lumen-PBR`, `Lumen-Voxels`, `Lumen-Water`, `Lumen-Graph-Test`) are installed into `shaderpacks` on first launch and disabled by default.
- Technical documentation lives in `docs/` (see [docs/performance.md](docs/performance.md), [docs/terrain-performance.md](docs/terrain-performance.md), [docs/dropped-items.md](docs/dropped-items.md), [docs/distant-vegetation.md](docs/distant-vegetation.md), and [docs/native-pack-format-v2.md](docs/native-pack-format-v2.md)).

## Building & Installing

Requires **Java 25** and **Sodium 0.9.2+** for Minecraft 26.2.

```bash
./gradlew build
# Windows:
.\gradlew.bat build
```

Gradle automatically selects an installed JDK 25 via `gradle/gradle-daemon-jvm.properties`. By default, development builds look for `sodium-fabric-0.9.2+mc26.2.jar` in your `Downloads` folder; override with `-Psodium_api_jar=<path-to-sodium.jar>`.

Install the built `build/libs/lumen-1.0.jar` alongside Fabric Loader, Fabric API, and Sodium.
