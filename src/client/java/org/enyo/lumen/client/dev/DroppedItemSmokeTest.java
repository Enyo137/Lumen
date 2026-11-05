package org.enyo.lumen.client.dev;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.enyo.lumen.client.LumenClient;
import org.enyo.lumen.client.LumenShaderManager;
import org.enyo.lumen.client.render.DroppedItemDetail;

/** A/B geometry workload in the vanilla renderer, with 1,024 persistent full stacks. */
public final class DroppedItemSmokeTest implements FabricClientGameTest {
    @Override public void runTest(ClientGameTestContext context) {
        boolean previous = DroppedItemDetail.enabled;
        try (var world = context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            var origin = new net.minecraft.world.phys.Vec3(0, 200, 0);
            context.runOnClient(client -> {
                try { LumenShaderManager.INSTANCE.off(); }
                catch (Exception e) { throw new AssertionError(e); }
                client.player.setYRot(0);
                client.player.setXRot(0);
            });
            world.getServer().runOnServer(server -> {
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "gamemode creative @a");
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "tp @a 0 200 0 0 0");
                server.getPlayerList().getPlayers().forEach(player -> player.setNoGravity(true));
                var level = server.overworld();
                for (int i = 0; i < 1024; i++) {
                    var item = new ItemEntity(level, origin.x + (i % 32 - 15.5) * .25,
                            origin.y + 1 + (i / 32) * .03, origin.z + 14,
                            new ItemStack(i % 2 == 0 ? Items.STONE : Items.DIAMOND, 64));
                    item.setNoGravity(true);
                    item.setDeltaMovement(0, 0, 0);
                    level.addFreshEntity(item);
                }
            });
            world.getConnection().waitForClientboundPackets();
            context.waitTicks(60);
            for (boolean enabled : new boolean[] {false, true, false, true}) {
                context.runOnClient(client -> DroppedItemDetail.enabled = enabled);
                context.waitTicks(20);
                context.runOnClient(client -> DroppedItemDetail.resetMeasurements());
                context.waitTicks(80);
                context.runOnClient(client -> {
                    long submissions = DroppedItemDetail.submissions;
                    long before = DroppedItemDetail.originalCopies, after = DroppedItemDetail.renderedCopies;
                    if (submissions < 1024) throw new AssertionError("Item workload not visible: " + submissions);
                    if (enabled ? after * 5 != before : after != before)
                        throw new AssertionError("Unexpected copy counts: " + before + " -> " + after);
                    int count = 0;
                    for (var entity : client.level.entitiesForRendering()) if (entity instanceof ItemEntity item) {
                        count++;
                        if (item.getItem().getCount() != 64) throw new AssertionError("Stack mutated");
                    }
                    if (count != 1024) throw new AssertionError("Missing entities: " + count);
                    LumenClient.LOGGER.info("LUMEN_DROPPED_ITEMS: enabled={} submissions={} copies={}->{} submitNsPerEntity={}",
                            enabled, submissions, before, after, DroppedItemDetail.submitNanos / submissions);
                });
            }
        } finally {
            context.runOnClient(client -> DroppedItemDetail.enabled = previous);
        }
        LumenClient.LOGGER.info("LUMEN_DROPPED_ITEMS: PASS");
    }
}
