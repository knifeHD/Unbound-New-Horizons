package me.moltea.newhorizon.client.fx;

import java.util.List;

import me.moltea.newhorizon.rocket.RocketPlume;

/**
 * 过场级三渲二软件光栅器（纯 Java，无 Minecraft 依赖）。
 *
 * <p>与离线烘焙脚本 {@code turntable/tt_lib.py::render_rocket} 同一套算法：
 * 逐立方体做透视投影 → 背面剔除 → 法线 8 档平面着色（丸子头环境光 0.68 / 漫反射 0.42）→
 * 逐像素最近邻采样贴图（alpha≤120 镂空）→ z-buffer → 剪影 4 邻域 1px 深色描边。
 * 输出 640×360 的 ABGR 像素数组（可直接写进 {@code NativeImage.setPixelRGBA}）。</p>
 */
public final class SoftRocketRenderer {

    public static final int W = 640;
    public static final int H = 360;
    public static final float FOV = 46.0F;

    private static final float NEAR = 0.08F;
    private static final float AMBIENT = 0.68F;
    private static final float DIFFUSE = 0.42F;
    private static final int LEVELS = 8;

    // 光照方向（世界系，与 tt_lib 默认值一致）
    private static final float LX = -0.42F, LY = 0.62F, LZ = 0.66F;
    private static final float LN = (float) Math.sqrt(LX * LX + LY * LY + LZ * LZ);
    private static final float LNX = LX / LN, LNY = LY / LN, LNZ = LZ / LN;

    // 描边色 (14,16,24) → ABGR
    private static final int OUTLINE_ABGR = 0xFF18100E;

    /** 装配好的整箭（若干段模型平移到整箭坐标 + 包围盒）。 */
    public static final class Assembly {
        public final List<SoftRocketModel.Prim> prims;
        public final double cx, cy, cz;
        public final double objH;
        public final double rad;

        /** 指定枢轴（旋转/看齐中心）与视口尺寸：用于「本机 + 近距飞行器」合并场景，枢轴保持本机中心。 */
        public Assembly(List<SoftRocketModel.Prim> prims, double cx, double cy, double cz,
                        double viewObjH, double viewRad) {
            this.prims = prims;
            this.cx = cx;
            this.cy = cy;
            this.cz = cz;
            this.objH = Math.max(1.0, viewObjH);
            this.rad = Math.max(1.0, viewRad);
        }

        public Assembly(List<SoftRocketModel.Prim> prims) {
            this.prims = prims;
            double minX = 1e18, minY = 1e18, minZ = 1e18, maxX = -1e18, maxY = -1e18, maxZ = -1e18;
            for (SoftRocketModel.Prim p : prims) {
                for (int i = 0; i < 8; i++) {
                    double x = p.corners[i * 3], y = p.corners[i * 3 + 1], z = p.corners[i * 3 + 2];
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                    if (y < minY) minY = y;
                    if (y > maxY) maxY = y;
                    if (z < minZ) minZ = z;
                    if (z > maxZ) maxZ = z;
                }
            }
            this.cx = (minX + maxX) * 0.5;
            this.cy = (minY + maxY) * 0.5;
            this.cz = (minZ + maxZ) * 0.5;
            this.objH = Math.max(1.0, maxY - minY);
            double r = 1.0;
            for (SoftRocketModel.Prim p : prims) {
                for (int i = 0; i < 8; i++) {
                    double dx = p.corners[i * 3] - cx, dz = p.corners[i * 3 + 2] - cz;
                    double rr = Math.sqrt(dx * dx + dz * dz);
                    if (rr > r) {
                        r = rr;
                    }
                }
            }
            this.rad = r;
        }
    }

    private final float[] lr = new float[W * H];
    private final float[] lg = new float[W * H];
    private final float[] lb = new float[W * H];
    private final float[] zbuf = new float[W * H];
    private final byte[] mask = new byte[W * H];
    /** 当前帧模型旋转矩阵（模型→相机环绕空间，行主序 3×3）；null = 模型直立不旋转。 */
    private double[] mRot;
    /** 当前帧尾焰光斑（模型像素坐标）与光斑贴图；null = 不画尾焰。 */
    private List<RocketPlume.Sprite> plumeSprites;
    private SoftRocketModel.Tex spriteTex;
    private double[] rotBuf = new double[24];
    private final int[] out = new int[W * H];
    /** 再入等离子鞘用：到箭体剪影的近似距离场（像素）。 */
    private final float[] dist = new float[W * H];
    private static final float[] BAYER4 = {
            0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5};

    // 相机（每帧 setup）
    private float camFx, camFy, camFz; // eye
    private float camRx, camRy, camRz;
    private float camUx, camUy, camUz;
    private float camFwx, camFwy, camFwz;
    private float focal, camCx, camCy;

    // 近裁剪多边形缓冲
    private final float[] pX = new float[10];
    private final float[] pY = new float[10];
    private final float[] pZ = new float[10];
    private final float[] pU = new float[10];
    private final float[] pV = new float[10];
    private final float[] qX = new float[10];
    private final float[] qY = new float[10];
    private final float[] qZ = new float[10];
    private final float[] qU = new float[10];
    private final float[] qV = new float[10];

