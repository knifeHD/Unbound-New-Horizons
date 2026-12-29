package me.moltea.newhorizon.client.fx;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.imageio.ImageIO;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * 过场级三渲二渲染器 · 模型数据（纯 Java，不依赖 Minecraft 类，便于独立校验）。
 *
 * <p>直接解析游戏内 GeckoLib / 基岩版 {@code .geo.json}（与 kubejs {@code assets/unbound/geo/rocket/}
 * 同一批模型）和对应 png 贴图，把每个 cube 展开成 8 个角点 + 6 个带 UV 的四边形面，
 * 语义与离线烘焙脚本 {@code turntable/tt_lib.py} 的 {@code load_model} 完全一致：</p>
 * <ul>
 *   <li>骨骼层级旋转（绕 pivot，根→叶依次相乘）与方块级旋转（x/z 取反，绕 pivot）；</li>
 *   <li>UV 两种写法：旧版盒式 {@code [u0,v0]}（按面拆矩形）、新版逐面 {@code {east/west/...}}；</li>
 *   <li>跳过名为 {@code flame} 的骨骼（尾焰由渲染层另行处理）；</li>
 *   <li>贴图按 png 原始像素读入 {@code 0xAARRGGBB} 数组，逐像素最近邻采样。</li>
 * </ul>
 */
public final class SoftRocketModel {

    private SoftRocketModel() {
    }

    /** 贴图像素（ARGB）。 */
    public static final class Tex {
        public final int w;
        public final int h;
        public final int[] argb;

        public Tex(int w, int h, int[] argb) {
            this.w = w;
            this.h = h;
            this.argb = argb;
        }
    }

    /** 立方体一个面：4 个角点索引（p00,p10,p11,p01）+ 世界法线 + 归一化 UV 矩形。 */
    public static final class Face {
        public final int a, b, c, d;
        public final float nx, ny, nz;
        public final float u0, v0, u1, v1;

        public Face(int a, int b, int c, int d, float nx, float ny, float nz,
                    float u0, float v0, float u1, float v1) {
            this.a = a;
            this.b = b;
            this.c = c;
            this.d = d;
            this.nx = nx;
            this.ny = ny;
            this.nz = nz;
            this.u0 = u0;
            this.v0 = v0;
            this.u1 = u1;
            this.v1 = v1;
        }
    }

    /** 一个立方体（8 角点 × 6 面）。 */
    public static final class Prim {
        public final double[] corners; // 8*3，索引 ix*4+iy*2+iz
        public final Face[] faces;
        public final Tex tex;
        /** 所属骨骼名（geo 原始名称，如 mount0_extra_tank；程序化合成几何为 null）。 */
        public final String bone;

        public Prim(double[] corners, Face[] faces, Tex tex) {
            this(corners, faces, tex, null);
        }

        public Prim(double[] corners, Face[] faces, Tex tex, String bone) {
            this.corners = corners;
            this.faces = faces;
            this.tex = tex;
            this.bone = bone;
        }
    }

    /**
     * 合成一个轴对齐立方体 Prim（返回舱伞衣等程序化附加几何用）：
     * 角点顺序/六面索引与 {@link #load} 完全一致（索引 ix*4+iy*2+iz），六面共用整张贴图。
     */
    public static Prim boxPrim(double x0, double y0, double z0, double x1, double y1, double z1, Tex tex) {
        double[] c = new double[24];
        for (int ix = 0; ix < 2; ix++) {
            for (int iy = 0; iy < 2; iy++) {
                for (int iz = 0; iz < 2; iz++) {
                    int i = ix * 4 + iy * 2 + iz;
                    c[i * 3] = ix == 0 ? x0 : x1;
                    c[i * 3 + 1] = iy == 0 ? y0 : y1;
                    c[i * 3 + 2] = iz == 0 ? z0 : z1;
                }
            }
        }
        Face[] f = new Face[]{
                new Face(6, 7, 5, 4, 1, 0, 0, 0, 0, 1, 1),
                new Face(3, 2, 0, 1, -1, 0, 0, 0, 0, 1, 1),
                new Face(2, 6, 4, 0, 0, 0, -1, 0, 0, 1, 1),
                new Face(7, 3, 1, 5, 0, 0, 1, 0, 0, 1, 1),
                new Face(3, 7, 6, 2, 0, 1, 0, 0, 0, 1, 1),
                new Face(1, 5, 4, 0, 0, -1, 0, 0, 0, 1, 1)
        };
        return new Prim(c, f, tex);
    }

    /** 一个模型（若干 prim）。 */
    public static final class Model {
        public final List<Prim> prims;
        public final double minX, minY, minZ, maxX, maxY, maxZ;

