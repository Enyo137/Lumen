package org.enyo.lumen.client.gui;

import java.util.*;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.enyo.lumen.client.pack.NativeShaderPack;

public final class LumenOptionsScreen extends LumenScreen {
    private final Map<String,String> draft=new LinkedHashMap<>();
    private final String fileName;
    private NativeShaderPack pack;
    private boolean initialized;
    private String menu="",profileName="Custom";
    private int columns=1;
    private int scroll,entryCount;
    private final Deque<String> navigation=new ArrayDeque<>();
    public LumenOptionsScreen(Screen parent){this(parent,null);}
    public LumenOptionsScreen(Screen parent,String fileName){super(parent,"Shader Pack Settings");this.fileName=fileName;}
    @Override protected int rows(){return Math.max(1,(height-96)/24)*columns;}
    @Override protected void init(){
        pack=null;
        if(manager()==null){message="Lumen could not initialize. Check the game log.";failed=true;}
        else try{
            pack=fileName==null?manager().selectedPackInfo():manager().packInfo(fileName);
            if(pack==null)message="Select a shader pack to edit its options.";
            else{
                if(!initialized){draft.putAll(pack.optionValues());initialized=true;}
                var entries=new ArrayList<Runnable>();
                columns=1;
                if(pack.legacy()!=null&&!pack.legacy().screens().isEmpty()){
                    String property="screen"+(menu.isEmpty()?"":"."+menu)+".columns";
                    try{columns=Math.clamp(Integer.parseInt(pack.legacy().properties().getOrDefault(property,"2")),1,3);}catch(NumberFormatException ignored){columns=2;}
                    for(String name:pack.legacy().screens().getOrDefault(menu,List.of())){
                        int index=entries.size();
                        if(name.equals("<empty>"))entries.add(()->{});
                        else if(name.equals("<profile>"))entries.add(()->place(index,"Profile: "+profileName,()->nextProfile()));
                        else if(name.startsWith("[")&&name.endsWith("]")){
                            String child=name.substring(1,name.length()-1);
                            entries.add(()->place(index,pack.legacy().labels().getOrDefault("screen."+child,child)+"...",()->{navigation.push(menu);menu=child;scroll=0;rebuildWidgets();}));
                        }else if(name.equals("*"))for(String key:pack.options().keySet()){int item=entries.size();entries.add(()->option(item,key));}
                        else if(pack.options().containsKey(name))entries.add(()->option(index,name));
                        else entries.add(()->place(index,pack.legacy().labels().getOrDefault("option."+name,name),()->{}).active=false);
                    }
                }else{
                    for(String profile:pack.profiles().keySet()){int index=entries.size();entries.add(()->place(index,"Profile: "+profile,()->stageProfile(profile)));}
                    for(String key:pack.options().keySet()){int index=entries.size();entries.add(()->option(index,key));}
                }
                entryCount=entries.size();
                scroll=Math.clamp(scroll,0,Math.max(0,(entryCount+columns-1)/columns-rows()/columns));
                int first=scroll*columns;
                entries.subList(first,Math.min(entries.size(),first+rows())).forEach(Runnable::run);
                if(entries.isEmpty())message="This pack has no configurable options.";
            }
        }catch(Exception e){message=errorMessage(e);failed=true;}
        button("Defaults",width/2-154,height-51,150,()->{
            if(pack!=null){draft.clear();pack.options().forEach((key,value)->draft.put(key,value.defaultValue()));profileName="Custom";message="Defaults staged. Apply or close to save.";failed=false;rebuildWidgets();}
        }).active=pack!=null;
        button("Back",width/2+4,height-51,150,()->{if(!navigation.isEmpty()){menu=navigation.pop();scroll=0;rebuildWidgets();}else onClose();});
        button("Apply",width/2-154,height-27,100,()->perform(()->manager().stagePackOptions(pack,draft,this))).active=pack!=null;
        button("Close",width/2-50,height-27,100,this::onClose);
        button("Done",width/2+54,height-27,100,this::onClose);
    }
    private net.minecraft.client.gui.components.Button place(int index,String label,Runnable action){
        int cell=Math.min(310,width-24)/columns,col=index%columns,row=index/columns-scroll;
        return button(label,width/2-Math.min(310,width-24)/2+col*cell,42+row*24,cell-4,action);
    }
    @Override public void onClose(){
        try{if(manager()==null||pack==null||!manager().stagePackOptions(pack,draft,parent))super.onClose();}
        catch(Exception e){message=errorMessage(e);failed=true;rebuildWidgets();}
    }
    private void stageProfile(String name){
        draft.clear();pack.options().forEach((key,value)->draft.put(key,value.defaultValue()));draft.putAll(pack.profiles().get(name));
        profileName=name;message="Profile staged. Apply or close to save.";failed=false;rebuildWidgets();
    }
    private void nextProfile(){
        var profiles=new ArrayList<>(pack.profiles().keySet());Collections.sort(profiles);if(!profiles.isEmpty())stageProfile(profiles.get((profiles.indexOf(profileName)+1)%profiles.size()));
    }
    private void option(int index,String name){
        var option=pack.options().get(name);String label=pack.legacy()==null?name:pack.legacy().labels().getOrDefault("option."+name,name);
        if(pack.legacy()!=null&&pack.legacy().choices().containsKey(name)){
            var choices=pack.legacy().choices().get(name);String value=draft.get(name);
            String display=option.type().equals("bool")?(value.equals("1")?"ON":"OFF"):pack.legacy().labels().getOrDefault("value."+name+"."+value,value);
            place(index,label+": "+display,()->{draft.put(name,choices.get((choices.indexOf(value)+1)%choices.size()));profileName="Custom";rebuildWidgets();});
        }else if(option.type().equals("bool"))place(index,label+": "+(draft.get(name).equals("1")?"ON":"OFF"),()->{draft.put(name,draft.get(name).equals("1")?"0":"1");rebuildWidgets();});
        else{
            int y=42+(index-scroll)*24;
            button(label,width/2-155,y,160,()->{}).active=false;
            var box=addRenderableWidget(new EditBox(font,width/2+10,y,145,20,Component.literal(label)));
            box.setMaxLength(64);box.setValue(draft.get(name));box.setResponder(value->draft.put(name,value));
            box.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(option.type()+": "+option.min()+" to "+option.max())));
        }
    }
    @Override public boolean mouseScrolled(double x,double y,double horizontal,double vertical){
        if(y>=36&&y<height-58&&vertical!=0){
            int next=Math.clamp(scroll-(int)Math.signum(vertical),0,Math.max(0,(entryCount+columns-1)/columns-rows()/columns));
            if(next==scroll)return false;scroll=next;rebuildWidgets();return true;
        }
        return super.mouseScrolled(x,y,horizontal,vertical);
    }
    @Override public void extractRenderState(net.minecraft.client.gui.GuiGraphicsExtractor graphics,int x,int y,float delta){
        int panel=Math.min(322,width-12),left=(width-panel)/2;
        graphics.fill(left,36,left+panel,height-59,0x80000000);
        int total=(entryCount+columns-1)/columns,visible=rows()/columns;
        if(total>visible){int track=Math.max(1,height-100),thumb=Math.max(12,track*visible/total),top=38+(track-thumb)*scroll/(total-visible);graphics.fill(left+panel-3,top,left+panel-1,top+thumb,0xFF999999);}
        super.extractRenderState(graphics,x,y,delta);
    }
}
