package org.enyo.lumen.client.render;

import java.nio.file.*;
import java.util.Properties;
import java.util.zip.ZipFile;

/** Shader packs must opt into the shared-atlas alpha remap; unknown alpha semantics use vanilla mips. */
public final class VegetationPackPolicy {
    private VegetationPackPolicy() {}
    public static boolean supports(Path directory,String pack) {
        if(pack.isBlank())return true;
        Path source=directory.resolve(pack).normalize();
        if(!source.startsWith(directory.normalize()))return false;
        Properties properties=new Properties();
        try {
            if(Files.isDirectory(source)) {
                try(var reader=Files.newBufferedReader(source.resolve("shaders/shaders.properties"))){properties.load(reader);}
            } else {
                try(var zip=new ZipFile(source.toFile())) {
                    var entry=zip.getEntry("shaders/shaders.properties");if(entry==null)return false;
                    try(var stream=zip.getInputStream(entry)){properties.load(stream);}
                }
            }
            return "dual-cutoff".equals(properties.getProperty("lumen.vegetationCoverage"));
        } catch(java.io.IOException ignored){return false;}
    }
}
