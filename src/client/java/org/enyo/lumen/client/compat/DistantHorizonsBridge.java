package org.enyo.lumen.client.compat;

import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.common.render.blaze.wrappers.buffer.BlazeVertexBufferWrapper;
import com.seibel.distanthorizons.core.render.RenderParams;
import java.util.ArrayList;
import org.enyo.lumen.client.LumenShaderManager;
import org.enyo.lumen.client.render.DistantHorizonsDraw;

/** DH-typed half of the integration. Only DH mixins and {@link DistantHorizonsCompat} reach it, after DH is known to be loaded. */
public final class DistantHorizonsBridge {
    private static boolean nearClipOverridden;
    private DistantHorizonsBridge(){}
    static boolean renderingEnabled(){
        var configs=DhApi.Delayed.configs;
        return configs!=null&&Boolean.TRUE.equals(configs.graphics().renderingEnabled().getValue());
    }
    static DistantHorizonsCompat.Planes planes(float partialTick){
        var configs=DhApi.Delayed.configs;var proxy=DhApi.Delayed.renderProxy;
        if(configs==null||proxy==null)return null;
        try{
            int blocks=configs.graphics().chunkRenderDistance().getValue()*16;
            // Iris's far plane. DH's own frustum uses a larger one, which only affects culling.
            return new DistantHorizonsCompat.Planes(proxy.getNearClipPlaneDistanceInBlocks(partialTick),(float)((blocks+512)*Math.sqrt(2)),blocks);
        }catch(IllegalStateException e){return null;}
    }
    public static boolean active(){var manager=LumenShaderManager.INSTANCE;return manager!=null&&manager.distantHorizonsActive();}
    /**
     * Replaces DH's LOD frame (clear, terrain, SSAO, fog, far fade, TAA, apply) while a Lumen pack draws the LODs.
     * DH still owns LOD loading, buffer upload and frustum culling.
     */
    public static boolean draw(RenderParams params,boolean translucent){
        boolean active=active();
        nearClip(active);
        if(!active)return false;
        var handler=params.renderBufferHandler;var camera=params.exactCameraPosition;
        if(!translucent)handler.buildRenderList(params);
        var containers=handler.getColumnRenderBuffers();var draws=new ArrayList<DistantHorizonsDraw>();
        if(containers!=null&&camera!=null)for(int i=0;i<containers.size();i++){
            var container=containers.get(i);var corner=container.minCornerBlockPos;
            float x=(float)(corner.getX()-camera.x),y=(float)(corner.getY()-camera.y),z=(float)(corner.getZ()-camera.z);
            for(var wrapper:translucent?container.vboTransparentWrappers:container.vboOpaqueWrappers){
                if(!(wrapper instanceof BlazeVertexBufferWrapper buffer)||!buffer.uploaded||buffer.indexCount<=0)continue;
                var vertices=buffer.vertexGpuBuffer;var indices=buffer.getIndexGpuBuffer();
                if(vertices==null||indices==null||vertices.isClosed()||indices.isClosed())continue;
                draws.add(new DistantHorizonsDraw(vertices,indices,buffer.indexCount,x,y,z));
            }
        }
        LumenShaderManager.INSTANCE.renderDistantHorizons(draws,translucent);
        return true;
    }
    /** DH detects Iris to pick a 0.2 overdraw radius; packs fade LODs into vanilla terrain beyond that plane. */
    private static void nearClip(boolean active){
        var configs=DhApi.Delayed.configs;
        if(configs==null||active==nearClipOverridden)return;
        var radius=configs.graphics().overdrawPreventionRadius();
        if(!active){radius.clearValue();nearClipOverridden=false;}
        else if(radius.getTrueValue()<0){radius.setValue(0.2f);nearClipOverridden=true;}
    }
}
