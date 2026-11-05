package org.enyo.lumen.client.render;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryStack;

final class FrameUniforms implements AutoCloseable {
    private GpuBuffer frame, pass, camera, world;
    private EnvironmentInputs environmentInputs;
    private LegacyCustomUniforms custom;
    private LegacyFrameInputs legacy;
    private boolean legacyEnabled;
    private boolean depthRequired=true;
    private LegacyMaterialMap legacyMaterials;
    void configure(org.enyo.lumen.client.pack.NativeShaderPack pack){
        legacyEnabled=pack.legacy()!=null;
        if(legacyEnabled)legacyMaterials=new LegacyMaterialMap(pack.legacy().properties());
        if(pack.legacy()!=null&&pack.legacy().properties().keySet().stream().anyMatch(k->k.startsWith("uniform.")))custom=new LegacyCustomUniforms(pack.legacy());
        if(legacyEnabled)depthRequired=pack.legacy().programs().values().stream().anyMatch(program->program.uniforms().containsKey("centerDepthSmooth"))
                ||custom!=null&&custom.requires("centerDepthSmooth");
    }
    private FrameContext previous;
    private final long start = System.nanoTime();
    private long last = start;
    private float wetness;
    private int frameIndex;
    private boolean historyValid;
    void releaseWorld() {
        previous = null;
        if (environmentInputs != null) environmentInputs.releaseWorld();
    }

    boolean discontinuity(FrameContext context) {
        return previous == null || previous.worldIdentity() != context.worldIdentity() || !previous.dimension().equals(context.dimension())
                || previous.camera().distanceSquared(context.camera()) > 64 * 64;
    }

    void update(FrameContext context, int width, int height, boolean valid) {
        if (frame == null) {
            int alignment = Math.max(1, RenderSystem.getDevice().getDeviceInfo().limits().minUniformOffsetAlignment());
            passStride = (32 + alignment - 1) / alignment * alignment;
            frame = buffer("LumenFrame", 16); pass = buffer("LumenPass", (PASS_SLOTS + 1) * passStride);
            currentPass = pass.slice((long)PASS_SLOTS * passStride, 32);
            camera = buffer("LumenCamera", 480); world = buffer("LumenWorld", 128);
            environmentInputs=new EnvironmentInputs();
            if(legacyEnabled){legacy=new LegacyFrameInputs();legacy.materials(legacyMaterials);}
        }
        historyValid = valid;
        if (!valid) previous = context;
        long now = System.nanoTime();
        float seconds = (now - start) / 1_000_000_000f;
        float delta = Math.min((now - last) / 1_000_000_000f, 1);
        last = now;
        environmentInputs.update(context,delta,valid);
        if (!valid) wetness = context.rain();
        else wetness += (context.rain() - wetness) * (float)(1 - Math.exp(-delta / 10));
        if(custom!=null)custom.update(context,width,height,frameIndex,seconds,delta,wetness,valid,environmentInputs,legacyMaterials);
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        try (var stack = MemoryStack.stackPush()) {
            var frameData = stack.malloc(16);
            frameData.putFloat(width).putFloat(height).putFloat(seconds).putFloat(0).flip();
            encoder.writeToBuffer(frame.slice(), frameData);
            var cameraBuilder = Std140Builder.onStack(stack, 480);
            var projection=legacyEnabled?context.baseProjection():context.projection();
            var view=legacyEnabled?context.legacyView():context.view();
            cameraBuilder.putMat4f(projection).putMat4f(new Matrix4f(projection).invert())
                    .putMat4f(view).putMat4f(new Matrix4f(view).invert())
                    .putMat4f(legacyEnabled?previous.baseProjection():previous.projection()).putMat4f(legacyEnabled?previous.legacyView():previous.view());
            var position = context.camera(); var old = previous.camera();
            cameraBuilder.putVec4((float)position.x, (float)position.y, (float)position.z, 1)
                    .putVec4((float)old.x, (float)old.y, (float)old.z, 1);
            double x = Math.floor(position.x / 4096) * 4096, y = Math.floor(position.y / 4096) * 4096, z = Math.floor(position.z / 4096) * 4096;
            cameraBuilder.putVec4((float)x, (float)y, (float)z, 0)
                    .putVec4((float)(position.x - x), (float)(position.y - y), (float)(position.z - z), 0)
                    .putVec4((float)(position.x - old.x), (float)(position.y - old.y), (float)(position.z - old.z), valid ? 1 : 0)
                    .putVec4(context.jitter().x, context.jitter().y, previous.jitter().x, previous.jitter().y);
            encoder.writeToBuffer(camera.slice(), cameraBuilder.get());
            int color = context.skyColor();
            var worldBuilder = Std140Builder.onStack(stack, 128);
            long dayTicks=legacyEnabled&&context.worldIdentity() instanceof net.minecraft.client.multiplayer.ClientLevel level?level.getOverworldClockTime():context.gameTicks();
            worldBuilder.putVec4(seconds, delta, Math.floorMod(dayTicks,24000), Math.floorDiv(dayTicks,24000))
                    .putVec4(context.rain(), context.thunder(), wetness, context.dimensionId())
                    .putVec4(context.sunAngle(), context.moonAngle(), context.starAngle(), context.moonPhase())
                    .putVec4(((color >> 16) & 255) / 255f, ((color >> 8) & 255) / 255f, (color & 255) / 255f, context.starBrightness())
                    .putVec4(context.fogColor()).putVec4(context.fogDistances())
                    .putVec4(-(float)Math.sin(context.sunAngle()), (float)Math.cos(context.sunAngle()), 0, 0)
                    .putVec4(0.05f, context.farPlane(), context.fluid(), 1);
            encoder.writeToBuffer(world.slice(), worldBuilder.get());
        }
        uploadPasses();
    }

