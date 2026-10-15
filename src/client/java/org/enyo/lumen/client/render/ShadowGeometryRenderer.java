package org.enyo.lumen.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderBuffers;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;

/** Independent extraction and native animated model submission, including off-camera casters. */
final class ShadowGeometryRenderer implements AutoCloseable {
    private final RenderBuffers buffers=new RenderBuffers(1);
    private final SubmitNodeStorage storage=new SubmitNodeStorage();
    private final FeatureRenderDispatcher features;
    private FeatureRenderDispatcher.PreparedFrame frame;
    ShadowGeometryRenderer() {
        var c=Minecraft.getInstance();features=new FeatureRenderDispatcher(buffers,c.getModelManager(),c.getAtlasManager(),c.font,c.gameRenderer.gameRenderState());
    }
    private ShadowRenderer shadow;
    void prepare(ShadowRenderer shadow) {
        this.shadow=shadow;
        var c=Minecraft.getInstance();if(c.level==null)return;
        var camera=c.gameRenderer.gameRenderState().levelRenderState.cameraRenderState;
        var pose=new PoseStack();var pos=shadow.context.camera();float tick=c.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        if(shadow.spec().entities())for(var entity:c.level.entitiesForRendering()) {
            if(entity==c.player&&!shadow.spec().player()||entity.isSpectator()||entity.isInvisible())continue;
            double limit=shadow.spec().distance()*shadow.spec().entityDistance();
            if(entity.distanceToSqr(pos.x,pos.y,pos.z)>limit*limit||!shadow.camera.intersects(entity.getBoundingBox().inflate(1),shadow.context))continue;
            var state=c.getEntityRenderDispatcher().extractEntity(entity,tick);
            state.displayFireAnimation=false;state.shadowPieces.clear();
            c.getEntityRenderDispatcher().submit(state,camera,state.x-pos.x,state.y-pos.y,state.z-pos.z,pose,storage);
            shadow.casterEntities++;
        }
        if(shadow.spec().blockEntities()) {
            // Match caster intersection bounds; scanning three times this radius visits
            // nine times as many chunks before rejecting every out-of-range model.
            int radius=(int)Math.ceil(shadow.spec().distance()/16)+1,cx=(int)Math.floor(pos.x/16),cz=(int)Math.floor(pos.z/16);
            var dispatcher=c.levelRenderer.blockEntityRenderDispatcher();
            for(int x=cx-radius;x<=cx+radius;x++)for(int z=cz-radius;z<=cz+radius;z++) {
                var chunk=c.level.getChunkSource().getChunk(x,z,ChunkStatus.FULL,false);if(chunk==null)continue;
                for(var entity:chunk.getBlockEntities().values()) {
                    var p=entity.getBlockPos();if(!shadow.camera.intersects(new AABB(p).inflate(2),shadow.context))continue;
                    var renderer=dispatcher.getRenderer(entity);if(renderer==null)continue;
                    var state=extractBlockEntity(entity,tick,new net.minecraft.world.phys.Vec3(pos.x,pos.y,pos.z));if(state==null)continue;
                    pose.pushPose();pose.translate(p.getX()-pos.x,p.getY()-pos.y,p.getZ()-pos.z);
                    try {dispatcher.submit(state,pose,storage,camera);}finally{pose.popPose();}
                    shadow.casterBlockEntities++;
                }
            }
        }
        frame=features.prepareFrame(storage);
    }
    @SuppressWarnings("unchecked")
    private static net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState extractBlockEntity(net.minecraft.world.level.block.entity.BlockEntity entity,float tick,net.minecraft.world.phys.Vec3 camera) {
        if(!entity.hasLevel()||!entity.getType().isValid(entity.getBlockState()))return null;
        var renderer=(net.minecraft.client.renderer.blockentity.BlockEntityRenderer<net.minecraft.world.level.block.entity.BlockEntity,net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState>)(Object)Minecraft.getInstance().levelRenderer.blockEntityRenderDispatcher().getRenderer(entity);
        if(renderer==null)return null;var state=renderer.createRenderState();renderer.extractRenderState(entity,state,tick,camera,null);return state;
    }
    // 26.3 executes features into a supplied pass; the shadow pass maps each draw to its caster program.
    void opaque() {if(frame!=null)try(var pass=shadow.pass(com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder())){com.mojang.blaze3d.systems.RenderSystem.bindDefaultUniforms(pass);frame.executeSolid(pass);}}
    void translucent() {if(frame!=null)try(var pass=shadow.pass(com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder())){com.mojang.blaze3d.systems.RenderSystem.bindDefaultUniforms(pass);frame.executeTranslucent(pass);frame.executeTranslucentAfterTerrain(pass);}}
    void finish() {if(frame!=null){frame.close();frame=null;}buffers.endFrame();}
    @Override public void close(){finish();features.close();buffers.close();}
}
