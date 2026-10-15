package org.enyo.lumen.client.pack;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import static org.enyo.lumen.client.pack.ShaderPackRepository.path;

final class NativePackManifest {
    private static final Set<String> FORMATS = Set.of("RGBA8_UNORM", "RGBA16_UNORM", "RGBA16_FLOAT", "RGBA32_FLOAT", "RG11B10_FLOAT", "R16_FLOAT", "RG16_FLOAT", "R32_FLOAT", "RG32_FLOAT");
    private NativePackManifest() { }

    static NativeShaderPack parse(String fileName, ShaderPackRepository.SourceReader reader, Map<String, String> overrides) throws IOException {
        try {
            JsonObject manifest = JsonParser.parseString(reader.text("lumen.json")).getAsJsonObject();
            String versionText = manifest.get("formatVersion").getAsString();
            if (!versionText.equals("1") && !versionText.equals("2")) throw new IOException("Supported formatVersion values are 1 and 2.");
            int version = Integer.parseInt(versionText);
            if (!"vulkan".equals(manifest.get("backend").getAsString())) throw new IOException("Pack backend must be vulkan.");
            String name = manifest.get("name").getAsString();
            if (name.isBlank()) throw new IOException("Pack name cannot be blank.");
            Set<String> required = new HashSet<>();
            if (manifest.has("requires")) for (JsonElement feature : manifest.getAsJsonArray("requires")) required.add(feature.getAsString());
            Set<String> unsupported = new HashSet<>(required);
            unsupported.removeAll(PackCapabilities.SUPPORTED);
            if (!unsupported.isEmpty()) throw new IOException("Lumen does not yet implement required features: " + unsupported);
            if (version == 1) {
                JsonObject pass = manifest.getAsJsonObject("finalPass");
                return new NativeShaderPack(fileName, name, reader.text(path(pass, "vertex")), reader.text(path(pass, "fragment")));
            }
            var options = options(manifest);
            Map<String, String> values = new LinkedHashMap<>();
            options.forEach((key, option) -> values.put(key, option.validate(overrides.getOrDefault(key, option.defaultValue()))));
            for (String override : overrides.keySet()) if (!options.containsKey(override)) throw new IOException("Unknown pack option: " + override);
            var profiles = profiles(manifest, options);
            var includes = new ShaderIncludes(reader, values);
            var targets = targets(manifest);
            var textures = textures(manifest, reader);
            var terrain = terrain(manifest, targets, includes);
            var shadow = shadow(manifest,includes);
            var geometry = geometry(manifest, targets, includes);
            var materials = materials(manifest, textures);
            var images = new LinkedHashMap<>(storageImages(manifest));
            if(materials!=null&&materials.worldData()!=null) {
                var grid=materials.worldData();
                for(String key:List.of("lumen_blocks","lumen_materials","lumen_attributes","lumen_quads")) {
                    if(images.containsKey(key))throw new IOException("Reserved world-data image: "+key);
                    images.put(key,new NativeShaderPack.StorageImage("R32_UINT",grid.width(),grid.height(),grid.depth(),true,false,false,false));
                }
                if(grid.bakedModels()) {
                    if(images.containsKey("lumen_quad_data"))throw new IOException("Reserved world-data image: lumen_quad_data");
                    images.put("lumen_quad_data",new NativeShaderPack.StorageImage("RGBA32_FLOAT",1024,1024,1,true,false,false,false));
                }
            }
            var translucent = translucent(manifest,targets,includes,terrain,geometry);
            if(required.contains("distant_geometry")&&!geometry.containsKey("distantTerrain"))throw new IOException("Distant geometry requires a distantTerrain program.");
            if(required.contains("retained_blocks")&&(materials==null||materials.worldData()==null||!materials.worldData().retainUnloaded()))throw new IOException("Retained blocks require worldData.retainUnloaded.");
            if(required.contains("pbr_mipmaps")&&(materials==null||!materials.mipmaps()))throw new IOException("PBR mipmaps require materials.mipmaps.");
            if(required.contains("canonical_blocks")||required.contains("blockstate_material_ids")||required.contains("baked_model_tangents")) {
                if(materials==null||materials.worldData()==null)throw new IOException("Canonical block capabilities require materials.worldData.");
                if(required.contains("baked_model_tangents")&&!materials.worldData().bakedModels())throw new IOException("Baked model tangents require worldData.bakedModels.");
            }
            if(required.contains("animated_pbr_textures")&&materials==null)throw new IOException("Animated PBR requires materials.");
            if(required.contains("layered_refraction")&&(translucent==null||translucent.surface()==null))throw new IOException("Layered refraction requires translucent.surface.");
            if (materials == null && (required.contains("material_ids") || required.contains("pbr_textures"))) throw new IOException("Material/PBR capabilities require a materials configuration.");
            List<NativeShaderPack.Pass> passes = new ArrayList<>();
            Set<String> produced = new HashSet<>(), names = new HashSet<>();
            if (terrain != null) produced.addAll(terrain.outputs());
            if(translucent!=null) {
                produced.addAll(translucent.accumulation().outputs());
                if(translucent.surface()!=null)produced.addAll(translucent.surface().outputs());
            }
            geometry.values().forEach(stage -> produced.addAll(stage.outputs()));
            Set<String> shadowProduced=new HashSet<>();boolean postStarted=false;
            for (JsonElement element : manifest.getAsJsonArray("passes")) {
                JsonObject pass = element.getAsJsonObject();
                String phase=pass.has("stage")?pass.get("stage").getAsString():"post";
                if(!Set.of("post","shadow").contains(phase))throw new IOException("Unknown stage: "+phase);
                if(phase.equals("shadow")&&(shadow==null||postStarted))throw new IOException("Shadow composite passes require shadow and must precede post passes.");
                String passName = identifier(pass.get("name").getAsString());
                if (!names.add(passName)) throw new IOException("Duplicate pass: " + passName);
                if (pass.has("compute")) {
                    var compute = compute(pass, images, includes);
                    if(phase.equals("shadow")&&compute.beforeWorld())throw new IOException("Shadow compute cannot also run before shadow casters.");
                    if(phase.equals("post")&&!compute.beforeWorld())postStarted=true;
                    passes.add(new NativeShaderPack.Pass(passName, null, null, List.of(), Map.of(), compute,phase));
                    if (passes.size() > 64) throw new IOException("Pack exceeds 64 passes.");
                    continue;
                }
                if(phase.equals("post"))postStarted=true;
                List<String> outputs = new ArrayList<>();
                for (JsonElement output : pass.getAsJsonArray("outputs")) {
                    String target = output.getAsString();
                    if (!targets.containsKey(target)) throw new IOException("Unknown output: " + target);
                    if (outputs.contains(target)) throw new IOException("Duplicate output attachment: " + target);
                    outputs.add(target);
                }
                if (outputs.isEmpty() || outputs.size() > 8) throw new IOException("Passes need between 1 and 8 output attachments.");
                var size = targets.get(outputs.getFirst());
                for (String output : outputs) {
                    var other = targets.get(output);
                    if (size.scale() != other.scale() || size.width() != other.width() || size.height() != other.height()) throw new IOException("MRT outputs must have identical dimensions: " + passName);
                }
                Map<String, NativeShaderPack.Input> inputs = new LinkedHashMap<>();
                if (pass.has("inputs")) for (var input : pass.getAsJsonObject("inputs").entrySet()) {
                    String sampler = identifier(input.getKey());
                    if (Set.of("LumenFrame", "LumenPass", "LumenCamera", "LumenWorld", "LumenShadow").contains(sampler)) throw new IOException("Reserved uniform name: " + sampler);
                    String source;
                    boolean linear = false;
                    if (input.getValue().isJsonPrimitive()) source = input.getValue().getAsString();
                    else {
                        JsonObject spec = input.getValue().getAsJsonObject();
                        source = spec.get("source").getAsString();
                        linear = bool(spec, "linear", false);
                    }
                    if(source.startsWith("layer:")) {
                        var components=source.split(":");
                        if(components.length!=3||translucent==null||translucent.surface()==null||!translucent.surface().outputs().contains(components[1])||!components[2].matches("[1-3]")||Integer.parseInt(components[2])>=translucent.surfaceLayers())throw new IOException("Unconfigured translucent layer: "+source);
                    } else if(source.matches("TranslucentDepth[1-3]")) {
                        if(translucent==null||translucent.surface()==null||Integer.parseInt(source.substring(16))>=translucent.surfaceLayers())throw new IOException("Unconfigured translucent depth: "+source);
                    } else if (source.startsWith("history:")) {
                        String target = source.substring(8);
                        if (!targets.containsKey(target) || !targets.get(target).history()) throw new IOException("History must be enabled on target: " + target);
                    } else if (source.startsWith("texture:")) {
                        if (!textures.containsKey(source.substring(8))) throw new IOException("Unknown texture input: " + source);
                    } else if (Set.of("ShadowDepth","ShadowOpaqueDepth","ShadowDepthCompare","ShadowOpaqueDepthCompare").contains(source)||source.matches("ShadowColor[0-7]")) {
                        if (shadow == null) throw new IOException("ShadowDepth requires a shadow configuration.");
                        if(source.startsWith("ShadowColor")&&Integer.parseInt(source.substring(11))>=shadow.colors().size())throw new IOException("Shadow color attachment is not configured: "+source);
                    } else if(source.equals("TranslucentDepth")) {
                        if(translucent==null||translucent.surface()==null)throw new IOException("TranslucentDepth requires a nearest-surface program.");
                    } else if (!Set.of("SceneColor", "SceneDepth", "HandDepth", "HandColor", "WorldColor", "WorldDepth", "OpaqueColor", "OpaqueDepth").contains(source)) {
                        if (!targets.containsKey(source)) throw new IOException("Unknown input: " + source);
                        if (!produced.contains(source) && !targets.get(source).persistent()) throw new IOException("Input read before its first writer: " + source + " in " + passName);
                    }
                    inputs.put(sampler, new NativeShaderPack.Input(source, linear));
                    if(phase.equals("shadow")&&(!Set.of("ShadowDepth","ShadowOpaqueDepth","ShadowDepthCompare","ShadowOpaqueDepthCompare").contains(source)&&!source.matches("ShadowColor[0-7]")&&!source.startsWith("texture:")&&!source.startsWith("history:")
                        &&(!targets.containsKey(source)||!targets.get(source).persistent()&&!shadowProduced.contains(source))))
                        throw new IOException("Shadow composite input is unavailable before world rendering: "+source);
                }
                passes.add(new NativeShaderPack.Pass(passName, includes.load(path(pass, "vertex")), includes.load(path(pass, "fragment")), outputs, inputs,null,phase));
                produced.addAll(outputs);
                if(phase.equals("shadow"))shadowProduced.addAll(outputs);
                if (passes.size() > 64) throw new IOException("Pack exceeds 64 passes.");
            }
            if (passes.isEmpty()) throw new IOException("Pack needs at least one pass.");
            String presentation = manifest.get("present").getAsString();
            if (!produced.contains(presentation)) throw new IOException("Presentation target has no writer: " + presentation);
            return new NativeShaderPack(fileName, name, version, targets, textures, passes, presentation, options, profiles, values, required, bool(manifest, "temporalJitter", false), terrain, shadow, geometry, materials, images, translucent);
        } catch (RuntimeException exception) { throw new IOException("Invalid lumen.json: " + exception.getMessage(), exception); }
    }

