package org.enyo.lumen.client.dev;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.enyo.lumen.client.LumenClient;
import org.enyo.lumen.client.LumenShaderManager;

final class ContainerScreenSmoke {
    static void run(ClientGameTestContext context){
        context.runOnClient(client->{client.options.enableVsync().set(false);client.options.framerateLimit().set(260);client.getFramerateLimitTracker().onInputReceived();client.getWindow().setWindowed(1920,1080);client.framebufferSizeChanged();});
        context.waitFor(client->client.gameRenderer.mainRenderTarget().width==1920,200);
        sample(context,"world");
        context.runOnClient(client->{client.gui.setScreen(new InventoryScreen(client.player));});
        sample(context,"inventory");context.takeScreenshot("lumen-container-inventory");
        context.runOnClient(client->{
            var contents=new SimpleContainer(54);
            var items=java.util.List.of(Items.CHEST,Items.OAK_LOG,Items.DIAMOND_SWORD,Items.PLAYER_HEAD,Items.OAK_SIGN,Items.SHULKER_BOX,Items.TORCH,Items.DIAMOND_CHESTPLATE);
            for(int i=0;i<54;i++)contents.setItem(i,new ItemStack(items.get(i%items.size()),1));
            client.gui.setScreen(new ContainerScreen(ChestMenu.sixRows(99,client.player.getInventory(),contents),client.player.getInventory(),Component.literal("Container regression")));
        });
        sample(context,"chest");context.takeScreenshot("lumen-container-chest");
        var blur=context.computeOnClient(client->client.options.menuBackgroundBlurriness().get());
        context.runOnClient(client->client.options.menuBackgroundBlurriness().set(0));
        sample(context,"chest blur off");
        context.runOnClient(client->client.options.menuBackgroundBlurriness().set(blur));
        context.runOnClient(client->{try{LumenShaderManager.INSTANCE.off();}catch(Exception e){throw new AssertionError(e);}});
        sample(context,"chest shaders off");
        context.runOnClient(client->client.gui.setScreen(null));
        LumenClient.LOGGER.info("LUMEN_SOLAS_SMOKE: PASS (container rendering regression)");
    }
    private static void sample(ClientGameTestContext context,String phase){
        context.waitTicks(30);
        context.runOnClient(client->{client.getFramerateLimitTracker().onInputReceived();ContainerFrameTimings.reset(phase);});
        context.waitTicks(80);context.runOnClient(client->{
            ContainerFrameTimings.report();
            if(org.enyo.lumen.client.render.GeometryHooks.guiRendering()||org.enyo.lumen.client.render.GeometryHooks.hasSubmissions())throw new AssertionError("GUI leaked world submission state");
        });
    }
}