        public Model(List<Prim> prims, double minX, double minY, double minZ,
                     double maxX, double maxY, double maxZ) {
            this.prims = prims;
            this.minX = minX;
            this.minY = minY;
            this.minZ = minZ;
            this.maxX = maxX;
            this.maxY = maxY;
            this.maxZ = maxZ;
        }
    }

    // ── 面定义（与 tt_lib._face_param / _face_rect 对应）────────────────────

    /** 键：east→px, west→nx, north→nz, south→pz, up→py, down→ny。 */
    private static final String[][] FACE_KEYS = {
            {"px", "east"}, {"nx", "west"}, {"nz", "north"},
            {"pz", "south"}, {"py", "up"}, {"ny", "down"}
    };

    /** 返回 {base(3), du(3), dv(3), normal(3)}，全部相对 cube 最小角。 */
    private static double[][] faceParam(String gf, double sx, double sy, double sz) {
        switch (gf) {
            case "px":
                return new double[][]{{sx, sy, 0}, {0, 0, sz}, {0, -sy, 0}, {1, 0, 0}};
            case "nx":
                return new double[][]{{0, sy, sz}, {0, 0, -sz}, {0, -sy, 0}, {-1, 0, 0}};
            case "nz":
                return new double[][]{{0, sy, 0}, {sx, 0, 0}, {0, -sy, 0}, {0, 0, -1}};
            case "pz":
                return new double[][]{{sx, sy, sz}, {-sx, 0, 0}, {0, -sy, 0}, {0, 0, 1}};
            case "py":
                return new double[][]{{0, sy, sz}, {sx, 0, 0}, {0, 0, -sz}, {0, 1, 0}};
            case "ny":
            default:
                return new double[][]{{0, 0, sz}, {sx, 0, 0}, {0, 0, -sz}, {0, -1, 0}};
        }
    }

    /** 返回 {ru, rv, rw, rh}。 */
    private static double[] faceRect(String gf, double u0, double v0, double x, double y, double z) {
        switch (gf) {
            case "nx":
                return new double[]{u0, v0 + z, z, y};
            case "px":
                return new double[]{u0 + z + x, v0 + z, z, y};
            case "nz":
                return new double[]{u0 + z, v0 + z, x, y};
            case "pz":
                return new double[]{u0 + 2 * z + x, v0 + z, x, y};
            case "py":
                return new double[]{u0 + z, v0, x, z};
            case "ny":
            default:
                return new double[]{u0 + z + x, v0, x, z};
        }
    }

    // ── 4x4 矩阵工具（行主序）─────────────────────────────────────────────

