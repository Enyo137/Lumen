package org.enyo.lumen.client.render;

import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;

/** Vulkan-neutral mesh bridge. Providers run on the render thread; no OpenGL resources are accepted. */
public final class DistantGeometry {
    public record Vertex(double x,double y,double z,int argb,int material,int blockState) {
        public Vertex { if(!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(z)||material<0||material>0xffffff||blockState<0||blockState>0xffffff)throw new IllegalArgumentException("Invalid distant vertex"); }
    }
    public record Triangle(Vertex a,Vertex b,Vertex c) { public Triangle {Objects.requireNonNull(a);Objects.requireNonNull(b);Objects.requireNonNull(c);} }
    @FunctionalInterface public interface Provider { Collection<Triangle> triangles(ClientLevel level,Vec3 camera); }
    private static final CopyOnWriteArrayList<Provider> providers=new CopyOnWriteArrayList<>();
    private DistantGeometry() { }
    public static AutoCloseable register(Provider provider){Objects.requireNonNull(provider);if(!providers.addIfAbsent(provider))throw new IllegalArgumentException("Already registered");return ()->providers.remove(provider);}
    static List<Triangle> collect(ClientLevel level,Vec3 camera){var result=new ArrayList<Triangle>();for(var provider:providers){var triangles=Objects.requireNonNull(provider.triangles(level,camera));result.addAll(triangles);}return result;}
}
