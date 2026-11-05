package org.enyo.lumen.client.dev;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.RenderSystem;
import java.util.*;
import java.util.concurrent.atomic.*;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.item.*;
import org.enyo.lumen.client.*;

/** Named material identities and companion maps must agree across native draw adapters. */
public final class PbrWorldSmokeTest implements FabricClientGameTest {
    @Override public void runTest(ClientGameTestContext context) {
        if(!FabricLoader.getInstance().isDevelopmentEnvironment() || !Boolean.getBoolean("lumen.pbrSmokeTest")) return;
        try(var world=context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            var origin=context.computeOnClient(client->client.player.blockPosition());
            world.getServer().runOnServer(server->{
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"time set noon");
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"summon minecraft:pig "+(origin.getX()-2)+" "+origin.getY()+" "+(origin.getZ()+4)+" {NoAI:1b,Silent:1b}");
                server.overworld().setBlock(origin.offset(1,0,3),Blocks.CHEST.defaultBlockState(),3);
                for(int x=-5;x<=5;x++) for(int z=-2;z<=7;z++) server.overworld().setBlock(origin.offset(x,-1,z),Blocks.QUARTZ_BLOCK.defaultBlockState(),3);
            });
            world.getConnection().waitForClientboundPackets();world.getConnection().waitForChunksRender();
            // The integrated server owns inventory; a client-only assignment can be
            // overwritten by a pending slot update before the hand is drawn.
            world.getServer().runOnServer(server->server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"item replace entity @p weapon.mainhand with minecraft:diamond_sword"));
            world.getConnection().waitForClientboundPackets();
            context.runOnClient(client->{
                client.player.setYRot(0);client.player.setXRot(15);
                try {installTangentProbe(client.gameDirectory.toPath().resolve("shaderpacks/Lumen-PBR")); LumenShaderManager.INSTANCE.select("Lumen-PBR");}catch(Exception e){throw new AssertionError(e);}
            });
            context.waitTicks(20);verify(context,true);context.takeScreenshot("lumen-pbr-lighting");
            context.runOnClient(client->{try{LumenShaderManager.INSTANCE.profile("MATERIALS");}catch(Exception e){throw new AssertionError(e);}});
            context.waitTicks(5);verify(context,true);context.takeScreenshot("lumen-pbr-material-ids");
            var reload=context.computeOnClient(client->client.reloadResourcePacks());
            context.waitFor(client->reload.isDone(),400);reload.join();context.waitFor(client->client.gui.overlay()==null,400);
            context.waitTicks(10);verify(context,true);
            context.runOnClient(client->{try{LumenShaderManager.INSTANCE.reload();}catch(Exception e){throw new AssertionError(e);}});
            context.waitTicks(10);verify(context,true);
            // Test automatic resource-pack _n/_s lookup by removing the pig's explicit overrides.
            context.runOnClient(client->{
                try {
                    var packs=client.gameDirectory.toPath().resolve("shaderpacks");
                    var original=packs.resolve("Lumen-PBR"); var copy=packs.resolve("Lumen-PBR-Resource");
                    try(var paths=java.nio.file.Files.walk(original)) {
                        for(var path:paths.toList()) {var target=copy.resolve(original.relativize(path));if(java.nio.file.Files.isDirectory(path))java.nio.file.Files.createDirectories(target);else java.nio.file.Files.copy(path,target,java.nio.file.StandardCopyOption.REPLACE_EXISTING);}
                    }
                    var json=com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(copy.resolve("lumen.json"))).getAsJsonObject();
                    var pig=json.getAsJsonObject("materials").getAsJsonObject("entries").getAsJsonObject("minecraft:textures/entity/pig/pig_temperate.png");
                    pig.remove("normal");pig.remove("specular");
                    java.nio.file.Files.writeString(copy.resolve("lumen.json"),json.toString());
                    var root=client.gameDirectory.toPath().resolve("resourcepacks/Lumen-PBR-Fixture");
                    var images=root.resolve("assets/minecraft/textures/entity/pig");java.nio.file.Files.createDirectories(images);
                    java.nio.file.Files.copy(original.resolve("textures/pig_normal.png"),images.resolve("pig_temperate_n.png"),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    java.nio.file.Files.copy(original.resolve("textures/pig_specular.png"),images.resolve("pig_temperate_s.png"),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    java.nio.file.Files.writeString(root.resolve("pack.mcmeta"),"{\"pack\":{\"description\":\"Lumen PBR GPU fixture\",\"min_format\":88,\"max_format\":88}}");
                    client.getResourcePackRepository().reload();
                    client.options.resourcePacks.add("file/Lumen-PBR-Fixture");
                    client.getResourcePackRepository().setSelected(client.options.resourcePacks);
                    LumenShaderManager.INSTANCE.select("Lumen-PBR-Resource");
                } catch(Exception e){throw new AssertionError(e);}
            });
            var resourceReload=context.computeOnClient(client->client.reloadResourcePacks());
            context.waitFor(client->resourceReload.isDone(),400);resourceReload.join();context.waitFor(client->client.gui.overlay()==null,400);
            context.waitTicks(10);verify(context,true);
            world.getServer().runOnServer(server->server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"item replace entity @p weapon.mainhand with minecraft:chest"));
            world.getConnection().waitForClientboundPackets();
            context.waitTicks(20);verify(context,false);context.takeScreenshot("lumen-pbr-held-chest");
            context.runOnClient(client->client.gameRenderer.mainRenderTarget().resize(640,360));
            context.waitTicks(5);verify(context,false);
            context.runOnClient(client->{
                try{LumenShaderManager.INSTANCE.off();}catch(Exception e){throw new AssertionError(e);}
                client.gameRenderer.mainRenderTarget().resize(client.getWindow().getWidth(),client.getWindow().getHeight());
                client.options.resourcePacks.remove("file/Lumen-PBR-Fixture");
            });
        }
        LumenClient.LOGGER.info("LUMEN_PBR_SMOKE: PASS (terrain/entity/block entity/hand IDs, normal/specular maps, tangent frames, resource companions, profiles, pack/resource reload, held chest, resize and Off)");
    }
    private static void verify(ClientGameTestContext context,boolean sword) {
        AtomicInteger completed=new AtomicInteger();AtomicReference<Throwable> error=new AtomicReference<>();
        context.runOnClient(client->{
            var renderer=LumenShaderManager.INSTANCE.activeRenderer();
            if(renderer==null)throw new AssertionError("PBR disabled: "+LumenShaderManager.INSTANCE.status());
            for(String name:List.of("materialData","materialNormal","materialSpecular","materialTangent","materialBasis","tangentProbe")) {
                var texture=renderer.targetTexture(name);int pixels=texture.getWidth(0)*texture.getHeight(0);
                int stride=name.equals("materialData")||name.equals("materialBasis")||name.equals("tangentProbe")?16:name.equals("materialSpecular")?4:8;
                var buffer=RenderSystem.getDevice().createBuffer(()->"PBR readback",GpuBuffer.USAGE_COPY_DST|GpuBuffer.USAGE_MAP_READ,pixels*stride);
                RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(texture,buffer,0,()->{
                    try(var mapped=buffer.map(true,false)) {
                        var data=mapped.data().order(java.nio.ByteOrder.nativeOrder());int written=0;Map<Integer,Integer> ids=new HashMap<>();
                        for(int i=0;i<pixels;i++) {
                            int offset=i*stride;
                            if(name.equals("tangentProbe")) {
                                int x=i%6;float expected=x>=2&&x<4 ? -1 : 1;
                                if(Math.abs(data.getFloat(offset)-expected)>0.01||Math.abs(data.getFloat(offset+4))>0.01||Math.abs(data.getFloat(offset+8))>0.01||Math.abs(data.getFloat(offset+12)-expected)>0.01)throw new AssertionError("Mirrored/degenerate UV tangent mismatch at pixel "+x);
                                written++;
                            } else if(name.equals("materialData")) {
                                float coverage=data.getFloat(offset+12);if(coverage<0.5)continue;written++;
                                float id=data.getFloat(offset),flags=data.getFloat(offset+4),stage=data.getFloat(offset+8);
                                if(!Float.isFinite(id)||id!=Math.rint(id)||!Set.of(0,101,201,301,401).contains((int)id))throw new AssertionError("Unstable/unknown material ID: "+id);
                                if(id>0&&flags!=3)throw new AssertionError("Missing PBR companion for ID "+id+": "+flags);
                                if(id==101&&stage!=0||id==201&&stage!=1||id==401&&stage!=3)throw new AssertionError("Material/stage mismatch: "+id+"/"+stage);
                                ids.merge((int)id,1,Integer::sum);
                            } else if(name.equals("materialBasis")) {
                                float tLength=data.getFloat(offset+4);if(tLength==0)continue;written++;
                                float dot=data.getFloat(offset),bLength=data.getFloat(offset+8),det=data.getFloat(offset+12);
                                if(!Float.isFinite(dot)||Math.abs(dot)>0.01||Math.abs(tLength-1)>0.01||Math.abs(bLength-1)>0.01||Math.abs(Math.abs(det)-1)>0.01)throw new AssertionError("Invalid tangent basis");
                            } else if(name.equals("materialSpecular")) {
                                int r=Byte.toUnsignedInt(data.get(offset)),g=Byte.toUnsignedInt(data.get(offset+1)),b=Byte.toUnsignedInt(data.get(offset+2));
                                if(r+g+b==0)continue;written++;
                                if(r!=64||g!=128||b!=192)throw new AssertionError("Specular channels were altered: "+r+","+g+","+b);
                            } else {
                                float w=Float.float16ToFloat(data.getShort(offset+6));if(w==0)continue;written++;
                                float x=Float.float16ToFloat(data.getShort(offset)),y=Float.float16ToFloat(data.getShort(offset+2)),z=Float.float16ToFloat(data.getShort(offset+4));
                                float length=x*x+y*y+z*z;
                                if(!Float.isFinite(length)||Math.abs(length-1)>0.02)throw new AssertionError("Invalid normal/tangent length: "+length);
                                if(name.equals("materialTangent")&&Math.abs(w)!=1)throw new AssertionError("Invalid tangent handedness");
                            }
                        }
                        if(name.equals("materialData")) {
                            LumenClient.LOGGER.info("PBR material pixels: {}",ids);
                            for(int id:new int[]{101,201,301})if(ids.getOrDefault(id,0)<20)throw new AssertionError("Missing mapped material: "+id);
                            if(sword&&ids.getOrDefault(401,0)<20)throw new AssertionError("Missing held item material");
                        }
                        if(!name.equals("tangentProbe")&&written<20)throw new AssertionError("Empty PBR attachment: "+name);
                    }catch(Throwable t){error.compareAndSet(null,t);}finally{buffer.close();completed.incrementAndGet();}
                },0);
            }
        });
        context.waitFor(client->completed.get()==6,400);
        if(error.get()!=null)throw new AssertionError("PBR GPU verification failed",error.get());
    }
    private static void installTangentProbe(java.nio.file.Path root)throws Exception {
        var json=com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(root.resolve("lumen.json"))).getAsJsonObject();
        var target=new com.google.gson.JsonObject();target.addProperty("format","RGBA32_FLOAT");target.addProperty("width",6);target.addProperty("height",2);
        json.getAsJsonObject("targets").add("tangentProbe",target);
        var pass=new com.google.gson.JsonObject();pass.addProperty("name","tangentProbe");pass.addProperty("vertex","shaders/post.vert");pass.addProperty("fragment","shaders/tangent_probe.frag");
        var outputs=new com.google.gson.JsonArray();outputs.add("tangentProbe");pass.add("outputs",outputs);pass.add("inputs",new com.google.gson.JsonObject());
        json.getAsJsonArray("passes").add(pass);
        java.nio.file.Files.writeString(root.resolve("lumen.json"),json.toString());
        String source="""
                #version 330 core
                in vec2 LumenUV;
                layout(location=0) out vec4 tangent;
                void main() {
                    vec2 uv = gl_FragCoord.x < 2.0 ? LumenUV : gl_FragCoord.x < 4.0 ? vec2(-LumenUV.x,LumenUV.y) : vec2(0.0);
                    tangent = LumenTangentData(vec3(LumenUV,0.0),uv,vec3(0.0,0.0,1.0));
                }
                """;
        java.nio.file.Files.writeString(root.resolve("shaders/tangent_probe.frag"),org.enyo.lumen.client.render.PbrShader.decorate(source,false));
    }
}