    /** 输出缓冲（ABGR）。 */
    public int[] pixels() {
        return out;
    }

    /**
     * 渲染一帧。
     *
     * @param yawDeg   相机方位角（度，绕 Y 轴）
     * @param pitchDeg 相机仰角（度，正=从上往下看）
     * @param rollDeg  相机翻滚（度）
     * @param zoom     距离倍率（1=默认取景，<1 放大，>1 缩小）
     */
    public int[] render(Assembly asm, float yawDeg, float pitchDeg, float rollDeg, float zoom) {
        return render(asm, yawDeg, pitchDeg, rollDeg, zoom, 0.0F, 0.0F);
    }

    /**
     * 渲染一帧（带再入大气等离子鞘/热障动画）。
     *
     * @param plasma 再入等离子强度 0..1（{@code LunarFlight.reentryPlasma}）；≤0.01 时不叠加
     * @param timeSec 动画时间（秒，驱动 15Hz 硬边闪烁与尾迹流纹）
     */
    public int[] render(Assembly asm, float yawDeg, float pitchDeg, float rollDeg, float zoom,
                        float plasma, float timeSec) {
        return render(asm, yawDeg, pitchDeg, rollDeg, zoom, plasma, timeSec, null);
    }

    /**
     * 渲染一帧（火箭按真实飞行姿态旋转 + 相机环绕）。
     *
     * @param rot9 3×3 行主序旋转矩阵（模型坐标 → 相机环绕空间，右手系、正交）；null = 不旋转模型
     */
    public int[] render(Assembly asm, float yawDeg, float pitchDeg, float rollDeg, float zoom,
                        float plasma, float timeSec, double[] rot9) {
        return render(asm, yawDeg, pitchDeg, rollDeg, zoom, plasma, timeSec, rot9, null, null);
    }

    /** 渲染一帧（第三人称环绕相机 + 尾焰贴图光斑/粒子叠加）。 */
    public int[] render(Assembly asm, float yawDeg, float pitchDeg, float rollDeg, float zoom,
                        float plasma, float timeSec, double[] rot9,
                        List<RocketPlume.Sprite> sprites, SoftRocketModel.Tex spriteTex) {
        this.mRot = rot9;
        this.plumeSprites = sprites;
        this.spriteTex = spriteTex;
        java.util.Arrays.fill(mask, (byte) 0);
        java.util.Arrays.fill(zbuf, 1.0E9F);
        if (asm == null || asm.prims.isEmpty()) {
            java.util.Arrays.fill(out, 0);
            return out;
        }

        float yaw = (float) Math.toRadians(yawDeg);
        float el = (float) Math.toRadians(Math.max(-85.0F, Math.min(85.0F, pitchDeg)));
        float focal = 0.5F * H / (float) Math.tan(Math.toRadians(FOV) * 0.5);

        double cx = asm.cx, cy = asm.cy, cz = asm.cz;
        double objH = asm.objH, rad = asm.rad;
        // 模型随飞行姿态三维旋转后，取包围球直径做取景，任意朝向都能完整入画
        double boundD = Math.max(objH, 2.0 * rad);
        double dH = focal * boundD / (0.72 * H);
        double dW = focal * boundD / (0.58 * W);
        double dMin = Math.max(objH * 0.92 + 16.0, 1.8 * rad + 16.0);
        double dist = Math.max(1.03 * Math.max(dH, dW), dMin) * Math.max(0.2F, zoom);

        double ce = Math.cos(el), se = Math.sin(el);
        double ex = cx + dist * ce * Math.sin(yaw);
        double ey = cy + dist * se;
        double ez = cz + dist * ce * Math.cos(yaw);
        camFx = (float) ex;
        camFy = (float) ey;
        camFz = (float) ez;

        // f = normalize(center - eye)
        double fxv = cx - ex, fyv = cy - ey, fzv = cz - ez;
        double fl = Math.sqrt(fxv * fxv + fyv * fyv + fzv * fzv);
        fxv /= fl;
        fyv /= fl;
        fzv /= fl;
        // r = normalize(cross(f, up(0,1,0))) = (-f.z, 0, f.x)
        double rxv = -fzv, ryv = 0.0, rzv = fxv;
        double rl = Math.sqrt(rxv * rxv + rzv * rzv);
        if (rl < 1e-6) {
            rxv = 1.0;
            ryv = 0.0;
            rzv = 0.0;
        } else {
            rxv /= rl;
            rzv /= rl;
        }
        // u = cross(r, f)
        double uxv = ryv * fzv - rzv * fyv;
        double uyv = rzv * fxv - rxv * fzv;
        double uzv = rxv * fyv - ryv * fxv;
        if (Math.abs(rollDeg) > 1e-4F) {
            double a = Math.toRadians(rollDeg);
            double c = Math.cos(a), s = Math.sin(a);
            double r2x = rxv * c + uxv * s, r2y = ryv * c + uyv * s, r2z = rzv * c + uzv * s;
            double u2x = uxv * c - rxv * s, u2y = uyv * c - ryv * s, u2z = uzv * c - rzv * s;
            rxv = r2x;
            ryv = r2y;
            rzv = r2z;
            uxv = u2x;
            uyv = u2y;
            uzv = u2z;
        }
        camRx = (float) rxv;
        camRy = (float) ryv;
        camRz = (float) rzv;
        camUx = (float) uxv;
        camUy = (float) uyv;
        camUz = (float) uzv;
        camFwx = (float) fxv;
        camFwy = (float) fyv;
        camFwz = (float) fzv;
        this.focal = focal;
        camCx = W * 0.5F;
        camCy = H * 0.5F;

        rasterize(asm, plasma, timeSec);
        return out;
    }

