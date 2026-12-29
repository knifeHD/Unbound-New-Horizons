package me.moltea.newhorizon.client;

import it.unimi.dsi.fastutil.floats.FloatArrayList;

/**
 * 质子号火箭支撑塔 3D 网格（v45：每格一段，不再由单方块画整塔）。
 *
 * <p>支撑塔由 {@code proton_support_tower} 方块 2 宽（x=-1,0）× 1 深（z=2）× 28 层堆叠而成；
 * 第 2 层（y=1）两格嵌入流体/电量输入口方块。每个方块实体只画自己所在 1×1×1 格的塔架段：
 * 4 角立柱 + 上下横梁 + 四面 X 斜撑（每 4 层一圈橙色箍带）。
 * flags：bit0 = 最底层加底座盘；bit1 = 最顶层加顶帽 + 红色航标灯；bit2 = 橙色箍带。
 *
 * <p>顶点格式与 {@link ProtonPadArmMesh} 一致：x y z u v r g b nx ny nz（STRIDE = 11），
 * 明暗烘进顶点色，贴图是浅灰钢纹（顶点色乘算后再现钢构色）。
 */
final class ProtonSupportTowerMesh {

    static final int STRIDE = 11;

    static final int BOTTOM = 1;
    static final int TOP = 2;
    static final int BELT = 4;

    private static final float CX = 0.5F, CZ = 0.5F;
    /** 四角立柱中心距格心半宽。 */
    private static final float P = 0.41F;
    /** 立柱半宽。 */
    private static final float PW = 0.055F;
    /** 斜撑半厚。 */
    private static final float BW = 0.03F;

    private static final float[] LX = {0.38F, 0.80F, 0.46F};

    private static final float[][] C_STEEL = {{0.40F, 0.44F, 0.52F}, {0.72F, 0.76F, 0.84F}};
    private static final float[] C_DARK = {0.20F, 0.22F, 0.28F};
    private static final float[] C_ORANGE = {0.92F, 0.47F, 0.12F};
    private static final float[] C_LAMP = {0.95F, 0.22F, 0.15F};

    private static final float[][] CACHE = new float[8][];

    private ProtonSupportTowerMesh() {
    }

    static float[] get(int flags) {
        int f = flags & 7;
        if (CACHE[f] == null) {
            CACHE[f] = build(f);
        }
        return CACHE[f];
    }

