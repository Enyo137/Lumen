package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.caffeinemc.mods.sodium.api.util.ColorARGB;
import net.caffeinemc.mods.sodium.api.vertex.buffer.VertexBufferWriter;
import net.caffeinemc.mods.sodium.api.vertex.format.common.ParticleVertex;
import net.minecraft.client.particle.SingleQuadParticle.Layer;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import org.enyo.lumen.client.render.ParticleOptions;
import org.lwjgl.system.MemoryStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(QuadParticleRenderState.class)
abstract class QuadParticleGeometryMixin {
    @Unique private static final int BATCH_VERTICES = 256;
    @Unique private VertexBufferWriter lumen$writer;
    @Unique private VertexConsumer lumen$consumer;
    @Unique private MemoryStack lumen$stack;
    @Unique private long lumen$batch;
    @Unique private int lumen$vertexCount;

    @Shadow protected abstract void renderRotatedQuad(VertexConsumer vertices, float x, float y, float z,
                                                      float qx, float qy, float qz, float qw, float size,
                                                      float u0, float u1, float v0, float v1, int color, int light);

    @WrapMethod(method = "buildLayer")
    private void lumen$batchLayer(Layer layer, VertexConsumer vertices, Operation<Void> original) {
        if (lumen$writer != null) {
            lumen$flush();
            original.call(layer, vertices);
            return;
        }
        var writer = ParticleOptions.OPTIMIZE && QuadParticleRenderState.class.equals(getClass())
                && vertices != null && vertices.getClass() == BufferBuilder.class ? VertexBufferWriter.tryOf(vertices) : null;
        if (writer == null) {
            original.call(layer, vertices);
            return;
        }

        try (var stack = MemoryStack.stackPush()) {
            lumen$batch = stack.nmalloc(BATCH_VERTICES * ParticleVertex.STRIDE);
            lumen$writer = writer;
            lumen$consumer = vertices;
            lumen$stack = stack;
            original.call(layer, vertices);
            lumen$flush();
        } finally {
            lumen$vertexCount = 0;
            lumen$writer = null;
            lumen$consumer = null;
            lumen$stack = null;
        }
    }

    @Redirect(method = "lambda$buildLayer$0", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/renderer/state/level/QuadParticleRenderState;renderRotatedQuad(Lcom/mojang/blaze3d/vertex/VertexConsumer;FFFFFFFFFFFFII)V"))
    private void lumen$buildQuad(QuadParticleRenderState state, VertexConsumer vertices, float x, float y, float z,
                                 float qx, float qy, float qz, float qw, float size,
                                 float u0, float u1, float v0, float v1, int color, int light) {
        if (lumen$consumer == null || lumen$consumer != vertices) {
            renderRotatedQuad(vertices, x, y, z, qx, qy, qz, qw, size, u0, u1, v0, v1, color, light);
            return;
        }
        // The quad lies in the XY plane. Only the rotated X and Y axes are needed.
        float xx = qx * qx, yy = qy * qy, zz = qz * qz, ww = qw * qw;
        float scale = size / (xx + yy + zz + ww);
        float twiceScale = 2 * scale;
        float xAxisX = (xx - yy - zz + ww) * scale;
        float xAxisY = (qx * qy + qz * qw) * twiceScale;
        float xAxisZ = (qx * qz - qy * qw) * twiceScale;
        float yAxisX = (qx * qy - qz * qw) * twiceScale;
        float yAxisY = (yy - xx - zz + ww) * scale;
        float yAxisZ = (qy * qz + qx * qw) * twiceScale;
        float ax = xAxisX - yAxisX, ay = xAxisY - yAxisY, az = xAxisZ - yAxisZ;
        float bx = xAxisX + yAxisX, by = xAxisY + yAxisY, bz = xAxisZ + yAxisZ;

        int abgr = ColorARGB.toABGR(color);
        int stride = ParticleVertex.STRIDE;
        long vertex = lumen$batch + (long) lumen$vertexCount * stride;
        ParticleVertex.put(vertex, x + ax, y + ay, z + az, u1, v1, abgr, light);
        ParticleVertex.put(vertex + stride, x + bx, y + by, z + bz, u1, v0, abgr, light);
        ParticleVertex.put(vertex + 2L * stride, x - ax, y - ay, z - az, u0, v0, abgr, light);
        ParticleVertex.put(vertex + 3L * stride, x - bx, y - by, z - bz, u0, v1, abgr, light);
        lumen$vertexCount += 4;
        if (lumen$vertexCount == BATCH_VERTICES) lumen$flush();
    }

    @Unique private void lumen$flush() {
        if (lumen$vertexCount == 0) return;
        lumen$writer.push(lumen$stack, lumen$batch, lumen$vertexCount, ParticleVertex.FORMAT);
        lumen$vertexCount = 0;
    }
}
