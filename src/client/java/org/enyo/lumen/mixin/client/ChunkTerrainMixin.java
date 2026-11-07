package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import org.enyo.lumen.client.LumenShaderManager;
import org.enyo.lumen.client.render.TranslucentHooks;
import org.spongepowered.asm.mixin.Mixin;

/** Terrain draws into the shared world pass; the proxy switches to Lumen's terrain attachments per layer. */
@Mixin(ChunkSectionsToRender.class)
public abstract class ChunkTerrainMixin {
    @WrapMethod(method="renderGroup")
    private void lumen$terrain(ChunkSectionLayerGroup group,RenderPass pass,GpuSampler sampler,GpuTextureView atlas,boolean wireframe,Operation<Void> original){
        var manager=LumenShaderManager.INSTANCE;
        if((manager==null||manager.activeRenderer()==null)&&org.enyo.lumen.client.render.ShadowRenderer.drawing==null){
            original.call(group,pass,sampler,atlas,wireframe);
            return;
        }
        if(manager!=null)manager.prepareTerrainPipelines(wireframe?java.util.List.of(net.minecraft.client.renderer.RenderPipelines.WIREFRAME,net.minecraft.client.renderer.RenderPipelines.WIREFRAME_MULTIDRAW)
            :java.util.Arrays.stream(group.layers()).flatMap(layer->java.util.stream.Stream.of(layer.pipeline(false),layer.pipeline(true))).toList());
        TranslucentHooks.draw(()->original.call(group,pass,sampler,atlas,wireframe),java.util.Arrays.asList(group.layers()).contains(ChunkSectionLayer.TRANSLUCENT));
    }
}