    private static NativeShaderPack.Translucent translucent(JsonObject manifest,Map<String,NativeShaderPack.Target> targets,ShaderIncludes includes,
            NativeShaderPack.Terrain terrain,Map<String,NativeShaderPack.Geometry> geometry)throws IOException {
        if(!manifest.has("translucent"))return null;
        if(terrain==null)throw new IOException("Dedicated translucent materials require a terrain program.");
        if(terrain.layers().contains("translucent"))throw new IOException("Use either terrain.layers translucent or the dedicated translucent program.");
        var spec=manifest.getAsJsonObject("translucent");
        var accumulation=translucentProgram(spec,targets,includes);
        var surface=spec.has("surface")?translucentProgram(spec.getAsJsonObject("surface"),targets,includes):null;
        Set<String> used=new HashSet<>(terrain.outputs());geometry.values().forEach(stage->used.addAll(stage.outputs()));
        for(String output:accumulation.outputs())if(!used.add(output))throw new IOException("Translucent outputs must be separate from opaque/geometry outputs: "+output);
        if(surface!=null)for(String output:surface.outputs())if(!used.add(output))throw new IOException("Nearest-surface outputs must be separate: "+output);
        Map<String,String> blends=new LinkedHashMap<>();
        for(String output:accumulation.outputs())blends.put(output,"replace");
        if(spec.has("blends"))for(var entry:spec.getAsJsonObject("blends").entrySet()) {
            String mode=entry.getValue().getAsString();
            if(!blends.containsKey(entry.getKey())||!Set.of("replace","add","alpha","premultiplied","revealage").contains(mode))throw new IOException("Invalid translucent blend: "+entry);
            if(mode.equals("revealage")&&!targets.get(entry.getKey()).clear().stream().allMatch(v->v==1f))throw new IOException("Revealage targets must clear all channels to one.");
            blends.put(entry.getKey(),mode);
        }
        int layers=spec.has("surfaceLayers")?exactInt(spec,"surfaceLayers",1,4):1;
        if(layers>1&&surface==null)throw new IOException("Depth peeling requires a surface program.");
        return new NativeShaderPack.Translucent(accumulation,surface,blends,bool(spec,"sceneWrite",false),layers);
    }
    private static NativeShaderPack.Geometry translucentProgram(JsonObject spec,Map<String,NativeShaderPack.Target> targets,ShaderIncludes includes)throws IOException {
        List<String> outputs=new ArrayList<>();
        for(var value:spec.getAsJsonArray("outputs")) {
            String name=value.getAsString();var target=targets.get(name);
            if(target==null||outputs.contains(name)||target.scale()!=1||target.width()!=0||target.height()!=0||target.persistent())throw new IOException("Translucent outputs need distinct full-resolution, nonpersistent targets: "+name);
            outputs.add(name);
        }
        if(outputs.isEmpty()||outputs.size()>7)throw new IOException("Translucent programs need 1..7 additional outputs.");
        return new NativeShaderPack.Geometry(includes.load(path(spec,"fragment")),outputs,vertexHook(spec,includes,"LumenTerrainVertex"));
    }

