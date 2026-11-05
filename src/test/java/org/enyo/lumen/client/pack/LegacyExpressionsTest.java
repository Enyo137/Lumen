package org.enyo.lumen.client.pack;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class LegacyExpressionsTest {
    @Test void indexedPackingPreservesLazyStatefulEvaluationAndReset(){
        var properties=Map.of("variable.float.shared","random()", "uniform.vec3.a","vec3(shared,shared,if(enabled,external,7))",
                "uniform.float.b","smooth(if(enabled,external,4),2)","uniform.int.c","int(-2.9)","uniform.mat2.d","mat2(2)");
        var mapped=new LegacyExpressions(properties);var indexed=new LegacyExpressions(properties);
        var data=java.nio.ByteBuffer.allocate(indexed.byteSize()).order(java.nio.ByteOrder.nativeOrder());
        var expected=java.nio.ByteBuffer.allocate(mapped.byteSize()).order(java.nio.ByteOrder.nativeOrder());
        java.util.function.ToDoubleFunction<String> inputs=name->{if(name.equals("enabled"))return 0;throw new AssertionError("Lazy branch evaluated: "+name);};
        for(boolean reset:new boolean[]{true,false,false,true}){
            mapped.write(expected,mapped.evaluate(inputs,.1,reset));indexed.evaluateAndWrite(data,inputs,.1,reset);
            assertEquals(data.getFloat(0),data.getFloat(4)); // Shared random dependency is evaluated once.
            for(int i=8;i<data.limit();i++)assertEquals(expected.get(i),data.get(i),"byte "+i);
        }
        assertEquals(java.util.Set.of("enabled","external"),indexed.externalInputs());
    }
    @Test void indexedFrameRecoversAfterCycleFailureAndDoesNotReuseExternalValues(){
        var e=new LegacyExpressions(Map.of("uniform.float.a","if(enabled,a,value)"));
        var data=java.nio.ByteBuffer.allocate(e.byteSize()).order(java.nio.ByteOrder.nativeOrder());
        assertThrows(IllegalArgumentException.class,()->e.evaluateAndWrite(data,name->1,.1,true));
        e.evaluateAndWrite(data,name->name.equals("enabled")?0:3,.1,false);assertEquals(3,data.getFloat(0));
        e.evaluateAndWrite(data,name->name.equals("enabled")?0:9,.1,false);assertEquals(9,data.getFloat(0));
    }
    @Test void vectorArithmeticAndConstructorsAreEvaluatedPerComponent(){
        var e=new LegacyExpressions(Map.of("variable.float.delta","3","uniform.vec3.motion","vec3(delta,2,1)+cameraPositionFract-previousCameraPositionFract"));
        var values=e.evaluate(name->name.startsWith("previous")?0.25:0.5,0,true);
        assertEquals(3.25,values.get("motion.x"));assertEquals(2.25,values.get("motion.y"));assertEquals(1.25,values.get("motion.z"));
    }
    @Test void floorModulusMatchesIrisForNegativeInputs(){
        var expressions=new LegacyExpressions(Map.of("uniform.float.a","fmod(-11,8)","uniform.float.b","mod(-11,8)"));
        var values=expressions.evaluate(name->0,0,true);
        assertEquals(5,values.get("a"));assertEquals(5,values.get("b"));
    }
    @Test void matricesUseColumnMajorValuesAndPaddedStd140Columns(){
        var e=new LegacyExpressions(Map.of("variable.mat3.base","mat3(vec3(1,2,3),vec3(4,5,6),vec3(7,8,9))",
            "uniform.mat3.a","base","uniform.float.b","a.1.2","uniform.mat2.c","mat2(2)","uniform.mat4.d","gbufferProjection"));
        var values=e.evaluate(name->{var parts=name.split("\\.");return Integer.parseInt(parts[1])*4+Integer.parseInt(parts[2])+1;},0,true);
        assertEquals(6,values.get("b"));assertEquals(2,values.get("c.0.0"));assertEquals(0,values.get("c.1.0"));
        assertEquals(Map.of("a",0,"b",48,"c",64,"d",96),e.offsets());assertEquals(160,e.byteSize());
        var buffer=java.nio.ByteBuffer.allocate(160).order(java.nio.ByteOrder.nativeOrder());
        for(int i=0;i<160;i++)buffer.put(i,(byte)0x7f);e.write(buffer,values);
        assertEquals(6,buffer.getFloat(16+8));assertEquals(0,buffer.getInt(12));assertEquals(0,buffer.getInt(60));
        assertEquals(16,buffer.getFloat(96+3*16+3*4));assertEquals(0,buffer.position());assertEquals(160,buffer.limit());
        assertTrue(e.declaration().contains("mat3 lumenCustom_a;"));
    }
    @Test void matrixCyclesAndInvalidConstructorsAreRejected(){
        var cycle=new LegacyExpressions(Map.of("uniform.mat4.a","b","variable.mat4.b","a"));
        assertThrows(IllegalArgumentException.class,()->cycle.evaluate(name->0,0,true));
        assertThrows(IllegalArgumentException.class,()->new LegacyExpressions(Map.of("uniform.mat3.a","mat3(1,2)")));
    }
    @Test void matrixConstructorCopiesAndNamedVectorColumns(){
        var e=new LegacyExpressions(Map.of("variable.mat2.base","mat2(2,3,4,5)","uniform.mat4.a","mat4(base)",
            "uniform.mat3.b","mat3(gbufferProjection)","variable.vec2.column","vec2(6,7)","uniform.mat2.c","mat2(column,column)"));
        var values=e.evaluate(name->{var parts=name.split("\\.");return Integer.parseInt(parts[1])*4+Integer.parseInt(parts[2]);},0,true);
        assertEquals(5,values.get("a.1.1"));assertEquals(1,values.get("a.3.3"));assertEquals(0,values.get("a.2.0"));
        assertEquals(10,values.get("b.2.2"));assertEquals(7,values.get("c.1.1"));
    }
    @Test void vectorDependenciesAndStd140Layout(){
        var e=new LegacyExpressions(Map.of("variable.vec3.base","vec3(1,2,3)","uniform.vec3.a","vec3(base.r,base.y,base.z)","uniform.float.b","4","uniform.vec2.c","vec2(5)","uniform.ivec4.d","ivec4(6,7,8,9)"));
        var values=e.evaluate(name->{throw new AssertionError(name);},0,true);
        assertEquals(1,values.get("a.x"));assertEquals(3,values.get("a.z"));assertEquals(5,values.get("c.y"));assertEquals(9,values.get("d.w"));
        assertEquals(Map.of("a",0,"b",12,"c",16,"d",32),e.offsets());assertEquals(48,e.byteSize());
    }
    @Test void shortSmoothingOverloadsAndTolerance(){
        var e=new LegacyExpressions(Map.of("uniform.float.a","smooth(target)","uniform.float.b","smooth(other,2)","uniform.float.c","smooth(other,2,4)","uniform.bool.close","equals(1,1.01,0.02)"));
        e.evaluate(n->0,0,true);var values=e.evaluate(n->n.equals("target")?1:2,.1,false);
        assertEquals(.5,values.get("a"),1e-9);assertEquals(2*(1-Math.pow(.5,.5)),values.get("b"),1e-9);assertEquals(values.get("b"),values.get("c"));assertEquals(1,values.get("close"));
    }
    @Test void dependenciesBranchesAndIntegerOperators(){
        var expressions=new LegacyExpressions(Map.of("variable.float.angle","frac(sunAngle-0.033333333)","uniform.float.value","if(frameCounter%8==3,angle*2,missing)","uniform.bool.enabled","true || missing"));
        var values=expressions.evaluate(name->switch(name){case "sunAngle"->.25;case "frameCounter"->11;default->throw new AssertionError(name);},.01,false);
        assertEquals((.25-.033333333)*2,values.get("value"),1e-9);assertEquals(1,values.get("enabled"));
    }
    @Test void smoothingIsFrameBasedIndependentAndResets(){
        var e=new LegacyExpressions(Map.of("uniform.float.a","smooth(2,target,1,2)","uniform.float.b","smooth(2,other,1,2)"));
        e.evaluate(n->0,0,true);
        var second=e.evaluate(n->n.equals("target")?1:2,.1,false);
        assertEquals(.5,second.get("a"),1e-9);assertEquals(1,second.get("b"),1e-9);
        assertEquals(4,e.evaluate(n->4,0,true).get("a"));
    }
    @Test void invalidDependenciesAndDeepUnaryAreRejected(){
        var cycle=new LegacyExpressions(Map.of("uniform.float.a","b","variable.float.b","a"));
        assertThrows(IllegalArgumentException.class,()->cycle.evaluate(n->0,0,false));
        assertThrows(IllegalArgumentException.class,()->new LegacyExpressions(Map.of("uniform.float.a","-".repeat(1000)+"1")));
        assertThrows(IllegalArgumentException.class,()->new LegacyExpressions(Map.of("uniform.vec3.a","1")));
        assertThrows(IllegalArgumentException.class,()->new LegacyExpressions(Map.of("uniform.float.a","unknown(1)")));
        assertEquals(Double.POSITIVE_INFINITY,new LegacyExpressions(Map.of("uniform.float.a","1/0")).evaluate(n->0,0,false).get("a"));
    }
    @Test void everyOriginalSolasExpressionEvaluates()throws Exception{
        var root=java.nio.file.Path.of(System.getProperty("user.home"),"Downloads","Solas Shader V3.7b","shaders");
        org.junit.jupiter.api.Assumptions.assumeTrue(java.nio.file.Files.isDirectory(root));
        var properties=LegacyPack.properties(path->java.nio.file.Files.readAllBytes(root.resolve(path)),"shaders.properties");
        var expressions=new LegacyExpressions(properties);assertTrue(expressions.types().size()>10);
        var ids=new java.util.HashMap<String,Double>();
        var result=expressions.evaluate(name->{
            if(name.startsWith("BIOME_"))return ids.computeIfAbsent(name,n->(double)ids.size()+1);
            return switch(name){case "sunAngle"->.25;case "cameraPosition.y"->130;case "biome"->1;case "blindness"->.7;case "frameCounter"->11;default->throw new AssertionError("Unrecognized Solas expression input: "+name);};
        },.016,true);
        assertEquals(3,result.get("framemod8"));assertTrue(result.values().stream().allMatch(Double::isFinite));
    }
}