    private static double[] identity() {
        return new double[]{1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
    }

    private static double[] mul(double[] a, double[] b) {
        double[] r = new double[16];
        for (int i = 0; i < 4; i++) {
            for (int j = 0; j < 4; j++) {
                double s = 0;
                for (int k = 0; k < 4; k++) {
                    s += a[i * 4 + k] * b[k * 4 + j];
                }
                r[i * 4 + j] = s;
            }
        }
        return r;
    }

    /** Rz(rz)·Ry(ry)·Rx(rx)，与 tt_lib.rot_matrix 相同。 */
    private static double[] rot3(double rxDeg, double ryDeg, double rzDeg) {
        double rx = Math.toRadians(rxDeg), ry = Math.toRadians(ryDeg), rz = Math.toRadians(rzDeg);
        double cx = Math.cos(rx), sx = Math.sin(rx);
        double cy = Math.cos(ry), sy = Math.sin(ry);
        double cz = Math.cos(rz), sz = Math.sin(rz);
        return new double[]{
                cy * cz, sx * sy * cz - cx * sz, cx * sy * cz + sx * sz,
                cy * sz, sx * sy * sz + cx * cz, cx * sy * sz - sx * cz,
                -sy, sx * cy, cx * cy
        };
    }

    private static double[] rot4About(double[] r3, double px, double py, double pz) {
        double[] m = identity();
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                m[i * 4 + j] = r3[i * 3 + j];
            }
        }
        // m = T(p) * R * T(-p)
        m[3] = px - (m[0] * px + m[1] * py + m[2] * pz);
        m[7] = py - (m[4] * px + m[5] * py + m[6] * pz);
        m[11] = pz - (m[8] * px + m[9] * py + m[10] * pz);
        return m;
    }

    private static double[] translation(double x, double y, double z) {
        return new double[]{1, 0, 0, x, 0, 1, 0, y, 0, 0, 1, z, 0, 0, 0, 1};
    }

    private static double[] arr(JsonObject o, String key, double dx, double dy, double dz) {
        if (!o.has(key)) {
            return new double[]{dx, dy, dz};
        }
        JsonArray a = o.getAsJsonArray(key);
        return new double[]{a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble()};
    }

    private static boolean nonzero(double[] r) {
        return Math.abs(r[0]) > 1e-6 || Math.abs(r[1]) > 1e-6 || Math.abs(r[2]) > 1e-6;
    }

    // ── 加载 ──────────────────────────────────────────────────────────────

    /** 解析 geo json + png 贴图。 */
    public static Model load(InputStream geoIn, InputStream texIn) throws IOException {
        BufferedImage bi = ImageIO.read(texIn);
        if (bi == null) {
            throw new IOException("无法解码贴图 png");
        }
        int tw = bi.getWidth(), th = bi.getHeight();
        int[] argb = new int[tw * th];
        bi.getRGB(0, 0, tw, th, argb, 0, tw);
        Tex tex = new Tex(tw, th, argb);

        JsonObject root;
        try (InputStreamReader rd = new InputStreamReader(geoIn, StandardCharsets.UTF_8)) {
            root = JsonParser.parseReader(rd).getAsJsonObject();
        }
        JsonObject geo = root.getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject();
        double texW = tw, texH = th;
        if (geo.has("description")) {
            JsonObject d = geo.getAsJsonObject("description");
            if (d.has("texture_width")) {
                texW = d.get("texture_width").getAsDouble();
            }
            if (d.has("texture_height")) {
                texH = d.get("texture_height").getAsDouble();
            }
        }
        JsonArray bones = geo.getAsJsonArray("bones");
        Map<String, JsonObject> byName = new HashMap<>();
        for (JsonElement e : bones) {
            JsonObject b = e.getAsJsonObject();
            byName.put(b.get("name").getAsString(), b);
        }

        List<Prim> prims = new ArrayList<>();
        double minX = 1e18, minY = 1e18, minZ = 1e18, maxX = -1e18, maxY = -1e18, maxZ = -1e18;

        for (JsonElement e : bones) {
            JsonObject b = e.getAsJsonObject();
            String bname = b.get("name").getAsString();
            if ("flame".equals(bname)) {
                continue;
            }
            if (!b.has("cubes")) {
                continue;
            }
            JsonArray cubes = b.getAsJsonArray("cubes");
            if (cubes.size() == 0) {
                continue;
            }

            // 骨骼层级：根 → 叶 逐级绕各自 pivot 旋转
            List<JsonObject> chain = new ArrayList<>();
            JsonObject cur = b;
            while (cur != null) {
                chain.add(0, cur);
                JsonObject parent = cur.has("parent") ? byName.get(cur.get("parent").getAsString()) : null;
                cur = parent;
            }
            double[] M = identity();
            for (JsonObject bb : chain) {
                if (bb.has("rotation")) {
                    double[] r = arr(bb, "rotation", 0, 0, 0);
                    if (nonzero(r)) {
                        double[] p = arr(bb, "pivot", 0, 0, 0);
                        M = mul(M, rot4About(rot3(r[0], r[1], r[2]), p[0], p[1], p[2]));
                    }
                }
            }

            for (JsonElement ce : cubes) {
                JsonObject c = ce.getAsJsonObject();
                double[] o = arr(c, "origin", 0, 0, 0);
                double[] sz = arr(c, "size", 0, 0, 0);
                double ox = o[0], oy = o[1], oz = o[2];
                double sx = sz[0], sy = sz[1], szz = sz[2];

                double[] Mc = M;
                if (c.has("rotation")) {
                    double[] r = arr(c, "rotation", 0, 0, 0);
                    if (nonzero(r)) {
                        // GeckoLib 方块级 rotation 实际语义：Rz(-rz)·Ry(ry)·Rx(-rx)
                        double[] p = arr(c, "pivot", 0, 0, 0);
                        Mc = mul(M, rot4About(rot3(-r[0], r[1], -r[2]), p[0], p[1], p[2]));
                    }
                }
                if (!c.has("uv")) {
                    continue;
                }
                JsonElement uvEl = c.get("uv");
                if (!uvEl.isJsonObject() && !uvEl.isJsonArray()) {
                    continue;
                }

                // 8 角点局部坐标（索引 ix*4+iy*2+iz）
                double[] local = new double[24];
                int q = 0;
                for (int ix = 0; ix < 2; ix++) {
                    for (int iy = 0; iy < 2; iy++) {
                        for (int iz = 0; iz < 2; iz++) {
                            local[q++] = ox + ix * sx;
                            local[q++] = oy + iy * sy;
                            local[q++] = oz + iz * szz;
                        }
                    }
                }
                double[] wc = new double[24];
                for (int i = 0; i < 8; i++) {
                    double x = local[i * 3], y = local[i * 3 + 1], z = local[i * 3 + 2];
                    wc[i * 3] = Mc[0] * x + Mc[1] * y + Mc[2] * z + Mc[3];
                    wc[i * 3 + 1] = Mc[4] * x + Mc[5] * y + Mc[6] * z + Mc[7];
                    wc[i * 3 + 2] = Mc[8] * x + Mc[9] * y + Mc[10] * z + Mc[11];
                    if (wc[i * 3] < minX) minX = wc[i * 3];
                    if (wc[i * 3] > maxX) maxX = wc[i * 3];
                    if (wc[i * 3 + 1] < minY) minY = wc[i * 3 + 1];
                    if (wc[i * 3 + 1] > maxY) maxY = wc[i * 3 + 1];
                    if (wc[i * 3 + 2] < minZ) minZ = wc[i * 3 + 2];
                    if (wc[i * 3 + 2] > maxZ) maxZ = wc[i * 3 + 2];
                }

                List<Face> faces = new ArrayList<>(6);
                double ux = Math.rint(sx), uy = Math.rint(sy), uz = Math.rint(szz);
                boolean perFace = uvEl.isJsonObject();
                JsonObject uvObj = perFace ? uvEl.getAsJsonObject() : null;
                double listU = 0, listV = 0;
                if (!perFace) {
                    JsonArray ua = uvEl.getAsJsonArray();
                    listU = ua.get(0).getAsDouble();
                    listV = ua.get(1).getAsDouble();
                }

                for (String[] fk : FACE_KEYS) {
                    String gf = fk[0];
                    float u0, v0, u1, v1;
                    if (perFace) {
                        JsonElement fe = uvObj.get(fk[1]);
                        if (fe == null || !fe.isJsonObject()) {
                            continue;
                        }
                        JsonObject fd = fe.getAsJsonObject();
                        double uu = 0, vv = 0, us = 0, vs = 0;
                        if (fd.has("uv")) {
                            JsonArray a = fd.getAsJsonArray("uv");
                            uu = a.get(0).getAsDouble();
                            vv = a.get(1).getAsDouble();
                        }
                        if (fd.has("uv_size")) {
                            JsonArray a = fd.getAsJsonArray("uv_size");
                            us = a.get(0).getAsDouble();
                            vs = a.get(1).getAsDouble();
                        }
                        u0 = (float) (uu / texW);
                        v0 = (float) (vv / texH);
                        u1 = (float) ((uu + us) / texW);
                        v1 = (float) ((vv + vs) / texH);
                    } else {
                        double[] rc = faceRect(gf, listU, listV, ux, uy, uz);
                        u0 = (float) (rc[0] / texW);
                        v0 = (float) (rc[1] / texH);
                        u1 = (float) ((rc[0] + rc[2]) / texW);
                        v1 = (float) ((rc[1] + rc[3]) / texH);
                    }
                    double[][] fp = faceParam(gf, sx, sy, szz);
                    double[] base = fp[0], du = fp[1], dv = fp[2], nrm = fp[3];
                    // 与 Python 相同的旋转后角点匹配（用几何位置反查 8 角点索引）
                    int i00 = idxOf(ox + base[0], oy + base[1], oz + base[2], ox, oy, oz, sx, sy, szz);
                    int i10 = idxOf(ox + base[0] + du[0], oy + base[1] + du[1], oz + base[2] + du[2], ox, oy, oz, sx, sy, szz);
                    int i11 = idxOf(ox + base[0] + du[0] + dv[0], oy + base[1] + du[1] + dv[1], oz + base[2] + du[2] + dv[2], ox, oy, oz, sx, sy, szz);
                    int i01 = idxOf(ox + base[0] + dv[0], oy + base[1] + dv[1], oz + base[2] + dv[2], ox, oy, oz, sx, sy, szz);
                    // 世界法线 = 旋转部分 × 局部法线
                    float nx = (float) (Mc[0] * nrm[0] + Mc[1] * nrm[1] + Mc[2] * nrm[2]);
                    float ny = (float) (Mc[4] * nrm[0] + Mc[5] * nrm[1] + Mc[6] * nrm[2]);
                    float nz = (float) (Mc[8] * nrm[0] + Mc[9] * nrm[1] + Mc[10] * nrm[2]);
                    faces.add(new Face(i00, i10, i11, i01, nx, ny, nz, u0, v0, u1, v1));
                }
                if (!faces.isEmpty()) {
                    prims.add(new Prim(wc, faces.toArray(new Face[0]), tex, bname));
                }
            }
        }
        return new Model(prims, minX, minY, minZ, maxX, maxY, maxZ);
    }

    private static int idxOf(double px, double py, double pz, double ox, double oy, double oz,
                             double sx, double sy, double sz) {
        int bx = px > ox + sx * 0.5 ? 1 : 0;
        int by = py > oy + sy * 0.5 ? 1 : 0;
        int bz = pz > oz + sz * 0.5 ? 1 : 0;
        return bx * 4 + by * 2 + bz;
    }
}
