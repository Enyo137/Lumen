package org.enyo.lumen.client.crowd;

/**
 * Occluder and occludee boxes of a standing vanilla player, in camera-relative world space.
 *
 * <p>Occluders are <b>inner</b> boxes: each lies strictly inside one opaque base-layer cube of the
 * player model (head, torso, both legs), never the overlay layers, arms or the gaps between parts.
 * Their placement repeats exactly what vanilla does for a standing player of scale 1:
 * {@code LivingEntityRenderer.submit} (rotate by 180 - bodyRot, flip x and y, scale 0.9375,
 * translate -1.501) then {@code ModelPart.translateAndRotate} of the part (pivot, then Z*Y*X
 * rotation), with cube coordinates in 1/16 blocks.
 *
 * <ul>
 * <li>Torso: the body cube is (-4, 0, -2)..(4, 12, 2). An attack swing twists it about its vertical
 *     axis by up to 0.2 rad ({@code HumanoidModel.setupAttackAnimation}), so the inner box is
 *     shrunk until it stays inside under any twist of up to 0.25 rad: |x| <= 3.4, |z| <= 1.1.</li>
 * <li>Head: (-4, -8, -4)..(4, 0, 4) about the neck, rotated by the head yaw (relative to the
 *     body) and pitch exactly as {@code HumanoidModel.setupAnim} does; 0.6 px margin.</li>
 * <li>Legs: one box over both legs, only when the walk animation is still (its swing is then
 *     below 0.02 rad), |x| <= 3.4, |z| <= 1.4, 0.6 px margin top and bottom.</li>
 * </ul>
 */
public final class CrowdBodyBoxes {
    /** Model units per block, and vanilla's player model scale. */
    private static final float PX = 1f / 16f, PLAYER_SCALE = 0.9375f, Y_OFFSET = -1.501f;

    static final float[] TORSO = {-3.4f, 0.6f, -1.1f, 3.4f, 11.4f, 1.1f};
    static final float[] HEAD = {-3.4f, -7.4f, -3.4f, 3.4f, -0.6f, 3.4f};
    /** Both legs, in the root's frame (pivots at x = +-1.9, y = 12). */
    static final float[] LEGS = {-3.4f, 12.6f, -1.4f, 3.4f, 23.4f, 1.4f};

    /**
     * Writes the inner occluder boxes (8 corners each, x y z) of a standing player at
     * camera-relative feet position (rx, ry, rz) to {@code out} from {@code at}. Angles in degrees,
     * as in the render state: body yaw, head yaw relative to the body, head pitch.
     * Returns the number of boxes written (2, or 3 with legs).
     */
    public static int occluders(float rx, float ry, float rz, float bodyRot, float headYaw, float headPitch, boolean legs,
                                float[] out, int at) {
        return occluders(rx, ry, rz, bodyRot, headYaw, headPitch, legs, 0f, out, at);
    }

    /**
     * As above, each box shrunk by {@code erode} blocks on every side. View bobbing moves the eye
     * by up to that much after the camera position is taken; a ray from the moved eye stays within
     * that distance of the ray from the camera position, so it still hits the unshrunk part
     * wherever the camera ray hits the shrunk box.
     */
    public static int occluders(float rx, float ry, float rz, float bodyRot, float headYaw, float headPitch, boolean legs,
                                float erode, float[] out, int at) {
        double theta = Math.toRadians(180f - bodyRot);
        float cos = (float) Math.cos(theta), sin = (float) Math.sin(theta);
        float hy = (float) Math.toRadians(headYaw), hp = (float) Math.toRadians(headPitch);
        float cy = (float) Math.cos(hy), sy = (float) Math.sin(hy), cp = (float) Math.cos(hp), sp = (float) Math.sin(hp);
        float e = erode / (PX * PLAYER_SCALE);
        int n = 0;
        n += box(TORSO, e, false, 1, 0, 1, 0, rx, ry, rz, cos, sin, out, at + n * 24) ? 1 : 0;
        n += box(HEAD, e, true, cy, sy, cp, sp, rx, ry, rz, cos, sin, out, at + n * 24) ? 1 : 0;
        if (legs) n += box(LEGS, e, false, 1, 0, 1, 0, rx, ry, rz, cos, sin, out, at + n * 24) ? 1 : 0;
        return n;
    }

    /** Base-layer cubes in their own part frames (px), 0.6 px inside: body, head and one leg. */
    static final float[] RECORD_BODY = {-3.4f, 0.6f, -1.4f, 3.4f, 11.4f, 1.4f};
    static final float[] RECORD_HEAD = {-3.4f, -7.4f, -3.4f, 3.4f, -0.6f, 3.4f};
    static final float[] RECORD_LEG = {-1.4f, 0.6f, -1.4f, 1.4f, 11.4f, 1.4f};

