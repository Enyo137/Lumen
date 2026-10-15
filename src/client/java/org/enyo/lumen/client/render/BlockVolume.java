package org.enyo.lumen.client.render;

import java.nio.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.enyo.lumen.client.pack.NativeShaderPack;
import org.joml.Vector2f;
import org.joml.Vector3f;

/** Canonical loaded block data: independent of frustum, mesh faces and screen coverage. */
final class BlockVolume {
    private record Rule(String block,Map<String,String> properties,int id) { }
    private record Model(List<BakedQuad> quads,net.minecraft.world.phys.Vec3 offset) { }
    private final NativeShaderPack.WorldData spec;
    private final List<Rule> rules=new ArrayList<>();
    private final Map<BlockState,Integer> ids=new IdentityHashMap<>();
    private final Map<Model,Integer> models=new HashMap<>();
    private final ByteBuffer baked=ByteBuffer.allocateDirect(1024*1024*16).order(ByteOrder.nativeOrder());
    private final ByteBuffer states,materials,attributes,ranges;
    private Object world,modelSet;
    void releaseWorld(){world=null;}
    private long tick=Long.MIN_VALUE;
    private int ox,oy,oz,quadCount;
    private record SectionData(java.lang.ref.WeakReference<Object> chunk,long version,long generation,int[] cells) { }
    private final LinkedHashMap<Long,SectionData> sections=new LinkedHashMap<>(64,.75f,true);
    private long revision=-1;
    private long activeGeneration;
    private final Map<Long,Long> activeVersions=new HashMap<>();
    public int scannedBlocks, cachedSections;
    public long uploads;
    public long scanNanos;
    public int residentBlocks;
    BlockVolume(NativeShaderPack.Materials materials) {
        spec=materials.worldData();int bytes=spec.width()*spec.height()*spec.depth()*4;
        states=bytes(bytes);this.materials=bytes(bytes);attributes=bytes(bytes);ranges=bytes(bytes);
        materials.blocks().forEach((selector,id)->{
            int bracket=selector.indexOf('[');var properties=new TreeMap<String,String>();
            if(bracket>=0)for(String pair:selector.substring(bracket+1,selector.length()-1).split(",")) {
                String[] parts=pair.split("=",-1);if(parts.length!=2||parts[1].isEmpty()||properties.put(parts[0],parts[1])!=null)throw new IllegalArgumentException("Invalid blockstate selector: "+selector);
            }
            String block=bracket<0?selector:selector.substring(0,bracket);
            var value=BuiltInRegistries.BLOCK.getValue(net.minecraft.resources.Identifier.parse(block));
            if(value==null||!BuiltInRegistries.BLOCK.getKey(value).toString().equals(block))throw new IllegalArgumentException("Unknown block: "+block);
            properties.forEach((name,propertyValue)->{
                var property=value.getStateDefinition().getProperty(name);
                if(property==null||property.getValue(propertyValue).isEmpty())throw new IllegalArgumentException("Unknown blockstate property/value: "+selector);
            });
            rules.add(new Rule(block,Map.copyOf(properties),id));
        });
        rules.sort(Comparator.comparingInt((Rule r)->r.properties.size()).reversed().thenComparing(Rule::block));
    }
    private static ByteBuffer bytes(int size){return ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder());}
    @SuppressWarnings({"rawtypes","unchecked"})
    private int material(BlockState state) {
        return ids.computeIfAbsent(state,s->{int result=0,specificity=-1;String name=BuiltInRegistries.BLOCK.getKey(s.getBlock()).toString();
            for(var rule:rules) {
                if(!rule.block.equals(name))continue;boolean matches=true;
                for(var p:rule.properties.entrySet()) {var property=s.getBlock().getStateDefinition().getProperty(p.getKey());if(property==null||!((net.minecraft.world.level.block.state.properties.Property)property).getName(s.getValue(property)).equals(p.getValue())){matches=false;break;}}
                if(!matches)continue;
                if(specificity>=0&&rule.properties.size()==specificity&&result!=rule.id)throw new IllegalArgumentException("Ambiguous material selectors for "+s);
                if(specificity<0){result=rule.id;specificity=rule.properties.size();}
            }return result;});
    }
    void update(ComputeGraph graph,FrameContext context,boolean reset) {
        var client=Minecraft.getInstance();var level=client.level;
        int x=alignedOrigin(context.camera().x),y=alignedOrigin(context.camera().y),z=alignedOrigin(context.camera().z);
        var set=client.getModelManager().getBlockStateModelSet();
        boolean changed=world!=context.worldIdentity()||modelSet!=set;
        var changes=WorldGeometryChanges.get(level);
        scannedBlocks=0;scanNanos=0;
        if(!reset&&!changed&&x==ox&&y==oy&&z==oz&&(revision==changes.revision||context.gameTicks()-tick<spec.updateTicks()))return;
        if(!reset&&!changed&&x==ox&&y==oy&&z==oz&&activeGeneration==changes.generation&&level!=null){
            var dirtySections=new ArrayList<Long>();
            for(var entry:activeVersions.entrySet())if(entry.getValue()!=changes.version(entry.getKey()))dirtySections.add(entry.getKey());
            if(dirtySections.isEmpty()){revision=changes.revision;return;}
            // Block edits touch a few sections; upload just those instead of the whole volume.
            if(dirtySections.size()<=INCREMENTAL_SECTIONS){updateSections(graph,context,level,set,changes,dirtySections);return;}
        }
        long start=System.nanoTime();boolean dirty=changed;int oldQuads=quadCount;
        if(changed){models.clear();quadCount=0;ids.clear();sections.clear();}
        revision=changes.revision;
        activeGeneration=changes.generation;activeVersions.clear();
        world=context.worldIdentity();modelSet=set;ox=x;oy=y;oz=z;tick=context.gameTicks();residentBlocks=0;
        states.clear();materials.clear();attributes.clear();ranges.clear();
        var pos=new BlockPos.MutableBlockPos();
        int sx=x-spec.width()/2,sy=y-spec.height()/2,sz=z-spec.depth()/2;
        int cx=sx>>4,cz=sz>>4,nx=((sx+spec.width()-1)>>4)-cx+1,nz=((sz+spec.depth()-1)>>4)-cz+1;
        var chunks=new net.minecraft.world.level.chunk.LevelChunk[nx*nz];
        if(level!=null)for(int iz=0;iz<nz;iz++)for(int ix=0;ix<nx;ix++)chunks[iz*nx+ix]=level.getChunkSource().getChunk(cx+ix,cz+iz,ChunkStatus.FULL,false);
        var frameSections=new HashMap<Long,SectionData>();
        long lastKey=Long.MIN_VALUE;SectionData lastSection=null;
        for(int dz=0;dz<spec.depth();dz++)for(int dy=0;dy<spec.height();dy++)for(int dx=0;dx<spec.width();dx++) {
            pos.set(sx+dx,sy+dy,sz+dz);
            var chunk=chunks[((pos.getZ()>>4)-cz)*nx+(pos.getX()>>4)-cx];
            if(level==null||pos.getY()<level.getMinY()||pos.getY()>level.getMaxY()) {states.putInt(0);materials.putInt(0);attributes.putInt(0);ranges.putInt(0);continue;}
            long key=SectionPos.asLong(pos.getX()>>4,pos.getY()>>4,pos.getZ()>>4);
            var section=key==lastKey?lastSection:frameSections.get(key);
            if(key!=lastKey)activeVersions.putIfAbsent(key,changes.version(key));
            if(section==null){
                section=sections.get(key);
                if(chunk!=null&&(section==null||section.chunk.get()!=chunk||section.version!=changes.version(key)||section.generation!=changes.generation)){
                    section=snapshot(chunk,pos.getX()>>4,pos.getY()>>4,pos.getZ()>>4,changes.version(key),changes.generation,set,level);
                    sections.put(key,section);
                }
                if(section!=null)frameSections.put(key,section);
            }
            lastKey=key;lastSection=section;
            if(section==null||chunk==null&&!spec.retainUnloaded()){states.putInt(0);materials.putInt(0);attributes.putInt(0);ranges.putInt(0);continue;}
            int index=(((pos.getZ()&15)*16+(pos.getY()&15))*16+(pos.getX()&15))*4;
            states.putInt(section.cells[index]);materials.putInt(section.cells[index+1]);
            int flags=section.cells[index+2];if(chunk==null)flags=(flags&~1)|32;else residentBlocks++;
            attributes.putInt(flags);ranges.putInt(section.cells[index+3]);
        }
        while(sections.size()>spec.cacheSections()){var iterator=sections.keySet().iterator();iterator.next();iterator.remove();}
        cachedSections=sections.size();
        for(var data:List.of(states,materials,attributes,ranges))data.flip();
        graph.uploadImage("lumen_blocks",states);graph.uploadImage("lumen_materials",materials);graph.uploadImage("lumen_attributes",attributes);graph.uploadImage("lumen_quads",ranges);
        if(spec.bakedModels()&&(reset||dirty||oldQuads!=quadCount)) {baked.position(0).limit(baked.capacity());graph.uploadImage("lumen_quad_data",baked);}
        scanNanos=System.nanoTime()-start;
        uploads++;
    }
    private static final int INCREMENTAL_SECTIONS=64;
    private static final String[] VOLUME_IMAGES={"lumen_blocks","lumen_materials","lumen_attributes","lumen_quads"};
    /** Re-snapshots changed sections and uploads only their part of each volume image. */
    private void updateSections(ComputeGraph graph,FrameContext context,net.minecraft.client.multiplayer.ClientLevel level,net.minecraft.client.renderer.block.BlockStateModelSet set,WorldGeometryChanges.Versions changes,List<Long> dirtySections){
        long start=System.nanoTime();int oldQuads=quadCount;scannedBlocks=0;
        revision=changes.revision;tick=context.gameTicks();
        int sx=ox-spec.width()/2,sy=oy-spec.height()/2,sz=oz-spec.depth()/2;
        var regions=new ArrayList<ComputeGraph.ImageRegion>();var cells=new ArrayList<int[]>();var loaded=new ArrayList<Boolean>();long bytes=0;
        for(long key:dirtySections){
            int cx=SectionPos.x(key),cy=SectionPos.y(key),cz=SectionPos.z(key);long version=changes.version(key);
            activeVersions.put(key,version);
            var chunk=level.getChunkSource().getChunk(cx,cz,ChunkStatus.FULL,false);
            var section=sections.get(key);
            if(chunk!=null&&(section==null||section.chunk.get()!=chunk||section.version!=version||section.generation!=changes.generation)){
                section=snapshot(chunk,cx,cy,cz,version,changes.generation,set,level);sections.put(key,section);
            }
            int x0=Math.max(cx*16,sx),x1=Math.min(cx*16+16,sx+spec.width());
            int y0=Math.max(cy*16,sy),y1=Math.min(cy*16+16,sy+spec.height());
            int z0=Math.max(cz*16,sz),z1=Math.min(cz*16+16,sz+spec.depth());
            if(x0>=x1||y0>=y1||z0>=z1)continue;
            regions.add(new ComputeGraph.ImageRegion(x0-sx,y0-sy,z0-sz,x1-x0,y1-y0,z1-z0,bytes));
            cells.add(section==null||chunk==null&&!spec.retainUnloaded()?null:section.cells);loaded.add(chunk!=null);
            bytes+=4L*(x1-x0)*(y1-y0)*(z1-z0);
        }
        while(sections.size()>spec.cacheSections()){var iterator=sections.keySet().iterator();iterator.next();iterator.remove();}
        cachedSections=sections.size();
        if(!regions.isEmpty()){
            var data=new ByteBuffer[VOLUME_IMAGES.length];
            for(int image=0;image<data.length;image++)data[image]=bytes((int)bytes);
            for(int r=0;r<regions.size();r++){
                var region=regions.get(r);var section=cells.get(r);boolean resident=loaded.get(r);
                for(int z=0;z<region.depth();z++)for(int y=0;y<region.height();y++)for(int x=0;x<region.width();x++){
                    if(section==null){for(var buffer:data)buffer.putInt(0);continue;}
                    int index=((((region.z()+sz+z)&15)*16+((region.y()+sy+y)&15))*16+((region.x()+sx+x)&15))*4;
                    int flags=section[index+2];if(!resident)flags=(flags&~1)|32;
                    data[0].putInt(section[index]);data[1].putInt(section[index+1]);data[2].putInt(flags);data[3].putInt(section[index+3]);
                }
            }
            for(int image=0;image<data.length;image++){data[image].flip();graph.uploadRegions(VOLUME_IMAGES[image],data[image],regions);}
        }
        if(spec.bakedModels()&&oldQuads!=quadCount)uploadBakedRange(graph,oldQuads,quadCount);
        scanNanos=System.nanoTime()-start;
        uploads++;
    }
    /** New models are appended to the baked table, so only the rows holding them change. */
    private void uploadBakedRange(ComputeGraph graph,int firstQuad,int endQuad){
        String name="lumen_quad_data";int width=graph.imageWidth(name),height=graph.imageHeight(name);
        if((long)width*height*16!=baked.capacity()){baked.position(0).limit(baked.capacity());graph.uploadImage(name,baked);return;}
        int firstTexel=firstQuad*7,endTexel=endQuad*7,firstRow=firstTexel/width,rows=(endTexel-1)/width-firstRow+1;
        var data=baked.duplicate().order(ByteOrder.nativeOrder());data.position(firstRow*width*16).limit((firstRow+rows)*width*16);
        graph.uploadRegions(name,data.slice().order(ByteOrder.nativeOrder()),List.of(new ComputeGraph.ImageRegion(0,firstRow,0,width,rows,1,0)));
    }
    static int alignedOrigin(double coordinate){return ((int)Math.floor(coordinate)>>4)<<4;}
    private SectionData snapshot(net.minecraft.world.level.chunk.LevelChunk chunk,int sx,int sy,int sz,long version,long generation,net.minecraft.client.renderer.block.BlockStateModelSet set,net.minecraft.client.multiplayer.ClientLevel level){
        int[] cells=new int[4096*4];var pos=new BlockPos.MutableBlockPos();var random=RandomSource.create(0);var parts=new ArrayList<BlockStateModelPart>();
        for(int z=0;z<16;z++)for(int y=0;y<16;y++)for(int x=0;x<16;x++){
            pos.set(sx*16+x,sy*16+y,sz*16+z);int index=((z*16+y)*16+x)*4;scannedBlocks++;
            var state=chunk.getBlockState(pos);
            int flags=1|(state.isAir()?2:0)|(state.isSolidRender()?4:0)|(!state.getFluidState().isEmpty()?8:0)|(state.getLightEmission()>0?16:0);
            flags|=state.getLightEmission()<<8;flags|=level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK,pos)<<12;flags|=level.getBrightness(net.minecraft.world.level.LightLayer.SKY,pos)<<16;
            cells[index]=Block.getId(state);cells[index+1]=material(state);cells[index+2]=flags;
            if(!spec.bakedModels()||state.isAir())continue;
            random.setSeed(state.getSeed(pos));parts.clear();set.get(state).collectParts(random,parts);
            var quads=new ArrayList<BakedQuad>();
            for(var part:parts){for(var direction:Direction.values())quads.addAll(part.getQuads(direction));quads.addAll(part.getQuads(null));}
            var model=new Model(List.copyOf(quads),state.getOffset(pos));
            cells[index+3]=models.computeIfAbsent(model,this::bake);
        }
        return new SectionData(new java.lang.ref.WeakReference<>(chunk),version,generation,cells);
    }
    private int bake(Model model) {
        int count=model.quads.size(),first=quadCount;
        if(count>255||((long)quadCount+count)*7>1024*1024)throw new IllegalStateException("Baked model table exceeds capacity; reduce worldData size or model complexity.");
        for(var quad:model.quads) {
            var uv=new Vector2f[4];var positions=new Vector3f[4];
            for(int i=0;i<4;i++){uv[i]=new Vector2f(UVPair.unpackU(quad.packedUV(i)),UVPair.unpackV(quad.packedUV(i)));positions[i]=new Vector3f(quad.position(i)).add((float)model.offset.x,(float)model.offset.y,(float)model.offset.z);}
            var tangent=BakedTangents.bake(positions[0],positions[1],positions[2],uv[0],uv[1],uv[2]);
            var normal=new Vector3f(positions[1]).sub(positions[0]).cross(new Vector3f(positions[2]).sub(positions[0]));if(normal.lengthSquared()>1e-15f)normal.normalize();
            baked.position(quadCount*7*16);
            for(int i=0;i<4;i++)baked.putFloat(positions[i].x).putFloat(positions[i].y).putFloat(positions[i].z).putFloat(uv[i].x);
            for(int i=0;i<4;i++)baked.putFloat(uv[i].y);
            baked.putFloat(tangent.x).putFloat(tangent.y).putFloat(tangent.z).putFloat(tangent.w);
            baked.putFloat(normal.x).putFloat(normal.y).putFloat(normal.z).putFloat(0);quadCount++;
        }
        return first|(count<<24);
    }
}