    private static Map<String, NativeShaderPack.StorageImage> storageImages(JsonObject manifest) throws IOException {
        Map<String, NativeShaderPack.StorageImage> result = new LinkedHashMap<>();
        if (!manifest.has("images")) return result;
        long bytes = 0;
        for (var entry : manifest.getAsJsonObject("images").entrySet()) {
            String name = identifier(entry.getKey());
            if(name.startsWith("lumen_")||name.startsWith("_lumen_layer_"))throw new IOException("Reserved engine image: "+name);
            var spec = entry.getValue().getAsJsonObject();
            String format = spec.get("format").getAsString();
            int pixelBytes = switch(format) {
                case "R8_UINT" -> 1;
                case "R32_UINT", "R32_FLOAT", "RGBA8_UNORM" -> 4;
                case "RGBA16_FLOAT" -> 8;
                case "RGBA32_FLOAT" -> 16;
                default -> throw new IOException("Unsupported storage image format: " + format);
            };
            int w = exactInt(spec, "width", 1, 2048), h = exactInt(spec, "height", 1, 2048);
            int d = spec.has("depth") ? exactInt(spec, "depth", 1, 2048) : 1;
            bytes += (long)w*h*d*pixelBytes;
            if (bytes > 1536L*1024*1024) throw new IOException("Storage images exceed the 1536 MiB budget.");
            boolean linear=bool(spec,"linear",false);
            if(linear&&format.endsWith("UINT"))throw new IOException("Integer storage images require nearest sampling: "+name);
            result.put(name, new NativeShaderPack.StorageImage(format,w,h,d,bool(spec,"persistent",false),bool(spec,"clearEachFrame",false),bool(spec,"geometryWrites",false),linear));
        }
        if (result.size() > 8) throw new IOException("At most eight storage images are supported.");
        return result;
    }
    private static int exactInt(JsonObject spec, String key, int min, int max) throws IOException {
        String value = spec.get(key).getAsString();
        if (!value.matches("[0-9]+")) throw new IOException(key + " must be an integer.");
        long number = Long.parseLong(value);
        if (number < min || number > max) throw new IOException(key + " must be between " + min + " and " + max);
        return (int)number;
    }
    private static NativeShaderPack.Compute compute(JsonObject pass, Map<String, NativeShaderPack.StorageImage> images, ShaderIncludes includes) throws IOException {
        if (pass.has("vertex") || pass.has("fragment") || pass.has("outputs") || pass.has("inputs")) throw new IOException("Compute passes use reads/writes rather than graphics attachments.");
        String phase = pass.has("phase") ? pass.get("phase").getAsString() : "post";
        if (!Set.of("beforeWorld","post").contains(phase)) throw new IOException("Compute phase must be beforeWorld or post.");
        var array = pass.getAsJsonArray("groups");
        if (array == null || array.size() != 3) throw new IOException("Compute groups needs three positive integers.");
        List<Integer> groups = new ArrayList<>();
        long total = 1;
        for (var element : array) {
            var number = new JsonObject(); number.add("group",element);
            int group = exactInt(number,"group",1,65535); groups.add(group); total *= group;
        }
        if (total > 16777216L) throw new IOException("Compute dispatch exceeds the workgroup budget.");
        Set<String> reads = imageNames(pass,"reads",images), writes = imageNames(pass,"writes",images);
        if(writes.stream().anyMatch(name->name.startsWith("lumen_")))throw new IOException("Canonical world images are read-only.");
        if (writes.isEmpty()) throw new IOException("Compute pass needs a storage image writer.");
        int iterations = pass.has("iterations") ? exactInt(pass,"iterations",1,64) : 1;
        boolean onChange=bool(pass,"onWorldDataChange",false);
        if(onChange&&(!phase.equals("beforeWorld")||!images.containsKey("lumen_blocks")))throw new IOException("onWorldDataChange requires beforeWorld canonical block data.");
        if(onChange&&writes.stream().anyMatch(name->!images.get(name).persistent()||images.get(name).clearEachFrame()))throw new IOException("onWorldDataChange writers must be persistent and not clearEachFrame.");
        return new NativeShaderPack.Compute(includes.load(path(pass,"compute")),groups,iterations,phase.equals("beforeWorld"),reads,writes,onChange);
    }
    private static Set<String> imageNames(JsonObject pass, String key, Map<String, NativeShaderPack.StorageImage> images) throws IOException {
        Set<String> names = new HashSet<>();
        if (pass.has(key)) for (var value : pass.getAsJsonArray(key)) {
            String name = value.getAsString();
            if (!images.containsKey(name)) throw new IOException("Unknown storage image: " + name);
            if (!names.add(name)) throw new IOException("Duplicate storage image: " + name);
        }
        return names;
    }

