package org.enyo.lumen.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import java.io.IOException;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;
import org.enyo.lumen.client.pack.NativeShaderPack;
import org.enyo.lumen.client.pack.ShaderPackRepository;
import org.enyo.lumen.client.render.VulkanPackRenderer;
import org.enyo.lumen.client.render.FrameContext;
import org.enyo.lumen.client.render.ParticleOptions;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.state.GameRenderState;
import org.joml.Matrix4f;

public final class LumenShaderManager implements AutoCloseable {
    public static LumenShaderManager INSTANCE;
    private final ShaderPackRepository packs;
    private final LumenSettings settings;
    private VulkanPackRenderer renderer;
    private NativeShaderPack loadedPack;
    private String error;
    private boolean attemptedLoad;
    private boolean preparing;

    private volatile boolean singleDimension;
    private FrameContext worldContext;
    private record DimensionRenderer(NativeShaderPack pack, VulkanPackRenderer renderer) { }

    private final java.util.Map<String, DimensionRenderer> dimensionRenderers = new java.util.LinkedHashMap<>(4, .75f, true);
    private final java.util.Set<com.mojang.blaze3d.pipeline.RenderPipeline> terrainTemplates = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

    public LumenShaderManager() throws IOException {
        var loader = FabricLoader.getInstance();
        Path directory = loader.getGameDir().resolve("shaderpacks");
        packs = new ShaderPackRepository(directory);
        settings = new LumenSettings(loader.getConfigDir().resolve("lumen.properties"));
        singleDimension = settings.singleDimension();
        org.enyo.lumen.client.render.VegetationOptions.packCoverage=org.enyo.lumen.client.render.VegetationPackPolicy.supports(directory,settings.selectedPack());
        org.enyo.lumen.client.render.VegetationOptions.coverage=settings.vegetationCoverage();
        org.enyo.lumen.client.render.VegetationOptions.distance=settings.smallPlantDistance();
        org.enyo.lumen.client.crowd.CrowdOptions.configure(settings.playerInstancing(),settings.playerGlDedup(),settings.playerAttributeCache());
        org.enyo.lumen.client.crowd.CrowdOptions.configureNameTags(settings.playerNameTagOcclusion());
        org.enyo.lumen.client.crowd.CrowdOptions.configureLod(settings.playerCrowdLod());
        org.enyo.lumen.client.crowd.CrowdOptions.configureOcclusion(settings.playerCrowdOcclusion());
        org.enyo.lumen.client.diagnostics.StutterDiagnostics.thresholdNanos = settings.number("stutterLogMs", 50, 0, 10_000) * 1_000_000L;
        applyTuning();
        if (vCacheAffinityRequested() && cpuAffinity.supported()) {
            try {
                cpuAffinity.setEnabled(true);
            } catch (IOException failure) {
                LumenClient.LOGGER.warn("Could not apply saved Minecraft CPU affinity", failure);
            }
        }
    }

    public static final String CROWD_TARGET_FPS = "playerCrowdTargetFps", CROWD_THRESHOLD = "playerCrowdThreshold",
            PARALLEL_POSES = "playerParallelPoses", TICK_SHORTCUTS = "playerTickShortcuts", TRIMS = "playerTrims", CAPES = "playerCapes", SHIELDS = "playerShields", CROWD_TAGS = "playerCrowdTagDistance",
            TERRAIN_UPLOAD_BUDGET = "terrainUploadBudget", TERRAIN_DRAW_LISTS = "terrainDrawLists",
            TERRAIN_OCCLUSION = "terrainOcclusion";
    private static final String CPU_VCACHE_AFFINITY = "cpuVCacheAffinity";
    private final VCacheAffinity cpuAffinity = new VCacheAffinity();

    public boolean supportsVCacheAffinity() { return cpuAffinity.supported(); }
    public boolean vCacheAffinityRequested() { return settings.flag(CPU_VCACHE_AFFINITY, false); }
    public boolean vCacheAffinityEnabled() { return cpuAffinity.enabled(); }

    public void setVCacheAffinity(boolean enabled) throws IOException {
        boolean previous = vCacheAffinityRequested();
        settings.set(CPU_VCACHE_AFFINITY, enabled);
        try {
            cpuAffinity.setEnabled(enabled);
        } catch (IOException failure) {
            try {
                settings.set(CPU_VCACHE_AFFINITY, previous);
            } catch (IOException rollbackFailure) {
                failure.addSuppressed(rollbackFailure);
            }
            throw failure;
        }
    }
    public int crowdTargetFps() { return settings.number(CROWD_TARGET_FPS, 60, 0, 240); }
    public int crowdThreshold() { return settings.number(CROWD_THRESHOLD, 100, 10, 2000); }
    public int crowdTagDistance() { return settings.number(CROWD_TAGS, 0, 0, 64); }
    public boolean flag(String key) { return settings.flag(key, !TERRAIN_OCCLUSION.equals(key)); }
    public void setTuning(String key, Object value) throws IOException { settings.set(key, value); applyTuning(); }

