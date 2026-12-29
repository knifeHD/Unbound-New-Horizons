package me.moltea.newhorizon.client;

import it.unimi.dsi.fastutil.floats.FloatArrayList;

/**
 * 质子号发射台四角折臂的 3D 网格烘焙（5 档折角 × 每档一套）。
 *
 * <p>基准朝 north（角格 (-3,-3) 位）：局部角坐标 x/z ∈ [0,1]，连续核心轴在 (3,3)，
 * 折臂从角柱顶的铰点指向核心轴。其余三个角位由渲染端绕格心做 y 旋转 90/180/270 复用。
 *
 * <p>每档折角 φ = stage × 22.5°（0=闭合夹住芯级 / 90°=折下贴柱）。
 * 臂坐标系：d = 指向箭轴的水平对角单位向量；up = +y；
 * 臂轴 a = cosφ·d − sinφ·up，臂面法向 b = sinφ·d + cosφ·up；
 * 横向 t = (−d.z, 0, d.x)。
 *
 * <p>顶点格式与 {@link RotorMesh} 一致：x y z u v r g b nx ny nz（STRIDE = 11）。
 * 明暗烘进顶点色，渲染管线不带方向光。
 */
final class ProtonPadArmMesh {

    static final int STRIDE = 11;

    private static final float SQ = 0.70710678F;
    private static final float[] D = {SQ, 0.0F, SQ};
    private static final float[] T = {-SQ, 0.0F, SQ};
    private static final float[] UP = {0.0F, 1.0F, 0.0F};

    /** 角柱中心 T 与块心 P（局部坐标）。 */
    private static final float PX = 0.5F, PZ = 0.5F;
    /** 折臂长度（格）：铰点 → 抱爪中心。v42：1.58 → 爪尖距箭轴 1.80 格，正好贴在相邻两台助推器肩部外侧不穿模。 */
    private static final float ARM_L = 1.58F;
    /** 铰点高度。 */
    private static final float HINGE_Y = 2.62F;

    private static final float LX = 0.38F, LY = 0.80F, LZ = 0.46F;

    private static final float[][] C_STEEL = {{0.40F, 0.44F, 0.52F}, {0.78F, 0.82F, 0.88F}};
    private static final float[] C_DARK = {0.20F, 0.22F, 0.28F};
    private static final float[] C_ORANGE = {0.92F, 0.47F, 0.12F};
    private static final float[] C_PAD = {0.13F, 0.13F, 0.16F};
    private static final float[] C_HYD = {0.62F, 0.66F, 0.74F};

    private static final float[][] CACHE = new float[5][];

    private ProtonPadArmMesh() {
    }

    static float[] get(int stage) {
        int s = Math.max(0, Math.min(4, stage));
        if (CACHE[s] == null) {
            CACHE[s] = build(s);
        }
        return CACHE[s];
    }

    // ---------------- 构建一档 ----------------

    private static float[] build(int stage) {
        final Builder b = new Builder();
        final float phi = (float) Math.toRadians(stage * 22.5);
        final float cs = (float) Math.cos(phi), sn = (float) Math.sin(phi);
        // 臂轴 a / 法向 b
        final float[] a = {cs * D[0] - sn * UP[0], cs * D[1] - sn * UP[1], cs * D[2] - sn * UP[2]};
        final float[] n = {sn * D[0] + cs * UP[0], sn * D[1] + cs * UP[1], sn * D[2] + cs * UP[2]};

        // ---- 底座盘（压台板角格，0.92×0.10×0.92）----
        b.box(PX, 0.0F, PZ, 0.46F, 0.46F, 0.10F, dark(0.85F));

        // ---- 角柱：中心 T = P − d·0.10 ----
        final float tx = PX - D[0] * 0.10F, tz = PZ - D[2] * 0.10F;
        // 中柱（0.26 见方）
        b.box(tx, 0.10F, tz, 0.13F, 0.13F, 2.88F, C_STEEL[0]);
        // 四根外角柱 0.07 见方（±0.225）
        for (int i = 0; i < 4; i++) {
            float ox = (i < 2 ? -1 : 1) * 0.225F;
            float oz = ((i & 1) == 0 ? -1 : 1) * 0.225F;
            b.box(tx + ox, 0.10F, tz + oz, 0.038F, 0.038F, 2.78F, C_STEEL[1]);
        }
        // 横向箍（沿 t / 沿 d 各两组，y = 0.42 / 1.00 / 1.58 / 2.16 / 2.70）
        float[] ringY = {0.42F, 1.00F, 1.58F, 2.16F, 2.70F};
        for (float ry : ringY) {
            b.boxT(tx, ry, tz, 0.255F, 0.05F, 0.032F, C_STEEL[1]);
            b.boxD(tx, ry, tz, 0.255F, 0.05F, 0.032F, dark(0.95F));
        }

        // ---- 顶灯（2.88 → 3.06）：红闭 / 黄动 / 绿开 ----
        float[] lamp = stage == 0 ? new float[]{0.86F, 0.22F, 0.16F}
                : (stage == 4 ? new float[]{0.24F, 0.82F, 0.46F} : new float[]{0.95F, 0.68F, 0.18F});
        b.box(tx, 2.88F, tz, 0.11F, 0.11F, 0.18F, lamp);
        b.box(tx, 2.86F, tz, 0.15F, 0.15F, 0.03F, C_DARK);

        // ---- 铰座立柱 Q0 = P + d·0.16 ----
        final float qx = PX + D[0] * 0.16F, qz = PZ + D[2] * 0.16F;
        b.box(qx, 2.30F, qz, 0.075F, 0.075F, 0.58F, C_STEEL[0]);
        // 铰轴（沿 t 的一小段）
        b.boxAxes(qx, HINGE_Y, qz, T, UP, UP, 0.12F, 0.055F, 0.055F, C_DARK);

        final float[] H = {qx, HINGE_Y, qz};

        // ---- 折臂 ----
        // 根部加强套：s 0.06..0.44
        b.armBox(H, a, n, 0.06F, 0.44F, 0.165F, 0.195F, C_STEEL[0]);
        // 臂身：s 0.42..L−0.12
        b.armBox(H, a, n, 0.42F, ARM_L - 0.12F, 0.11F, 0.15F, C_STEEL[1]);
        // 橙色环带：s 0.50..0.64
        b.armBox(H, a, n, 0.50F, 0.64F, 0.13F, 0.17F, C_ORANGE);

        // 液压支撑杆：柱身 (T, y=1.42) → 臂上 s=1.02、法向 −0.17
        float[] s0 = {tx, 1.42F, tz};
        float[] s1 = new float[3];
        for (int k = 0; k < 3; k++) {
            s1[k] = H[k] + a[k] * 1.02F - n[k] * 0.17F;
        }
        b.bar(s0, s1, 0.045F, C_HYD);

        // ---- 抱爪座 + 双爪（橙）----
        b.armBox(H, a, n, ARM_L - 0.14F, ARM_L + 0.02F, 0.40F, 0.10F, C_STEEL[0]);
        for (int e = -1; e <= 1; e += 2) {
            float[] p0 = new float[3], p1 = new float[3];
            for (int k = 0; k < 3; k++) {
                p0[k] = H[k] + a[k] * ARM_L + T[k] * (e * 0.18F);
                p1[k] = H[k] + a[k] * (ARM_L - 0.14F) + T[k] * (e * 0.44F);
            }
            b.bar(p0, p1, 0.055F, C_ORANGE);
            // 爪尖压垫（黑）
            float[] p2 = new float[3];
            for (int k = 0; k < 3; k++) {
                p2[k] = p0[k] + (p1[k] - p0[k]) * 0.42F;
            }
            b.bar(p1, p2, 0.065F, C_PAD);
        }
        return b.out.toFloatArray();
    }