    private static NativeShaderPack.Materials materials(JsonObject manifest, Map<String, NativeShaderPack.Texture> textures) throws IOException {
        if (!manifest.has("materials")) return null;
        var spec = manifest.getAsJsonObject("materials");
        Map<String, NativeShaderPack.Material> entries = new LinkedHashMap<>();
        if (spec.has("entries")) for (var entry : spec.getAsJsonObject("entries").entrySet()) {
            String key = entry.getKey();
            if (!key.matches("[a-z0-9_.-]+:[a-z0-9/._-]+") || key.contains("..")) throw new IOException("Material selectors must be namespaced sprite/texture identifiers: " + key);
            var value = entry.getValue().getAsJsonObject();
            String id = value.get("id").getAsString();
            if (!id.matches("[0-9]+")) throw new IOException("Material ID must be an integer: " + key);
            int number = Integer.parseInt(id);
            if (number < 1 || number > 0xffffff) throw new IOException("Material IDs must be between 1 and 16777215; zero is unmapped.");
            String normal = value.has("normal") ? value.get("normal").getAsString() : null;
            String specular = value.has("specular") ? value.get("specular").getAsString() : null;
            for (String texture : new String[]{normal, specular}) if (texture != null && !textures.containsKey(texture)) throw new IOException("Unknown PBR texture: " + texture);
            entries.put(key, new NativeShaderPack.Material(number, normal, specular));
        }
        if (entries.size() > 16384) throw new IOException("Too many material selectors.");
        var blocks=new LinkedHashMap<String,Integer>();
        if(spec.has("blocks"))for(var entry:spec.getAsJsonObject("blocks").entrySet()) {
            if(!entry.getKey().matches("[a-z0-9_.-]+:[a-z0-9/._-]+(?:\\[[a-z0-9_=,]+\\])?")||entry.getKey().contains(".."))throw new IOException("Invalid blockstate selector: "+entry.getKey());
            var number=new JsonObject();number.add("id",entry.getValue());blocks.put(entry.getKey(),exactInt(number,"id",1,0xffffff));
        }
        NativeShaderPack.WorldData world=null;
        if(spec.has("worldData")) {
            var data=spec.getAsJsonObject("worldData");int w=exactInt(data,"width",8,512),h=exactInt(data,"height",8,512),d=exactInt(data,"depth",8,512);
            if((long)w*h*d>1048576)throw new IOException("World-data volume exceeds one million blocks.");
            world=new NativeShaderPack.WorldData(w,h,d,bool(data,"bakedModels",true),data.has("updateTicks")?exactInt(data,"updateTicks",1,20):1,bool(data,"retainUnloaded",true),data.has("cacheSections")?exactInt(data,"cacheSections",64,1048576):65536);
        }
        if(!blocks.isEmpty()&&world==null)throw new IOException("Blockstate materials require worldData.");
        String textureFormat=spec.has("textureFormat")?spec.get("textureFormat").getAsString():"raw";
        if(!Set.of("raw","labpbr").contains(textureFormat))throw new IOException("materials.textureFormat must be raw or labpbr.");
        return new NativeShaderPack.Materials(entries, bool(spec, "resourceTextures", true),blocks,world,bool(spec,"mipmaps",true),bool(spec,"linear",true),textureFormat);
    }

