package org.enyo.lumen.client.gui;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.util.Util;
import net.fabricmc.loader.api.FabricLoader;
public final class LumenPackScreen extends LumenScreen {
    private String draft;
    private boolean enabled;
    private int scroll;
    private List<String> packs=List.of();
    public LumenPackScreen(Screen parent){super(parent,"Shader Packs");}
    private int visibleRows(){return Math.max(1,(height-116)/24);}
    @Override protected void init(){
        if(manager()==null){
            message="Lumen could not initialize. Check the game log.";failed=true;
            button("Back",width/2-50,height-27,100,this::onClose);
            return;
        }
        if(draft==null){draft=manager().selectedPack();enabled=!draft.isBlank();}
        try{packs=manager().packs().list();}catch(Exception e){message=errorMessage(e);failed=true;}
        int panelWidth=Math.min(310,width-24),left=(width-panelWidth)/2;
        button("Vegetation",width-106,5,100,()->minecraft.gui.setScreen(new VegetationScreen(this)));
        button("Players",6,5,100,()->minecraft.gui.setScreen(new PlayerRenderingScreen(this)));
        button("Shaders: "+(enabled?"ON":"OFF"),left,37,panelWidth,()->{enabled=!enabled;rebuildWidgets();});
        scroll=Math.clamp(scroll,0,Math.max(0,packs.size()-visibleRows()));
        for(int i=scroll;i<Math.min(packs.size(),scroll+visibleRows());i++){
            String name=packs.get(i);
            addRenderableWidget(new LumenButton(name,left,65+(i-scroll)*24,panelWidth,name.equals(draft),()->{
                draft=name;enabled=true;failed=false;message="Apply or close to save this pack.";rebuildWidgets();
            }));
        }
        if(packs.isEmpty())message="Add a shader pack folder or ZIP to the packs folder.";
        button("Open Packs Folder",width/2-154,height-51,150,()->Util.getPlatform().openPath(FabricLoader.getInstance().getGameDir().resolve("shaderpacks")));
        button("Pack Settings",width/2+4,height-51,150,()->{
            minecraft.gui.setScreen(new LumenOptionsScreen(this,draft));
        }).active=enabled&&!draft.isBlank();
        button("Apply",width/2-154,height-27,100,()->perform(()->apply(this)));
        button("Back",width/2-50,height-27,100,this::onClose);
        button("Done",width/2+54,height-27,100,this::onClose);
    }
    private boolean apply(Screen returnScreen)throws Exception{
        if(manager()==null)return false;
        if(!enabled)manager().off();
        else if(!draft.isBlank()){
            if(minecraft.level!=null)return manager().requestSelection(draft,returnScreen);
            manager().stageSelection(draft);
        }
        return false;
    }
    @Override public void onClose(){
        try{if(!apply(parent))super.onClose();}catch(Exception e){message=errorMessage(e);failed=true;rebuildWidgets();}
    }
    @Override public boolean mouseScrolled(double x,double y,double horizontal,double vertical){
        if(y>=61&&y<height-58&&vertical!=0){int next=Math.clamp(scroll-(int)Math.signum(vertical),0,Math.max(0,packs.size()-visibleRows()));if(next==scroll)return false;scroll=next;rebuildWidgets();return true;}
        return super.mouseScrolled(x,y,horizontal,vertical);
    }
    @Override public void extractRenderState(GuiGraphicsExtractor graphics,int x,int y,float delta){
        int panelWidth=Math.min(322,width-12),left=(width-panelWidth)/2;
        graphics.fill(left,61,left+panelWidth,height-59,0x80000000);
        if(packs.size()>visibleRows()){
            int track=Math.max(1,height-122),thumb=Math.max(12,track*visibleRows()/packs.size());
            int top=63+(track-thumb)*scroll/Math.max(1,packs.size()-visibleRows());
            graphics.fill(left+panelWidth-3,top,left+panelWidth-1,top+thumb,0xFF999999);
        }
        super.extractRenderState(graphics,x,y,delta);
    }
}
