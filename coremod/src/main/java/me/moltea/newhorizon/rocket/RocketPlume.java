package me.moltea.newhorizon.rocket;

import java.util.ArrayList;
import java.util.List;

/**
 * 火箭尾焰（纯数据/纯 Java，主世界实体与虚空软光栅共用同一套模型）。
 *
 * <p>2026-12-22 用户定稿：火箭模型不再自带任何尾焰几何（geo 里的 flame 骨骼立方体已全部清空），
 * 尾焰改成 <b>贴图 + 粒子</b> 渲染：沿喷口轴叠一串朝向相机的火焰光斑（贴图 plume_puff.png），
 * 再叠加随流场飘散的粒子/火星与大气内的马赫环。</p>
 *
 * <p><b>大气 → 真空连续扩张</b>：扩张度 {@link #expansion(double)} 由环境压力比连续映射
 * {@code e = 1 - sqrt(p)}（海平面 p=1 → e=0 收束线束；高空/真空 p→0 → e→1 完全扩散），
 * 羽流半径 {@code r(t) = r0·(1 + (0.32 + 2.9e)·t^(1.1-0.35e))}、长度
 * {@code L = L0·(0.5+0.5·throttle)·(1+0.85e)} 都是 e 的连续函数 —— 上升过程中尾焰是
 * 一路平滑「张开」，不是到某高度突然切换。</p>
 */
public final class RocketPlume {

    private RocketPlume() {
    }

    /** 一个喷口（模型像素坐标系：Y 从箭底向上；质子号箭体轴心 raw (8,-8)，登月 (0,0)）。 */
    public static final class Nozzle {
        public final double x, z, r;

        public Nozzle(double x, double z, double r) {
            this.x = x;
            this.z = z;
            this.r = r;
        }
    }

    /** 一个朝相机的尾焰光斑（模型像素坐标；渲染层负责旋转/透视投影与混合）。 */
    public static final class Sprite {
        public double x, y, z;
        public float hw, hh;
        public float r, g, b, a;
        public boolean additive;
        public float roll;

