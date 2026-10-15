package org.enyo.lumen.client.render;

import net.minecraft.client.Minecraft;

/** Iris exposes survival resources as fractions, with -1 outside survival/adventure. */
public final class LegacyPlayerInputs {
    private LegacyPlayerInputs(){}
    private static boolean survival(){var client=Minecraft.getInstance();return client.player!=null&&client.gameMode!=null&&client.gameMode.getPlayerMode().isSurvival();}
    public static float health(){var player=Minecraft.getInstance().player;return survival()?player.getHealth()/Math.max(player.getMaxHealth(),1):-1;}
    public static float maxHealth(){return survival()?Minecraft.getInstance().player.getMaxHealth():-1;}
    public static float hunger(){return survival()?Minecraft.getInstance().player.getFoodData().getFoodLevel()/20f:-1;}
    public static float air(){var player=Minecraft.getInstance().player;return survival()?player.getAirSupply()/(float)Math.max(player.getMaxAirSupply(),1):-1;}
    public static float maxAir(){return survival()?Minecraft.getInstance().player.getMaxAirSupply():-1;}
    public static float armor(){return survival()?Minecraft.getInstance().player.getArmorValue()/50f:-1;}
}