    /**
     * 自由相机渲染一帧（虚空舱内第一人称用）：相机位置与三轴都在 B 空间给出，
     * 模型仍按 {@code rot9} 绕装配枢轴 (asm.cx, asm.cy, asm.cz) 旋转。
     *
     * @param eyeX/eyeY/eyeZ 相机位置（B 空间）
     * @param right3         相机右向量（B 空间）
     * @param up3            相机上向量（B 空间）
     * @param fwd3           相机前向量（B 空间）
     * @param fovDeg         垂直视场角（度；与场景背景同一 FOV，舱内与窗外星空对齐）
     */
    public int[] renderCamera(Assembly asm, double eyeX, double eyeY, double eyeZ,
                              double[] right3, double[] up3, double[] fwd3,
                              float fovDeg, float plasma, float timeSec, double[] rot9) {
        return renderCamera(asm, eyeX, eyeY, eyeZ, right3, up3, fwd3, fovDeg, plasma, timeSec, rot9, null, null);
    }

    /** 自由相机渲染一帧（舱内第一人称 + 可选尾焰光斑叠加）。 */
    public int[] renderCamera(Assembly asm, double eyeX, double eyeY, double eyeZ,
                              double[] right3, double[] up3, double[] fwd3,
                              float fovDeg, float plasma, float timeSec, double[] rot9,
                              List<RocketPlume.Sprite> sprites, SoftRocketModel.Tex spriteTex) {
        this.mRot = rot9;
        this.plumeSprites = sprites;
        this.spriteTex = spriteTex;
        java.util.Arrays.fill(mask, (byte) 0);
        java.util.Arrays.fill(zbuf, 1.0E9F);
        if (asm == null || asm.prims.isEmpty()) {
            java.util.Arrays.fill(out, 0);
            return out;
        }
        float f = Math.max(10.0F, Math.min(120.0F, fovDeg));
        this.focal = 0.5F * H / (float) Math.tan(Math.toRadians(f) * 0.5);
        camFx = (float) eyeX;
        camFy = (float) eyeY;
        camFz = (float) eyeZ;
        camRx = (float) right3[0];
        camRy = (float) right3[1];
        camRz = (float) right3[2];
        camUx = (float) up3[0];
        camUy = (float) up3[1];
        camUz = (float) up3[2];
        camFwx = (float) fwd3[0];
        camFwy = (float) fwd3[1];
        camFwz = (float) fwd3[2];
        camCx = W * 0.5F;
        camCy = H * 0.5F;
        rasterize(asm, plasma, timeSec);
        return out;
    }

    /** 模型光栅化 + 合成 + 可选的再入等离子鞘。调用前须已设置好相机字段（camFx…camFwz、focal、camCx/camCy）。 */
    private void rasterize(Assembly asm, float plasma, float timeSec) {
        double cx = asm.cx, cy = asm.cy, cz = asm.cz;
        for (SoftRocketModel.Prim prim : asm.prims) {
            double[] wc = prim.corners;
            if (mRot != null) {
                if (rotBuf.length < wc.length) {
                    rotBuf = new double[wc.length];
                }
                double m0 = mRot[0], m1 = mRot[1], m2 = mRot[2];
                double m3 = mRot[3], m4 = mRot[4], m5 = mRot[5];
                double m6 = mRot[6], m7 = mRot[7], m8 = mRot[8];
                for (int i = 0; i < wc.length; i += 3) {
                    double dx = wc[i] - cx, dy = wc[i + 1] - cy, dz = wc[i + 2] - cz;
                    rotBuf[i] = cx + m0 * dx + m1 * dy + m2 * dz;
                    rotBuf[i + 1] = cy + m3 * dx + m4 * dy + m5 * dz;
                    rotBuf[i + 2] = cz + m6 * dx + m7 * dy + m8 * dz;
                }
                wc = rotBuf;
            }
            SoftRocketModel.Tex tex = prim.tex;
            for (SoftRocketModel.Face face : prim.faces) {
                drawFace(wc, face, tex);
            }
        }
        compose();
        if (plumeSprites != null && !plumeSprites.isEmpty() && spriteTex != null) {
            drawSprites(asm);
        }
        if (plasma > 0.01F) {
            applyPlasma(Math.min(1.0F, plasma), timeSec);
        }
    }

    // ── 尾焰：贴图光斑 + 粒子（叠加发光 / 烟尘透明混合，深度测试复用模型 zbuf）────────────

