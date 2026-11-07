package org.enyo.lumen.client.crowd;

import java.util.Arrays;

/**
 * A small software depth buffer for crowd occlusion (masked-occlusion-culling style, CPU only).
 *
 * <p>Depth is <b>view distance along the camera's forward axis</b> (clip w), growing away from the
 * camera, with {@code +inf} meaning "nothing in front". It is not the GPU's depth (26.3's is
 * reversed, near = 1), so that convention can't bite here.
 *
 * <p>Both halves are conservative:
 * <ul>
 * <li>An occluder (a convex box that lies inside a solid, opaque body part) marks only pixels whose
 *     whole square lies inside its projected outline, and writes the box's <em>farthest</em> depth.
 *     So a marked pixel means: every ray through any point of that pixel hits a solid surface no
 *     farther than the stored depth.</li>
 * <li>An occludee (a box around everything a bot can draw) is hidden only if every pixel touched by
 *     its projected bounding rectangle, plus a padding, is marked nearer than the box's
 *     <em>nearest</em> point. A box that crosses the near plane or leaves the buffer is visible.</li>
 * </ul>
 * Rays through a pixel are monotonic in w, so the two together prove the occludee is behind
 * something solid along every ray that could show it. The buffer's field of view only needs to
 * contain the real one; anything outside the buffer counts as visible.
 */
public final class OcclusionBuffer {
    /** Boxes with a corner nearer than this (blocks, view depth) are never occluders and always visible. */
    static final float NEAR = 0.3f;
    /** Edge-function slack, in pixel units: pixels must be inside by at least this much. */
    private static final float EPS = 1e-3f;

    final int width, height;
    final float[] depth;
    private float fx, fy, fz, rx, ry, rz, ux, uy, uz;
    /** Pixels per unit of x/w and y/w. */
    private float kx, ky;

    public OcclusionBuffer(int width, int height) {
        this.width = width;
        this.height = height;
        this.depth = new float[width * height];
        clear();
    }

    /**
     * The view: unit forward, right and up vectors (orthonormal) and the tangents of the half
     * field of view horizontally and vertically.
     */
    public void setView(float fx, float fy, float fz, float rx, float ry, float rz, float ux, float uy, float uz,
                        float tanHalfX, float tanHalfY) {
        this.fx = fx; this.fy = fy; this.fz = fz;
        this.rx = rx; this.ry = ry; this.rz = rz;
        this.ux = ux; this.uy = uy; this.uz = uz;
        this.kx = width * 0.5f / tanHalfX;
        this.ky = height * 0.5f / tanHalfY;
    }

    public void clear() { Arrays.fill(depth, Float.POSITIVE_INFINITY); }

    /** Fraction of pixels with an occluder in them. */
    public float coverage() {
        int n = 0;
        for (float d : depth) if (d != Float.POSITIVE_INFINITY) n++;
        return n / (float) depth.length;
    }

    // Projection of a camera-relative point: w (view depth), then pixel x (grows right) and y (grows down).
    private float w(float x, float y, float z) { return x * fx + y * fy + z * fz; }
    private float px(float x, float y, float z, float w) { return width * 0.5f + (x * rx + y * ry + z * rz) / w * kx; }
    private float py(float x, float y, float z, float w) { return height * 0.5f - (x * ux + y * uy + z * uz) / w * ky; }

    /** Scratch per thread: hull points and edge equations. */
    static final class Scratch {
        final float[] sx = new float[8], sy = new float[8];
        final int[] hull = new int[16];
        final float[] ea = new float[8], eb = new float[8], ec = new float[8];
    }

