package org.enyo.lumen.client.gui;

import net.minecraft.client.gui.screens.Screen;
import org.enyo.lumen.client.render.VegetationOptions;

public final class VegetationScreen extends LumenScreen {
    public VegetationScreen(Screen parent){super(parent,"Vegetation");}
    @Override protected void init(){
        int left=width/2-150;
        boolean ready=manager()!=null;
        button("Vegetation coverage: "+(VegetationOptions.coverage?(VegetationOptions.packCoverage?"ON":"ON (pack fallback)"):"OFF"),left,55,300,()->perform(()->manager().setVegetation(!VegetationOptions.coverage,VegetationOptions.distance))).active=ready;
        button("Small plant culling: "+(VegetationOptions.distance==0?"OFF":VegetationOptions.distance+"-"+(VegetationOptions.distance+16)+" blocks"),left,81,300,()->perform(()->{
            int next=switch(VegetationOptions.distance){case 0->160;case 160->192;case 192->256;case 256->96;case 96->64;case 64->48;default->0;};
            manager().setVegetation(VegetationOptions.coverage,next);
        })).active=ready;
        button("Apply and Reload Resources",left,113,300,()->{
            minecraft.reloadResourcePacks();minecraft.gui.setScreen(parent);
        });
        button("Done",left,height-27,300,this::onClose);
        if(!ready){message="Lumen could not initialize. Check the game log.";failed=true;}
        else message=VegetationOptions.coverage&&!VegetationOptions.packCoverage?"This pack keeps authored mips. Apply reloads culling settings.":"Apply reloads textures and shaders; culling defaults to OFF.";
    }
}