    private static float[] build(int flags) {
        final Builder b = new Builder();

        // ---- 底座盘（最底层压台板）----
        if ((flags & BOTTOM) != 0) {
            b.box(CX, 0.0F, CZ, 0.47F, 0.47F, 0.12F, C_DARK);
            b.box(CX, 0.12F, CZ, 0.44F, 0.44F, 0.05F, C_STEEL[0]);
        }

        // ---- 4 角立柱（整格高，上下相邻格自然接续成通高立柱）----
        for (int ix = -1; ix <= 1; ix += 2) {
            for (int iz = -1; iz <= 1; iz += 2) {
                b.box(CX + ix * P, 0.0F, CZ + iz * P, PW, PW, 1.0F, C_STEEL[0]);
            }
        }

        // ---- 上下横梁（沿 x / 沿 z 各两条，连接四角柱）----
        for (int iz = -1; iz <= 1; iz += 2) {
            float z = CZ + iz * P;
            b.box(CX, 0.04F, z, P, 0.045F, 0.055F, C_STEEL[1]);
            b.box(CX, 0.90F, z, P, 0.045F, 0.055F, C_STEEL[1]);
        }
        for (int ix = -1; ix <= 1; ix += 2) {
            float x = CX + ix * P;
            b.box(x, 0.04F, CZ, 0.055F, 0.045F, P, C_STEEL[1]);
            b.box(x, 0.90F, CZ, 0.055F, 0.045F, P, C_STEEL[1]);
        }

        // ---- 四面 X 斜撑 ----
        final float y0 = 0.08F, y1 = 0.92F;
        for (int iz = -1; iz <= 1; iz += 2) {
            float z = CZ + iz * (P - 0.01F);
            b.bar(new float[]{CX - P, y0, z}, new float[]{CX + P, y1, z}, BW, dark(0.82F));
            b.bar(new float[]{CX + P, y0, z}, new float[]{CX - P, y1, z}, BW, dark(0.82F));
        }
        for (int ix = -1; ix <= 1; ix += 2) {
            float x = CX + ix * (P - 0.01F);
            b.bar(new float[]{x, y0, CZ - P}, new float[]{x, y1, CZ + P}, BW, dark(0.82F));
            b.bar(new float[]{x, y0, CZ + P}, new float[]{x, y1, CZ - P}, BW, dark(0.82F));
        }

        // ---- 每 4 层一圈橙色箍带 ----
        if ((flags & BELT) != 0) {
            final float yb = 0.44F;
            for (int iz = -1; iz <= 1; iz += 2) {
                b.box(CX, yb, CZ + iz * P, P, 0.085F, 0.075F, C_ORANGE);
            }
            for (int ix = -1; ix <= 1; ix += 2) {
                b.box(CX + ix * P, yb, CZ, 0.075F, 0.085F, P, C_ORANGE);
            }
        }

        // ---- 顶帽 + 红色航标灯（最顶层）----
        if ((flags & TOP) != 0) {
            b.box(CX, 0.86F, CZ, 0.45F, 0.45F, 0.12F, C_DARK);
            b.box(CX, 0.98F, CZ, 0.10F, 0.10F, 0.10F, C_STEEL[0]);
            b.box(CX, 1.08F, CZ, 0.085F, 0.085F, 0.22F, C_LAMP);
        }

        return b.out.toFloatArray();
    }

    private static float[] dark(float k) {
        return new float[]{C_STEEL[0][0] * k, C_STEEL[0][1] * k, C_STEEL[0][2] * k};
    }

    // ---------------- 构建器 ----------------

    private static final class Builder {
        final FloatArrayList out = new FloatArrayList(4096);
        private final float[] UP = {0.0F, 1.0F, 0.0F};

        /** 轴对齐方块（中心 cx/cz、半宽 hx/hz，y0 起高 h）。 */
        void box(float cx, float y0, float cz, float hx, float hz, float h, float[] col) {
            float x0 = cx - hx, x1 = cx + hx, z0 = cz - hz, z1 = cz + hz, y1 = y0 + h;
            quad(new float[]{x0, y0, z0}, new float[]{x1, y0, z0}, new float[]{x1, y0, z1}, new float[]{x0, y0, z1}, col);
            quad(new float[]{x0, y1, z0}, new float[]{x0, y1, z1}, new float[]{x1, y1, z1}, new float[]{x1, y1, z0}, col);
            quad(new float[]{x0, y0, z0}, new float[]{x0, y1, z0}, new float[]{x1, y1, z0}, new float[]{x1, y0, z0}, col);
            quad(new float[]{x0, y0, z1}, new float[]{x1, y0, z1}, new float[]{x1, y1, z1}, new float[]{x0, y1, z1}, col);
            quad(new float[]{x0, y0, z0}, new float[]{x0, y0, z1}, new float[]{x0, y1, z1}, new float[]{x0, y1, z0}, col);
            quad(new float[]{x1, y0, z0}, new float[]{x1, y1, z0}, new float[]{x1, y1, z1}, new float[]{x1, y0, z1}, col);
        }

