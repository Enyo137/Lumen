package org.enyo.lumen.client.render;

import java.nio.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.enyo.lumen.client.pack.NativeShaderPack;

/** Palette-compressed classification covers loaded render-distance sections, not just the voxel volume. */
public final class LegacyMaterialVolume {
    static final String SECTIONS="legacy_material_sections",CELLS="legacy_material_cells",STATES="legacy_material_states";
    static final int WIDTH=256,HEIGHT=256,SLOTS=4096,CELL_WIDTH=4096;
    private final int cellWidth;
    private int capacity=SLOTS,cellHeight;
    private final LegacyMaterialMap ids;
    private record Section(java.lang.ref.WeakReference<LevelChunk> chunk,long version,long generation,int descriptor,int slot){}
    private final Map<Long,Section> cache=new HashMap<>();
    private final ArrayDeque<Integer> free=new ArrayDeque<>();
    private final ByteBuffer lookup=ByteBuffer.allocateDirect(WIDTH*HEIGHT*WIDTH*4).order(ByteOrder.nativeOrder());
    static final int DENSE_BUDGET=8,SECTION_BUDGET=256;
    private final ByteBuffer cells=ByteBuffer.allocateDirect(DENSE_BUDGET*16384).order(ByteOrder.nativeOrder());
    private ByteBuffer lookupUpload=ByteBuffer.allocateDirect(SECTION_BUDGET*4).order(ByteOrder.nativeOrder());
    private final List<ComputeGraph.ImageRegion> cellCopies=new ArrayList<>();
    private record Column(int x,int z){}
    private final ArrayDeque<Column> columns=new ArrayDeque<>();
    private int sectionCursor,densePrepared;
    int visitedSections;
    long preparationNanos;
    private boolean rescan;
    private boolean preparedOnce;
    boolean ready(){return preparedOnce;}
    boolean pending(){return rescan||!columns.isEmpty();}
    private final TreeSet<Integer> dirtyLookup=new TreeSet<>();
    private Object world;
    void releaseWorld(){world=null;cache.clear();columns.clear();preparedOnce=false;}
    private boolean statesUploaded;
    private long revision=-1,tick=Long.MIN_VALUE;
    private int ox=Integer.MIN_VALUE,oy,oz;
    LegacyMaterialVolume(Map<String,String> properties,int width,int height){ids=new LegacyMaterialMap(properties);cellWidth=width;cellHeight=height;capacity=width*height/4096;reset();}
    private void reset(){cache.clear();free.clear();for(int i=0;i<capacity;i++)free.add(i);org.lwjgl.system.MemoryUtil.memSet(lookup,0);lookup.clear();dirtyLookup.clear();columns.clear();sectionCursor=0;rescan=true;preparedOnce=false;}
    public static void resources(Map<String,NativeShaderPack.StorageImage> images){
        images.put(SECTIONS,new NativeShaderPack.StorageImage("R32_UINT",WIDTH,HEIGHT,WIDTH,true,false,false,false));
        images.put(CELLS,new NativeShaderPack.StorageImage("R32_UINT",CELL_WIDTH,4096,1,true,false,false,false));
        images.put(STATES,new NativeShaderPack.StorageImage("R32_UINT",4096,16,1,true,false,false,false));
    }
    static org.joml.Vector3i origin(FrameContext context){
        var level=Minecraft.getInstance().level;
        return new org.joml.Vector3i(((int)Math.floor(context.camera().x)>>4)-WIDTH/2,level==null?0:level.getMinY()>>4,((int)Math.floor(context.camera().z)>>4)-WIDTH/2);
    }
    void update(ComputeGraph graph,FrameContext context,boolean reset){
        long started=System.nanoTime();densePrepared=0;visitedSections=0;preparationNanos=0;
        if(!statesUploaded||reset){
            var data=ByteBuffer.allocateDirect(65536*4).order(ByteOrder.nativeOrder());
            for(int i=0;i<65536;i++){
                var state=i<net.minecraft.world.level.block.Block.BLOCK_STATE_REGISTRY.size()?net.minecraft.world.level.block.Block.stateById(i):null;
                boolean kelp=state!=null&&(state.is(net.minecraft.world.level.block.Blocks.KELP)||state.is(net.minecraft.world.level.block.Blocks.KELP_PLANT));
                int emission=state==null?0:state.getLightEmission();
                data.putInt(((state==null?-1:ids.block(state))&65535)|(kelp?65536:0)|(emission&15)<<17);
            }
            data.flip();graph.uploadRegion(STATES,0,0,0,4096,16,1,data);statesUploaded=true;
        }
        var level=Minecraft.getInstance().level;if(level==null||context.worldIdentity()==null)return;
        var origin=origin(context);var changes=WorldGeometryChanges.get(level);
        boolean changed=world!=context.worldIdentity();
        boolean moved=origin.x!=ox||origin.y!=oy||origin.z!=oz;
        if(!reset&&!changed&&!moved&&revision==changes.revision&&!pending())return;
        if(moved||revision!=changes.revision)rescan=true;
        if(moved){columns.clear();sectionCursor=0;}
        if(changed||reset){reset();world=context.worldIdentity();}
        ox=origin.x;oy=origin.y;oz=origin.z;tick=context.gameTicks();revision=changes.revision;
        int count=(level.getMaxY()>>4)-oy+1;if(count>HEIGHT)throw new IllegalStateException("Dimension exceeds legacy material section height");
        // Ordinary camera steps preserve existing pages. Sweep only when starting
        // a preparation cycle, rather than for every frame of the pending queue.
        if(columns.isEmpty()){
        var iterator=cache.entrySet().iterator();while(iterator.hasNext()){
            var entry=iterator.next();int x=SectionPos.x(entry.getKey()),y=SectionPos.y(entry.getKey()),z=SectionPos.z(entry.getKey());
            if(x<ox||x>=ox+WIDTH||y<oy||y>=oy+count||z<oz||z>=oz+WIDTH||entry.getValue().chunk.get()==null){if(entry.getValue().slot>=0)free.add(entry.getValue().slot);setLookup(x,y,z,0);iterator.remove();}
        }
        int radius=Math.min(WIDTH/2-1,Minecraft.getInstance().options.renderDistance().get()+1);
        int cx=ox+WIDTH/2,cz=oz+WIDTH/2;
        var ordered=new ArrayList<Column>();for(int z=cz-radius;z<=cz+radius;z++)for(int x=cx-radius;x<=cx+radius;x++)ordered.add(new Column(x,z));
        ordered.sort(Comparator.comparingInt(c->Math.max(Math.abs(c.x-cx),Math.abs(c.z-cz))));columns.addAll(ordered);sectionCursor=0;rescan=false;
        }
        cells.clear();cellCopies.clear();densePrepared=0;int visited=0;
        while(!columns.isEmpty()&&visited<SECTION_BUDGET){
            var column=columns.peekFirst();int x=column.x,z=column.z;
            var chunk=level.getChunkSource().getChunk(x,z,ChunkStatus.FULL,false);
            var sections=chunk==null?null:chunk.getSections();
            if(sectionCursor>=count){columns.removeFirst();sectionCursor=0;continue;}
            int y=sectionCursor;visited++;
                long key=SectionPos.asLong(x,oy+y,z);var previous=cache.get(key);long version=changes.version(key);
                if(sections==null||y>=sections.length){if(previous!=null){if(previous.slot>=0)free.add(previous.slot);cache.remove(key);setLookup(x,oy+y,z,0);}sectionCursor++;continue;}
                if(previous==null||previous.chunk.get()!=chunk||previous.version!=version||previous.generation!=changes.generation){
                    var prepared=classify(graph,chunk,sections[y],version,changes.generation,previous);
                    if(prepared==null)break;
                    previous=prepared;cache.put(key,previous);
                }
                setLookup(x,oy+y,z,previous.descriptor);
                sectionCursor++;
        }
        cells.flip();graph.uploadRegions(CELLS,cells,cellCopies);
        if(columns.isEmpty())preparedOnce=true;
        // The section table is a world-aligned ring. Camera movement does not relocate
        // or re-upload existing lighting/material data; only changed runs are transferred.
        var lookupCopies=new ArrayList<ComputeGraph.ImageRegion>();
        int uploadBytes=dirtyLookup.size()*4;
        if(lookupUpload.capacity()<uploadBytes)lookupUpload=ByteBuffer.allocateDirect(Integer.highestOneBit(uploadBytes-1)<<1).order(ByteOrder.nativeOrder());
        lookupUpload.clear();
        while(!dirtyLookup.isEmpty()){
            int first=dirtyLookup.pollFirst(),end=first+1;
            while(end%WIDTH!=0&&dirtyLookup.remove(end))end++;
            var data=lookup.duplicate().order(ByteOrder.nativeOrder());data.position(first*4).limit(end*4);
            int offset=lookupUpload.position();lookupUpload.put(data);
            lookupCopies.add(new ComputeGraph.ImageRegion(first%WIDTH,(first/WIDTH)%HEIGHT,first/(WIDTH*HEIGHT),end-first,1,1,offset));
        }
        lookupUpload.flip();graph.uploadRegions(SECTIONS,lookupUpload,lookupCopies);
        visitedSections=visited;preparationNanos=System.nanoTime()-started;
    }
    private void setLookup(int x,int y,int z,int descriptor){
        int index=(((z&(WIDTH-1))*HEIGHT+(y&(HEIGHT-1)))*WIDTH+(x&(WIDTH-1)));
        if(lookup.getInt(index*4)!=descriptor){lookup.putInt(index*4,descriptor);dirtyLookup.add(index);}
    }
    private Section classify(ComputeGraph graph,LevelChunk chunk,LevelChunkSection section,long version,long generation,Section previous){
        int packed=classify(section.getBlockState(0,0,0)),id=packed&65535,fluid=packed>>>16;
        if((fluid==65535||fluid==id)&&!section.getStates().maybeHas(state->classify(state)!=packed)){if(previous!=null&&previous.slot>=0)free.add(previous.slot);return new Section(new java.lang.ref.WeakReference<>(chunk),version,generation,0x80000000|(fluid==65535?0:0x40000000)|id,-1);}
        if(densePrepared>=DENSE_BUDGET)return null;densePrepared++;
        if(previous!=null&&previous.slot>=0)free.add(previous.slot);
        if(free.isEmpty()){
            int nextHeight=Math.min(graph.maxImage2D(),cellHeight*2);
            if(nextHeight<=cellHeight)throw new IllegalStateException("Material storage reached the GPU image limit");
            graph.growImage(CELLS,cellWidth,nextHeight);int nextCapacity=nextHeight*(cellWidth/4096);
            for(int i=capacity;i<nextCapacity;i++)free.add(i);capacity=nextCapacity;cellHeight=nextHeight;
        }
        int slot=free.removeFirst(),offset=cells.position();
        for(int z=0;z<16;z++)for(int y=0;y<16;y++)for(int x=0;x<16;x++)cells.putInt(classify(section.getBlockState(x,y,z)));
        cellCopies.add(new ComputeGraph.ImageRegion((slot%(cellWidth/4096))*4096,slot/(cellWidth/4096),0,4096,1,1,offset));
        return new Section(new java.lang.ref.WeakReference<>(chunk),version,generation,slot+1,slot);
    }
    private int classify(net.minecraft.world.level.block.state.BlockState state){
        var fluid=state.getFluidState();return (ids.block(state)&65535)|((fluid.isEmpty()?-1:ids.block(fluid.createLegacyBlock()))&65535)<<16;
    }
    static final String GLSL="""
        int lumen_originalStateMaterial(uint stamp){
            uint state=stamp-1u;
            uint id=texelFetch(LumenVolume_legacy_material_states,ivec2(state&4095u,state>>12),0).r&65535u;
            return id==65535u?-1:int(id);
        }
        bool lumen_originalKelp(uint stamp){uint state=stamp-1u;return stamp!=0u&&(texelFetch(LumenVolume_legacy_material_states,ivec2(state&4095u,state>>12),0).r&65536u)!=0u;}
        float lumen_originalEmission(uint stamp){if(stamp==0u)return 0.0;uint state=stamp-1u;return float((texelFetch(LumenVolume_legacy_material_states,ivec2(state&4095u,state>>12),0).r>>17u)&15u);}
        uint lumen_originalPackedMaterial(vec3 relativeCenter){
            vec3 fraction=fract(lumenLegacyCamera.cameraPositionLow.xyz);
            ivec3 block=ivec3(lumenLegacyCamera.cameraPositionHigh.xyz)+ivec3(floor(lumenLegacyCamera.cameraPositionLow.xyz))+ivec3(floor(relativeCenter+fraction));
            ivec3 section=(block>>4)-ivec3(lumenLegacyExtras.materialOrigin.xyz);
            ivec3 size=textureSize(LumenVolume_legacy_material_sections,0);
            if(any(lessThan(section,ivec3(0)))||any(greaterThanEqual(section,size)))return 0xffffffffu;
            ivec3 ring=(block>>4)&(size-1);
            uint descriptor=texelFetch(LumenVolume_legacy_material_sections,ring,0).r;
            if(descriptor==0u)return 0xffffffffu;
            uint packed;
            if((descriptor&0x80000000u)!=0u){uint id=descriptor&65535u;packed=id|(((descriptor&0x40000000u)!=0u?id:65535u)<<16);}
            else{
                ivec3 cell=block&15;uint index=uint(cell.x+cell.y*16+cell.z*256);
                uint word=(descriptor-1u)*4096u+index;
                uint width=uint(textureSize(LumenVolume_legacy_material_cells,0).x);
                packed=texelFetch(LumenVolume_legacy_material_cells,ivec2(word%width,word/width),0).r;
            }
            return packed;
        }
        int lumen_originalMaterial(vec3 relativeCenter){uint id=lumen_originalPackedMaterial(relativeCenter)&65535u;return id==65535u?-1:int(id);}
        int lumen_originalFluidMaterial(vec3 relativeCenter){uint id=lumen_originalPackedMaterial(relativeCenter)>>16;return id==65535u?-1:int(id);}
        """;
}
