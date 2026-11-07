package org.enyo.lumen.client.crowd;

import java.util.Random;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CrowdOcclusionTest {
    /**
     * The bobbed eye is the centre of the bobbed projection: the view rotation (Camera's convention:
     * rotationYXZ(pi - yaw, -pitch, 0), view = its conjugate) followed by GameRenderer.bobView's
     * translate and rotations sends it to the view-space origin. Built here with JOML alone.
     */
    @Test void bobbedEyeIsWhereTheBobbedViewLooksFrom() {
        Random random = new Random(5);
        float[] out = new float[3];
        for (int k = 0; k < 500; k++) {
            float yaw = random.nextFloat() * 360, pitch = random.nextFloat() * 180 - 90;
            float walk = random.nextFloat() * 50, bob = random.nextFloat() * 0.1f;
            Quaternionf rotation = new Quaternionf().rotationYXZ((float) Math.PI - (float) Math.toRadians(yaw), (float) -Math.toRadians(pitch), 0f);
            Vector3f forward = new Vector3f(0, 0, -1).rotate(rotation), up = new Vector3f(0, 1, 0).rotate(rotation), left = new Vector3f(-1, 0, 0).rotate(rotation);
            CrowdOcclusion.bobbedEye(walk, bob, left, up, forward, out);
            double a = walk * Math.PI;
            Matrix4f bobbed = new Matrix4f()
                    .translate((float) (Math.sin(a) * bob * 0.5), (float) -Math.abs(Math.cos(a) * bob), 0f)
                    .rotateZ((float) Math.toRadians(Math.sin(a) * bob * 3.0))
                    .rotateX((float) Math.toRadians(Math.abs(Math.cos(a - 0.2) * bob) * 5.0));
            Matrix4f view = new Matrix4f().rotation(new Quaternionf(rotation).conjugate());
            Vector3f atEye = bobbed.mul(view, new Matrix4f()).transformPosition(new Vector3f(out[0], out[1], out[2]));
            assertTrue(atEye.length() < 2e-4f, "eye maps to " + atEye + " (bob " + bob + ")");
            // And the offset is as long as the translation (rotations keep lengths).
            float t = (float) Math.hypot(Math.sin(a) * bob * 0.5, Math.cos(a) * bob);
            assertEquals(t, new Vector3f(out[0], out[1], out[2]).length(), 2e-4f);
        }
    }
}
