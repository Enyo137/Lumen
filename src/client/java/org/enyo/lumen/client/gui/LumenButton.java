package org.enyo.lumen.client.gui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
/** Flat shader-menu controls. */
final class LumenButton extends Button {
    private final boolean selected;
    LumenButton(String label,int x,int y,int width,boolean selected,Runnable action) {
        super(x,y,width,20,Component.literal(label),b->action.run(),DEFAULT_NARRATION);
        this.selected=selected;
    }
    @Override protected void extractContents(GuiGraphicsExtractor graphics,int mouseX,int mouseY,float delta) {
        boolean hover=isHoveredOrFocused()&&active;
        graphics.fill(getX(),getY(),getX()+getWidth(),getY()+getHeight(),selected?0xCC485665:hover?0xCC404040:0xB0202020);
        graphics.outline(getX(),getY(),getWidth(),getHeight(),selected||hover?0xFFD0D0D0:0xFF606060);
        var font=Minecraft.getInstance().font;
        graphics.centeredText(font,font.plainSubstrByWidth(getMessage().getString(),getWidth()-8),getX()+getWidth()/2,getY()+6,active?0xFFFFFFFF:0xFF999999);
    }
}