    private static Map<String, NativeShaderPack.Geometry> geometry(JsonObject manifest,
            Map<String, NativeShaderPack.Target> targets, ShaderIncludes includes) throws IOException {
        Map<String, NativeShaderPack.Geometry> stages = new java.util.LinkedHashMap<>();
        for (String stage : List.of("entity", "blockEntity", "hand", "particles", "clouds", "weather","glint","damagedBlock","eyes","beaconBeam","lightning","entityTranslucent","blockEntityTranslucent","handTranslucent","distantTerrain")) {
            if (!manifest.has(stage)) continue;
            JsonObject spec = manifest.getAsJsonObject(stage);
            List<String> outputs = new ArrayList<>();
            if (spec.has("outputs")) for (JsonElement element : spec.getAsJsonArray("outputs")) {
                String name = element.getAsString();
                var target = targets.get(name);
                if (target == null || outputs.contains(name)) throw new IOException("Unknown or duplicate " + stage + " output: " + name);
                if (target.scale() != 1 || target.width() != 0 || target.height() != 0 || target.persistent()) {
                    throw new IOException("Geometry outputs must be full-resolution, non-persistent targets: " + name);
                }
                outputs.add(name);
            }
            if (outputs.size() > 7) throw new IOException("Geometry supports at most 7 additional outputs.");
            stages.put(stage, new NativeShaderPack.Geometry(includes.load(path(spec, "fragment")), outputs,vertexHook(spec,includes,"LumenGeometryVertex")));
        }
        return stages;
    }