        /** 以中心点 + 三轴 + 半长构造定向方块。 */
        void boxAxes(float cx, float y, float cz, float[] ax, float[] ay, float[] az,
                     float hx, float hy, float hz, float[] col) {
            float[] base = {cx, y, cz};
            float[][] c = new float[8][3];
            int idx = 0;
            for (int iy = -1; iy <= 1; iy += 2) {
                for (int iz = -1; iz <= 1; iz += 2) {
                    for (int ix = -1; ix <= 1; ix += 2) {
                        for (int k = 0; k < 3; k++) {
                            c[idx][k] = base[k] + ax[k] * hx * ix + ay[k] * hy * iy + az[k] * hz * iz;
                        }
                        idx++;
                    }
                }
            }
            quad(c[0], c[1], c[3], c[2], col);
            quad(c[4], c[6], c[7], c[5], col);
            quad(c[0], c[4], c[5], c[1], col);
            quad(c[2], c[3], c[7], c[6], col);
            quad(c[0], c[2], c[6], c[4], col);
            quad(c[1], c[5], c[7], c[3], col);
        }

        /** 任意两点之间的方杆（斜撑）。 */
        void bar(float[] p0, float[] p1, float hw, float[] col) {
            float[] dir = {p1[0] - p0[0], p1[1] - p0[1], p1[2] - p0[2]};
            float len = (float) Math.sqrt(dir[0] * dir[0] + dir[1] * dir[1] + dir[2] * dir[2]);
            if (len < 1e-4F) {
                return;
            }
            for (int k = 0; k < 3; k++) {
                dir[k] /= len;
            }
            float[] u = cross(dir, UP);
            float ul = (float) Math.sqrt(u[0] * u[0] + u[1] * u[1] + u[2] * u[2]);
            if (ul < 1e-3F) {
                u = new float[]{1.0F, 0.0F, 0.0F};
            } else {
                for (int k = 0; k < 3; k++) {
                    u[k] /= ul;
                }
            }
            float[] v = cross(dir, u);
            float[] mid = {(p0[0] + p1[0]) * 0.5F, (p0[1] + p1[1]) * 0.5F, (p0[2] + p1[2]) * 0.5F};
            boxAxes(mid[0], mid[1], mid[2], dir, u, v, len * 0.5F, hw, hw, col);
        }

        /** 追加一个四边形（自动法线 + 兰伯特明暗乘进顶点色；UV 铺满 0..1）。 */
        void quad(float[] p0, float[] p1, float[] p2, float[] p3, float[] col) {
            float[] n = normal(p0, p1, p2);
            float lit = 0.64F + 0.36F * Math.max(0.0F, n[0] * LX[0] + n[1] * LX[1] + n[2] * LX[2]);
            float r = clamp01(col[0] * lit), g = clamp01(col[1] * lit), bl = clamp01(col[2] * lit);
            vertex(p0, 0.0F, 1.0F, r, g, bl, n);
            vertex(p1, 1.0F, 1.0F, r, g, bl, n);
            vertex(p2, 1.0F, 0.0F, r, g, bl, n);
            vertex(p3, 0.0F, 0.0F, r, g, bl, n);
        }

        private void vertex(float[] p, float u, float v, float r, float g, float b, float[] n) {
            out.add(p[0]);
            out.add(p[1]);
            out.add(p[2]);
            out.add(u);
            out.add(v);
            out.add(r);
            out.add(g);
            out.add(b);
            out.add(n[0]);
            out.add(n[1]);
            out.add(n[2]);
        }

        private static float clamp01(float v) {
            return v < 0.0F ? 0.0F : (v > 1.0F ? 1.0F : v);
        }

        private static float[] cross(float[] a, float[] b) {
            return new float[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
        }

        private static float[] normal(float[] p0, float[] p1, float[] p2) {
            float[] u = {p1[0] - p0[0], p1[1] - p0[1], p1[2] - p0[2]};
            float[] v = {p2[0] - p0[0], p2[1] - p0[1], p2[2] - p0[2]};
            float[] n = cross(u, v);
            float l = (float) Math.sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]);
            if (l < 1e-6F) {
                return new float[]{0.0F, 1.0F, 0.0F};
            }
            n[0] /= l;
            n[1] /= l;
            n[2] /= l;
            return n;
        }
    }
}