    private void drawSprites(Assembly asm) {
        double px0 = asm.cx, py0 = asm.cy, pz0 = asm.cz;
        SoftRocketModel.Tex tex = spriteTex;
        for (RocketPlume.Sprite sp : plumeSprites) {
            double bx = sp.x, by = sp.y, bz = sp.z;
            if (mRot != null) {
                double dx = bx - px0, dy = by - py0, dz = bz - pz0;
                bx = px0 + mRot[0] * dx + mRot[1] * dy + mRot[2] * dz;
                by = py0 + mRot[3] * dx + mRot[4] * dy + mRot[5] * dz;
                bz = pz0 + mRot[6] * dx + mRot[7] * dy + mRot[8] * dz;
            }
            float vx = (float) bx - camFx, vy = (float) by - camFy, vz = (float) bz - camFz;
            float zc = vx * camFwx + vy * camFwy + vz * camFwz;
            float hw = sp.hw, hh = sp.hh;
            float maxR = Math.max(hw, hh);
            if (zc < -maxR * 1.5F) {
                continue; // 完全在相机后方
            }
            // 屏幕空间快速剔除（按中心投影 + 半径余量）
            if (zc > 0.2F) {
                float izc = 1.0F / zc;
                float sx = camCx + (vx * camRx + vy * camRy + vz * camRz) * focal * izc;
                float sy = camCy - (vx * camUx + vy * camUy + vz * camUz) * focal * izc;
                float rpx = maxR * focal * izc * 1.7F + 4.0F;
                if (sx + rpx < 0.0F || sx - rpx > W || sy + rpx < 0.0F || sy - rpx > H) {
                    continue;
                }
            }
            // 屏幕内旋转的相机朝向四边形：R' = R·cos + U·sin，U' = -R·sin + U·cos
            float cr = (float) Math.cos(sp.roll), sr = (float) Math.sin(sp.roll);
            float rX = camRx * cr + camUx * sr, rY = camRy * cr + camUy * sr, rZ = camRz * cr + camUz * sr;
            float uX = -camRx * sr + camUx * cr, uY = -camRy * sr + camUy * cr, uZ = -camRz * sr + camUz * cr;
            float[] us = {-1.0F, 1.0F, 1.0F, -1.0F};
            float[] vs = {-1.0F, -1.0F, 1.0F, 1.0F};
            float[] tU = {0.0F, 1.0F, 1.0F, 0.0F};
            float[] tV = {0.0F, 0.0F, 1.0F, 1.0F};
            float minZ = 1.0E9F, maxZ = -1.0E9F;
            for (int i = 0; i < 4; i++) {
                float wx = vx + rX * (hw * us[i]) + uX * (hh * vs[i]);
                float wy = vy + rY * (hw * us[i]) + uY * (hh * vs[i]);
                float wz = vz + rZ * (hw * us[i]) + uZ * (hh * vs[i]);
                pX[i] = wx * camRx + wy * camRy + wz * camRz;
                pY[i] = wx * camUx + wy * camUy + wz * camUz;
                pZ[i] = wx * camFwx + wy * camFwy + wz * camFwz;
                pU[i] = tU[i];
                pV[i] = tV[i];
                if (pZ[i] < minZ) minZ = pZ[i];
                if (pZ[i] > maxZ) maxZ = pZ[i];
            }
            if (maxZ < NEAR) {
                continue;
            }
            int n;
            float[] xs, ys, zs, uvs, vvs;
            if (minZ < NEAR) {
                n = clipNear(4);
                if (n < 3) {
                    continue;
                }
                xs = qX;
                ys = qY;
                zs = qZ;
                uvs = qU;
                vvs = qV;
            } else {
                n = 4;
                xs = pX;
                ys = pY;
                zs = pZ;
                uvs = pU;
                vvs = pV;
            }
            for (int i = 0; i < n; i++) {
                float z = zs[i];
                float iz = 1.0F / z;
                xs[i] = camCx + xs[i] * focal * iz;
                ys[i] = camCy - ys[i] * focal * iz;
                uvs[i] = uvs[i] * iz;
                vvs[i] = vvs[i] * iz;
                zs[i] = iz;
            }
            for (int i = 0; i < n - 2; i++) {
                rasterSpriteTri(xs[0], ys[0], zs[0], uvs[0], vvs[0],
                        xs[i + 1], ys[i + 1], zs[i + 1], uvs[i + 1], vvs[i + 1],
                        xs[i + 2], ys[i + 2], zs[i + 2], uvs[i + 2], vvs[i + 2],
                        sp.r, sp.g, sp.b, sp.a, sp.additive, tex);
            }
        }
    }