    private static NativeShaderPack.Shadow shadow(JsonObject manifest,ShaderIncludes includes) throws IOException {
        if (!manifest.has("shadow")) return null;
        JsonObject spec = manifest.getAsJsonObject("shadow");
        int resolution = spec.has("resolution") ? spec.get("resolution").getAsInt() : 1024;
        if (spec.has("resolution") && spec.get("resolution").getAsDouble() != resolution) throw new IOException("Shadow resolution must be an integer.");
        float distance = spec.has("distance") ? spec.get("distance").getAsFloat() : 96;
        float receiver = spec.has("receiverBias") ? spec.get("receiverBias").getAsFloat() : 0.001f;
        float slope = spec.has("slopeBias") ? spec.get("slopeBias").getAsFloat() : 1.5f;
        float constant = spec.has("constantBias") ? spec.get("constantBias").getAsFloat() : 2;
        if (resolution < 128 || resolution > 4096 || (resolution & (resolution - 1)) != 0
                || !Float.isFinite(distance) || distance < 16 || distance > 256
                || !Float.isFinite(receiver) || receiver < 0 || receiver > 0.02
                || !Float.isFinite(slope) || slope < 0 || slope > 16
                || !Float.isFinite(constant) || constant < 0 || constant > 16) throw new IOException("Invalid shadow resolution, distance or bias.");
        var colors=new ArrayList<NativeShaderPack.ShadowColor>();
        if(spec.has("colors"))for(var value:spec.getAsJsonArray("colors")) {
            var color=value.getAsJsonObject();String format=color.has("format")?color.get("format").getAsString():"RGBA16_FLOAT";
            if(!FORMATS.contains(format))throw new IOException("Invalid shadow color format: "+format);
            List<Float> clear=new ArrayList<>(List.of(1f,1f,1f,1f));
            if(color.has("clear")){clear.clear();for(var component:color.getAsJsonArray("clear"))clear.add(component.getAsFloat());}
            if(clear.size()!=4||clear.stream().anyMatch(v->!Float.isFinite(v)))throw new IOException("Shadow clear needs four finite components.");
            colors.add(new NativeShaderPack.ShadowColor(format,clear,bool(color,"mipmaps",false),bool(color,"clearEachFrame",true)));
        }
        else colors.addAll(new NativeShaderPack.Shadow(resolution,distance,receiver,slope,constant).colors());
        if(colors.isEmpty()||colors.size()>8)throw new IOException("Shadow colors need 1..8 attachments.");
        Map<String,NativeShaderPack.ShadowCaster> programs=new LinkedHashMap<>();
        if(spec.has("programs"))for(var entry:spec.getAsJsonObject("programs").entrySet()) {
            if(!Set.of("terrain","entities","blockEntities").contains(entry.getKey()))throw new IOException("Unknown shadow caster stage: "+entry.getKey());
            var program=entry.getValue().getAsJsonObject();
            programs.put(entry.getKey(),new NativeShaderPack.ShadowCaster(includes.load(path(program,"fragment")),
                program.has("vertex")?includes.load(path(program,"vertex")):null));
        }
        float near=shadowNumber(spec,"near",0.1f,0.001f,1024),far=shadowNumber(spec,"far",distance*4,0.002f,4096);
        if(far<=near)throw new IOException("Shadow far must exceed near.");
        return new NativeShaderPack.Shadow(resolution,distance,receiver,slope,constant,bool(spec,"terrain",true),bool(spec,"translucent",false),
            bool(spec,"entities",true),bool(spec,"blockEntities",true),bool(spec,"player",true),bool(spec,"moon",false),bool(spec,"depthMipmaps",false),
            shadowNumber(spec,"sunPathRotation",0,-180,180),near,far,shadowNumber(spec,"fov",0,0,170),shadowNumber(spec,"interval",0,0,64),
            shadowNumber(spec,"entityDistance",1,0,4),colors,programs);
    }
    private static float shadowNumber(JsonObject spec,String key,float fallback,float min,float max)throws IOException {
        float value=spec.has(key)?spec.get(key).getAsFloat():fallback;
        if(!Float.isFinite(value)||value<min||value>max)throw new IOException("Invalid shadow "+key);
        return value;
    }