    private void applyTuning() {
        ParticleOptions.setDistance(settings.number(ParticleOptions.DISTANCE_SETTING, 0, 0, ParticleOptions.MAX_DISTANCE));
        if (System.getProperty("lumen.crowd.targetFps") == null) org.enyo.lumen.client.crowd.CrowdBudget.targetFps = crowdTargetFps();
        if (System.getProperty("lumen.crowd.lodThreshold") == null) org.enyo.lumen.client.crowd.CrowdOptions.LOD_THRESHOLD = crowdThreshold();
        if (System.getProperty("lumen.crowd.tagDistance") == null) org.enyo.lumen.client.crowd.CrowdOptions.CROWD_TAG_DISTANCE = crowdTagDistance();
        org.enyo.lumen.client.crowd.CrowdOptions.PARALLEL_POSES = flag(PARALLEL_POSES) && !org.enyo.lumen.client.crowd.CrowdOptions.PARALLEL_POSES_FORCED_OFF;
        org.enyo.lumen.client.crowd.CrowdOptions.TICK_SHORTCUTS = flag(TICK_SHORTCUTS) && !org.enyo.lumen.client.crowd.CrowdOptions.TICK_SHORTCUTS_FORCED_OFF;
        org.enyo.lumen.client.crowd.CrowdOptions.TRIMS = flag(TRIMS) && !org.enyo.lumen.client.crowd.CrowdOptions.TRIMS_FORCED_OFF;
        org.enyo.lumen.client.crowd.CrowdOptions.CAPES = flag(CAPES) && !org.enyo.lumen.client.crowd.CrowdOptions.CAPES_FORCED_OFF;
        org.enyo.lumen.client.crowd.CrowdOptions.SHIELDS = flag(SHIELDS) && !org.enyo.lumen.client.crowd.CrowdOptions.SHIELDS_FORCED_OFF;
        org.enyo.lumen.client.render.TerrainOptions.UPLOAD_BUDGET = flag(TERRAIN_UPLOAD_BUDGET) && !org.enyo.lumen.client.render.TerrainOptions.UPLOAD_BUDGET_FORCED_OFF;
        org.enyo.lumen.client.render.TerrainOptions.DRAW_LISTS = flag(TERRAIN_DRAW_LISTS) && !org.enyo.lumen.client.render.TerrainOptions.DRAW_LISTS_FORCED_OFF;
        org.enyo.lumen.client.render.TerrainOptions.OCCLUSION = Boolean.parseBoolean(
                System.getProperty("lumen.terrain.occlusion", Boolean.toString(flag(TERRAIN_OCCLUSION))));
    }
    public boolean playerNameTagOcclusion(){return settings.playerNameTagOcclusion();}
    public boolean playerCrowdLod(){return settings.playerCrowdLod();}
    public boolean playerCrowdOcclusion(){return settings.playerCrowdOcclusion();}
    public void setPlayerCrowdOcclusion(boolean occlusion)throws IOException {
        settings.setPlayerCrowdOcclusion(occlusion);
        org.enyo.lumen.client.crowd.CrowdOptions.configureOcclusion(occlusion);
    }
    public void setPlayerCrowdLod(boolean lod)throws IOException {
        settings.setPlayerCrowdLod(lod);
        org.enyo.lumen.client.crowd.CrowdOptions.configureLod(lod);
    }
    public void setPlayerNameTagOcclusion(boolean occlusion)throws IOException {
        settings.setPlayerNameTagOcclusion(occlusion);
        org.enyo.lumen.client.crowd.CrowdOptions.configureNameTags(occlusion);
    }
    public boolean playerInstancing(){return settings.playerInstancing();}
    public boolean playerGlDedup(){return settings.playerGlDedup();}
    public boolean playerAttributeCache(){return settings.playerAttributeCache();}

    public void setPlayerRendering(boolean instancing,boolean glDedup,boolean attributeCache)throws IOException {
        settings.setPlayerRendering(instancing,glDedup,attributeCache);
        org.enyo.lumen.client.crowd.CrowdOptions.configure(instancing,glDedup,attributeCache);
    }
    public void setVegetation(boolean coverage,int distance)throws IOException {
        settings.setVegetation(coverage,distance);
        org.enyo.lumen.client.render.VegetationOptions.coverage=settings.vegetationCoverage();
        org.enyo.lumen.client.render.VegetationOptions.distance=settings.smallPlantDistance();
    }
    public boolean singleDimension() { return singleDimension; }
    public void setSingleDimension(boolean enabled) throws IOException {
        settings.setSingleDimension(enabled); singleDimension = enabled;
    }