    private void rasterSpriteTri(float x0, float y0, float iz0, float u0, float v0,
                                 float x1, float y1, float iz1, float u1, float v1,
                                 float x2, float y2, float iz2, float u2, float v2,
                                 float tr, float tg, float tb, float ta, boolean additive,
                                 SoftRocketModel.Tex tex) {
        int minx = (int) Math.floor(Math.min(x0, Math.min(x1, x2)));
        int maxx = (int) Math.ceil(Math.max(x0, Math.max(x1, x2)));
        int miny = (int) Math.floor(Math.min(y0, Math.min(y1, y2)));
        int maxy = (int) Math.ceil(Math.max(y0, Math.max(y1, y2)));
        if (maxx < 0 || minx >= W || maxy < 0 || miny >= H) {
            return;
        }
        if (minx < 0) minx = 0;
        if (miny < 0) miny = 0;
        if (maxx >= W) maxx = W - 1;
        if (maxy >= H) maxy = H - 1;
        float denom = (y1 - y2) * (x0 - x2) + (x2 - x1) * (y0 - y2);
        if (Math.abs(denom) < 1e-9F) {
            return;
        }
        float invDen = 1.0F / denom;
        int tw = tex.w, th = tex.h;
        int[] argb = tex.argb;
        for (int py = miny; py <= maxy; py++) {
            float Y = py + 0.5F;
            int row = py * W;
            for (int px = minx; px <= maxx; px++) {
                float X = px + 0.5F;
                float w0 = ((y1 - y2) * (X - x2) + (x2 - x1) * (Y - y2)) * invDen;
                float w1 = ((y2 - y0) * (X - x2) + (x0 - x2) * (Y - y2)) * invDen;
                float w2 = 1.0F - w0 - w1;
                if (w0 < -1e-4F || w1 < -1e-4F || w2 < -1e-4F) {
                    continue;
                }
                float iz = w0 * iz0 + w1 * iz1 + w2 * iz2;
                if (iz <= 1e-6F) {
                    continue;
                }
                float z = 1.0F / iz;
                int idx = row + px;
                if (z >= zbuf[idx]) {
                    continue; // 被箭体遮住
                }
                float u = (w0 * u0 + w1 * u1 + w2 * u2) * z;
                float v = (w0 * v0 + w1 * v1 + w2 * v2) * z;
                float fu = u - (float) Math.floor(u);
                int tx = (int) Math.floor(fu * tw);
                if (tx < 0) tx = 0;
                if (tx >= tw) tx = tw - 1;
                float cv = Math.max(0.0F, Math.min(0.999999F, v));
                int ty = (int) (cv * th);
                if (ty < 0) ty = 0;
                if (ty >= th) ty = th - 1;
                int col = argb[ty * tw + tx];
                int a8 = (col >>> 24) & 255;
                if (a8 <= 2) {
                    continue;
                }
                float ca = a8 / 255.0F * ta;
                int o = out[idx];
                if (additive) {
                    int orr = o & 255, og = (o >> 8) & 255, ob = (o >> 16) & 255, oa = (o >>> 24) & 255;
                    int nr = Math.min(255, orr + (int) (tr * ca * 255.0F));
                    int ng = Math.min(255, og + (int) (tg * ca * 255.0F));
                    int nb = Math.min(255, ob + (int) (tb * ca * 255.0F));
                    int na = Math.min(255, Math.max(oa, (int) (ca * 235.0F)));
                    out[idx] = (na << 24) | (nb << 16) | (ng << 8) | nr;
                } else {
                    int orr = o & 255, og = (o >> 8) & 255, ob = (o >> 16) & 255, oa = (o >>> 24) & 255;
                    float oaF = oa / 255.0F;
                    float outA = ca + oaF * (1.0F - ca);
                    if (outA <= 1e-4F) {
                        continue;
                    }
                    float nr = ((orr / 255.0F) * oaF * (1.0F - ca) + tr * ca) / outA;
                    float ng = ((og / 255.0F) * oaF * (1.0F - ca) + tg * ca) / outA;
                    float nb = ((ob / 255.0F) * oaF * (1.0F - ca) + tb * ca) / outA;
                    int na = (int) (Math.min(1.0F, outA) * 255.0F);
                    out[idx] = (na << 24) | (((int) (Math.min(1.0F, nb) * 255.0F)) << 16)
                            | (((int) (Math.min(1.0F, ng) * 255.0F)) << 8)
                            | ((int) (Math.min(1.0F, nr) * 255.0F));
                }
            }
        }
    }

    // ── 再入大气热障 / 等离子鞘（赛璐璐 4 档硬边色块 + Bayer 抖动 + 尾迹流纹）─────────

    private static float hash2(int x, int y, int z) {
        int h = x * 374761393 + y * 668265263 + z * 1274126177;
        h = (h ^ (h >>> 13)) * 1274126177;
        return ((h ^ (h >>> 16)) & 0xFFFFFF) / (float) 0xFFFFFF;
    }

    private static float sstep(float a, float b, float x) {
        float t = Math.max(0.0F, Math.min(1.0F, (x - a) / (b - a)));
        return t * t * (3.0F - 2.0F * t);
    }

