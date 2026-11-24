package org.enyo.lumen.client.render;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.RenderSystem;
import java.nio.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.effect.MobEffects;
import org.enyo.lumen.client.pack.LegacyExpressions;
import org.enyo.lumen.client.pack.LegacyPack;

/** Custom expressions are evaluated once per frame, then shared by every pass. */
final class LegacyCustomUniforms implements AutoCloseable {
    private final LegacyExpressions expressions;
    private final ByteBuffer data;
    private final org.joml.Vector3d previousCamera=new org.joml.Vector3d();
    private final org.joml.Matrix4f previousView=new org.joml.Matrix4f(),previousProjection=new org.joml.Matrix4f();
    private final org.enyo.lumen.client.pack.NativeShaderPack.Shadow shadowSpec;
    private final ShadowCamera shadowCamera=new ShadowCamera();
    private Object biomeRegistryIdentity;
    private final java.util.Map<String,Integer> biomeConstants = new java.util.HashMap<>();
    /** Input names are classified once; per-frame resolution then only reads the frame's values. */
    private record ParsedInput(Double constant,String base,int lightning,int matrixColumn,int matrixRow,int vector){
        static ParsedInput parse(String name){
            var constant=LegacyBiomeInputs.constant(name);
            if(constant.isPresent())return new ParsedInput((double)constant.getAsInt(),name,-1,-1,-1,-1);
            String[] component=name.split("\\.");int lightning=-1,column=-1,row=-1,vector=-1;
            if(component.length==2&&component[0].equals("lightningBoltPosition")){lightning="xyzw".indexOf(component[1]);if(lightning<0)lightning="rgba".indexOf(component[1]);}
            if(component.length==3&&component[1].matches("[0-3]")&&componentIndex(component[2])>=0){column=Integer.parseInt(component[1]);row=componentIndex(component[2]);}
            if(component.length==2){vector="xyz".indexOf(component[1]);if(vector<0)vector="rgb".indexOf(component[1]);}
            return new ParsedInput(null,component[0],lightning,column,row,vector);
        }
    }
    private final java.util.Map<String,ParsedInput> inputs=new java.util.HashMap<>();
    private final java.util.Set<String> required=new java.util.HashSet<>();
    private final boolean needsBiome;
    private final java.util.Map<String,org.joml.Matrix4f> matrices=new java.util.HashMap<>(),matrixScratch=new java.util.HashMap<>();
    private final java.util.Map<String,org.joml.Vector3f> vectors=new java.util.HashMap<>();
    private boolean needs(String name){return required.contains(name)||required.contains(name+"Inverse");}
    boolean requires(String name){return required.contains(name);}
    private org.joml.Matrix4f matrix(String name){return matrixScratch.computeIfAbsent(name,ignored->new org.joml.Matrix4f());}
    private static final boolean DIAGNOSTICS=Boolean.getBoolean("lumen.packMatrixDiagnostics");
    final GpuBuffer buffer;
    LegacyCustomUniforms(LegacyPack pack){
        expressions=new LegacyExpressions(pack.properties());
        for(String name:expressions.externalInputs()){var parsed=ParsedInput.parse(name);inputs.put(name,parsed);required.add(parsed.base());}
        needsBiome=required.stream().anyMatch(name->name.equals("biome")||name.startsWith("biome_")||name.equals("temperature")||name.equals("rainfall"));
        try{shadowSpec=org.enyo.lumen.client.pack.LegacyDrawPrograms.shadow(pack);}catch(java.io.IOException e){throw new IllegalArgumentException(e);}
        int bytes=expressions.byteSize();
        data=ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder());
        buffer=RenderSystem.getDevice().createBuffer(()->"LumenCustom",GpuBuffer.USAGE_UNIFORM|GpuBuffer.USAGE_COPY_DST,bytes);
    }
    void update(FrameContext context,int width,int height,int frame,float seconds,float delta,float wetness,boolean valid,EnvironmentInputs environment,LegacyMaterialMap materials){
        var client=Minecraft.getInstance();var level=client.level;var player=client.player;
        if(!valid)previousCamera.set(context.camera());
        var biomeRegistry=level==null?null:level.registryAccess().lookupOrThrow(Registries.BIOME);
        if (biomeRegistryIdentity != biomeRegistry) { biomeRegistryIdentity = biomeRegistry; biomeConstants.clear(); }
        var biome=level==null||!needsBiome?null:level.getBiome(BlockPos.containing(context.camera().x,context.camera().y,context.camera().z));
        matrices.clear();vectors.clear();
        matrices.put("gbufferModelView",context.legacyView());
        if(needs("gbufferProjection")||needs("gbufferPreviousProjection"))matrices.put("gbufferProjection",matrix("gbufferProjection").identity().m22(-2).m32(1).mul(context.baseProjection()));
        if(!valid){previousView.set(matrices.get("gbufferModelView"));if(matrices.containsKey("gbufferProjection"))previousProjection.set(matrices.get("gbufferProjection"));}
        matrices.put("gbufferPreviousModelView",previousView);matrices.put("gbufferPreviousProjection",previousProjection);
        if(needs("shadowModelView")||needs("shadowProjection")){
            matrices.put("shadowModelView",matrix("shadowModelView").identity());matrices.put("shadowProjection",matrix("shadowProjection").identity());
            if(shadowSpec!=null){shadowCamera.update(context,shadowSpec);shadowCamera.legacy(context,shadowSpec);matrices.get("shadowModelView").set(shadowCamera.view);matrices.get("shadowProjection").m22(2).m32(-1).mul(shadowCamera.projection);}
        }
        float rotation=shadowSpec==null?0:(float)Math.toRadians(shadowSpec.sunPathRotation());
        if(needs("sunPosition"))vectors.put("sunPosition",celestial(context,context.sunAngle(),rotation));if(needs("moonPosition"))vectors.put("moonPosition",celestial(context,context.moonAngle(),rotation));
        if(needs("upPosition"))vectors.put("upPosition",context.legacyView().transformDirection(new org.joml.Vector3f(0,100,0)));
        if(needs("shadowLightPosition"))vectors.put("shadowLightPosition",celestial(context,Math.cos(context.sunAngle())>0?context.sunAngle():context.moonAngle(),rotation));
        var camera=context.camera();
        if(needs("cameraPositionInt"))vectors.put("cameraPositionInt",new org.joml.Vector3f((float)Math.floor(camera.x),(float)Math.floor(camera.y),(float)Math.floor(camera.z)));
        if(needs("cameraPositionFract"))vectors.put("cameraPositionFract",new org.joml.Vector3f((float)(camera.x-Math.floor(camera.x)),(float)(camera.y-Math.floor(camera.y)),(float)(camera.z-Math.floor(camera.z))));
        if(needs("previousCameraPositionInt"))vectors.put("previousCameraPositionInt",new org.joml.Vector3f((float)Math.floor(previousCamera.x),(float)Math.floor(previousCamera.y),(float)Math.floor(previousCamera.z)));
        if(needs("previousCameraPositionFract"))vectors.put("previousCameraPositionFract",new org.joml.Vector3f((float)(previousCamera.x-Math.floor(previousCamera.x)),(float)(previousCamera.y-Math.floor(previousCamera.y)),(float)(previousCamera.z-Math.floor(previousCamera.z))));
        if(needs("skyColor"))vectors.put("skyColor",new org.joml.Vector3f(((context.skyColor()>>16)&255)/255f,((context.skyColor()>>8)&255)/255f,(context.skyColor()&255)/255f));
        if(needs("fogColor"))vectors.put("fogColor",new org.joml.Vector3f(context.fogColor().x,context.fogColor().y,context.fogColor().z));
        var eye=BlockPos.containing(context.camera().x,context.camera().y,context.camera().z);
        if(needs("eyeBrightness"))vectors.put("eyeBrightness",new org.joml.Vector3f(level==null?0:level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK,eye)*16,level==null?0:level.getBrightness(net.minecraft.world.level.LightLayer.SKY,eye)*16,0));
        var lightning=needs("lightningBoltPosition")?EnvironmentInputs.lightningPosition(level,context):null;
        if(needs("eyeBrightnessSmooth"))vectors.put("eyeBrightnessSmooth",environment.legacyEyeBrightnessSmooth());
        float partial=client.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        if(needs("playerLookVector"))vectors.put("playerLookVector",LegacyFrameInputs.lookVector(partial));
        if(needs("playerBodyVector"))vectors.put("playerBodyVector",LegacyFrameInputs.bodyVector(partial));
        int biomeCategory=biome==null?0:LegacyBiomeInputs.category(biome::is);
        float rainfall=biome==null?0:LegacyBiomeInputs.rainfall(biome.value());
        java.util.function.ToDoubleFunction<String> resolve=name->{
            var input=inputs.computeIfAbsent(name,ParsedInput::parse);
            if(input.constant()!=null)return input.constant();
            if(input.lightning()>=0)return lightning.get(input.lightning());
            if(input.matrixColumn()>=0){
                var matrix=matrices.get(input.base());
                if(matrix==null&&input.base().endsWith("Inverse")){var original=matrices.get(input.base().substring(0,input.base().length()-7));if(original!=null){matrix=matrix(input.base()).set(original).invert();matrices.put(input.base(),matrix);}}
                if(matrix!=null)return matrix.get(input.matrixColumn(),input.matrixRow());
            }
            if(input.vector()>=0){var vector=vectors.get(input.base());if(vector!=null)return vector.get(input.vector());}
            if(name.startsWith("BIOME_")){
                return biomeConstants.computeIfAbsent(name, key -> LegacyBiomeInputs.biomeId(key, id -> {
                    var value = biomeRegistry == null ? null : biomeRegistry.getValue(id);
                    return value == null ? -1 : biomeRegistry.getId(value);
                }));
            }
            return switch(name){
                case "pi"->Math.PI;case "frameCounter"->frame;case "frameTime"->delta;case "frameTimeCounter"->seconds;
                case "viewWidth"->width;case "viewHeight"->height;case "aspectRatio"->(double)width/height;
                case "worldTime"->Math.floorMod(level==null?context.gameTicks():level.getOverworldClockTime(),24000);case "worldDay"->Math.floorDiv(level==null?context.gameTicks():level.getOverworldClockTime(),24000);
                case "sunAngle"->LegacyFrameInputs.celestialCycle(context.sunAngle());
                case "centerDepthSmooth"->environment.legacyDepth();
                case "moonPhase"->context.moonPhase();case "rainStrength"->context.rain();case "wetness"->wetness;
                case "lightningFlash"->level==null?0:Math.clamp(((org.enyo.lumen.mixin.client.EnvironmentLevelAccessor)level).lumen$lightningTicks(),0,1);
                case "thunderStrength"->context.thunder();case "nightVision"->context.nativeEffects().x;case "darknessFactor","darknessLightFactor"->context.nativeEffects().y;
                case "dhRenderDistance","vxRenderDistance"->0;
                case "cameraPosition.x"->context.camera().x;case "cameraPosition.y","eyeAltitude"->context.camera().y;case "cameraPosition.z"->context.camera().z;
                case "previousCameraPosition.x"->previousCamera.x;case "previousCameraPosition.y"->previousCamera.y;case "previousCameraPosition.z"->previousCamera.z;
                case "screenBrightness"->client.options.gamma().get();case "hideGUI"->client.gui.hud.isHidden()?1:0;
                case "velocity"->context.camera().distance(previousCamera);
                case "playerMood"->player==null?0:player.getCurrentMood();
                case "isRightHanded"->player==null||player.getMainArm()==net.minecraft.world.entity.HumanoidArm.RIGHT?1:0;
                case "heldItemId"->player==null||materials==null?-1:materials.item(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(player.getMainHandItem().getItem()));
                case "heldItemId2"->player==null||materials==null?-1:materials.item(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(player.getOffhandItem().getItem()));
                case "heldBlockLightValue"->player==null?0:EnvironmentInputs.heldLight(player.getMainHandItem());
                case "heldBlockLightValue2"->player==null?0:EnvironmentInputs.heldLight(player.getOffhandItem());
                case "currentPlayerHealth"->LegacyPlayerInputs.health();case "maxPlayerHealth"->LegacyPlayerInputs.maxHealth();
                case "currentPlayerHunger"->LegacyPlayerInputs.hunger();case "maxPlayerHunger"->20;case "maxPlayerArmor"->50;
                case "currentPlayerAir"->LegacyPlayerInputs.air();case "maxPlayerAir"->LegacyPlayerInputs.maxAir();
                case "currentPlayerArmor"->LegacyPlayerInputs.armor();
                case "firstPersonCamera"->client.options.getCameraType().isFirstPerson()?1:0;
                case "isSpectator"->player!=null&&player.isSpectator()?1:0;
                case "is_hurt"->player!=null&&player.hurtTime>0?1:0;
                case "is_sneaking"->player!=null&&player.isShiftKeyDown()?1:0;
                case "is_on_ground"->player!=null&&player.onGround()?1:0;
                case "is_sprinting"->player!=null&&player.isSprinting()?1:0;
                case "is_swimming"->player!=null&&player.isSwimming()?1:0;
                case "is_invisible"->player!=null&&player.isInvisible()?1:0;
                case "is_burning"->player!=null&&player.isOnFire()?1:0;
                case "is_alive"->player!=null&&player.isAlive()?1:0;
                case "is_wet"->player!=null&&player.isInWaterOrRain()?1:0;
                case "endFlashIntensity"->context.nativeEffects().z;
                case "cloudTime"->LegacyFrameInputs.cloudTime(context.gameTicks(),partial);case "fogMode"->9729;
                case "temperature","biome_temperature"->biome==null?0:biome.value().getBaseTemperature();
                case "rainfall"->rainfall;case "biome_category"->biomeCategory;
                case "biome_precipitation"->biome==null?0:biome.value().getPrecipitationAt(eye,level.getSeaLevel()).ordinal();
                case "isEyeInWater"->context.fluid();case "near"->.05;case "far"->context.farPlane();
                case "biome"->biomeRegistry==null||biome==null?-2:biomeRegistry.getId(biome.value());
                case "blindness"->{var effect=player==null?null:player.getEffect(MobEffects.BLINDNESS);yield effect==null?0:Math.min(1,effect.getDuration()/20.0);}
                default->throw new IllegalArgumentException("Unsupported custom-expression input: "+name);
            };
        };
        expressions.evaluateAndWrite(data,resolve,delta,!valid);
        // Diagnostic runs log what the pack actually receives (custom uniforms are invisible otherwise).
        if(DIAGNOSTICS&&frame%200==100){var used=new java.util.TreeMap<String,Double>();for(String input:expressions.externalInputs())used.put(input,resolve.applyAsDouble(input));org.enyo.lumen.client.LumenClient.LOGGER.info("PACK_CUSTOM_UNIFORMS frame {}: inputs {} uniforms {}",frame,used,expressions.evaluate(resolve,0,false));}
        previousCamera.set(context.camera());
        previousView.set(matrices.get("gbufferModelView"));if(matrices.containsKey("gbufferProjection"))previousProjection.set(matrices.get("gbufferProjection"));
        RenderSystem.getDevice().createCommandEncoder().writeToBuffer(buffer.slice(),data);
    }
    @Override public void close(){buffer.close();}
    static int componentIndex(String component){
        if(component.length()!=1)return -1;
        for(String names:java.util.List.of("0123","xyzw","rgba","stpq")){int index=names.indexOf(component);if(index>=0)return index;}
        return -1;
    }
    private static org.joml.Vector3f celestial(FrameContext context,float angle,float rotation){return context.legacyView().transformDirection(new org.joml.Vector3f(-(float)Math.sin(angle),(float)Math.cos(angle)*(float)Math.cos(rotation),-(float)Math.cos(angle)*(float)Math.sin(rotation)).mul(100));}
}