    private static NativeShaderPack.Terrain terrain(JsonObject manifest, Map<String, NativeShaderPack.Target> targets, ShaderIncludes includes) throws IOException {
        if (!manifest.has("terrain")) return null;
        JsonObject spec = manifest.getAsJsonObject("terrain");
        List<String> outputs = new ArrayList<>();
        for (JsonElement element : spec.getAsJsonArray("outputs")) {
            String name = element.getAsString();
            var target = targets.get(name);
            if (target == null || outputs.contains(name)) throw new IOException("Unknown or duplicate terrain output: " + name);
            if (target.scale() != 1 || target.width() != 0 || target.height() != 0 || target.persistent()) {
                throw new IOException("Terrain outputs must be full-resolution, non-persistent targets: " + name);
            }
            outputs.add(name);
        }
        if (outputs.isEmpty() || outputs.size() > 7) throw new IOException("Terrain needs between 1 and 7 additional outputs; location zero is scene color.");
        Set<String> layers = new HashSet<>();
        if (spec.has("layers")) for (JsonElement element : spec.getAsJsonArray("layers")) {
            String layer = element.getAsString();
            if (!Set.of("solid", "cutout", "translucent").contains(layer)) throw new IOException("Unsupported terrain layer: " + layer);
            layers.add(layer);
        } else layers.addAll(Set.of("solid", "cutout"));
        if (layers.isEmpty()) throw new IOException("Terrain needs at least one enabled layer.");
        return new NativeShaderPack.Terrain(includes.load(path(spec, "fragment")), outputs, layers,vertexHook(spec,includes,"LumenTerrainVertex"));
    }
    private static String vertexHook(JsonObject spec,ShaderIncludes includes,String name) throws IOException {
        if(!spec.has("vertex"))return null;String source=includes.load(path(spec,"vertex"));
        if(!java.util.regex.Pattern.compile("\\bvec3\\s+"+name+"\\s*\\(").matcher(source).find()||java.util.regex.Pattern.compile("\\bvoid\\s+main\\s*\\(").matcher(source).find())throw new IOException("Vertex source must define "+name+" rather than replace native main.");
        return source;
    }

    private static Map<String, NativeShaderPack.Target> targets(JsonObject manifest) throws IOException {
        Map<String, NativeShaderPack.Target> targets = new LinkedHashMap<>();
        for (var entry : manifest.getAsJsonObject("targets").entrySet()) {
            String name = identifier(entry.getKey());
            if(name.startsWith("_lumen_layer_"))throw new IOException("Reserved layered target: "+name);
            if (Set.of("SceneColor", "SceneDepth", "HandDepth", "HandColor", "WorldColor", "WorldDepth", "OpaqueColor", "OpaqueDepth", "ShadowDepth", "ShadowOpaqueDepth", "ShadowDepthCompare", "ShadowOpaqueDepthCompare", "TranslucentDepth").contains(name)||name.matches("ShadowColor[0-7]")) throw new IOException("Reserved target name: " + name);
            JsonObject spec = entry.getValue().getAsJsonObject();
            String format = spec.has("format") ? spec.get("format").getAsString() : "RGBA16_FLOAT";
            if (!FORMATS.contains(format)) throw new IOException("Unsupported color target format: " + format);
            float scale = spec.has("scale") ? spec.get("scale").getAsFloat() : 1;
            int width = spec.has("width") ? spec.get("width").getAsInt() : 0;
            int height = spec.has("height") ? spec.get("height").getAsInt() : 0;
            if (!Float.isFinite(scale) || scale <= 0 || scale > 2 || width < 0 || height < 0 || (width == 0) != (height == 0)
                    || width > 16384 || height > 16384) throw new IOException("Invalid target dimensions: " + name);
            if (width > 0 && spec.has("scale")) throw new IOException("Use scale or fixed dimensions, not both: " + name);
            List<Float> clear = new ArrayList<>(List.of(0f, 0f, 0f, 0f));
            if (spec.has("clear")) {
                clear.clear();
                for (JsonElement component : spec.getAsJsonArray("clear")) {
                    float value = component.getAsFloat();
                    if (!Float.isFinite(value)) throw new IOException("Non-finite clear color.");
                    clear.add(value);
                }
                if (clear.size() != 4) throw new IOException("Clear color needs four components: " + name);
            }
            targets.put(name, new NativeShaderPack.Target(format, scale, width, height, bool(spec, "history", false), bool(spec, "persistent", false), bool(spec, "mipmaps", false), clear));
        }
        if (targets.isEmpty() || targets.size() > 32) throw new IOException("Pack needs between 1 and 32 targets.");
        return targets;
    }