    /**
     * 在已合成的箭体画面（ABGR，透明背景）上叠加热障：
     * <ul>
     *   <li>距剪影的距离场 → 包住全箭的弓形激波鞘（白热→橙→品红→紫 4 档硬边 + Bayer 抖动）；</li>
     *   <li>箭尖（画面上方）鞘更厚，尾部（下方）被流纹拉长成摆动尾迹（15Hz 量化闪烁，像素块噪声）；</li>
     *   <li>箭体上半部前缘加热泛橙（保留深色剪影描边）。</li>
     * </ul>
     */
    private void applyPlasma(float k, float tsec) {
        int minX = W, maxX = -1, minY = H, maxY = -1;
        for (int y = 0; y < H; y++) {
            int row = y * W;
            for (int x = 0; x < W; x++) {
                if (mask[row + x] != 0) {
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                    if (y < minY) minY = y;
                    if (y > maxY) maxY = y;
                }
            }
        }
        if (maxX < minX) {
            return;
        }
        // 1) 距离场（两遍 chamfer：1 / 1.4142）
        final float INF = 1.0E6F;
        final float D2 = 1.41421356F;
        for (int i = 0; i < W * H; i++) {
            dist[i] = mask[i] != 0 ? 0.0F : INF;
        }
        for (int y = 0; y < H; y++) {
            int row = y * W;
            for (int x = 0; x < W; x++) {
                int i = row + x;
                float b = dist[i];
                if (b == 0.0F) {
                    continue;
                }
                if (x > 0) b = Math.min(b, dist[i - 1] + 1.0F);
                if (y > 0) {
                    b = Math.min(b, dist[i - W] + 1.0F);
                    if (x > 0) b = Math.min(b, dist[i - W - 1] + D2);
                    if (x < W - 1) b = Math.min(b, dist[i - W + 1] + D2);
                }
                dist[i] = b;
            }
        }
        for (int y = H - 1; y >= 0; y--) {
            int row = y * W;
            for (int x = W - 1; x >= 0; x--) {
                int i = row + x;
                float b = dist[i];
                if (b == 0.0F) {
                    continue;
                }
                if (x < W - 1) b = Math.min(b, dist[i + 1] + 1.0F);
                if (y < H - 1) {
                    b = Math.min(b, dist[i + W] + 1.0F);
                    if (x < W - 1) b = Math.min(b, dist[i + W + 1] + D2);
                    if (x > 0) b = Math.min(b, dist[i + W - 1] + D2);
                }
                dist[i] = b;
            }
        }
        float rh = Math.max(1.0F, maxY - minY + 1.0F);
        float scale = Math.max(0.55F, Math.min(1.8F, rh / 220.0F));
        float base = (7.0F * scale) * (0.62F + 0.55F * k);
        float maxTh = base * 3.05F * 1.24F + 2.0F;
        int pad = (int) Math.ceil(maxTh) + 2;
        int x0 = Math.max(0, minX - pad), x1 = Math.min(W - 1, maxX + pad);
        int y0 = Math.max(0, minY - pad), y1 = Math.min(H - 1, maxY + pad);
        int tq = (int) Math.floor(tsec * 15.0F);

        for (int y = y0; y <= y1; y++) {
            int row = y * W;
            float nyv = (y - minY) / rh; // 0 箭尖 … 1 箭尾
            int gy = y >> 1;
            for (int x = x0; x <= x1; x++) {
                int i = row + x;
                float d = dist[i];
                if (d <= 0.0F || d > maxTh) {
                    continue;
                }
                int gx = x >> 1;
                float h1 = hash2(gx, gy, tq);
                float h2 = hash2(gx + 37, gy + 11, tq + 5);
                float wake = 0.0F;
                if (nyv > 0.45F) {
                    float wcol = hash2(gx * 3 + 1, 17, 7);
                    float stream = 0.5F + 0.5F * (float) Math.sin(y * 0.26F - tsec * 17.0F + wcol * 13.0F);
                    wake = sstep(0.45F, 1.06F, nyv) * (0.35F + 0.65F * wcol) * (0.50F + 0.50F * stream);
                }
                float noseBoost = nyv < 0.30F ? 1.0F + 0.42F * (1.0F - nyv / 0.30F) : 1.0F;
                float th = base * (0.80F + 0.34F * h1) * (1.0F + 2.25F * wake) * noseBoost * (0.55F + 0.45F * k);
                if (d >= th) {
                    continue;
                }
                // 保留 1px 深色剪影描边（不涂掉箭体轮廓）
                if (out[i] != 0 && mask[i] == 0 && d < 2.0F) {
                    continue;
                }
                float rel = d / th;
                float bd = (BAYER4[((y & 3) << 2) | (x & 3)] / 16.0F - 0.5F) * 0.16F;
                int col;
                float a = 0.94F;
                if (rel < 0.34F + bd) {
                    col = 0xFFFFF6D2; // 白热芯
                } else if (rel < 0.66F + bd) {
                    col = 0xFFFF963C; // 橙
                } else if (rel < 0.86F + bd) {
                    col = 0xFFE0446E; // 品红
                } else {
                    if (h2 < 0.40F) {
                        continue; // 最外圈稀疏抖动边缘
                    }
                    col = 0xFF8E2C8C; // 紫
                    a = 0.80F;
                }
                int o = out[i];
                if (o == 0) {
                    out[i] = 0xFF000000 | ((col & 0xFF) << 16) | (col & 0xFF00) | ((col >> 16) & 0xFF);
                    continue;
                }
                int or = o & 0xFF, og = (o >> 8) & 0xFF, ob = (o >> 16) & 0xFF;
                int cr = (col >> 16) & 0xFF, cg = (col >> 8) & 0xFF, cb = col & 0xFF;
                int rr = (int) (or + (cr - or) * a);
                int gg = (int) (og + (cg - og) * a);
                int bb = (int) (ob + (cb - ob) * a);
                out[i] = (o & 0xFF000000) | (bb << 16) | (gg << 8) | rr;
            }
        }
        // 2) 箭体前缘受热泛橙（上段渐强，保留描边之外的箭体纹理）
        int heatEnd = minY + (int) (rh * 0.46F);
        for (int y = minY; y <= heatEnd && y <= maxY; y++) {
            int row = y * W;
            float f = 1.0F - (y - minY) / (rh * 0.46F);
            float flick = 0.85F + 0.15F * (float) Math.sin(tsec * 23.0F + y * 0.35F);
            float warm = 0.50F * k * f * f * flick;
            for (int x = minX; x <= maxX; x++) {
                int i = row + x;
                if (mask[i] == 0) {
                    continue;
                }
                int o = out[i];
                int r = o & 0xFF, g = (o >> 8) & 0xFF, b = (o >> 16) & 0xFF;
                r = (int) (r + (255 - r) * warm);
                g = (int) (g + (150 - g) * warm * 0.78F);
                b = (int) (b + (56 - b) * warm * 0.62F);
                out[i] = (o & 0xFF000000) | (b << 16) | (g << 8) | r;
            }
        }
    }

