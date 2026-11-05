package org.enyo.lumen.client.pack;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LegacyMipDemandTest {
    @Test void resolvesFallbacksDeduplicatesAndSeparatesPassFamilies(){
        var empty=new LegacyShaderCompiler.Program("",List.of(0),Map.of(),Map.of(),Map.of(),Map.of(),Map.of());
        var programs=new HashMap<String,LegacyShaderCompiler.Program>();
        for(String name:List.of("gbuffers_terrain","gbuffers_water","gbuffers_entities","shadow","dh_terrain"))for(String suffix:List.of(".vsh",".fsh"))programs.put(name+suffix,empty);
        var inputs=new HashMap<String,Map<String,NativeShaderPack.Input>>();
        inputs.put("gbuffers_terrain",Map.of("a",new NativeShaderPack.Input("colortex0",true),"b",new NativeShaderPack.Input("colortex0",false)));
        inputs.put("gbuffers_water",Map.of("a",new NativeShaderPack.Input("colortex1",true)));
        inputs.put("gbuffers_entities",Map.of("a",new NativeShaderPack.Input("ShadowColor0",true)));
        inputs.put("shadow",Map.of("a",new NativeShaderPack.Input("colortex2",true)));
        inputs.put("dh_terrain",Map.of("a",new NativeShaderPack.Input("colortex3",true)));
        var pack=new LegacyPack(programs,Map.of(),Map.of(),Map.of(),Map.of(),List.of(),inputs);
        var plan=LegacyMipDemand.plan(pack);
        assertEquals(List.of("colortex0"),plan.get("terrain:opaque"));
        assertEquals(List.of("colortex1"),plan.get("terrain:translucent"));
        assertEquals(List.of("colortex2"),plan.get("shadow:casters"));
        assertEquals(List.of("colortex3"),plan.get("dh_terrain"));
        assertEquals(List.of("ShadowColor0"),plan.get("geometry:entity"));
    }
}
