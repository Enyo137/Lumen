package org.enyo.lumen.client.pack;

import java.util.*;
import org.enyo.lumen.client.render.GeometryStage;

/** Immutable input unions for the pipelines that can share each native render pass. */
public final class LegacyMipDemand {
    public static Map<String,List<String>> plan(LegacyPack pack){
        var result=new HashMap<String,List<String>>();
        pack.stageInputs().forEach((name,inputs)->result.put(name,sources(pack,List.of(name))));
        result.put("terrain:opaque",sources(pack,selected(pack,"gbuffers_terrain_solid","gbuffers_terrain_cutout")));
        result.put("terrain:translucent",sources(pack,selected(pack,"gbuffers_water")));
        result.put("shadow:casters",sources(pack,pack.stageInputs().keySet().stream().filter(name->name.equals("shadow")||name.startsWith("shadow_")).toList()));
        for(var stage:GeometryStage.values()){
            var names=new HashSet<String>();add(names,LegacyDrawPrograms.geometry(pack,stage));
            result.put("geometry:"+stage.key,sources(pack,names));
            // Special native passes may remap a pipeline through geometryStage().
            for(var override:List.of(GeometryStage.GLINT,GeometryStage.LINE,GeometryStage.ITEM,GeometryStage.ENTITY_GLOWING,
                    GeometryStage.DAMAGED_BLOCK,GeometryStage.EYES,GeometryStage.BEACON,GeometryStage.LIGHTNING,
                    GeometryStage.ENTITY_TRANSLUCENT,GeometryStage.BLOCK_ENTITY_TRANSLUCENT,GeometryStage.HAND_TRANSLUCENT))add(names,LegacyDrawPrograms.geometry(pack,override));
            result.put("special:"+stage.key,sources(pack,names));
        }
        return Map.copyOf(result);
    }
    private static List<String> selected(LegacyPack pack,String... candidates){var names=new HashSet<String>();for(String name:candidates)add(names,LegacyDrawPrograms.select(pack,name));return List.copyOf(names);}
    private static void add(Set<String> names,String name){if(name!=null)names.add(name);}
    private static List<String> sources(LegacyPack pack,Collection<String> names){
        var sources=new TreeSet<String>();for(String name:names)pack.stageInputs().getOrDefault(name,Map.of()).values().forEach(input->sources.add(input.source()));
        return List.copyOf(sources);
    }
    private LegacyMipDemand() {}
}