    /**
     * Occluder boxes of a player drawn from a stored pose record (a crowd LOD replay): the body,
     * head and leg cubes placed by the record's own part matrices, moved by (dx, dy, dz) as the
     * replay moves them. Exact for any pose, so legs count while walking. {@code slots} are the pose
     * slots of body, head, right leg and left leg (-1 if unknown); a part with a zero matrix (not
     * drawn) is left out. Returns the number of boxes written.
     */
    public static int fromRecord(float[] rec, int recAt, int[] slots, float dx, float dy, float dz, float erode,
                                 float[] out, int at) {
        int n = 0;
        for (int k = 0; k < 4; k++) {
            int slot = slots[k];
            if (slot < 0) continue;
            float[] b = k == 0 ? RECORD_BODY : k == 1 ? RECORD_HEAD : RECORD_LEG;
            if (recordBox(rec, recAt + slot * PlayerMesh.PER_PART * 4, b, dx, dy, dz, erode, out, at + n * 24)) n++;
        }
        return n;
    }

    private static boolean recordBox(float[] r, int m, float[] b, float dx, float dy, float dz, float erode, float[] out, int at) {
        // Rows of the 3x4 matrix: r[m..m+3], r[m+4..m+7], r[m+8..m+11]. Local units are blocks (px / 16).
        float ex = shrink(r, m, 0, erode), ey = shrink(r, m, 1, erode), ez = shrink(r, m, 2, erode);
        float x0 = b[0] + ex, x1 = b[3] - ex, y0 = b[1] + ey, y1 = b[4] - ey, z0 = b[2] + ez, z1 = b[5] - ez;
        if (!(x0 < x1 && y0 < y1 && z0 < z1)) return false; // also a hidden part: zero matrix gives NaN/inf
        for (int i = 0; i < 8; i++) {
            float x = ((i & 1) == 0 ? x0 : x1) * PX, y = ((i & 2) == 0 ? y0 : y1) * PX, z = ((i & 4) == 0 ? z0 : z1) * PX;
            out[at + i * 3] = r[m] * x + r[m + 1] * y + r[m + 2] * z + r[m + 3] + dx;
            out[at + i * 3 + 1] = r[m + 4] * x + r[m + 5] * y + r[m + 6] * z + r[m + 7] + dy;
            out[at + i * 3 + 2] = r[m + 8] * x + r[m + 9] * y + r[m + 10] * z + r[m + 11] + dz;
        }
        return true;
    }

    /** px to shrink along local axis j so the box shrinks by {@code erode} blocks; +inf for a zero (hidden) matrix. */
    private static float shrink(float[] r, int m, int j, float erode) {
        float c0 = r[m + j], c1 = r[m + 4 + j], c2 = r[m + 8 + j];
        float length = (float) Math.sqrt(c0 * c0 + c1 * c1 + c2 * c2);
        if (!(length > 1e-6f)) return Float.POSITIVE_INFINITY;
        return erode / length / PX;
    }

    /**
     * One local box (px units, part frame) through the part rotation Ry(yaw) * Rx(pitch) (given
     * as cos/sin pairs; {@code rotate} 0 skips it), then the root transform. Shrunk by e px a side.
     */
    private static boolean box(float[] box, float e, boolean rotate, float cy, float sy, float cp, float sp,
                               float rx, float ry, float rz, float cos, float sin, float[] out, int at) {
        float[] b = box;
        if (e > 0f) {
            b = new float[] {box[0] + e, box[1] + e, box[2] + e, box[3] - e, box[4] - e, box[5] - e};
            if (!(b[0] < b[3] && b[1] < b[4] && b[2] < b[5])) return false;
        }
        for (int i = 0; i < 8; i++) {
            float x = (i & 1) == 0 ? b[0] : b[3], y = (i & 2) == 0 ? b[1] : b[4], z = (i & 4) == 0 ? b[2] : b[5];
            if (rotate) {
                // Rx(pitch): y' = cp*y - sp*z, z' = sp*y + cp*z; then Ry(yaw): x' = cy*x + sy*z, z' = -sy*x + cy*z.
                float y1 = cp * y - sp * z, z1 = sp * y + cp * z;
                float x2 = cy * x + sy * z1, z2 = -sy * x + cy * z1;
                x = x2; y = y1; z = z2;
            }
            // Root: translate (0, -1.501, 0), scale 0.9375, flip x and y, rotate about Y.
            float mx = x * PX, my = y * PX + Y_OFFSET, mz = z * PX;
            float tx = -mx * PLAYER_SCALE, ty = -my * PLAYER_SCALE, tz = mz * PLAYER_SCALE;
            out[at + i * 3] = rx + cos * tx + sin * tz;
            out[at + i * 3 + 1] = ry + ty;
            out[at + i * 3 + 2] = rz - sin * tx + cos * tz;
        }
        return true;
    }

    /**
     * Occludee half-width and height range (blocks, around the feet) that contain everything a
     * standing scale-1 player draws: body, armour, a held cutout item swung overhead or out
     * sideways (shoulder 1.29 high and 0.29 out, arm 0.6, item up to 1 block), cape, shoulder
     * parrots, stuck arrows, fire.
     */
    public static final float OUTER_HALF_WIDTH = 2.0f, OUTER_MIN_Y = -0.3f, OUTER_MAX_Y = 3.1f;

    private CrowdBodyBoxes() {}
}
