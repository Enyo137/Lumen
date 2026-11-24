package org.enyo.lumen.client.render;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;
import java.nio.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.LightLayer;
import org.enyo.lumen.mixin.client.EnvironmentLevelAccessor;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/** Separate versioned ABI keeps existing LumenWorld blocks binary compatible. */
final class EnvironmentInputs implements AutoCloseable {
    final GpuBuffer buffer=RenderSystem.getDevice().createBuffer(()->"LumenEnvironment",GpuBuffer.USAGE_UNIFORM|GpuBuffer.USAGE_COPY_DST,160);
    private final GpuBuffer depthRead=RenderSystem.getDevice().createBuffer(()->"Lumen center depth",GpuBuffer.USAGE_COPY_DST|GpuBuffer.USAGE_MAP_READ,4);
    private float eyeBlock,eyeSky,centerRaw,centerDistance,smoothDepth;
    private float legacyDepth=1;
    private boolean pending,closed,depthValid;
    private Object world;
    void releaseWorld(){world=null;depthValid=false;}
    private final ByteBuffer data=ByteBuffer.allocateDirect(160).order(ByteOrder.nativeOrder());
    void update(FrameContext context,float delta,boolean valid) {
        var c=Minecraft.getInstance();var level=c.level;var player=c.player;
        boolean active=level!=null&&context.worldIdentity()!=null&&player!=null;
        if(world!=context.worldIdentity()||!valid){depthValid=false;world=context.worldIdentity();}
        float raw=depthValid?1-centerRaw:1;
        legacyDepth=valid?legacyDepth+(raw-legacyDepth)*(float)-Math.expm1(-delta*Math.log(2)):raw;
        data.clear();
        if(active) {
            var pos=BlockPos.containing(context.camera().x,context.camera().y,context.camera().z);var biome=level.getBiome(pos);
            int flags=0;var tags=java.util.List.of(BiomeTags.IS_OCEAN,BiomeTags.IS_RIVER,BiomeTags.IS_BEACH,BiomeTags.IS_FOREST,BiomeTags.IS_TAIGA,BiomeTags.IS_JUNGLE,BiomeTags.IS_BADLANDS,BiomeTags.IS_MOUNTAIN,BiomeTags.IS_NETHER,BiomeTags.IS_END);
            for(int i=0;i<tags.size();i++)if(biome.is(tags.get(i)))flags|=1<<i;
            put(data,flags,biome.value().getBaseTemperature(),biome.value().hasPrecipitation()?1:0,active?1:0);
            var main=player.getMainHandItem();var off=player.getOffhandItem();put(data,BuiltInRegistries.ITEM.getId(main.getItem()),BuiltInRegistries.ITEM.getId(off.getItem()),heldLight(main),heldLight(off));
            var effects=java.util.List.of(MobEffects.NIGHT_VISION,MobEffects.BLINDNESS,MobEffects.DARKNESS,MobEffects.FIRE_RESISTANCE,MobEffects.WATER_BREATHING,MobEffects.CONDUIT_POWER,MobEffects.NAUSEA,MobEffects.POISON,MobEffects.GLOWING,MobEffects.LEVITATION,MobEffects.SPEED,MobEffects.SLOWNESS);
            int mask=0;for(int i=0;i<effects.size();i++)if(player.hasEffect(effects.get(i)))mask|=1<<i;
            var night=player.getEffect(MobEffects.NIGHT_VISION);var dark=player.getEffect(MobEffects.DARKNESS);var blind=player.getEffect(MobEffects.BLINDNESS);
            put(data,mask,night==null?0:night.getAmplifier()+1,dark==null?0:dark.getAmplifier()+1,blind==null?0:blind.getDuration()/20f);
            float b=level.getBrightness(LightLayer.BLOCK,pos)/15f,s=level.getBrightness(LightLayer.SKY,pos)/15f;
            float blend=(float)-Math.expm1(-delta/0.5);
            eyeBlock=valid?eyeBlock+(b-eyeBlock)*blend:b;eyeSky=valid?eyeSky+(s-eyeSky)*blend:s;
            put(data,b,s,eyeBlock,eyeSky);
            smoothDepth=valid&&depthValid?smoothDepth+(centerDistance-smoothDepth)*blend:centerDistance;
            put(data,centerRaw,centerDistance,smoothDepth,depthValid?1:0);
            int flash=((EnvironmentLevelAccessor)level).lumen$lightningTicks();put(data,flash,flash>0?1:0,level.getRainLevel(1),level.getThunderLevel(1));
            Vector4f bolt=lightningPosition(level,context);
            put(data,bolt.x,bolt.y,bolt.z,bolt.w);
            put(data,context.dimensionId(),context.fluid(),context.farPlane(),1);
            put(data,player.hasEffect(MobEffects.FIRE_RESISTANCE)?1:0,player.hasEffect(MobEffects.WATER_BREATHING)?1:0,player.hasEffect(MobEffects.CONDUIT_POWER)?1:0,player.hasEffect(MobEffects.NAUSEA)?1:0);
            put(data,player.getHealth(),player.getAbsorptionAmount(),player.getAirSupply(),player.isUnderWater()?1:0);
        }else while(data.hasRemaining())data.putFloat(0);
        data.flip();RenderSystem.getDevice().createCommandEncoder().writeToBuffer(buffer.slice(),data);
    }
    static Vector4f lightningPosition(net.minecraft.client.multiplayer.ClientLevel level,FrameContext context){
        // Not new Vector4f(): JOML defaults w to 1, which packs read as "a bolt exists" (Iris: w=0 without one).
        var bolt=new Vector4f(0,0,0,0);double closest=Double.POSITIVE_INFINITY;
        if(level!=null)for(var entity:level.entitiesForRendering())if(entity instanceof net.minecraft.world.entity.LightningBolt){
            double distance=entity.distanceToSqr(context.camera().x,context.camera().y,context.camera().z);
            if(distance<closest){closest=distance;bolt.set((float)(entity.getX()-context.camera().x),(float)(entity.getY()-context.camera().y),(float)(entity.getZ()-context.camera().z),1);}
        }
        return bolt;
    }
    static float heldLight(ItemStack item) {
        if(item.isEmpty())return 0;
        if(item.getItem() instanceof BlockItem block)return block.getBlock().defaultBlockState().getLightEmission();
        return BuiltInRegistries.ITEM.getKey(item.getItem()).toString().equals("minecraft:lava_bucket")?15:0;
    }
    private static void put(ByteBuffer data,float x,float y,float z,float w){data.putFloat(x).putFloat(y).putFloat(z).putFloat(w);}
    void captureDepth(GpuTexture texture,FrameContext context) {
        if(pending||closed||context.worldIdentity()==null)return;pending=true;
        var inverse=new Matrix4f(context.projection()).invert();Object capturedWorld=context.worldIdentity();
        RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(texture,depthRead,0,()->{
            try {if(!closed&&world==capturedWorld)try(var read=depthRead.map(true,false)) {
                centerRaw=read.data().order(ByteOrder.nativeOrder()).getFloat(0);var p=inverse.transform(new Vector4f(0,0,centerRaw,1));
                centerDistance=centerRaw==0?context.farPlane():Math.min(context.farPlane(),Math.abs(p.z/p.w));depthValid=Float.isFinite(centerDistance);
            }}finally{pending=false;}
        },0,texture.getWidth(0)/2,texture.getHeight(0)/2,1,1);
    }
    public void close(){closed=true;buffer.close();depthRead.close();}
    float legacyDepth(){return legacyDepth;}
    org.joml.Vector3f legacyEyeBrightnessSmooth(){return new org.joml.Vector3f((int)(eyeBlock*240),(int)(eyeSky*240),0);}
    static final String GLSL="""
        layout(std140) uniform LumenEnvironment {
            vec4 biomeInfo; vec4 heldItems; vec4 potionInfo; vec4 eyeBrightness;
            vec4 centerDepth; vec4 lightningInfo; vec4 lightningPosition;
            vec4 dimensionInfo; vec4 visionEffects; vec4 playerInfo;
        };
        """;
}
