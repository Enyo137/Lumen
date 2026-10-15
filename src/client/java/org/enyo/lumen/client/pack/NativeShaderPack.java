package org.enyo.lumen.client.pack;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** Immutable programs/resources; no pack file handles survive loading. */
public record NativeShaderPack(String fileName, String name, int formatVersion,
        Map<String, Target> targets, Map<String, Texture> textures, List<Pass> passes,
        String presentation, Map<String, Option> options, Map<String, Map<String, String>> profiles,
        Map<String, String> optionValues, Set<String> requiredFeatures, boolean temporalJitter, Terrain terrain, Shadow shadow,
        Map<String, Geometry> geometry, Materials materials, Map<String, StorageImage> images, Translucent translucent, LegacyPack legacy,Map<Integer,StorageBuffer> buffers) {
    public NativeShaderPack(String fileName,String name,int formatVersion,Map<String,Target> targets,Map<String,Texture> textures,List<Pass> passes,String presentation,Map<String,Option> options,Map<String,Map<String,String>> profiles,Map<String,String> optionValues,Set<String> requiredFeatures,boolean temporalJitter,Terrain terrain,Shadow shadow,Map<String,Geometry> geometry,Materials materials,Map<String,StorageImage> images,Translucent translucent,LegacyPack legacy){
        this(fileName,name,formatVersion,targets,textures,passes,presentation,options,profiles,optionValues,requiredFeatures,temporalJitter,terrain,shadow,geometry,materials,images,translucent,legacy,Map.of());
    }
    public NativeShaderPack(String fileName, String name, int formatVersion,
            Map<String, Target> targets, Map<String, Texture> textures, List<Pass> passes,
            String presentation, Map<String, Option> options, Map<String, Map<String, String>> profiles,
            Map<String, String> optionValues, Set<String> requiredFeatures, boolean temporalJitter, Terrain terrain, Shadow shadow,
            Map<String, Geometry> geometry, Materials materials, Map<String, StorageImage> images, Translucent translucent) {
        this(fileName,name,formatVersion,targets,textures,passes,presentation,options,profiles,optionValues,requiredFeatures,temporalJitter,terrain,shadow,geometry,materials,images,translucent,null);
    }
    public NativeShaderPack {
        buffers=Map.copyOf(buffers);
        targets = Map.copyOf(targets); textures = Map.copyOf(textures); passes = List.copyOf(passes);
        options = Map.copyOf(options); profiles = Map.copyOf(profiles);
        optionValues = Map.copyOf(optionValues); requiredFeatures = Set.copyOf(requiredFeatures); geometry = Map.copyOf(geometry); images = Map.copyOf(images);
    }
    public record StorageBuffer(long bytes,float widthScale,float heightScale,byte[] initial){
        public StorageBuffer{
            if(bytes<=0||bytes%4!=0||bytes>256L*1024*1024||!Float.isFinite(widthScale)||!Float.isFinite(heightScale)||widthScale<0||heightScale<0||(widthScale==0)!=(heightScale==0))throw new IllegalArgumentException("Invalid storage buffer dimensions");
            initial=initial==null?new byte[0]:initial.clone();if(initial.length>bytes&&widthScale==0)throw new IllegalArgumentException("Buffer initialization exceeds allocated bytes");
        }
        public long resolve(int width,int height){long total=widthScale==0?bytes:Math.multiplyExact(bytes,Math.multiplyExact((long)Math.max(1,(int)(width*widthScale)),Math.max(1,(int)(height*heightScale))));if(total>256L*1024*1024)throw new IllegalArgumentException("Storage buffer exceeds 256 MiB");return total;}
    }

    public NativeShaderPack(String fileName, String name, String vertex, String fragment) {
        this(fileName, name, 1,
                Map.of("final", new Target("RGBA8_UNORM", 1, 0, 0, false, false, false, List.of(0f, 0f, 0f, 0f))),
                Map.of(), List.of(new Pass("final", vertex, fragment, List.of("final"),
                        Map.of("SceneColor", new Input("SceneColor", false), "SceneDepth", new Input("SceneDepth", false)))),
                "final", Map.of(), Map.of(), Map.of(), Set.of(), false, null, null, Map.of(), null, Map.of(), null);
    }
    public String vertexSource() { return passes.getLast().vertexSource(); }
    public String fragmentSource() { return passes.getLast().fragmentSource(); }

    /** Additional terrain outputs; location zero remains Minecraft's scene color. */
    public record Terrain(String fragmentSource, List<String> outputs, Set<String> layers,String vertexSource) {
        public Terrain { outputs = List.copyOf(outputs); layers = Set.copyOf(layers); }
        public Terrain(String fragmentSource,List<String> outputs,Set<String> layers){this(fragmentSource,outputs,layers,null);}
    }
    /** Entity, blockEntity and hand programs retain Minecraft's native vertex transform. */
    public record Geometry(String fragmentSource, List<String> outputs,String vertexSource) {
        public Geometry { outputs = List.copyOf(outputs); }
        public Geometry(String fragmentSource,List<String> outputs){this(fragmentSource,outputs,null);}
    }
    /** Color accumulation and an optional independent nearest-surface replay. */
    public record Translucent(Geometry accumulation, Geometry surface, Map<String,String> blends, boolean sceneWrite,int surfaceLayers) {
        public Translucent { blends = Map.copyOf(blends); }
        public Translucent(Geometry accumulation,Geometry surface,Map<String,String> blends,boolean sceneWrite){this(accumulation,surface,blends,sceneWrite,1);}
    }
    public record Materials(Map<String, Material> entries, boolean resourceTextures, Map<String,Integer> blocks, WorldData worldData,boolean mipmaps,boolean linear,String textureFormat) {
        public Materials { entries = Map.copyOf(entries); blocks=Map.copyOf(blocks); }
        public Materials(Map<String,Material> entries,boolean resourceTextures,Map<String,Integer> blocks,WorldData worldData){this(entries,resourceTextures,blocks,worldData,true,true,"raw");}
        public Materials(Map<String,Material> entries,boolean resourceTextures){this(entries,resourceTextures,Map.of(),null);}
    }
    public record WorldData(int width,int height,int depth,boolean bakedModels,int updateTicks,boolean retainUnloaded,int cacheSections) {
        public WorldData(int width,int height,int depth,boolean bakedModels,int updateTicks){this(width,height,depth,bakedModels,updateTicks,true,512);}
    }
    public record Material(int id, String normal, String specular) { }

    public record Target(String format, float scale, int width, int height, boolean history,
                         boolean persistent, boolean mipmaps, List<Float> clear,float heightScale) {
        public Target(String format,float scale,int width,int height,boolean history,boolean persistent,boolean mipmaps,List<Float> clear){this(format,scale,width,height,history,persistent,mipmaps,clear,scale);}
        public Target { clear = List.copyOf(clear); }
        public int resolveWidth(int sceneWidth) { return width > 0 ? width : Math.max(1, (int)(sceneWidth * scale)); }
        public int resolveHeight(int sceneHeight) { return height > 0 ? height : Math.max(1, (int)(sceneHeight * heightScale)); }
    }
    public record Input(String source, boolean linear) { }
    public record Shadow(int resolution, float distance, float receiverBias, float slopeBias, float constantBias,
            boolean terrain, boolean translucent, boolean entities, boolean blockEntities, boolean player, boolean moon, boolean depthMipmaps,
            float sunPathRotation, float nearPlane, float farPlane, float fov, float interval, float entityDistance,
            List<ShadowColor> colors, Map<String, ShadowCaster> programs) {
        public Shadow { colors=List.copyOf(colors); programs=Map.copyOf(programs); }
        public Shadow(int resolution,float distance,float receiverBias,float slopeBias,float constantBias) {
            this(resolution,distance,receiverBias,slopeBias,constantBias,true,false,true,true,true,false,false,
                0,0.1f,4*distance,0,0,1,List.of(new ShadowColor("RGBA16_FLOAT",List.of(1f,1f,1f,1f),false,true),
                new ShadowColor("RGBA16_FLOAT",List.of(0f,0f,0f,0f),false,true)),Map.of());
        }
    }
    public record ShadowColor(String format,List<Float> clear,boolean mipmaps,boolean clearEachFrame) {
        public ShadowColor { clear=List.copyOf(clear); }
    }
    public record ShadowCaster(String fragmentSource,String vertexSource) { }
    public record StorageImage(String format, int width, int height, int depth, boolean persistent, boolean clearEachFrame, boolean geometryWrites, boolean linear, int dimensions, float widthScale, float heightScale) {
        public StorageImage(String format,int width,int height,int depth,boolean persistent,boolean clearEachFrame,boolean geometryWrites,boolean linear,int dimensions){this(format,width,height,depth,persistent,clearEachFrame,geometryWrites,linear,dimensions,0,0);}
        public boolean relative(){return widthScale>0;}
        public StorageImage resolve(int viewportWidth,int viewportHeight){return relative()?new StorageImage(format,Math.max(1,(int)(viewportWidth*widthScale)),Math.max(1,(int)(viewportHeight*heightScale)),1,persistent,clearEachFrame,geometryWrites,linear,dimensions):this;}
        public StorageImage(String format,int width,int height,int depth,boolean persistent,boolean clearEachFrame,boolean geometryWrites,boolean linear){this(format,width,height,depth,persistent,clearEachFrame,geometryWrites,linear,depth>1?3:2);}
        public StorageImage{if(dimensions<1||dimensions>3||width<=0||height<=0||depth<=0||dimensions==1&&(height!=1||depth!=1)||dimensions==2&&depth!=1||!Float.isFinite(widthScale)||!Float.isFinite(heightScale)||widthScale<0||heightScale<0||(widthScale==0)!=(heightScale==0)||widthScale>0&&dimensions!=2)throw new IllegalArgumentException("Invalid storage image dimensions");}
    }
    public record Compute(String source, List<Integer> groups, int iterations, boolean beforeWorld, Set<String> reads, Set<String> writes,boolean onWorldDataChange,List<Float> renderScale) {
        public Compute { groups = List.copyOf(groups); reads = Set.copyOf(reads); writes = Set.copyOf(writes);renderScale=List.copyOf(renderScale); }
        public Compute(String source,List<Integer> groups,int iterations,boolean beforeWorld,Set<String> reads,Set<String> writes,boolean onWorldDataChange){this(source,groups,iterations,beforeWorld,reads,writes,onWorldDataChange,List.of());}
        public Compute(String source,List<Integer> groups,int iterations,boolean beforeWorld,Set<String> reads,Set<String> writes){this(source,groups,iterations,beforeWorld,reads,writes,false);}
    }
    public record Pass(String name, String vertexSource, String fragmentSource, List<String> outputs, Map<String, Input> inputs, Compute compute,String stage) {
        public Pass { outputs = List.copyOf(outputs); inputs = Map.copyOf(inputs); }
        public Pass(String name, String vertexSource, String fragmentSource, List<String> outputs, Map<String, Input> inputs) {
            this(name, vertexSource, fragmentSource, outputs, inputs, null,"post");
        }
        public Pass(String name,String vertexSource,String fragmentSource,List<String> outputs,Map<String,Input> inputs,Compute compute){this(name,vertexSource,fragmentSource,outputs,inputs,compute,"post");}
    }
    public record RawTexture(String format,int width,int height,int depth,int dimensions) {
        public RawTexture{if(dimensions<1||dimensions>3||width<=0||height<=0||depth<=0||dimensions==1&&(height!=1||depth!=1)||dimensions==2&&depth!=1)throw new IllegalArgumentException("Invalid raw texture dimensions");}
    }
    public record Texture(byte[] png, boolean linear, boolean repeat,RawTexture raw) {
        public Texture(byte[] png,boolean linear,boolean repeat){this(png,linear,repeat,null);}
        public Texture { png = png.clone(); }
        @Override public byte[] png() { return png.clone(); }
    }
    public record Option(String type, String defaultValue, double min, double max) {
        public String validate(String value) {
            value=value.replaceFirst("[fF]$","");
            if (type.equals("bool")) return switch (value) {
                case "true", "1" -> "1";
                case "false", "0" -> "0";
                default -> throw new IllegalArgumentException("Expected true/false.");
            };
            if (!value.matches("[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?")) throw new IllegalArgumentException("Expected a numeric option value.");
            double number = Double.parseDouble(value);
            if (!Double.isFinite(number) || number < min || number > max) throw new IllegalArgumentException("Option must be between " + min + " and " + max + ".");
            if (type.equals("int")) {
                if (number != Math.rint(number) || number < Integer.MIN_VALUE || number > Integer.MAX_VALUE) throw new IllegalArgumentException("Expected a 32-bit integer.");
                return Integer.toString((int)number);
            }
            if (!Float.isFinite((float)number)) throw new IllegalArgumentException("Option exceeds float range.");
            return Float.toString((float)number);
        }
    }
}