        public void set(double x, double y, double z, double halfW, double halfH,
                        float r, float g, float b, float a, boolean additive, float roll) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.hw = (float) halfW;
            this.hh = (float) halfH;
            this.r = r;
            this.g = g;
            this.b = b;
            this.a = a;
            this.additive = additive;
            this.roll = roll;
        }
    }

    private static double clamp(double v, double a, double b) {
        return v < a ? a : (v > b ? b : v);
    }

    private static double frac(double v) {
        return v - Math.floor(v);
    }

    /** 确定性哈希（同一秒内稳定、随种子变化），避免每帧分配 Random。 */
    private static double hash(int n) {
        int h = n * 374761393 + 668265263;
        h = (h ^ (h >>> 13)) * 1274126177;
        h = h ^ (h >>> 16);
        return (h & 0x7FFFFFFF) / (double) 0x7FFFFFFF;
    }

    /** 箭体轴心（模型 raw 坐标）：质子号模型 2026-12-24 对齐修正后以 (-8,-8) 为中轴，登月火箭居中在 (0,0)。 */
    public static double axisX(RocketKind kind) {
        return kind == RocketKind.PROTON ? -8.0 : 0.0;
    }

    public static double axisZ(RocketKind kind) {
        return kind == RocketKind.PROTON ? -8.0 : 0.0;
    }

    /** 当前在烧的发动机索引（0/1/2，取掩码里最低的推进级位）；没有返回 -1。 */
    public static int activeEngineIndex(int stageMask) {
        if ((stageMask & 1) != 0) {
            return 0;
        }
        if ((stageMask & 2) != 0) {
            return 1;
        }
        if ((stageMask & 4) != 0) {
            return 2;
        }
        return -1;
    }

    /** 推力级喷口布局（模型像素，相对箭体轴心）：登月 5/5/1 台，质子号 6 助推+4 芯 / 4 / 4 台。 */
    public static List<Nozzle> nozzles(RocketKind kind, int engineIndex) {
        List<Nozzle> list = new ArrayList<>();
        if (kind == RocketKind.PROTON) {
            if (engineIndex == 0) {
                // 2026-12-24 模型组对准发射台导流槽后的 6 个一级发动机中心（相对箭轴 (0,0)）：
                // 左右各 2 台在 (±24, ±8) 对准东西两组导流槽；前后单台在 (0, ±24) 对准南北两组导流槽中间
                list.add(new Nozzle(24.0, 8.0, 5.0));
                list.add(new Nozzle(24.0, -8.0, 5.0));
                list.add(new Nozzle(-24.0, 8.0, 5.0));
                list.add(new Nozzle(-24.0, -8.0, 5.0));
                list.add(new Nozzle(0.0, 24.0, 5.0));
                list.add(new Nozzle(0.0, -24.0, 5.0));
                for (int k = 0; k < 4; k++) {
                    double a = Math.toRadians(45.0 + 90.0 * k);
                    list.add(new Nozzle(Math.cos(a) * 5.4, Math.sin(a) * 5.4, 2.6));
                }
            } else if (engineIndex == 1) {
                // 2026-12-23 二级 5 台：四角 4 台 + 中间 1 台（对齐新 stage2 模型）
                list.add(new Nozzle(0.0, 0.0, 5.0));
                for (int k = 0; k < 4; k++) {
                    double a = Math.toRadians(45.0 + 90.0 * k);
                    list.add(new Nozzle(Math.cos(a) * 10.0, Math.sin(a) * 10.0, 3.8));
                }
            } else {
                // 2026-12-23 三级 1 台大引擎（对齐新 stage3 模型）
                list.add(new Nozzle(0.0, 0.0, 8.6));
            }
        } else {
            if (engineIndex == 0) {
                // 土星五号一级：中心 1 台 + 十字 4 台（半径 9.5px）
                list.add(new Nozzle(0.0, 0.0, 5.2));
                list.add(new Nozzle(9.5, 0.0, 3.5));
                list.add(new Nozzle(-9.5, 0.0, 3.5));
                list.add(new Nozzle(0.0, 9.5, 3.5));
                list.add(new Nozzle(0.0, -9.5, 3.5));
            } else if (engineIndex == 1) {
                // 二级 5 台 J-2
                list.add(new Nozzle(0.0, 0.0, 4.2));
                list.add(new Nozzle(4.8, 0.0, 2.3));
                list.add(new Nozzle(-4.8, 0.0, 2.3));
                list.add(new Nozzle(0.0, 4.8, 2.3));
                list.add(new Nozzle(0.0, -4.8, 2.3));
            } else {
                // 返回舱服务推进：单台
                list.add(new Nozzle(0.0, 0.0, 3.4));
            }
        }
        return list;
    }

    /** 海平面基准羽流长度（模型像素，节流 100% 时）。 */
    public static double baseLengthPx(RocketKind kind, int engineIndex) {
        if (kind == RocketKind.PROTON) {
            return engineIndex == 0 ? 104.0 : (engineIndex == 1 ? 62.0 : 58.0);
        }
        return engineIndex == 0 ? 90.0 : (engineIndex == 1 ? 70.0 : 38.0);
    }

    /**
     * 大气 → 真空的连续扩张度（0 = 海平面收束线束，1 = 真空完全扩散）。
     * p 为环境压力比（海平面 1、真空 0）：e = 1 − √p，例如 0 km→0、5 km→0.25、10 km→0.45、
     * 20 km→0.70、40 km→0.91、70 km 以上→1，全程平滑无跳变。
     */
    public static double expansion(double pressureRatio) {
        double e = 1.0 - Math.sqrt(clamp(pressureRatio, 0.0, 1.0));
        // 2026-12-24：大气内保持收束线束（11km 仅 e≈0.25），越高越平滑张开，真空 e=1 与虚空完全一致
        return Math.pow(e, 2.2);
    }

    /** 羽流长度（模型像素）。 */
    public static double plumeLength(RocketKind kind, int engineIndex, double expansion, double throttle) {
        double th = clamp(throttle, 0.05, 1.0);
        return baseLengthPx(kind, engineIndex) * (0.5 + 0.5 * th) * (1.0 + 0.85 * clamp(expansion, 0.0, 1.0));
    }

    /** 羽流半径随轴向位置 t∈[0,1] 的分布（收束线束 → 真空张开）。 */
    public static double radiusAt(double t, double r0, double expansion) {
        double e = clamp(expansion, 0.0, 1.0);
        double tt = Math.max(0.0, Math.min(1.0, t));
        double k = 0.32 + 2.9 * e;
        double pw = 1.1 - 0.35 * e;
        return r0 * (1.0 + k * Math.pow(tt, pw));
    }

    /** 火焰颜色梯度，返回 {r,g,b} 0..1；默认按煤油（RP-1）黄色尾焰。 */
    public static float[] colorAt(double t) {
        return colorAt(t, RocketFuel.KEROSENE);
    }

    /**
     * 火焰颜色梯度（按燃料种类，2026-12-26 用户定稿）：
     * <ul>
     *   <li><b>煤油（RP-1）</b>：黄焰 —— 喷口白黄 → 亮黄 → 橙黄 → 尾焰橙红；</li>
     *   <li><b>氢氧</b>：白焰 —— 白热 → 淡蓝白（原白色梯度保持不变）。</li>
     * </ul>
     */
    public static float[] colorAt(double t, int fuelType) {
        double tt = clamp(t, 0.0, 1.0);
        double[][] stops;
        if (RocketFuel.clampType(fuelType) == RocketFuel.HYDROLOX) {
            // 氢氧燃料：白色尾焰（白热 → 淡蓝白）
            stops = new double[][]{
                    {0.00, 1.00, 0.99, 0.96},
                    {0.15, 0.98, 0.99, 1.00},
                    {0.35, 0.92, 0.95, 1.00},
                    {0.60, 0.84, 0.90, 1.00},
                    {0.82, 0.76, 0.85, 1.00},
                    {1.00, 0.66, 0.78, 0.98}};
        } else {
            // 煤油（RP-1）：黄色尾焰（白黄芯 → 亮黄 → 橙黄 → 橙红尾）
            stops = new double[][]{
                    {0.00, 1.00, 0.98, 0.86},
                    {0.15, 1.00, 0.95, 0.62},
                    {0.35, 1.00, 0.86, 0.34},
                    {0.60, 1.00, 0.70, 0.18},
                    {0.82, 0.96, 0.50, 0.10},
                    {1.00, 0.72, 0.28, 0.06}};
        }
        for (int i = 0; i < stops.length - 1; i++) {
            double[] a = stops[i];
            double[] b = stops[i + 1];
            if (tt <= b[0]) {
                double u = (tt - a[0]) / (b[0] - a[0]);
                return new float[]{
                        (float) (a[1] + (b[1] - a[1]) * u),
                        (float) (a[2] + (b[2] - a[2]) * u),
                        (float) (a[3] + (b[3] - a[3]) * u)};
            }
        }
        double[] last = stops[stops.length - 1];
        return new float[]{(float) last[1], (float) last[2], (float) last[3]};
    }

    /** 喷口基准高度（模型像素，箭底向上）：剩余箭体最低端面。 */
    public static double bottomY(RocketKind kind, int stageMask) {
        return bottomY(kind, stageMask, false);
    }

    /** payloadOnly=true：质子号仅荷载段（proton_*_landed 80px 模型），喷口在模型底 y=0。 */
    public static double bottomY(RocketKind kind, int stageMask, boolean payloadOnly) {
        int mask = stageMask == 0 ? kind.allMask() : stageMask;
        int ei = activeEngineIndex(mask);
        if (payloadOnly && kind == RocketKind.PROTON) {
            return 0.6;
        }
        // 质子号三级（返回器）单台大引擎的喷钟从 stage3 模型底 y=-17px 伸出（offsetPx=288 → 实际出口在 271px）；
        // 二级/三级分离后若仍按 288.6 放尾焰会整个被引擎/箭体遮住 → 看起来“尾焰飞到一半没了”。
        if (kind == RocketKind.PROTON && ei == 2) {
            return 288.0 - 28.8 + 0.6; // 三级底部新大引擎（1.8x 一级材质，高 28.8px）
        }
        return kind.bottomPx(mask) + 0.6;
    }

    /**
     * 生成一帧尾焰光斑列表（模型像素坐标；调用方每帧复用同一个 List 以免 GC）。
     *
     * @param pressureRatio 环境压力比（0=真空，1=海平面）
     * @param throttle      节流阀 0..1
     * @param tsec          动画时间（秒）
     */
    public static void buildSprites(RocketKind kind, int stageMask, double pressureRatio, double throttle,
                                    double tsec, List<Sprite> out) {
        buildSprites(kind, stageMask, pressureRatio, throttle, tsec, out, false, RocketFuel.KEROSENE);
    }

    public static void buildSprites(RocketKind kind, int stageMask, double pressureRatio, double throttle,
                                    double tsec, List<Sprite> out, boolean payloadOnly) {
        buildSprites(kind, stageMask, pressureRatio, throttle, tsec, out, payloadOnly, RocketFuel.KEROSENE);
    }

    public static void buildSprites(RocketKind kind, int stageMask, double pressureRatio, double throttle,
                                    double tsec, List<Sprite> out, boolean payloadOnly, int fuelType) {
        buildSprites(kind, stageMask, pressureRatio, throttle, tsec, out, payloadOnly, false, fuelType);
    }

    /**
     * @param payloadOnly 质子号仅荷载段（proton_*_landed，raw 轴心 (8,-8)，底 y=0）
     * @param capsuleOnly 质子号仅返回舱（proton_*_return，同一套 raw 轴心 (8,-8)，底 y=0）
     */
    public static void buildSprites(RocketKind kind, int stageMask, double pressureRatio, double throttle,
                                    double tsec, List<Sprite> out, boolean payloadOnly, boolean capsuleOnly,
                                    int fuelType) {
        int fuel = RocketFuel.clampType(fuelType);
        out.clear();
        int ei = activeEngineIndex(stageMask);
        if (ei < 0 || throttle <= 0.015) {
            return;
        }
        int mask = stageMask == 0 ? kind.allMask() : stageMask;
        double e = expansion(pressureRatio);
        double th = clamp(throttle, 0.05, 1.0);
        // 登月返回舱（stage3）只有 RCS 姿态/修正推进：不是大尾焰，而是从舱体四角斜喷出来的小气束
        if (kind == RocketKind.LUNAR && ei == 2) {
            buildRcsSprites(e, th, tsec, out);
            return;
        }
        // 着陆器 / 返回舱整体模型（proton_*_landed / *_return）raw 轴心 (8,-8)、喷口底 y=0；
        // 不能沿用整箭的轴心 -8 / 三级底 259.8，否则尾焰整段飞到舱体上方 16 格。
        boolean moduleModel = kind == RocketKind.PROTON && (payloadOnly || capsuleOnly);
        double y0 = moduleModel ? 0.6 : bottomY(kind, mask, payloadOnly);
        double ax = moduleModel ? 8.0 : axisX(kind), az = axisZ(kind);
        List<Nozzle> noz = nozzles(kind, ei);
        double len = plumeLength(kind, ei, e, th);
        int perNozzle = noz.size() > 6 ? 12 : 16;
        double rScale = 0.82 + 0.18 * th;

        for (int ni = 0; ni < noz.size(); ni++) {
            Nozzle n = noz.get(ni);
            double seed = ni * 3.71 + 1.37;
            // ① 主羽流：沿轴叠贴图光斑（越靠近喷口越小越白，向外按 e 张开、偏橙、渐淡）
            for (int i = 0; i < perNozzle; i++) {
                double t = (i + 0.5) / perNozzle;
                double rr = radiusAt(t, n.r, e) * rScale;
                double s = t * len;
                double wobA = (0.18 + 1.05 * t) * (0.35 + 0.75 * e) * (0.5 + 0.5 * th);
                double wx = Math.sin(tsec * 29.0 + i * 1.9 + seed) * wobA;
                double wz = Math.cos(tsec * 23.0 + i * 2.3 + seed * 1.7) * wobA;
                double pulse = 1.0 + 0.07 * Math.sin(tsec * 41.0 + i * 2.7 + seed) * (0.4 + 0.6 * t);
                double half = rr * 1.62 * pulse;
                float[] col = colorAt(t, fuel);
                // 喷口附近白热更亮、尾部平滑渐淡（避免尾端硬切）
                double tailFade = 1.0 - Math.pow(t, 4.0) * 0.94;
                float a = (float) ((0.40 + 0.45 * (1.0 - t)) * (0.62 + 0.38 * th) * tailFade);
                float roll = (float) (0.9 * Math.sin(tsec * 17.0 + i * 1.3 + seed));
                out.add(newSprite(out, ax + n.x + wx, y0 - s, az + n.z + wz,
                        half, half, col[0], col[1], col[2], a, true, roll));
            }
            // ② 大气层内马赫环（激波钻石）：随扩张度增大逐渐淡出（e≥0.8 完全消失，无突变）
            // 颜色随燃料：煤油暖黄白 / 氢氧蓝白
            float machR = fuel == RocketFuel.HYDROLOX ? 0.72F : 1.00F;
            float machG = fuel == RocketFuel.HYDROLOX ? 0.86F : 0.88F;
            float machB = fuel == RocketFuel.HYDROLOX ? 1.00F : 0.55F;
            double dia = Math.max(0.0, 1.0 - e / 0.8);
            if (dia > 0.02) {
                for (int k = 0; k < 4; k++) {
                    double tk = 0.10 + 0.115 * k;
                    double s = tk * len;
                    double flick = 0.78 + 0.22 * Math.sin(tsec * 46.0 + k * 1.9 + seed);
                    double half = n.r * (0.50 - 0.075 * k) * (0.85 + 0.2 * flick) * rScale;
                    float a = (float) (0.82 * dia * flick * (0.55 + 0.45 * th));
                    out.add(newSprite(out, ax + n.x, y0 - s, az + n.z,
                            half, half, machR, machG, machB, a, true, 0.0F));
                }
            }
        }

        // ③ 粒子：火星/燃气团沿羽流飘散（真空里张得更开），大气低空混入暗色烟尘
        int pc = Math.min(48, 8 + 5 * noz.size());
        for (int j = 0; j < pc; j++) {
            double h1 = hash(j * 7 + 1), h2 = hash(j * 13 + 3), h3 = hash(j * 29 + 5),
                    h4 = hash(j * 37 + 9), h5 = hash(j * 53 + 11);
            Nozzle n = noz.get(j % noz.size());
            double life = 0.42 + 0.5 * h1;
            double phase = frac(tsec / life + h2 * 7.0);
            double t = Math.min(1.0, phase * (0.85 + 0.35 * h3));
            double rr = radiusAt(t, n.r, e);
            double ang = h4 * Math.PI * 2.0 + tsec * 0.6 * (h1 - 0.5);
            double rad = rr * (0.25 + 0.95 * h3) + phase * (0.4 + 3.4 * e) * (0.4 + 0.8 * h5);
            double s = t * len * (0.92 + 0.22 * h4);
            double x = ax + n.x + Math.cos(ang) * rad;
            double z = az + n.z + Math.sin(ang) * rad;
            double y = y0 - s;
            double size = (1.15 + 2.7 * t) * (0.7 + 0.6 * h2) * (0.75 + 0.5 * th);
            boolean smoke = (j % 4 == 0) && e < 0.65;
            if (smoke) {
                float a = (float) (0.30 * (1.0 - phase) * (1.0 - e / 0.65) * (0.6 + 0.4 * th));
                if (a > 0.015F) {
                    // 烟尘颜色随燃料：煤油燃烧 → 暗灰黑烟 / 氢氧 → 白烟
                    float sr = fuel == RocketFuel.HYDROLOX ? 0.90F : 0.30F;
                    float sg = fuel == RocketFuel.HYDROLOX ? 0.93F : 0.29F;
                    float sb = fuel == RocketFuel.HYDROLOX ? 0.97F : 0.28F;
                    out.add(newSprite(out, x, y, z, size * 1.7, size * 1.7,
                            sr, sg, sb, a * 0.65F, false, (float) (h5 * 3.0)));
                }
            } else {
                float[] col = colorAt(0.12 + 0.78 * t, fuel);
                float bright = 0.82F + 0.18F * (float) Math.sin(tsec * 55.0 + j * 2.1);
                float a = (float) (0.82 * (1.0 - phase) * (0.65 + 0.35 * th)) * bright;
                out.add(newSprite(out, x, y, z, size, size,
                        col[0], col[1], col[2], a, true, (float) (h3 * 3.0)));
            }
        }
    }

    /**
     * 登月返回舱 RCS 冷气/姿控小气束：从舱体四角斜向外下方喷出的短小气束（不是大尾焰）。
     * 四角喷口沿对角方向外喷，合力向下（与返回舱用 RCS 做减速/修正一致）；真空里气束略微张得更开、更长一点。
     */
    private static void buildRcsSprites(double e, double th, double tsec, List<Sprite> out) {
        double cy = 163.2;          // 舱体中段高度（登月 stage3 占 156..176px）
        double rad = 9.0;           // 舱体四角喷口半径
        double len = 15.0 * (0.65 + 0.35 * th) * (1.0 + 0.55 * e);
        for (int c = 0; c < 4; c++) {
            double a = Math.toRadians(45.0 + 90.0 * c);
            double ox = Math.cos(a), oz = Math.sin(a);
            // 喷口位置（四角）
            double px = ox * rad, pz = oz * rad;
            // 斜向外下方（约 40° 偏轴）的单位方向
            double dx = ox * 0.78, dy = -0.62, dz = oz * 0.78;
            double dl = Math.sqrt(dx * dx + dy * dy + dz * dz);
            dx /= dl; dy /= dl; dz /= dl;
            // 垂直方向基（给粒子一点横向散开）
            double ex = -oz, ez = ox;
            double seed = c * 2.13 + 0.7;
            int n = 7;
            for (int i = 0; i < n; i++) {
                double t = (i + 0.5) / n;
                double s = t * len;
                double wob = (0.15 + 0.5 * t) * (0.5 + 0.5 * e);
                double ox2 = Math.sin(tsec * 31.0 + i * 2.1 + seed) * wob;
                double oz2 = Math.cos(tsec * 27.0 + i * 1.7 + seed) * wob;
                double half = 1.15 + (1.9 + 1.7 * e) * Math.pow(t, 0.85);
                // 冷气：白 → 淡蓝 → 透明
                float cr = (float) (1.0 - 0.42 * t);
                float cg = (float) (1.0 - 0.24 * t);
                float cb = 1.0F;
                float al = (float) ((0.52 + 0.28 * (1.0 - t)) * (0.55 + 0.45 * th) * (1.0 - t * t * t * 0.85));
                double wx = px + dx * s + ex * ox2, wy = cy + dy * s, wz = pz + dz * s + ez * oz2;
                out.add(newSprite(out, wx, wy, wz, half, half, cr, cg, cb, al, true,
                        (float) (0.6 * Math.sin(tsec * 19.0 + i + seed))));
            }
            // 散逸的小气团/冰晶颗粒
            for (int j = 0; j < 3; j++) {
                double h1 = hash(c * 31 + j * 7 + 5), h2 = hash(c * 17 + j * 13 + 9);
                double life = 0.30 + 0.28 * h1;
                double phase = frac(tsec / life + h2 * 5.0);
                double s = phase * len * (1.0 + 0.5 * h1);
                double side = (h1 - 0.5) * (2.0 + 3.2 * e) * phase;
                double hx = px + dx * s + ex * side, hy = cy + dy * s, hz = pz + dz * s + ez * side;
                double sz = (0.5 + 1.3 * phase) * (0.7 + 0.5 * h2);
                float al = (float) (0.55 * (1.0 - phase) * (0.6 + 0.4 * th));
                out.add(newSprite(out, hx, hy, hz, sz, sz, 0.88F, 0.94F, 1.0F, al, true,
                        (float) (h2 * 3.0)));
            }
        }
    }

    private static Sprite newSprite(List<Sprite> out, double x, double y, double z, double hw, double hh,
                                    float r, float g, float b, float a, boolean additive, float roll) {
        Sprite s = new Sprite();
        s.set(x, y, z, hw, hh, r, g, b, a, additive, roll);
        return s;
    }
}
