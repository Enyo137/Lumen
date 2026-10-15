package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.Collection;
import net.minecraft.client.renderer.FaceInfo;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.AbstractEndPortalRenderer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.enyo.lumen.client.LumenShaderManager;
import org.enyo.lumen.client.render.VulkanPackRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.joml.Vector3f;

/** Original packs expect the textured portal mesh used by Iris, rather than native position-only geometry. */
@Mixin(AbstractEndPortalRenderer.class)
public abstract class LegacyEndPortalMixin {
    @WrapMethod(method="submitCube")
    private static void lumen$portal(Collection<net.minecraft.core.Direction> faces,RenderType type,PoseStack poseStack,
            SubmitNodeCollector collector,Operation<Void> original){
        var manager=LumenShaderManager.INSTANCE;var renderer=manager==null?null:manager.activeRenderer();
        if(!VulkanPackRenderer.isVulkan()||renderer==null||renderer.legacyMaterialIds()==null||
                (type!=RenderTypes.endPortal()&&type!=RenderTypes.endGateway())){
            original.call(faces,type,poseStack,collector);return;
        }
        if(faces.isEmpty())return;
        // Keep the native renderer's pose: portal height and gateway extents already live there.
        var from=new Vector3f(0);var to=new Vector3f(1);
        collector.submitCustomGeometry(poseStack,RenderTypes.entitySolid(AbstractEndPortalRenderer.END_PORTAL_LOCATION),(pose,buffer)->{
            for(var direction:faces){var face=FaceInfo.fromFacing(direction);
                for(int i=0;i<4;i++){
                    var position=face.getVertexInfo(i).select(from,to);
                    buffer.addVertex(pose,position).setColor(0.075f,0.15f,0.2f,1)
                        .setUv(i==0||i==1?0:1,i==0||i==3?0:1)
                        .setOverlay(OverlayTexture.NO_OVERLAY).setLight(15728880)
                        .setNormal(pose,direction.getStepX(),direction.getStepY(),direction.getStepZ());
                }
            }
        });
    }
}