    public ShaderPackRepository packs() { return packs; }
    public String selectedPack() { return settings.selectedPack(); }
    public void stageSelection(String fileName) throws IOException {
        if (Minecraft.getInstance().level != null) { requestSelection(fileName, Minecraft.getInstance().gui.screen()); return; }
        if (!selectedPack().equals(fileName)) { close(); attemptedLoad = false; error = null; }
        settings.select(fileName); vegetationPackChanged();
    }
    private void vegetationPackChanged() {
        var client=Minecraft.getInstance();
        boolean supported=org.enyo.lumen.client.render.VegetationPackPolicy.supports(client.gameDirectory.toPath().resolve("shaderpacks"),settings.selectedPack());
        if(supported==org.enyo.lumen.client.render.VegetationOptions.packCoverage)return;
        org.enyo.lumen.client.render.VegetationOptions.packCoverage=supported;

        if(!org.enyo.lumen.client.render.VegetationOptions.coverage)return;
        boolean swapped=false;
        try{swapped=org.enyo.lumen.client.render.VegetationAtlasSwap.apply(supported);}
        catch(RuntimeException failure){LumenClient.LOGGER.warn("Lumen could not switch plant mipmaps in place; reloading resources",failure);}
        if(!swapped)client.reloadResourcePacks();
    }
    public boolean needsJoinPreparation() {
        return VulkanPackRenderer.isVulkan() && !selectedPack().isBlank() && renderer == null;
    }
    private static final java.util.concurrent.ExecutorService PACK_LOADING = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        var thread = new Thread(r, "Lumen pack loading"); thread.setDaemon(true);
        thread.setPriority(Thread.NORM_PRIORITY - 1); return thread;
    });
    private record PackVariant(String dimension, NativeShaderPack pack) { }
    public ShaderLoading beginJoinPreparation() { return new ShaderLoading(); }

    public boolean requestSelection(String fileName, net.minecraft.client.gui.screens.Screen returnScreen) throws IOException {
        if (selectedPack().equals(fileName) && renderer != null && error == null) return false;
        settings.select(fileName); vegetationPackChanged();
        if (Minecraft.getInstance().level == null) { close(); attemptedLoad = false; return false; }
        return requestPreparation(returnScreen);
    }
    private boolean distantHorizonsEnabled = org.enyo.lumen.client.compat.DistantHorizonsCompat.renderingEnabled();

    public void checkDistantHorizons() {
        boolean enabled = org.enyo.lumen.client.compat.DistantHorizonsCompat.renderingEnabled();
        if (enabled == distantHorizonsEnabled) return;
        distantHorizonsEnabled = enabled;
        if (preparing || renderer == null || loadedPack == null || loadedPack.legacy() == null) return;
        try { requestReload(Minecraft.getInstance().gui.screen()); }
        catch (IOException exception) { LumenClient.LOGGER.warn("Lumen could not reload after Distant Horizons was toggled", exception); }
    }
    public boolean requestReload(net.minecraft.client.gui.screens.Screen returnScreen) throws IOException {
        vegetationPackChanged();
        if (selectedPack().isBlank()) { off(); return false; }
        packs.invalidate(selectedPack());
        if (Minecraft.getInstance().level == null) { close(); attemptedLoad = false; return false; }
        return requestPreparation(returnScreen);
    }
    private boolean requestPreparation(net.minecraft.client.gui.screens.Screen returnScreen) {
        if (!VulkanPackRenderer.isVulkan()) return false;
        preparing = true; attemptedLoad = true;
        var client = Minecraft.getInstance();
        client.gui.setScreen(new org.enyo.lumen.client.gui.ShaderLoadingScreen(() -> client.gui.setScreen(returnScreen), false));
        return true;
    }
    public void abandonPreparation() { preparing = false; close(); attemptedLoad = false; }
    public boolean stagePackOptions(NativeShaderPack pack, java.util.Map<String,String> values,
            net.minecraft.client.gui.screens.Screen returnScreen) throws IOException {
        var checked = new java.util.LinkedHashMap<String,String>();
        for (var entry : values.entrySet()) {
            var definition = pack.options().get(entry.getKey());
            if (definition == null) throw new IOException("Unknown option: " + entry.getKey());
            try { checked.put(entry.getKey(), definition.validate(entry.getValue())); }
            catch (IllegalArgumentException e) { throw new IOException(entry.getKey() + ": " + e.getMessage(), e); }
            if (pack.legacy() != null) {
                var choices = pack.legacy().choices().get(entry.getKey());
                if (choices != null && !choices.contains(checked.get(entry.getKey()))) throw new IOException("Invalid choice for " + entry.getKey());
            }
        }
        boolean selected = selectedPack().equals(pack.fileName());
        if (checked.equals(pack.optionValues())) {
            return selected && renderer == null && Minecraft.getInstance().level != null && requestPreparation(returnScreen);
        }
        settings.setOptions(pack.fileName(), checked);
        if (!selected) return false;
        if (Minecraft.getInstance().level == null) { close(); attemptedLoad = false; return false; }
        return requestPreparation(returnScreen);
    }
    public final class ShaderLoading implements AutoCloseable {
        private final long started=System.nanoTime();
        private volatile boolean cancelled;
        private final java.util.List<DimensionRenderer> prepared = new java.util.ArrayList<>();
        private final java.util.concurrent.CompletableFuture<java.util.List<PackVariant>> sources;
        private java.util.List<PackVariant> variants;
        private VulkanPackRenderer candidate;
        private final org.enyo.lumen.client.render.GpuResourceDomain resources=new org.enyo.lumen.client.render.GpuResourceDomain();
        private int index;
        private boolean installed;
        private final String initialDimension;
        private final String fileName;
        private final java.util.Map<String, String> options;
        /** Options left after dropping stale ones on the loader thread; saved on the render thread at install. */
        private volatile java.util.Map<String, String> cleanedOptions;
        private final ShaderLoadingActivity activity = ShaderLoadingActivity.begin();
        private ShaderLoading() {
            preparing = true;
            initialDimension = currentDimension();
            fileName = selectedPack();
            options = java.util.Map.copyOf(settings.options(fileName));

            LumenShaderManager.this.close();
            sources = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                try {
                    var result = new java.util.ArrayList<PackVariant>();
                    var pack = loadWithValidOptions(fileName, options, initialDimension, cleaned -> cleanedOptions = cleaned);
                    var activeOptions = pack.optionValues();
                    result.add(new PackVariant(initialDimension, pack));
                    if (pack.legacy() != null) for (String dimension : java.util.List.of("minecraft:overworld", "minecraft:the_nether", "minecraft:the_end")) {
                        if (dimension.equals(initialDimension)) continue;
                        if (cancelled) return java.util.List.of();
                        if (singleDimension) break;
                        result.add(new PackVariant(dimension, packs.load(fileName, activeOptions, dimension)));
                    }
                    return result;
                } catch (IOException e) { throw new java.util.concurrent.CompletionException(e); }
            }, PACK_LOADING);
        }
        public String message() {
            if (variants == null) return "Reading " + selectedPack();
            return Math.min(index + 1, total()) + " / " + total() + (total() == 1 ? " dimension · " : " dimensions · ") + (candidate == null ? "Preparing resources" : candidate.preloadPhase());
        }
        public float progress() { return installed ? 1 : variants == null ? 0 : .08f + .92f * Math.min(1, (index + (candidate == null ? 0 : candidate.preloadProgress())) / total()); }

        private int total() { return singleDimension ? Math.min(variants.size(), Math.max(1, index)) : variants.size(); }
        public boolean advance() {
            if (cancelled) return false;
            if (variants == null) { if (!sources.isDone()) return false; variants = sources.join(); }
            if (index < total()) {
                if (candidate == null) candidate = new VulkanPackRenderer(variants.get(index).pack(),resources);
                if (!candidate.preloadStep()) return false;
                prepared.add(new DimensionRenderer(variants.get(index).pack(), candidate)); candidate = null;
                if (++index < total()) return false;
            } else if (candidate != null) { candidate.close(); candidate = null; }
            LumenShaderManager.this.close();
            for (int i = 0; i < prepared.size(); i++) dimensionRenderers.put(variants.get(i).dimension(), prepared.get(i));
            // Save the cleaned options unless they were edited while this load ran, so the warning doesn't repeat every load.
            var cleaned = cleanedOptions;
            if (cleaned != null && options.equals(settings.options(fileName))) {
                try { settings.setOptions(fileName, cleaned); }
                catch (IOException exception) { LumenClient.LOGGER.warn("Could not save cleaned options for {}", fileName, exception); }
            }
            renderer = prepared.getFirst().renderer(); loadedPack = prepared.getFirst().pack();
            loadedDimension = variants.getFirst().dimension(); attemptedLoad = true; error = null; installed = true;
            preparing = false; activity.close();
            if(((org.enyo.lumen.mixin.client.GpuDeviceAccessor)RenderSystem.getDevice()).lumen$getBackend() instanceof org.enyo.lumen.client.render.NativePipelineCache cache)cache.lumen$saveDriverCache();
            LumenClient.LOGGER.info("Lumen shared dimension resources: {} MiB duplicate target allocations avoided, {} static textures reused, {} PBR sets reused",resources.reusedBytes()/1048576,resources.reusedAssets(),resources.reusedMaterials());
            LumenClient.LOGGER.info("Lumen prepared {} dimensions in {} ms; shaders ready", prepared.size(),(System.nanoTime()-started)/1_000_000);
            return true;
        }
        @Override public void close() {
            cancelled = true; sources.cancel(false);
            preparing = false; activity.close();
            if (installed) return;
            if (candidate != null) { candidate.close(); candidate = null; }
            prepared.forEach(entry -> entry.renderer().close()); prepared.clear();
        }
    }

    @FunctionalInterface private interface CleanedOptions { void accept(java.util.Map<String, String> cleaned) throws IOException; }

    private NativeShaderPack loadWithValidOptions(String fileName, java.util.Map<String, String> persisted, String dimension, CleanedOptions onCleaned) throws IOException {
        try {
            return packs.load(fileName, persisted, dimension);
        } catch (IOException failure) {
            if (persisted.isEmpty()) throw failure;
            NativeShaderPack defaults;
            try { defaults = packs.load(fileName, java.util.Map.of(), dimension); }
            catch (IOException ignored) { throw failure; }
            var cleaned = new java.util.LinkedHashMap<String, String>();
            for (var entry : persisted.entrySet()) {
                var definition = defaults.options().get(entry.getKey());
                if (definition == null) continue;
                String valid;
                try { valid = definition.validate(entry.getValue()); }
                catch (IllegalArgumentException ignored) { continue; }
                if (defaults.legacy() != null) {
                    var choices = defaults.legacy().choices().get(entry.getKey());
                    if (choices != null && !choices.contains(valid)) continue;
                }
                cleaned.put(entry.getKey(), valid);
            }
            LumenClient.LOGGER.warn("Dropped stale saved options for {} ({}); kept {} valid option(s)", fileName, failure.getMessage(), cleaned.size());
            var pack = cleaned.isEmpty() ? defaults : packs.load(fileName, cleaned, dimension);
            onCleaned.accept(cleaned); // only once the cleaned options are known to load
            return pack;
        }
    }

    public NativeShaderPack selectedPackInfo() throws IOException {
        return settings.selectedPack().isBlank() ? null : packInfo(settings.selectedPack());
    }
    public NativeShaderPack packInfo(String fileName) throws IOException {
        return loadWithValidOptions(fileName, settings.options(fileName), "minecraft:overworld", cleaned -> settings.setOptions(fileName, cleaned));
    }
    public void applyOptions(java.util.Map<String, String> values) throws IOException {
        var pack = selectedPackInfo();
        if (pack == null) throw new IOException("Select a shader pack first.");
        applyPackOptions(pack.fileName(), values);
    }
    public void applyPackOptions(String fileName, java.util.Map<String, String> values) throws IOException {
        var pack = packInfo(fileName);
        var checked = new java.util.LinkedHashMap<String, String>();
        for (var entry : values.entrySet()) {
            var definition = pack.options().get(entry.getKey());
            if (definition == null) throw new IOException("Unknown option: " + entry.getKey());
            try { checked.put(entry.getKey(), definition.validate(entry.getValue())); }
            catch (IllegalArgumentException exception) { throw new IOException(entry.getKey() + ": " + exception.getMessage(), exception); }
        }

        if(checked.equals(pack.optionValues())){
            if(settings.selectedPack().equals(fileName)&&renderer==null&&VulkanPackRenderer.isVulkan()&&Minecraft.getInstance().level!=null)reload();
            return;
        }
        boolean selected=settings.selectedPack().equals(fileName);
        var validated=packs.load(fileName,checked,selected?currentDimension():"minecraft:overworld");
        settings.setOptions(pack.fileName(), checked);

        if(selected) {
            if (Minecraft.getInstance().level == null) { close(); attemptedLoad = false; }
            else replace(validated);
        }
    }
    public VulkanPackRenderer activeRenderer() { return preparing ? null : renderer; }
    public boolean translucentEnabled() { return ready()&&renderer.translucentEnabled(); }
    public boolean translucentSurfaceEnabled() { return ready()&&renderer.translucentSurfaceEnabled(); }

    public String status() {
        String backend = RenderSystem.tryGetDevice() == null ? "not initialized" : RenderSystem.getDevice().getDeviceInfo().backendName();
        if (!VulkanPackRenderer.isVulkan()) return "Lumen inactive on " + backend + ". Select Vulkan in Minecraft's video settings; use Iris for OpenGL.";
        if (error != null) return "Lumen disabled: " + error;
        if(renderer!=null&&!renderer.preparationComplete())return "Lumen: preparing shaders…";
        return loadedPack == null ? "Lumen: Vulkan active; no shader pack selected." : "Lumen: " + loadedPack.name() + " on " + backend;
    }

    public void select(String fileName) throws IOException {
        RenderSystem.assertOnRenderThread();
        NativeShaderPack pack = loadWithValidOptions(fileName, settings.options(fileName), currentDimension(), cleaned -> settings.setOptions(fileName, cleaned));
        if(pack==loadedPack&&renderer!=null&&error==null)return;
        settings.select(fileName); vegetationPackChanged();

        try { replace(pack); }
        catch (RuntimeException exception) { fail(exception); }
    }

    public void reload() throws IOException {
        RenderSystem.assertOnRenderThread();
        vegetationPackChanged();
        if (settings.selectedPack().isBlank()) { off(); return; }
        packs.invalidate(settings.selectedPack());
        String selected = settings.selectedPack();
        replace(loadWithValidOptions(selected, settings.options(selected), currentDimension(), cleaned -> settings.setOptions(selected, cleaned)));
    }

    private void replace(NativeShaderPack pack) {
        try (var activity = ShaderLoadingActivity.begin()) { replaceBlocking(pack); }
    }
    private void replaceBlocking(NativeShaderPack pack) {
        long started = System.nanoTime();
        var resources=new org.enyo.lumen.client.render.GpuResourceDomain();
        VulkanPackRenderer replacement = null;
        if (VulkanPackRenderer.isVulkan()) {
            VulkanPackRenderer candidate = new VulkanPackRenderer(pack,resources);
            try {
                candidate.preload();
                replacement = candidate;
            } catch (RuntimeException exception) {
                candidate.close();
                throw exception;
            }
        }
        close();
        renderer = replacement;
        error = null;
        attemptedLoad = true;
        loadedPack = pack;
        loadedDimension = currentDimension();
        if (renderer != null && pack.legacy() != null) {
            // Track the active renderer even in single-dimension mode: switchDimension() only closes renderers it
            // finds in this map, so leaving it out leaked the renderer on the first dimension change.
            dimensionRenderers.put(loadedDimension, new DimensionRenderer(pack, renderer));
            if (!singleDimension) for (String dimension : java.util.List.of("minecraft:overworld", "minecraft:the_nether", "minecraft:the_end")) {
                if (dimensionRenderers.containsKey(dimension)) continue;
                VulkanPackRenderer candidate = null;
                try {
                    var variant = packs.load(pack.fileName(), pack.optionValues(), dimension);
                    candidate = new VulkanPackRenderer(variant,resources);
                    candidate.preload();
                    dimensionRenderers.put(dimension, new DimensionRenderer(variant, candidate));
                } catch (IOException | RuntimeException exception) {
                    if (candidate != null) candidate.close();
                    LumenClient.LOGGER.warn("Lumen could not preload dimension {}; will retry when entered", dimension, exception);
                }
            }
        }
        if(VulkanPackRenderer.isVulkan())((org.enyo.lumen.client.render.NativePipelineCache)((org.enyo.lumen.mixin.client.GpuDeviceAccessor)RenderSystem.getDevice()).lumen$getBackend()).lumen$saveDriverCache();
        LumenClient.LOGGER.info("Lumen selected native pack {} (Vulkan active: {})", pack.name(), VulkanPackRenderer.isVulkan());
        if (!dimensionRenderers.isEmpty()) LumenClient.LOGGER.info("Lumen preloaded {} dimension renderers in {} ms; avoided {} MiB duplicate targets, reused {} static textures and {} PBR sets", dimensionRenderers.size(), (System.nanoTime() - started) / 1_000_000,resources.reusedBytes()/1048576,resources.reusedAssets(),resources.reusedMaterials());
    }

    public void off() throws IOException {
        RenderSystem.assertOnRenderThread();
        preparing = false;
        settings.select(""); vegetationPackChanged();
        close();
        error = null;
        attemptedLoad = true;
    }

    public void toggle() throws IOException {
        if (!selectedPack().isBlank()) off();
        else {
            String previous = settings.lastSelectedPack();
            if (previous.isBlank()) throw new IOException("Select a shader pack in Video Settings first.");
            select(previous);
        }
    }
    public void requestToggle() throws IOException {
        if (!selectedPack().isBlank()) off();
        else {
            String previous = settings.lastSelectedPack();
            if (previous.isBlank()) throw new IOException("Select a shader pack in Video Settings first.");
            requestSelection(previous, null);
        }
    }
    public void requestOption(String name, String value) throws IOException {
        if (loadedPack == null || !loadedPack.options().containsKey(name)) throw new IOException("Unknown option: " + name);
        var values = new java.util.LinkedHashMap<>(loadedPack.optionValues()); values.put(name, value);
        stagePackOptions(loadedPack, values, null);
    }
    public void requestProfile(String name) throws IOException {
        if (loadedPack == null || !loadedPack.profiles().containsKey(name)) throw new IOException("Unknown profile: " + name);
        var values = new java.util.LinkedHashMap<String,String>();
        loadedPack.options().forEach((key, definition) -> values.put(key, definition.defaultValue()));
        values.putAll(loadedPack.profiles().get(name));
        stagePackOptions(loadedPack, values, null);
    }

    private boolean ready() {
        if (preparing) return false;
        if (attemptedLoad && renderer == null) return false;
        if (!VulkanPackRenderer.isVulkan()) return false;
        if (!attemptedLoad) {

            if (Minecraft.getInstance().level == null) return false;
            attemptedLoad = true;
            if (!settings.selectedPack().isBlank()) {
                try { reload(); }
                catch (IOException | RuntimeException exception) { fail(exception); }
            }
        }
        return renderer != null;
    }

    public Matrix4f beginWorld(RenderTarget scene, Minecraft client, GameRenderState state, float partialTick) {
        if (!ready()) return null;
        if(loadedPack.legacy()!=null&&!loadedDimension.equals(currentDimension())){
            try{switchDimension(currentDimension());}
            catch(IOException|RuntimeException exception){fail(exception);return null;}
        }
        var projection = state.levelRenderState.cameraRenderState.projectionMatrix;
        var original = new Matrix4f(projection);
        var jitter = renderer.jitter();
        org.enyo.lumen.client.render.TemporalJitter.apply(projection, jitter, scene.width, scene.height);
        worldContext = FrameContext.capture(client, state, partialTick);
        worldContext.jitter().set(jitter);
        return original;
    }
    private String loadedDimension="minecraft:overworld";
    private void switchDimension(String dimension) throws IOException {
        long started = System.nanoTime();
        var next = dimensionRenderers.get(dimension);
        boolean reused = next != null;
        if (next == null) {
            var pack = packs.load(loadedPack.fileName(), loadedPack.optionValues(), dimension);
            var candidate = new VulkanPackRenderer(pack,renderer.resources());
            try {
                candidate.preload();
                candidate.preloadTerrainPipelines(java.util.List.copyOf(terrainTemplates));
            }
            catch (RuntimeException exception) { candidate.close(); throw exception; }
            next = new DimensionRenderer(pack, candidate);
            dimensionRenderers.put(dimension, next);
        }
        var previous = renderer;
        if (previous != null) previous.suspendWorld();
        renderer = next.renderer();
        loadedPack = next.pack();
        loadedDimension = dimension;
        worldContext = null;
        renderer.resetHistory();
        boolean previousTracked = previous != null && dimensionRenderers.values().stream().anyMatch(entry -> entry.renderer() == previous);
        while (dimensionRenderers.size() > (singleDimension ? 1 : 4)) {
            var oldest = dimensionRenderers.keySet().iterator().next();
            dimensionRenderers.remove(oldest).renderer().close();
        }
        // A renderer the map never held would otherwise be dropped without being closed.
        if (previous != null && previous != renderer && !previousTracked) previous.close();
        LumenClient.LOGGER.info("Lumen dimension {}: {} renderer in {} ms", dimension, reused ? "reused" : "prepared", (System.nanoTime() - started) / 1_000_000);
    }
    private static String currentDimension(){
        var level=Minecraft.getInstance().level;
        return level==null?"minecraft:overworld":level.dimension().identifier().toString();
    }

    public void renderShadows() {
        if (!ready()) return;
        try { renderer.renderShadows(); }
        catch (RuntimeException exception) { fail(exception); }
    }

    public void prepareWorld(RenderTarget scene, org.joml.Matrix4fc effectiveProjection) {
        if (!ready() || worldContext == null) return;

        worldContext.projection().set(effectiveProjection);
        org.enyo.lumen.client.render.BoatWaterMask.beginFrame(effectiveProjection,worldContext.view());
        try { renderer.prepareFrame(scene, worldContext); }
        catch (RuntimeException exception) { fail(exception); }
    }

    public com.mojang.blaze3d.systems.RenderPass terrainPass(com.mojang.blaze3d.systems.CommandEncoder encoder,
            java.util.function.Supplier<String> label, com.mojang.blaze3d.textures.GpuTextureView color,
            java.util.Optional<org.joml.Vector4fc> clearColor, com.mojang.blaze3d.textures.GpuTextureView depth,
            java.util.OptionalDouble clearDepth) {
        if (!ready()) return null;
        try { return renderer.terrainPass(encoder, label, color, clearColor, depth, clearDepth); }
        catch (RuntimeException exception) { fail(exception); return null; }
    }

    public void prepareTerrainPipelines(java.util.List<com.mojang.blaze3d.pipeline.RenderPipeline> pipelines) {
        if (ready()) try {
            var added = new java.util.ArrayList<com.mojang.blaze3d.pipeline.RenderPipeline>();
            for (var pipeline : pipelines) if (terrainTemplates.add(pipeline)) added.add(pipeline);
            if (!added.isEmpty()) for (var entry : dimensionRenderers.values()) entry.renderer().preloadTerrainPipelines(added);
            renderer.prepareTerrainPipelines(pipelines);
        }
        catch (RuntimeException exception) { fail(exception); }
    }

    public com.mojang.blaze3d.pipeline.RenderPipeline geometryPipeline(com.mojang.blaze3d.pipeline.RenderPipeline original,
            org.enyo.lumen.client.render.GeometryStage stage) {
        return geometryPipeline(original,stage,-1);
    }
    public com.mojang.blaze3d.pipeline.RenderPipeline geometryPipeline(com.mojang.blaze3d.pipeline.RenderPipeline original,org.enyo.lumen.client.render.GeometryStage stage,int materialId){
        if (ready()) try { return renderer.geometryPipeline(original, stage,materialId); }
        catch (RuntimeException exception) { fail(exception); }
        return original;
    }

    public com.mojang.blaze3d.systems.RenderPass geometryPass(com.mojang.blaze3d.pipeline.RenderPipeline pipeline,
            com.mojang.blaze3d.systems.CommandEncoder encoder, java.util.function.Supplier<String> label,
            com.mojang.blaze3d.textures.GpuTextureView color, java.util.Optional<org.joml.Vector4fc> clearColor,
            com.mojang.blaze3d.textures.GpuTextureView depth, java.util.OptionalDouble clearDepth) {
        if (!ready()) return null;

        try { return renderer.geometryPass(pipeline, encoder, label, color, clearColor, depth, clearDepth); }
        catch (RuntimeException exception) { fail(exception); return null; }
    }

    public void prepareMaterialTexture(net.minecraft.resources.Identifier id, net.minecraft.client.renderer.texture.AbstractTexture texture) {
        if (ready()) try { renderer.prepareMaterialTexture(id,texture); }
        catch (RuntimeException exception) { fail(exception); }
    }

    public boolean distantHorizonsActive() {
        if (!ready()) return false;
        try { return renderer.distantHorizonsActive(); } catch (RuntimeException exception) { fail(exception); return false; }
    }
    public void renderDistantHorizons(java.util.List<org.enyo.lumen.client.render.DistantHorizonsDraw> draws, boolean translucent) {
        if (ready()) try { renderer.drawDistantHorizons(draws, translucent); } catch (RuntimeException exception) { fail(exception); }
    }

    public void captureOpaque(RenderTarget scene) {
        if (ready()) try { renderer.captureOpaque(scene); } catch (RuntimeException exception) { fail(exception); }
    }

    public void captureWorld(RenderTarget scene) {
        if (ready()) try { renderer.captureWorld(scene); } catch (RuntimeException exception) { fail(exception); }
    }
    public void captureHand(RenderTarget scene) {
        if (ready()) try { renderer.captureHand(scene); } catch (RuntimeException exception) { fail(exception); }
    }

    public void render(RenderTarget scene) { render(scene, FrameContext.empty()); }

    public void renderWorld(RenderTarget scene) {
        if(worldContext==null||worldContext.worldIdentity()!=Minecraft.getInstance().level)return;
        render(scene, worldContext);
        worldContext = null;
    }

    private void render(RenderTarget scene, FrameContext context) {
        if (ready()) {
            try { renderer.render(scene, context); }
            catch (RuntimeException exception) { fail(exception); }
        }
    }

    public String options() {
        if (loadedPack == null) return "No pack selected.";
        return "Options: " + loadedPack.optionValues() + "; profiles: " + loadedPack.profiles().keySet();
    }

    public void option(String name, String value) throws IOException {
        if (loadedPack == null || !loadedPack.options().containsKey(name)) throw new IOException("Unknown option: " + name);
        String checked = loadedPack.options().get(name).validate(value);
        var values = settings.options(settings.selectedPack());
        values.put(name, checked);
        settings.setOptions(settings.selectedPack(), values);
        reload();
    }

    public void profile(String name) throws IOException {
        if (loadedPack == null || !loadedPack.profiles().containsKey(name)) throw new IOException("Unknown profile: " + name);
        settings.setOptions(settings.selectedPack(), loadedPack.profiles().get(name));
        reload();
    }

    private void fail(Exception exception) {
        close();
        error = exception.getMessage();
        LumenClient.LOGGER.error("Lumen disabled its shader pass after an error; use /lumen reload to retry", exception);
    }

    @Override
    public void close() {
        var owned = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<VulkanPackRenderer, Boolean>());
        if (renderer != null) owned.add(renderer);
        for (var entry : dimensionRenderers.values()) owned.add(entry.renderer());
        dimensionRenderers.clear();
        terrainTemplates.clear();
        owned.forEach(VulkanPackRenderer::close);
        renderer = null;
        loadedPack = null;
        worldContext = null;
    }
}
