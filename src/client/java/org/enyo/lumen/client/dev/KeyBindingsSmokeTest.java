package org.enyo.lumen.client.dev;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import org.enyo.lumen.client.*;
import org.lwjgl.glfw.GLFW;

/** Sends key clicks through Minecraft's mapping and the real client-tick handler. */
public final class KeyBindingsSmokeTest implements FabricClientGameTest {
    @Override public void runTest(ClientGameTestContext context){
        if(!Boolean.getBoolean("lumen.keyBindingsSmokeTest"))return;
        var toggle=context.computeOnClient(client->java.util.Arrays.stream(client.options.keyMappings)
            .filter(key->key.getName().equals("key.lumen.toggle_shaders")).findFirst().orElseThrow());
        if(toggle.getDefaultKey().getValue()!=GLFW.GLFW_KEY_K)throw new AssertionError("Toggle default is not K");
        var previous=context.computeOnClient(client->KeyMappingHelper.getBoundKeyOf(toggle));
        try(var world=context.worldBuilder().create()){
            world.getConnection().waitForChunksRender();context.waitFor(client->client.gui.screen()==null&&client.gui.overlay()==null);
            context.runOnClient(client->{try{
                toggle.setKey(InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_K));KeyMapping.resetMapping();
                LumenShaderManager.INSTANCE.select("Lumen-Example");
                KeyMapping.click(KeyMappingHelper.getBoundKeyOf(toggle));
            }catch(Exception error){throw new AssertionError(error);}});
            context.waitTicks(2);
            context.runOnClient(client->{if(!LumenShaderManager.INSTANCE.selectedPack().isBlank())throw new AssertionError("K did not disable shaders");KeyMapping.click(KeyMappingHelper.getBoundKeyOf(toggle));});
            context.waitTicks(2);
            context.runOnClient(client->{if(!LumenShaderManager.INSTANCE.selectedPack().equals("Lumen-Example"))throw new AssertionError("K did not restore shaders");
                client.gui.setScreen(new org.enyo.lumen.client.gui.LumenPackScreen(null));KeyMapping.click(KeyMappingHelper.getBoundKeyOf(toggle));});
            context.waitTicks(2);
            context.runOnClient(client->{if(!LumenShaderManager.INSTANCE.selectedPack().equals("Lumen-Example"))throw new AssertionError("Menu key click toggled shaders");
                client.gui.screen().onClose();toggle.setKey(InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_J));KeyMapping.resetMapping();KeyMapping.click(KeyMappingHelper.getBoundKeyOf(toggle));});
            context.waitTicks(2);
            context.runOnClient(client->{if(!LumenShaderManager.INSTANCE.selectedPack().isBlank())throw new AssertionError("Rebound toggle did not disable shaders");
                LumenClient.LOGGER.info("LUMEN_KEY_BINDINGS: PASS (default K, off/on restoration, menu suppression and rebind)");});
        }finally{context.runOnClient(client->{toggle.setKey(previous);KeyMapping.resetMapping();});}
    }
}
