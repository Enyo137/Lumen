package org.enyo.lumen.client.render;
import org.joml.Matrix4f;
import org.joml.Vector2f;

public final class TemporalJitter {
    private TemporalJitter() { }
    public static Vector2f sample(int frame) { return new Vector2f(halton((frame & 7) + 1, 2) - 0.5f, halton((frame & 7) + 1, 3) - 0.5f); }
    private static float halton(int index, int base) {
        float value = 0, factor = 1;
        while (index > 0) { factor /= base; value += factor * (index % base); index /= base; }
        return value;
    }
    public static void apply(Matrix4f projection, Vector2f pixels, int width, int height) {
        new Matrix4f().translation(pixels.x * 2 / width, pixels.y * 2 / height, 0).mul(projection, projection);
    }
}
