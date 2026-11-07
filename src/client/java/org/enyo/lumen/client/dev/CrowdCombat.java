package org.enyo.lumen.client.dev;

import java.util.List;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.phys.Vec3;

/**
 * Drives the bench crowd like a server running a fight: every tick each bot gets what the
 * position, head-rotation, swing and hurt packets would give it (the same client entry points the
 * packet handlers call), so walking limbs, interpolation, swings and the red hurt flash are all live.
 */
final class CrowdCombat {
    static boolean active;
    private static int tick;
    private static boolean registered;

    static void install(List<CrowdBenchPlayer> players) {
        if (registered) return;
        registered = true;
        Vec3[] home = new Vec3[players.size()];
        for (int i = 0; i < home.length; i++) home[i] = players.get(i).position();
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (!active || client.level == null) return;
            tick++;
            for (int i = 0; i < players.size(); i++) {
                CrowdBenchPlayer bot = players.get(i);
                if (bot.isRemoved()) continue;
                // A small circle at sprint speed (~0.28 blocks/tick), each bot out of phase.
                double phase = i * 2.399963, speed = 0.18 + (i % 5) * 0.02;
                double a = phase + tick * speed;
                Vec3 target = home[i].add(Math.cos(a) * 1.5, 0, Math.sin(a) * 1.5);
                float yaw = (float) Math.toDegrees(Math.atan2(-Math.cos(a), -Math.sin(a))) ;
                bot.moveOrInterpolateTo(target, yaw, (float) (Math.sin(a * 0.7) * 20));
                bot.lerpHeadTo(yaw + (float) (Math.sin(a * 1.3) * 30), 3);
                if ((i + tick) % 8 == 0) bot.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false);
                if ((i * 7 + tick) % 30 == 0) bot.animateHurt(yaw);
            }
        });
    }

    private CrowdCombat() {}
}
