package org.enyo.lumen.client.dev;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.world.entity.player.PlayerSkin;

/** A client-only remote player with a fixed skin, standing in for an ActorBot. */
public final class CrowdBenchPlayer extends RemotePlayer {
    /** When set, bench players stop ticking and render at a fixed animation time (deterministic frames). */
    public static boolean frozen;
    private final PlayerSkin skin;

    CrowdBenchPlayer(ClientLevel level, GameProfile profile, PlayerSkin skin) {
        super(level, profile);
        this.skin = skin;
    }

    @Override public PlayerSkin getSkin() { return skin; }

    /** Makes previous-tick values equal current ones, so partial ticks cannot change the frame. */
    void settle() {
        setOldPosAndRot();
        yBodyRotO = yBodyRot;
        yHeadRotO = yHeadRot;
    }

    @Override public void tick() {
        if (!frozen) super.tick();
    }
}