    private static Map<String, NativeShaderPack.Texture> textures(JsonObject manifest, ShaderPackRepository.SourceReader reader) throws IOException {
        Map<String, NativeShaderPack.Texture> textures = new LinkedHashMap<>();
        int total = 0;
        if (manifest.has("textures")) for (var entry : manifest.getAsJsonObject("textures").entrySet()) {
            JsonObject spec = entry.getValue().getAsJsonObject();
            byte[] png = reader.read(path(spec, "path"));
            total += png.length;
            if (total > 64 * 1024 * 1024) throw new IOException("Texture assets exceed 64 MiB.");
            validatePng(png);
            textures.put(identifier(entry.getKey()), new NativeShaderPack.Texture(png, bool(spec, "linear", false), bool(spec, "repeat", false)));
        }
        if (textures.size() > 32) throw new IOException("Pack exceeds 32 static textures.");
        return textures;
    }

    private static void validatePng(byte[] png) throws IOException {
        byte[] signature = {(byte)137, 80, 78, 71, 13, 10, 26, 10};
        if (png.length < 24 || !java.util.Arrays.equals(signature, java.util.Arrays.copyOf(png, 8))) throw new IOException("Custom textures must be PNG files.");
        var header = java.nio.ByteBuffer.wrap(png);
        int width = header.getInt(16), height = header.getInt(20);
        if (width <= 0 || height <= 0 || (long)width * height > 16 * 1024 * 1024) throw new IOException("PNG exceeds 16 megapixels or has invalid dimensions.");
    }

    private static Map<String, NativeShaderPack.Option> options(JsonObject manifest) throws IOException {
        Map<String, NativeShaderPack.Option> result = new LinkedHashMap<>();
        if (manifest.has("options")) for (var entry : manifest.getAsJsonObject("options").entrySet()) {
            String name = identifier(entry.getKey());
            if (name.startsWith("LUMEN_") || name.startsWith("gl_")) throw new IOException("Reserved option name: " + name);
            JsonObject spec = entry.getValue().getAsJsonObject();
            String type = spec.get("type").getAsString();
            if (!Set.of("bool", "int", "float").contains(type)) throw new IOException("Unsupported option type: " + type);
            double min = spec.has("min") ? spec.get("min").getAsDouble() : -Float.MAX_VALUE;
            double max = spec.has("max") ? spec.get("max").getAsDouble() : Float.MAX_VALUE;
            if (!Double.isFinite(min) || !Double.isFinite(max) || min > max) throw new IOException("Invalid option range: " + name);
            var option = new NativeShaderPack.Option(type, spec.get("default").getAsString(), min, max);
            option.validate(option.defaultValue());
            result.put(name, option);
        }
        return result;
    }

    private static Map<String, Map<String, String>> profiles(JsonObject manifest, Map<String, NativeShaderPack.Option> options) throws IOException {
        Map<String, Map<String, String>> result = new LinkedHashMap<>();
        if (manifest.has("profiles")) for (var profile : manifest.getAsJsonObject("profiles").entrySet()) {
            Map<String, String> values = new LinkedHashMap<>();
            for (var value : profile.getValue().getAsJsonObject().entrySet()) {
                if (!options.containsKey(value.getKey())) throw new IOException("Unknown profile option: " + value.getKey());
                values.put(value.getKey(), options.get(value.getKey()).validate(value.getValue().getAsString()));
            }
            result.put(identifier(profile.getKey()), Map.copyOf(values));
        }
        return result;
    }

    private static boolean bool(JsonObject object, String key, boolean fallback) { return object.has(key) ? object.get(key).getAsBoolean() : fallback; }
    private static String identifier(String value) throws IOException {
        if (!value.matches("[A-Za-z_][A-Za-z0-9_]*")) throw new IOException("Invalid resource/option identifier: " + value);
        return value;
    }
}