    private void drawFace(double[] wc, SoftRocketModel.Face f, SoftRocketModel.Tex tex) {
        // 背面剔除（面中心指向相机）
        int ia = f.a, ib = f.b, ic = f.c, id = f.d;
        float fcx = (float) ((wc[ia * 3] + wc[ib * 3] + wc[ic * 3] + wc[id * 3]) * 0.25);
        float fcy = (float) ((wc[ia * 3 + 1] + wc[ib * 3 + 1] + wc[ic * 3 + 1] + wc[id * 3 + 1]) * 0.25);
        float fcz = (float) ((wc[ia * 3 + 2] + wc[ib * 3 + 2] + wc[ic * 3 + 2] + wc[id * 3 + 2]) * 0.25);
        float nx = f.nx, ny = f.ny, nz = f.nz;
        if (mRot != null) {
            float tx = (float) (mRot[0] * nx + mRot[1] * ny + mRot[2] * nz);
            float ty = (float) (mRot[3] * nx + mRot[4] * ny + mRot[5] * nz);
            float tz = (float) (mRot[6] * nx + mRot[7] * ny + mRot[8] * nz);
            nx = tx;
            ny = ty;
            nz = tz;
        }
        if (nx * (camFx - fcx) + ny * (camFy - fcy) + nz * (camFz - fcz) <= 0.0F) {
            return;
        }
        // 法线分档光照
        float ndl = nx * LNX + ny * LNY + nz * LNZ;
        float sh = AMBIENT + DIFFUSE * Math.max(0.0F, ndl);
        sh = Math.min(1.0F, Math.round(sh * LEVELS) / (float) LEVELS);
        if (sh < 0.30F) {
            return;
        }
        // 相机空间 4 顶点
        int[] ids = {ia, ib, ic, id};
        float[] uu = {f.u0, f.u1, f.u1, f.u0};
        float[] vv = {f.v0, f.v0, f.v1, f.v1};
        float minZ = 1e9F, maxZ = -1e9F;
        for (int i = 0; i < 4; i++) {
            float vx = (float) wc[ids[i] * 3] - camFx;
            float vy = (float) wc[ids[i] * 3 + 1] - camFy;
            float vz = (float) wc[ids[i] * 3 + 2] - camFz;
            pX[i] = vx * camRx + vy * camRy + vz * camRz;
            pY[i] = vx * camUx + vy * camUy + vz * camUz;
            pZ[i] = vx * camFwx + vy * camFwy + vz * camFwz;
            pU[i] = uu[i];
            pV[i] = vv[i];
            if (pZ[i] < minZ) minZ = pZ[i];
            if (pZ[i] > maxZ) maxZ = pZ[i];
        }
        if (maxZ < NEAR) {
            return;
        }
        int n;
        float[] xs, ys, zs, us, vs;
        if (minZ < NEAR) {
            n = clipNear(4);
            if (n < 3) {
                return;
            }
            xs = qX;
            ys = qY;
            zs = qZ;
            us = qU;
            vs = qV;
        } else {
            n = 4;
            xs = pX;
            ys = pY;
            zs = pZ;
            us = pU;
            vs = pV;
        }
        // 投影 + 按 iz 预乘
        for (int i = 0; i < n; i++) {
            float z = zs[i];
            float iz = 1.0F / z;
            xs[i] = camCx + xs[i] * focal * iz;
            ys[i] = camCy - ys[i] * focal * iz;
            us[i] = us[i] * iz;
            vs[i] = vs[i] * iz;
            zs[i] = iz;
        }
        for (int i = 0; i < n - 2; i++) {
            rasterTri(xs[0], ys[0], zs[0], us[0], vs[0],
                    xs[i + 1], ys[i + 1], zs[i + 1], us[i + 1], vs[i + 1],
                    xs[i + 2], ys[i + 2], zs[i + 2], us[i + 2], vs[i + 2], tex, sh);
        }
    }