    // Every distinct (size, pass) record gets an aligned slot in one buffer. All known
    // slots are uploaded once per frame, so a pass binds a slice instead of issuing its
    // own buffer write (each write is a staging copy followed by a full barrier).
    private static final int PASS_SLOTS = 512;
    private int passStride;
    private java.nio.ByteBuffer passStaging;
    private final java.util.Map<Long, Integer> passSlots = new java.util.HashMap<>();
    private final java.util.List<int[]> passRecords = new java.util.ArrayList<>();
    private com.mojang.renderpearl.api.buffers.GpuBufferSlice currentPass;

    void updatePass(int width, int height, int passIndex) {
        long key = ((long)(width & 0x1FFFFF) << 43) | ((long)(height & 0x1FFFFF) << 22) | (passIndex & 0x3FFFFF);
        Integer slot = passSlots.get(key);
        if (slot == null) {
            slot = passRecords.size() < PASS_SLOTS ? passRecords.size() : PASS_SLOTS;
            if (slot < PASS_SLOTS) { passSlots.put(key, slot); passRecords.add(new int[]{width, height, passIndex}); }
            // New records and overflow are written immediately; known records were uploaded by update().
            try (var stack = MemoryStack.stackPush()) {
                var data = stack.malloc(32);
                putPass(data, width, height, passIndex).flip();
                RenderSystem.getDevice().createCommandEncoder().writeToBuffer(pass.slice((long)slot * passStride, 32), data);
            }
        }
        currentPass = pass.slice((long)slot * passStride, 32);
    }
    private java.nio.ByteBuffer putPass(java.nio.ByteBuffer data, int width, int height, int passIndex) {
        return data.putFloat(width).putFloat(height).putFloat(1f / width).putFloat(1f / height)
                .putFloat(passIndex).putFloat(frameIndex).putFloat(historyValid ? 1 : 0).putFloat(0);
    }
    private void uploadPasses() {
        // Window resizes add new sizes; start over before the table fills with stale records.
        if (passRecords.size() > PASS_SLOTS * 3 / 4) { passSlots.clear(); passRecords.clear(); }
        if (passRecords.isEmpty()) return;
        int bytes = passRecords.size() * passStride;
        if (passStaging == null || passStaging.capacity() < bytes) {
            if (passStaging != null) org.lwjgl.system.MemoryUtil.memFree(passStaging);
            // Allocate the bounded table once; calloc initializes all alignment padding.
            passStaging = org.lwjgl.system.MemoryUtil.memCalloc(PASS_SLOTS * passStride);
        }
        var data = passStaging.clear();
        for (int slot = 0; slot < passRecords.size(); slot++) {
            var record = passRecords.get(slot);
            putPass(data.position(slot * passStride), record[0], record[1], record[2]);
        }
        data.position(0).limit(bytes);
        RenderSystem.getDevice().createCommandEncoder().writeToBuffer(pass.slice(0, bytes), data);
    }

    void bind(RenderPass renderPass) {
        renderPass.setUniform("LumenFrame", frame); renderPass.setUniform("LumenPass", currentPass);
        renderPass.setUniform("LumenCamera", camera); renderPass.setUniform("LumenWorld", world);
        renderPass.setUniform("LumenEnvironment",environmentInputs.buffer);
        if(custom!=null)renderPass.setUniform("LumenCustom",custom.buffer);
        if(legacy!=null)renderPass.setUniform("LumenLegacyFrame",legacy.buffer);
    }
    void commit(FrameContext context) { previous = context; frameIndex++; }
    int frameIndex() { return frameIndex; }
    java.util.List<com.mojang.renderpearl.api.buffers.GpuBufferSlice> computeBuffers() { return java.util.List.of(frame.slice(),currentPass,camera.slice(),world.slice()); }
    GpuBuffer environmentBuffer(){return environmentInputs.buffer;}
    GpuBuffer customBuffer(){return custom==null?frame:custom.buffer;}
    GpuBuffer legacyBuffer(){return legacy.buffer;}
    void updateLegacy(FrameContext context,ShadowCamera shadow){if(legacy!=null)legacy.update(context,shadow,environmentInputs.legacyDepth());}
    void captureDepth(com.mojang.renderpearl.api.textures.GpuTexture depth,FrameContext context){if(depthRequired)environmentInputs.captureDepth(depth,context);}

    private GpuBuffer buffer(String name, int size) {
        return RenderSystem.getDevice().createBuffer(() -> name, GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, size);
    }
    @Override public void close() {
        if (passStaging != null) { org.lwjgl.system.MemoryUtil.memFree(passStaging); passStaging = null; }
        if (frame != null) frame.close(); if (pass != null) pass.close();
        if (camera != null) camera.close(); if (world != null) world.close();
        if(environmentInputs!=null){environmentInputs.close();environmentInputs=null;}
        if(custom!=null){custom.close();custom=null;}
        if(legacy!=null){legacy.close();legacy=null;}
        frame = pass = camera = world = null; currentPass = null; passSlots.clear(); passRecords.clear();
    }
}
