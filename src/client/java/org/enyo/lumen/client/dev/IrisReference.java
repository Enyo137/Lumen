package org.enyo.lumen.client.dev;

import java.util.Properties;
import org.enyo.lumen.client.pack.ShaderPackRepository;

/** Optional development-only reference run; Iris remains an optional runtime mod. */
final class IrisReference {
    static final boolean ACTIVE=Boolean.getBoolean("lumen.irisReferenceTest");
    private static Class<?> iris()throws Exception{return Class.forName("net.irisshaders.iris.Iris");}
    static void select(String profile)throws Exception{
        var iris=iris();var config=iris.getMethod("getIrisConfig").invoke(null);
        config.getClass().getMethod("setShaderPackName",String.class).invoke(config,"Solas Shader V3.7b");
        config.getClass().getMethod("setShadersEnabled",boolean.class).invoke(config,true);
        config.getClass().getMethod("save").invoke(config);
        var directory=(java.nio.file.Path)iris.getMethod("getShaderpacksDirectory").invoke(null);
        var pack=new ShaderPackRepository(directory).load("Solas Shader V3.7b");var options=new Properties();
        pack.profiles().get(profile).forEach((key,value)->options.setProperty(key,pack.options().get(key).type().equals("bool")?(value.equals("1")?"true":"false"):value));
        iris.getMethod("queueShaderPackOptionsFromProperties",Properties.class).invoke(null,options);
        reload();verify();
    }
    static void reload()throws Exception{iris().getMethod("reload").invoke(null);}
    static void selectPack(String file)throws Exception{
        var config=iris().getMethod("getIrisConfig").invoke(null);
        config.getClass().getMethod("setShaderPackName",String.class).invoke(config,file);
        config.getClass().getMethod("setShadersEnabled",boolean.class).invoke(config,true);
        config.getClass().getMethod("save").invoke(config);reload();verify();
    }
    static void off()throws Exception{
        var config=iris().getMethod("getIrisConfig").invoke(null);
        config.getClass().getMethod("setShadersEnabled",boolean.class).invoke(config,false);config.getClass().getMethod("save").invoke(config);reload();
    }
    static void verify()throws Exception{
        var iris=iris();var error=(java.util.Optional<?>)iris.getMethod("getStoredError").invoke(null);
        if(error.isPresent())throw new AssertionError("Iris reference error",(Throwable)error.get());
        if((boolean)iris.getMethod("isFallback").invoke(null)||((java.util.Optional<?>)iris.getMethod("getCurrentPack").invoke(null)).isEmpty())throw new AssertionError("Iris reference pack is inactive");
    }
}