    private int clipNear(int n) {
        int outN = 0;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            float za = pZ[i], zb = pZ[j];
            boolean ina = za >= NEAR, inb = zb >= NEAR;
            if (ina) {
                qX[outN] = pX[i];
                qY[outN] = pY[i];
                qZ[outN] = za;
                qU[outN] = pU[i];
                qV[outN] = pV[i];
                outN++;
            }
            if (ina != inb) {
                float t = (NEAR - za) / (zb - za);
                qX[outN] = pX[i] + (pX[j] - pX[i]) * t;
                qY[outN] = pY[i] + (pY[j] - pY[i]) * t;
                qZ[outN] = NEAR;
                qU[outN] = pU[i] + (pU[j] - pU[i]) * t;
                qV[outN] = pV[i] + (pV[j] - pV[i]) * t;
                outN++;
            }
        }
        return outN;
    }

    private void rasterTri(float x0, float y0, float iz0, float u0, float v0,
                           float x1, float y1, float iz1, float u1, float v1,
                           float x2, float y2, float iz2, float u2, float v2,
                           SoftRocketModel.Tex tex, float sh) {
        int minx = (int) Math.floor(Math.min(x0, Math.min(x1, x2)));
        int maxx = (int) Math.ceil(Math.max(x0, Math.max(x1, x2)));
        int miny = (int) Math.floor(Math.min(y0, Math.min(y1, y2)));
        int maxy = (int) Math.ceil(Math.max(y0, Math.max(y1, y2)));
        if (maxx < 0 || minx >= W || maxy < 0 || miny >= H) {
            return;
        }
        if (minx < 0) minx = 0;
        if (miny < 0) miny = 0;
        if (maxx >= W) maxx = W - 1;
        if (maxy >= H) maxy = H - 1;
        if (maxx < minx || maxy < miny) {
            return;
        }
        float denom = (y1 - y2) * (x0 - x2) + (x2 - x1) * (y0 - y2);
        if (Math.abs(denom) < 1e-9F) {
            return;
        }
        float invDen = 1.0F / denom;
        int tw = tex.w, th = tex.h;
        int[] argb = tex.argb;
        for (int py = miny; py <= maxy; py++) {
            float Y = py + 0.5F;
            int row = py * W;
            for (int px = minx; px <= maxx; px++) {
                float X = px + 0.5F;
                float w0 = ((y1 - y2) * (X - x2) + (x2 - x1) * (Y - y2)) * invDen;
                float w1 = ((y2 - y0) * (X - x2) + (x0 - x2) * (Y - y2)) * invDen;
                float w2 = 1.0F - w0 - w1;
                if (w0 < -1e-4F || w1 < -1e-4F || w2 < -1e-4F) {
                    continue;
                }
                float iz = w0 * iz0 + w1 * iz1 + w2 * iz2;
                if (iz <= 1e-6F) {
                    continue;
                }
                float z = 1.0F / iz;
                int idx = row + px;
                if (z >= zbuf[idx]) {
                    continue;
                }
                float u = (w0 * u0 + w1 * u1 + w2 * u2) * z;
                float v = (w0 * v0 + w1 * v1 + w2 * v2) * z;
                float fu = u - (float) Math.floor(u);
                int tx = (int) Math.floor(fu * tw);
                if (tx < 0) tx = 0;
                if (tx >= tw) tx = tw - 1;
                float cv = Math.max(0.0F, Math.min(0.999999F, v));
                int ty = (int) (cv * th);
                if (ty < 0) ty = 0;
                if (ty >= th) ty = th - 1;
                int col = argb[ty * tw + tx];
                int a = (col >>> 24) & 255;
                if (a <= 120) {
                    continue;
                }
                zbuf[idx] = z;
                mask[idx] = 1;
                lr[idx] = ((col >> 16) & 255) * sh;
                lg[idx] = ((col >> 8) & 255) * sh;
                lb[idx] = (col & 255) * sh;
            }
        }
    }

    private void compose() {
        // 剪影：4 邻域膨胀 - mask = 1px 描边
        for (int y = 0; y < H; y++) {
            int row = y * W;
            for (int x = 0; x < W; x++) {
                int idx = row + x;
                if (mask[idx] != 0) {
                    int r = (int) lr[idx];
                    int g = (int) lg[idx];
                    int b = (int) lb[idx];
                    if (r < 0) r = 0;
                    else if (r > 255) r = 255;
                    if (g < 0) g = 0;
                    else if (g > 255) g = 255;
                    if (b < 0) b = 0;
                    else if (b > 255) b = 255;
                    out[idx] = 0xFF000000 | (b << 16) | (g << 8) | r;
                } else if ((x > 0 && mask[idx - 1] != 0) || (x < W - 1 && mask[idx + 1] != 0)
                        || (y > 0 && mask[idx - W] != 0) || (y < H - 1 && mask[idx + W] != 0)) {
                    out[idx] = OUTLINE_ABGR;
                } else {
                    out[idx] = 0;
                }
            }
        }
    }
}
