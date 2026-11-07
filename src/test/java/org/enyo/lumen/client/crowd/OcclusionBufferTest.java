package org.enyo.lumen.client.crowd;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class OcclusionBufferTest {
    /** Camera at the origin looking down +z, 70 degrees vertical, 16:9 (the buffer is 256x144). */
    private static OcclusionBuffer view() {
        OcclusionBuffer b = new OcclusionBuffer(256, 144);
        float tanY = (float) Math.tan(Math.toRadians(35)), tanX = tanY * 16f / 9f;
        b.setView(0, 0, 1, 1, 0, 0, 0, 1, 0, tanX, tanY);
        return b;
    }

    private static float[] aabbCorners(float x0, float y0, float z0, float x1, float y1, float z1) {
        float[] c = new float[24];
        for (int i = 0; i < 8; i++) {
            c[i * 3] = (i & 1) == 0 ? x0 : x1;
            c[i * 3 + 1] = (i & 2) == 0 ? y0 : y1;
            c[i * 3 + 2] = (i & 4) == 0 ? z0 : z1;
        }
        return c;
    }

    @Test void wallHidesWhatIsBehindItOnly() {
        OcclusionBuffer b = view();
        b.occluder(aabbCorners(-3, -2, 5, 3, 2, 5.5f), 0, 0, b.height, new OcclusionBuffer.Scratch());
        assertTrue(b.coverage() > 0.1f);
        assertTrue(b.hidden(-0.5f, -0.5f, 10, 0.5f, 0.5f, 11, 1), "behind the wall");
        assertFalse(b.hidden(-0.5f, -0.5f, 3, 0.5f, 0.5f, 4, 1), "in front of the wall");
        assertFalse(b.hidden(-0.5f, -0.5f, 5.2f, 0.5f, 0.5f, 7, 1), "overlapping the wall's depth");
        assertFalse(b.hidden(2.5f, -0.5f, 10, 7.5f, 0.5f, 11, 1), "peeking out at the side");
        assertFalse(b.hidden(-0.5f, -0.5f, -2, 0.5f, 0.5f, 11, 1), "crossing the near plane");
        assertFalse(b.hidden(-100, -0.5f, 10, 100, 0.5f, 11, 1), "leaving the buffer");
    }

    @Test void occluderBehindTheCameraDrawsNothing() {
        OcclusionBuffer b = view();
        b.occluder(aabbCorners(-3, -2, -6, 3, 2, -5), 0, 0, b.height, new OcclusionBuffer.Scratch());
        b.occluder(aabbCorners(-3, -2, -1, 3, 2, 6), 0, 0, b.height, new OcclusionBuffer.Scratch());
        assertEquals(0f, b.coverage());
    }

    /** A box with a centre, rotation and half extents. */
    private record Obb(Vector3f centre, Quaternionf rotation, Vector3f half) {
        float[] corners() {
            float[] c = new float[24];
            Vector3f v = new Vector3f();
            for (int i = 0; i < 8; i++) {
                v.set((i & 1) == 0 ? -half.x : half.x, (i & 2) == 0 ? -half.y : half.y, (i & 4) == 0 ? -half.z : half.z);
                rotation.transform(v).add(centre);
                c[i * 3] = v.x; c[i * 3 + 1] = v.y; c[i * 3 + 2] = v.z;
            }
            return c;
        }

        /** Ray from the origin along d: does it enter the box at t < tMax? */
        boolean hits(Vector3f d, float tMax) {
            Quaternionf inv = new Quaternionf(rotation).conjugate();
            Vector3f o = inv.transform(new Vector3f(centre).negate()), dir = inv.transform(new Vector3f(d));
            float t0 = 0, t1 = tMax;
            for (int a = 0; a < 3; a++) {
                float oa = o.get(a), da = dir.get(a), h = half.get(a);
                if (Math.abs(da) < 1e-9f) { if (oa < -h || oa > h) return false; continue; }
                float u = (-h - oa) / da, w = (h - oa) / da;
                if (u > w) { float s = u; u = w; w = s; }
                t0 = Math.max(t0, u); t1 = Math.min(t1, w);
                if (t0 > t1) return false;
            }
            return true;
        }
    }

    /**
     * Random crowds of rotated occluder boxes and axis-aligned occludees. Every occludee called
     * hidden is checked by casting rays to thousands of points on and inside it: each ray must hit
     * an occluder before it reaches the point. One miss would be a bot wrongly culled.
     */
    @Test void hiddenIsNeverWrongAgainstRayCasting() {
        Random random = new Random(1234);
        int hiddenSeen = 0, tested = 0;
        for (int scene = 0; scene < 60; scene++) {
            OcclusionBuffer b = view();
            OcclusionBuffer.Scratch s = new OcclusionBuffer.Scratch();
            List<Obb> occluders = new ArrayList<>();
            int count = 20 + random.nextInt(200);
            for (int i = 0; i < count; i++) {
                Vector3f c = new Vector3f(random.nextFloat() * 16 - 8, random.nextFloat() * 3 - 1.6f, 2 + random.nextFloat() * 20);
                Quaternionf q = new Quaternionf().rotationYXZ(random.nextFloat() * 6.3f, random.nextFloat() - 0.5f, random.nextFloat() * 0.4f - 0.2f);
                Vector3f h = new Vector3f(0.1f + random.nextFloat() * 0.4f, 0.1f + random.nextFloat() * 0.6f, 0.05f + random.nextFloat() * 0.3f);
                Obb o = new Obb(c, q, h);
                occluders.add(o);
                b.occluder(o.corners(), 0, 0, b.height, s);
            }
            for (int k = 0; k < 400; k++) {
                float x = random.nextFloat() * 30 - 15, y = random.nextFloat() * 4 - 2, z = 3 + random.nextFloat() * 60;
                float hx = 0.05f + random.nextFloat() * 1.5f, hy = 0.05f + random.nextFloat() * 1.5f, hz = 0.05f + random.nextFloat() * 1.5f;
                tested++;
                if (!b.hidden(x - hx, y - hy, z - hz, x + hx, y + hy, z + hz, 0)) continue;
                hiddenSeen++;
                for (int r = 0; r < 3000; r++) {
                    // Points on the faces (half the samples) and inside the box.
                    Vector3f p = new Vector3f(x + (random.nextFloat() * 2 - 1) * hx, y + (random.nextFloat() * 2 - 1) * hy, z + (random.nextFloat() * 2 - 1) * hz);
                    if ((r & 1) == 0) {
                        int axis = random.nextInt(3);
                        float sign = random.nextBoolean() ? 1 : -1;
                        if (axis == 0) p.x = x + sign * hx; else if (axis == 1) p.y = y + sign * hy; else p.z = z + sign * hz;
                    }
                    float len = p.length();
                    Vector3f d = new Vector3f(p).div(len);
                    boolean blocked = false;
                    for (Obb o : occluders) if (o.hits(d, len)) { blocked = true; break; }
                    if (!blocked) fail("Hidden box has a visible point " + p + " (scene " + scene + ", box " + k + ")");
                }
            }
        }
        // The test must exercise the hidden case, not just pass by calling everything visible.
        assertTrue(hiddenSeen > 200, "hidden cases checked: " + hiddenSeen + " of " + tested);
    }

    /** The inner boxes follow exactly the matrix chain vanilla's PoseStack builds for a player. */
    @Test void bodyBoxesMatchVanillaTransforms() {
        float[] out = new float[72];
        Random random = new Random(7);
        for (int k = 0; k < 200; k++) {
            float rx = random.nextFloat() * 20 - 10, ry = random.nextFloat() * 4 - 2, rz = random.nextFloat() * 20 - 10;
            float body = random.nextFloat() * 720 - 360, yaw = random.nextFloat() * 170 - 85, pitch = random.nextFloat() * 180 - 90;
            assertEquals(3, CrowdBodyBoxes.occluders(rx, ry, rz, body, yaw, pitch, true, out, 0));
            Matrix4f root = new Matrix4f().translate(rx, ry, rz)
                    .rotate(new Quaternionf().rotationY((float) Math.toRadians(180f - body)))
                    .scale(-1, -1, 1).scale(0.9375f).translate(0, -1.501f, 0);
            Matrix4f head = new Matrix4f(root).rotate(new Quaternionf().rotationZYX(0, (float) Math.toRadians(yaw), (float) Math.toRadians(pitch)));
            check(root, CrowdBodyBoxes.TORSO, out, 0);
            check(head, CrowdBodyBoxes.HEAD, out, 24);
            check(root, CrowdBodyBoxes.LEGS, out, 48);
        }
    }

    private static void check(Matrix4f m, float[] box, float[] out, int at) {
        for (int i = 0; i < 8; i++) {
            Vector3f v = m.transformPosition(new Vector3f((i & 1) == 0 ? box[0] : box[3], (i & 2) == 0 ? box[1] : box[4], (i & 4) == 0 ? box[2] : box[5]).div(16f));
            assertEquals(v.x, out[at + i * 3], 1e-4f);
            assertEquals(v.y, out[at + i * 3 + 1], 1e-4f);
            assertEquals(v.z, out[at + i * 3 + 2], 1e-4f);
        }
    }

    /** A pose record's part matrix (camera-relative, as PlayerMesh.writePose stores it) in the record layout. */
    private static void writeRecord(Matrix4f m, float[] rec, int at) {
        rec[at] = m.m00(); rec[at + 1] = m.m10(); rec[at + 2] = m.m20(); rec[at + 3] = m.m30();
        rec[at + 4] = m.m01(); rec[at + 5] = m.m11(); rec[at + 6] = m.m21(); rec[at + 7] = m.m31();
        rec[at + 8] = m.m02(); rec[at + 9] = m.m12(); rec[at + 10] = m.m22(); rec[at + 11] = m.m32();
    }

    private static Matrix4f randomPart(Random random) {
        return new Matrix4f().translate(random.nextFloat() * 20 - 10, random.nextFloat() * 4 - 2, random.nextFloat() * 20 - 10)
                .rotate(new Quaternionf().rotationXYZ(random.nextFloat() * 6, random.nextFloat() * 6, random.nextFloat() * 6))
                .scale(-0.9375f, -0.9375f, 0.9375f);
    }

    /** Boxes from a stored record are the part cubes placed by that record's matrices, moved by the replay offset. */
    @Test void recordBoxesFollowTheRecord() {
        Random random = new Random(11);
        int slots = PlayerMesh.POSE_PARTS, per = PlayerMesh.PER_PART * 4;
        float[] rec = new float[slots * per];
        float[] out = new float[4 * 24];
        for (int k = 0; k < 200; k++) {
            Matrix4f[] parts = new Matrix4f[4];
            int[] slot = {3, 0, 7, 5};
            for (int p = 0; p < 4; p++) writeRecord(parts[p] = randomPart(random), rec, slot[p] * per);
            float dx = random.nextFloat() - 0.5f, dy = random.nextFloat() - 0.5f, dz = random.nextFloat() - 0.5f;
            assertEquals(4, CrowdBodyBoxes.fromRecord(rec, 0, slot, dx, dy, dz, 0f, out, 0));
            float[][] boxes = {CrowdBodyBoxes.RECORD_BODY, CrowdBodyBoxes.RECORD_HEAD, CrowdBodyBoxes.RECORD_LEG, CrowdBodyBoxes.RECORD_LEG};
            for (int p = 0; p < 4; p++) check(new Matrix4f().translation(dx, dy, dz).mul(parts[p]), boxes[p], out, p * 24);
        }
        // A part that isn't drawn (zero matrix) gives no box.
        java.util.Arrays.fill(rec, 0f);
        assertEquals(0, CrowdBodyBoxes.fromRecord(rec, 0, new int[] {3, 0, -1, -1}, 0, 0, 0, 0f, out, 0));
    }

    /**
     * Shrunk for view bobbing by e, every box corner is at least e from each face of the unshrunk
     * box (inside it), for record boxes and formula boxes alike.
     */
    @Test void erosionKeepsBoxesAtLeastThatFarInside() {
        Random random = new Random(13);
        int per = PlayerMesh.PER_PART * 4;
        float[] rec = new float[PlayerMesh.POSE_PARTS * per];
        float[] full = new float[4 * 24], shrunk = new float[4 * 24];
        int[] slot = {0, 1, 2, 3};
        for (int k = 0; k < 200; k++) {
            for (int p = 0; p < 4; p++) writeRecord(randomPart(random), rec, p * per);
            float e = random.nextFloat() * 0.05f; // record parts are 0.08 blocks thick at the thinnest
            assertEquals(4, CrowdBodyBoxes.fromRecord(rec, 0, slot, 0, 0, 0, 0f, full, 0));
            assertEquals(4, CrowdBodyBoxes.fromRecord(rec, 0, slot, 0, 0, 0, e, shrunk, 0));
            for (int b = 0; b < 4; b++) assertInsideBy(full, shrunk, b * 24, e);
            float body = random.nextFloat() * 360, yaw = random.nextFloat() * 170 - 85, pitch = random.nextFloat() * 180 - 90;
            int n = CrowdBodyBoxes.occluders(1, 0, 2, body, yaw, pitch, true, 0f, full, 0);
            int m = CrowdBodyBoxes.occluders(1, 0, 2, body, yaw, pitch, true, e, shrunk, 0);
            // The torso is only 0.13 blocks deep: a large shrink drops it (and later boxes move up).
            if (n == m) for (int b = 0; b < n; b++) assertInsideBy(full, shrunk, b * 24, e);
        }
        // Too thin to survive: nothing at all.
        assertEquals(0, CrowdBodyBoxes.occluders(0, 0, 0, 0, 0, 0, true, 1f, shrunk, 0));
    }

    /** Box corners 0..7 at {@code at}: corner i has bit 0 = x high, bit 1 = y high, bit 2 = z high in its own frame. */
    private static void assertInsideBy(float[] full, float[] shrunk, int at, float e) {
        Vector3f o = corner(full, at, 0);
        Vector3f[] axes = {corner(full, at, 1).sub(o), corner(full, at, 2).sub(o), corner(full, at, 4).sub(o)};
        for (int i = 0; i < 8; i++) {
            Vector3f q = corner(shrunk, at, i).sub(o);
            for (Vector3f a : axes) {
                float length = a.length(), t = q.dot(a) / length; // distance along the face normal from the low face
                assertTrue(t >= e - 1e-4f && t <= length - e + 1e-4f, "corner " + i + " is " + t + " of " + length + ", shrink " + e);
            }
        }
    }

    private static Vector3f corner(float[] c, int at, int i) { return new Vector3f(c[at + i * 3], c[at + i * 3 + 1], c[at + i * 3 + 2]); }

    /** The inner boxes lie inside the real cubes: torso under a 0.25 rad twist, head and legs as posed. */
    @Test void innerBoxesStayInsideTheirCubes() {
        float[][] torsoCube = {{-4, 0, -2}, {4, 12, 2}};
        for (double twist = -0.25; twist <= 0.25; twist += 0.01) {
            float c = (float) Math.cos(twist), s = (float) Math.sin(twist);
            for (int i = 0; i < 8; i++) {
                float x = (i & 1) == 0 ? CrowdBodyBoxes.TORSO[0] : CrowdBodyBoxes.TORSO[3];
                float z = (i & 4) == 0 ? CrowdBodyBoxes.TORSO[2] : CrowdBodyBoxes.TORSO[5];
                // A point of the inner box, seen in the twisted cube's frame.
                float lx = c * x - s * z, lz = s * x + c * z;
                assertTrue(lx > torsoCube[0][0] && lx < torsoCube[1][0] && lz > torsoCube[0][2] && lz < torsoCube[1][2], "twist " + twist);
            }
        }
        // Legs: the two leg cubes (pivots x = +-1.9, y = 12; cube -2..2, 0..12) swung by up to 0.02 rad.
        for (double swing = -0.02; swing <= 0.02; swing += 0.005) {
            for (int i = 0; i < 8; i++) {
                float x = (i & 1) == 0 ? CrowdBodyBoxes.LEGS[0] : CrowdBodyBoxes.LEGS[3];
                float y = (i & 2) == 0 ? CrowdBodyBoxes.LEGS[1] : CrowdBodyBoxes.LEGS[4];
                float z = (i & 4) == 0 ? CrowdBodyBoxes.LEGS[2] : CrowdBodyBoxes.LEGS[5];
                float pivot = x < 0 ? -1.9f : 1.9f;
                // Into the leg's own frame: undo the pivot and an X rotation by the swing.
                float ly = y - 12, c = (float) Math.cos(swing), s = (float) Math.sin(swing);
                float yy = c * ly + s * z, zz = -s * ly + c * z;
                float xx = x - pivot;
                assertTrue(xx >= -2 && xx <= 2 && yy > 0 && yy < 12 && zz > -2 && zz < 2, "swing " + swing);
            }
        }
    }
}