    /**
     * Rasterizes one occluder into rows [rowFrom, rowTo). {@code c} holds 8 camera-relative corners
     * (x, y, z) of a convex box from {@code at}. Thread-safe for disjoint row ranges.
     */
    public void occluder(float[] c, int at, int rowFrom, int rowTo, Scratch s) {
        float wMax = 0f;
        float minX = Float.POSITIVE_INFINITY, maxX = Float.NEGATIVE_INFINITY, minY = Float.POSITIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < 8; i++) {
            float x = c[at + i * 3], y = c[at + i * 3 + 1], z = c[at + i * 3 + 2];
            float pw = w(x, y, z);
            if (!(pw >= NEAR)) return; // behind or at the near plane (or NaN): not an occluder
            float px = px(x, y, z, pw), py = py(x, y, z, pw);
            wMax = Math.max(wMax, pw);
            s.sx[i] = px; s.sy[i] = py;
            minX = Math.min(minX, px); maxX = Math.max(maxX, px);
            minY = Math.min(minY, py); maxY = Math.max(maxY, py);
        }
        int y0 = Math.max(rowFrom, (int) Math.ceil(minY)), y1 = Math.min(rowTo, (int) Math.floor(maxY)); // rows y with [y, y+1] inside
        int xLo = Math.max(0, (int) Math.ceil(minX)), xHi = Math.min(width, (int) Math.floor(maxX));
        if (y0 >= y1 || xLo >= xHi) return;
        int edges = hull(s);
        if (edges < 3) return;
        for (int y = y0; y < y1; y++) {
            int lo = xLo, hi = xHi - 1; // inclusive pixel range
            for (int e = 0; e < edges && lo <= hi; e++) {
                float a = s.ea[e], b = s.eb[e];
                // Minimum of a*X + b*Y + c over the pixel square [x, x+1] x [y, y+1].
                float k = (a < 0 ? a : 0f) + b * (b < 0 ? y + 1 : y) + s.ec[e] - EPS;
                if (a > 0) {
                    float bound = -k / a; // x >= bound
                    if (bound > lo) lo = (int) Math.ceil(bound);
                } else if (a < 0) {
                    float bound = -k / a; // x <= bound
                    if (bound < hi) hi = (int) Math.floor(bound);
                } else if (k < 0) {
                    lo = hi + 1;
                }
            }
            float[] d = depth;
            for (int x = lo, row = y * width; x <= hi; x++) {
                if (d[row + x] > wMax) d[row + x] = wMax;
            }
        }
    }

    /**
     * Convex hull of the 8 projected points (monotone chain), as edge equations a*x + b*y + c >= 0
     * inside. Returns the edge count.
     */
    private static int hull(Scratch s) {
        // Sort indices by x then y (insertion sort, 8 points).
        int[] idx = {0, 1, 2, 3, 4, 5, 6, 7};
        float[] x = s.sx, y = s.sy;
        for (int i = 1; i < 8; i++) {
            int v = idx[i], j = i - 1;
            while (j >= 0 && (x[idx[j]] > x[v] || x[idx[j]] == x[v] && y[idx[j]] > y[v])) { idx[j + 1] = idx[j]; j--; }
            idx[j + 1] = v;
        }
        int[] h = s.hull;
        int k = 0;
        for (int i = 0; i < 8; i++) {
            while (k >= 2 && cross(x, y, h[k - 2], h[k - 1], idx[i]) <= 0) k--;
            h[k++] = idx[i];
        }
        for (int i = 6, t = k + 1; i >= 0; i--) {
            while (k >= t && cross(x, y, h[k - 2], h[k - 1], idx[i]) <= 0) k--;
            h[k++] = idx[i];
        }
        int n = k - 1; // last point repeats the first
        // Counter-clockwise in a y-up sense; in pixel space (y down) the inside is on the side
        // where cross(edge, point) > 0, given the chain's orientation. Normalise via the signed area.
        float area = 0;
        for (int i = 0; i < n; i++) {
            int p = h[i], q = h[i + 1];
            area += x[p] * y[q] - x[q] * y[p];
        }
        float sign = area >= 0 ? 1f : -1f;
        for (int i = 0; i < n; i++) {
            int p = h[i], q = h[i + 1];
            // Inside: sign * cross(q - p, X - p) >= 0, i.e. a*X + b*Y + c >= 0.
            float a = -(y[q] - y[p]) * sign, b = (x[q] - x[p]) * sign;
            s.ea[i] = a; s.eb[i] = b; s.ec[i] = -(a * x[p] + b * y[p]);
        }
        return n;
    }

    private static float cross(float[] x, float[] y, int o, int a, int b) {
        return (x[a] - x[o]) * (y[b] - y[o]) - (y[a] - y[o]) * (x[b] - x[o]);
    }

    /**
     * True when the camera-relative axis-aligned box is behind occluders at every pixel its
     * projected bounding rectangle touches, grown by {@code pad} pixels on each side.
     */
    public boolean hidden(float x0, float y0, float z0, float x1, float y1, float z1, int pad) {
        float wMin = Float.POSITIVE_INFINITY;
        float minX = Float.POSITIVE_INFINITY, maxX = Float.NEGATIVE_INFINITY, minY = Float.POSITIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < 8; i++) {
            float x = (i & 1) == 0 ? x0 : x1, y = (i & 2) == 0 ? y0 : y1, z = (i & 4) == 0 ? z0 : z1;
            float pw = w(x, y, z);
            if (!(pw >= NEAR)) return false;
            float px = px(x, y, z, pw), py = py(x, y, z, pw);
            wMin = Math.min(wMin, pw);
            minX = Math.min(minX, px); maxX = Math.max(maxX, px);
            minY = Math.min(minY, py); maxY = Math.max(maxY, py);
        }
        int ax = (int) Math.floor(minX) - pad, bx = (int) Math.floor(maxX) + pad;
        int ay = (int) Math.floor(minY) - pad, by = (int) Math.floor(maxY) + pad;
        if (ax < 0 || ay < 0 || bx >= width || by >= height) return false;
        float[] d = depth;
        for (int y = ay; y <= by; y++) {
            for (int x = ax, row = y * width; x <= bx; x++) {
                if (!(d[row + x] < wMin)) return false;
            }
        }
        return true;
    }
}
