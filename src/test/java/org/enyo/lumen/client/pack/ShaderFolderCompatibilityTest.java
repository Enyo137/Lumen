package org.enyo.lumen.client.pack;

import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Audits actual installed packs without unpacking over or changing their sources. */
class ShaderFolderCompatibilityTest {
    @Test void installedPacksLoadAndCompileWithoutSourceEdits()throws Exception{
        // Opt-in: the result depends on which third-party packs are installed, so a plain build
        // skips it. Run with -PpackAuditDirectory=<shaderpacks folder>.
        String audit=System.getProperty("lumen.packAuditDirectory");
        org.junit.jupiter.api.Assumptions.assumeTrue(audit!=null,"Pass -PpackAuditDirectory=<folder> to audit installed packs");
        Path directory=Path.of(audit);
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.isDirectory(directory));
        var repository=new ShaderPackRepository(directory);var errors=new ArrayList<String>();var report=new ArrayList<String>();
        Path cacheFile=Path.of(".work/pack-source-check-cache.txt");
        var checked=Files.exists(cacheFile)?new HashSet<>(Files.readAllLines(cacheFile)):new HashSet<String>();
        for(String file:repository.list()){
            Path path=directory.resolve(file);byte[] before=Files.isRegularFile(path)?MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)):null;
            var compiled=new HashSet<String>();
            for(String dimension:List.of("minecraft:overworld","minecraft:the_nether","minecraft:the_end")){
                String heading=file+" / "+dimension;int failures=errors.size(),count=0;
                try{
                    var pack=repository.load(file,Map.of(),dimension);
                    if(pack.legacy()!=null){
                        for(String blocker:pack.legacy().runtimeBlockers())errors.add(heading+": runtime blocker: "+blocker);
                        for(var entry:new TreeMap<>(pack.legacy().programs()).entrySet()){
                            String name=entry.getKey();var stage=LegacyShaderCompiler.Stage.forFile(name);
                            String source=entry.getValue().source();
                            // DH programs compile only while DH renders, through the DH adapter that
                            // supplies dhMaterialId and the DH macros: DistantHorizonsProgramsTest.
                            if(name.startsWith("dh_"))continue;
                            if(stage!=LegacyShaderCompiler.Stage.COMPUTE&&(name.startsWith("gbuffers_")||name.startsWith("shadow.")||name.startsWith("shadow_"))){
                                try{LegacyPostPrograms.bridge(entry.getValue(),stage==LegacyShaderCompiler.Stage.VERTEX,new LegacyExpressions(pack.legacy().properties()),Map.of("alphaTestRef","0.1","atlasSize","ivec2(1)"),false);}
                                catch(Exception e){errors.add(heading+" / "+name+": draw uniform bridge: "+e.getMessage());}
                            }
                            String key=checksum(stage,source);
                            if(!compiled.add(key))continue;
                            try{if(!checked.contains(key)){LegacyShaderCompilerTest.compile(name,source,stage);checked.add(key);}count++;}
                            catch(Exception e){errors.add(heading+" / "+name+": "+e.getMessage());Path dump=Path.of(".work/pack-audit-sources",file.replaceAll("[^A-Za-z0-9._-]","_"),dimension.substring(dimension.indexOf(':')+1),name);Files.createDirectories(dump.getParent());Files.writeString(dump,source);}
                        }
                        for(var pass:pack.passes())for(var stage:LegacyShaderCompiler.Stage.values()){
                            String source=switch(stage){case VERTEX->pass.vertexSource();case FRAGMENT->pass.fragmentSource();case COMPUTE->pass.compute()==null?null:pass.compute().source();default->null;};
                            if(source==null)continue;
                            source=org.enyo.lumen.client.render.StorageShader.decorate(source,pack,pass.compute());
                            String key=checksum(stage,source);if(!compiled.add(key))continue;
                            try{if(!checked.contains(key)){
                                if(stage==LegacyShaderCompiler.Stage.COMPUTE){var binary=org.enyo.lumen.client.render.ComputeCompiler.compile(pass.name(),source);org.lwjgl.system.MemoryUtil.memFree(binary);}
                                else LegacyShaderCompilerTest.compile(pass.name()+" native "+stage,source,stage);
                                checked.add(key);
                            }count++;}
                            catch(Exception e){errors.add(heading+" / "+pass.name()+": native "+stage+": "+e.getMessage());Path dump=Path.of(".work/pack-audit-sources",file.replaceAll("[^A-Za-z0-9._-]","_"),dimension.substring(dimension.indexOf(':')+1),pass.name()+".native."+stage);Files.createDirectories(dump.getParent());Files.writeString(dump,source);}
                        }
                    }
                    report.add(heading+": "+(errors.size()==failures?"SOURCE CHECK PASS":"SOURCE CHECK FAIL")+", "+count+" distinct programs checked, "+pack.passes().size()+" passes");
                }catch(Exception e){errors.add(heading+": "+e.getMessage());report.add(heading+": LOAD FAIL");}
                System.out.println(report.getLast());
                Files.createDirectories(Path.of(".work"));Files.writeString(Path.of(".work/pack-compatibility-audit.txt"),String.join("\n",report)+"\n\n"+String.join("\n",errors));
                Files.writeString(cacheFile,String.join("\n",new TreeSet<>(checked)));
            }
            if(before!=null)assertArrayEquals(before,MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)),"Pack source changed: "+file);
        }
        assertTrue(errors.isEmpty(),String.join("\n",errors));
    }
    private static String checksum(LegacyShaderCompiler.Stage stage,String source)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(("lumen-spv-vulkan12-strict-compute-v3|"+org.lwjgl.Version.getVersion()+"|"+stage+"|"+source).getBytes(java.nio.charset.StandardCharsets.UTF_8)));}
}
