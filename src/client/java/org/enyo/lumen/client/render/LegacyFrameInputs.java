package org.enyo.lumen.client.render;

import com.mojang.blaze3d.buffers.*;
import com.mojang.blaze3d.systems.RenderSystem;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryStack;

/** Original pack inputs that cannot be recovered from the combined native shadow matrix. */
public final class LegacyFrameInputs implements AutoCloseable {
    /** Iris starts the celestial cycle at sunrise; Minecraft stores an angle from noon. */
    public static float celestialCycle(float radians){double cycle=radians/(2*Math.PI)+0.25;return (float)(cycle-Math.floor(cycle));}
    final GpuBuffer buffer=RenderSystem.getDevice().createBuffer(()->"LumenLegacyFrame",GpuBuffer.USAGE_UNIFORM|GpuBuffer.USAGE_COPY_DST,SIZE);
    /**
     * Original extras, then dhProjection, its inverse, the previous frame's and near/far/render distance,
     * then Iris's look/body vectors with cloudTime and rainfall, and the biome uniforms.
     */
    private static final int SIZE=544+3*64+16+3*16;
    /** Iris's playerLookVector: the camera entity's world-space view direction (zero for non-living cameras). */
    static Vector3f lookVector(float partialTick){
        return net.minecraft.client.Minecraft.getInstance().getCameraEntity() instanceof net.minecraft.world.entity.LivingEntity living
            ?living.getViewVector(partialTick).toVector3f():new Vector3f();
    }
    /** Iris's playerBodyVector: the horizontal direction the camera entity's body faces. */
    static Vector3f bodyVector(float partialTick){
        return net.minecraft.client.Minecraft.getInstance().getCameraEntity() instanceof net.minecraft.world.entity.LivingEntity living
            ?living.calculateViewVector(0,net.minecraft.util.Mth.rotLerp(partialTick,living.yBodyRotO,living.yBodyRot)).toVector3f():new Vector3f();
    }
    /**
     * Iris's cloudTime: vanilla's cloud scroll in blocks. CloudRenderer offsets x by
     * {@code (gameTime % (textureWidth*400) + partialTick) * 0.03}; the vanilla texture is 256 wide.
     */
    static float cloudTime(long gameTicks,float partialTick){return (Math.floorMod(gameTicks,256L*400L)+partialTick)*0.03f;}
    private LegacyMaterialMap materials;
    private Matrix4f previousDistantProjection;
    void materials(LegacyMaterialMap materials){this.materials=materials;}
    void update(FrameContext context,ShadowCamera shadow,float depth){
        var view=shadow==null?new Matrix4f():shadow.view;
        var projection=shadow==null?new Matrix4f():new Matrix4f().m22(2).m32(-1).mul(shadow.projection);
        float rotation=shadow==null?0:(float)Math.toRadians(shadow.sunPathRotation());
        var sun=context.legacyView().transformDirection(new Vector3f(-(float)Math.sin(context.sunAngle()),(float)Math.cos(context.sunAngle())*(float)Math.cos(rotation),-(float)Math.cos(context.sunAngle())*(float)Math.sin(rotation)).mul(100));
        var flash=context.legacyView().transformDirection(new Vector3f(context.endFlashDirection()));
        try(var stack=MemoryStack.stackPush()){
            var data=Std140Builder.onStack(stack,SIZE);
            data.putMat4f(view).putMat4f(new Matrix4f(view).invert()).putMat4f(projection).putMat4f(new Matrix4f(projection).invert());
            data.putVec4(context.nativeEffects().x,context.nativeEffects().y,depth,context.nativeEffects().w);
            data.putVec4(sun.x,sun.y,sun.z,(float)context.camera().y);
            data.putVec4(flash.x,flash.y,flash.z,context.nativeEffects().z);
            var origin=LegacyMaterialVolume.origin(context);data.putVec4(origin.x,origin.y,origin.z,1);
            var player=net.minecraft.client.Minecraft.getInstance().player;
            var items=net.minecraft.core.registries.BuiltInRegistries.ITEM;
            int main=player==null||materials==null?-1:materials.item(items.getKey(player.getMainHandItem().getItem()));
            int off=player==null||materials==null?-1:materials.item(items.getKey(player.getOffhandItem().getItem()));
            data.putVec4(main,off,0,0);
            var eye=player==null?net.minecraft.world.phys.Vec3.ZERO:player.getEyePosition();
            data.putVec4((float)(eye.x-context.camera().x),(float)(eye.y-context.camera().y),(float)(eye.z-context.camera().z),1);
            var atlas=net.minecraft.client.Minecraft.getInstance().getTextureManager().getTexture(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS);
            for(String spriteName:new String[]{"water_still","water_flow","water_overlay","lava_still","lava_flow"}){
                if(atlas instanceof net.minecraft.client.renderer.texture.TextureAtlas sprites){
                    var sprite=sprites.getSprite(net.minecraft.resources.Identifier.withDefaultNamespace("block/"+spriteName));
                    if(sprite!=sprites.missingSprite()){data.putVec4(sprite.getU0(),sprite.getV0(),sprite.getU1(),sprite.getV1());continue;}
                }data.putVec4(-1,-1,-1,-1);
            }
            var position=player==null?net.minecraft.world.phys.Vec3.ZERO:player.getPosition(net.minecraft.client.Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false));
            data.putVec4((float)position.x,(float)position.y,(float)position.z,1);
            var options=net.minecraft.client.Minecraft.getInstance().options;
            data.putVec4(options.gamma().get().floatValue(),net.minecraft.client.Minecraft.getInstance().gui.hud.isHidden()?1:0,LegacyPlayerInputs.armor(),player==null?0:player.getCurrentMood());
            var moon=context.legacyView().transformDirection(new Vector3f(-(float)Math.sin(context.moonAngle()),(float)Math.cos(context.moonAngle())*(float)Math.cos(rotation),-(float)Math.cos(context.moonAngle())*(float)Math.sin(rotation)).mul(100));
            data.putVec4(moon.x,moon.y,moon.z,0);
            data.putVec4(LegacyPlayerInputs.health(),LegacyPlayerInputs.maxHealth(),LegacyPlayerInputs.hunger(),LegacyPlayerInputs.air());
            data.putVec4(LegacyPlayerInputs.maxAir(),net.minecraft.client.Minecraft.getInstance().options.getCameraType().isFirstPerson()?1:0,player!=null&&player.isSpectator()?1:0,context.thunder());
            var level=net.minecraft.client.Minecraft.getInstance().level;
            data.putVec4(level==null?0:level.dimensionType().minY(),level==null?256:level.dimensionType().height(),level==null?256:level.dimensionType().logicalHeight(),level!=null&&level.dimensionType().hasCeiling()?1:0);
            int flags=player==null?0:(player.onGround()?1:0)|(player.isCrouching()?2:0)|(player.isSprinting()?4:0)|(player.isSwimming()?8:0)|(player.isInvisible()?16:0)|(player.isOnFire()?32:0)|(player.hurtTime>0?64:0)|(player.isAlive()?128:0);
            data.putVec4(flags,atlas.getTexture()==null?0:atlas.getTexture().getWidth(0),atlas.getTexture()==null?0:atlas.getTexture().getHeight(0),player==null||player.getMainArm()==net.minecraft.world.entity.HumanoidArm.RIGHT?1:0);
            // Without DH, keep the gbuffer projection and native planes these uniforms previously aliased.
            var gbufferProjection=new Matrix4f().m22(-2).m32(1).mul(context.baseProjection());
            var planes=org.enyo.lumen.client.compat.DistantHorizonsCompat.planes(net.minecraft.client.Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false));
            var distant=planes==null?gbufferProjection:distantProjection(gbufferProjection,planes.near(),planes.far());
            data.putMat4f(distant).putMat4f(new Matrix4f(distant).invert()).putMat4f(previousDistantProjection==null?distant:previousDistantProjection);
            data.putVec4(planes==null?0.05f:planes.near(),planes==null?context.farPlane():planes.far(),planes==null?0:planes.renderDistance(),planes==null?0:1);
            previousDistantProjection=distant;
            float partial=net.minecraft.client.Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
            var biome=level==null?null:level.getBiome(net.minecraft.core.BlockPos.containing(context.camera().x,context.camera().y,context.camera().z));
            var look=lookVector(partial);var body=bodyVector(partial);
            data.putVec4(look.x,look.y,look.z,cloudTime(context.gameTicks(),partial));
            data.putVec4(body.x,body.y,body.z,biome==null?0:LegacyBiomeInputs.rainfall(biome.value()));
            // Same values as the custom-expression inputs (LegacyCustomUniforms), sampled at the camera.
            data.putVec4(biome==null?-2:level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.BIOME).getId(biome.value()),
                biome==null?0:LegacyBiomeInputs.category(biome::is),
                biome==null?0:biome.value().getPrecipitationAt(net.minecraft.core.BlockPos.containing(context.camera().x,context.camera().y,context.camera().z),level.getSeaLevel()).ordinal(),
                biome==null?0:biome.value().getBaseTemperature());
            RenderSystem.getDevice().createCommandEncoder().writeToBuffer(buffer.slice(),data.get());
        }
    }
    /**
     * Iris's dhProjection: the gbuffer projection with DH's clip planes. Only the depth row changes, so the
     * native axis conventions (and with them triangle winding) are kept rather than rebuilt from an aspect ratio.
     */
    static Matrix4f distantProjection(Matrix4f gbufferProjection,float near,float far){
        return new Matrix4f(gbufferProjection).m22(-(far+near)/(far-near)).m32(-2*far*near/(far-near));
    }
    @Override public void close(){buffer.close();}
    public static final String GLSL="""
        layout(std140) uniform LumenLegacyFrame {
            mat4 shadowView;mat4 inverseShadowView;mat4 shadowProjection;mat4 inverseShadowProjection;
            vec4 vision;vec4 sunAndAltitude;vec4 endFlash;vec4 materialOrigin;vec4 heldIds;vec4 relativeEye;vec4 fluidUV[5];vec4 playerPosition;vec4 userSettings;vec4 moonPosition;vec4 survivalResources;vec4 playerFlags;vec4 worldInfo;vec4 playerState;
            mat4 dhProjection;mat4 dhProjectionInverse;mat4 dhPreviousProjection;vec4 distantPlanes;
            vec4 playerLook;vec4 playerBody;vec4 biomeInputs;
        } lumenLegacyExtras;
        bool lumen_originalFluidUV(vec2 uv){
            for(int i=0;i<5;i++){vec4 r=lumenLegacyExtras.fluidUV[i];if(r.z>r.x&&r.w>r.y&&all(greaterThan(uv,r.xy))&&all(lessThan(uv,r.zw)))return true;}
            return false;
        }
        bool lumen_originalWaterUV(vec2 uv){
            for(int i=0;i<3;i++){vec4 r=lumenLegacyExtras.fluidUV[i];if(r.z>r.x&&r.w>r.y&&all(greaterThan(uv,r.xy))&&all(lessThan(uv,r.zw)))return true;}
            return false;
        }
        """;
}