    private static float[] dark(float k) {
        return new float[]{C_STEEL[0][0] * k, C_STEEL[0][1] * k, C_STEEL[0][2] * k};
    }

    // ---------------- 构建器 ----------------

    private static final class Builder {
        final FloatArrayList out = new FloatArrayList(8192);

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

        /** 以 (cx,y,cz) 为中点、沿水平切向 t 的方杆。 */
        void boxT(float cx, float y, float cz, float halfLen, float halfH, float halfW, float[] col) {
            boxAxes(cx, y, cz, T, UP, cross(T, UP), halfLen, halfH, halfW, col);
        }

        /** 以 (cx,y,cz) 为中点、沿径向 d 的方杆。 */
        void boxD(float cx, float y, float cz, float halfLen, float halfH, float halfW, float[] col) {
            boxAxes(cx, y, cz, D, UP, cross(D, UP), halfLen, halfH, halfW, col);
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
            // 索引位：bit0 = x, bit1 = z, bit2 = y
            quad(c[0], c[1], c[3], c[2], col); // y=-
            quad(c[4], c[6], c[7], c[5], col); // y=+
            quad(c[0], c[4], c[5], c[1], col); // z=-
            quad(c[2], c[3], c[7], c[6], col); // z=+
            quad(c[0], c[2], c[6], c[4], col); // x=-
            quad(c[1], c[5], c[7], c[3], col); // x=+
        }

        /** 沿臂坐标系 (s 纵向, b 法向, t 横向) 的方块。 */
        void armBox(float[] H, float[] a, float[] n, float s0, float s1, float halfW, float halfH, float[] col) {
            float[][] c = new float[8][3];
            int idx = 0;
            for (int ih = 0; ih < 2; ih++) {
                for (int iw = 0; iw < 2; iw++) {
                    for (int is = 0; is < 2; is++) {
                        float s = is == 0 ? s0 : s1;
                        float h = ih == 0 ? -halfH : halfH;
                        float w = iw == 0 ? -halfW : halfW;
                        for (int k = 0; k < 3; k++) {
                            c[idx][k] = H[k] + a[k] * s + n[k] * h + T[k] * w;
                        }
                        idx++;
                    }
                }
            }
            // idx = is | iw<<1 | ih<<2
            quad(c[0], c[1], c[3], c[2], col);
            quad(c[4], c[6], c[7], c[5], col);
            quad(c[0], c[4], c[5], c[1], col);
            quad(c[2], c[3], c[7], c[6], col);
            quad(c[0], c[2], c[6], c[4], col);
            quad(c[1], c[5], c[7], c[3], col);
        }

        /** 任意两点之间的方杆（液压杆 / 抱爪）。 */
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
            float lit = 0.64F + 0.36F * Math.max(0.0F, n[0] * LX + n[1] * LY + n[2] * LZ);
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
            // 让法线朝外（相对四边形中心背离格心 0.5,0.5,0.5 方向，仅用于明暗）
            return n;
        }
    }
}
