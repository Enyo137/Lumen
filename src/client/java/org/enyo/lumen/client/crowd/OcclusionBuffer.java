package org.enyo.lumen.client.crowd;

import java.util.Arrays;

public final class OcclusionBuffer {

    static final float NEAR = 0.3f;

    private static final float EPS = 1e-3f;

    final int width, height;
    final float[] depth;
    private float fx, fy, fz, rx, ry, rz, ux, uy, uz;

    private float kx, ky;

    public OcclusionBuffer(int width, int height) {
        this.width = width;
        this.height = height;
        this.depth = new float[width * height];
        clear();
    }

    public void setView(float fx, float fy, float fz, float rx, float ry, float rz, float ux, float uy, float uz,
                        float tanHalfX, float tanHalfY) {
        this.fx = fx; this.fy = fy; this.fz = fz;
        this.rx = rx; this.ry = ry; this.rz = rz;
        this.ux = ux; this.uy = uy; this.uz = uz;
        this.kx = width * 0.5f / tanHalfX;
        this.ky = height * 0.5f / tanHalfY;
    }

    public void clear() { Arrays.fill(depth, Float.POSITIVE_INFINITY); }

    public float coverage() {
        int n = 0;
        for (float d : depth) if (d != Float.POSITIVE_INFINITY) n++;
        return n / (float) depth.length;
    }

    private float w(float x, float y, float z) { return x * fx + y * fy + z * fz; }
    private float px(float x, float y, float z, float w) { return width * 0.5f + (x * rx + y * ry + z * rz) / w * kx; }
    private float py(float x, float y, float z, float w) { return height * 0.5f - (x * ux + y * uy + z * uz) / w * ky; }

    static final class Scratch {
        final float[] sx = new float[8], sy = new float[8];
        final int[] hull = new int[16];
        final float[] ea = new float[8], eb = new float[8], ec = new float[8];
    }

    public void occluder(float[] c, int at, int rowFrom, int rowTo, Scratch s) {
        float wMax = 0f;
        float minX = Float.POSITIVE_INFINITY, maxX = Float.NEGATIVE_INFINITY, minY = Float.POSITIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < 8; i++) {
            float x = c[at + i * 3], y = c[at + i * 3 + 1], z = c[at + i * 3 + 2];
            float pw = w(x, y, z);
            if (!(pw >= NEAR)) return;
            float px = px(x, y, z, pw), py = py(x, y, z, pw);
            wMax = Math.max(wMax, pw);
            s.sx[i] = px; s.sy[i] = py;
            minX = Math.min(minX, px); maxX = Math.max(maxX, px);
            minY = Math.min(minY, py); maxY = Math.max(maxY, py);
        }
        int y0 = Math.max(rowFrom, (int) Math.ceil(minY)), y1 = Math.min(rowTo, (int) Math.floor(maxY));
        int xLo = Math.max(0, (int) Math.ceil(minX)), xHi = Math.min(width, (int) Math.floor(maxX));
        if (y0 >= y1 || xLo >= xHi) return;
        int edges = hull(s);
        if (edges < 3) return;
        for (int y = y0; y < y1; y++) {
            int lo = xLo, hi = xHi - 1;
            for (int e = 0; e < edges && lo <= hi; e++) {
                float a = s.ea[e], b = s.eb[e];

                float k = (a < 0 ? a : 0f) + b * (b < 0 ? y + 1 : y) + s.ec[e] - EPS;
                if (a > 0) {
                    float bound = -k / a;
                    if (bound > lo) lo = (int) Math.ceil(bound);
                } else if (a < 0) {
                    float bound = -k / a;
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

    private static int hull(Scratch s) {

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
        int n = k - 1;

        float area = 0;
        for (int i = 0; i < n; i++) {
            int p = h[i], q = h[i + 1];
            area += x[p] * y[q] - x[q] * y[p];
        }
        float sign = area >= 0 ? 1f : -1f;
        for (int i = 0; i < n; i++) {
            int p = h[i], q = h[i + 1];

            float a = -(y[q] - y[p]) * sign, b = (x[q] - x[p]) * sign;
            s.ea[i] = a; s.eb[i] = b; s.ec[i] = -(a * x[p] + b * y[p]);
        }
        return n;
    }

    private static float cross(float[] x, float[] y, int o, int a, int b) {
        return (x[a] - x[o]) * (y[b] - y[o]) - (y[a] - y[o]) * (x[b] - x[o]);
    }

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
