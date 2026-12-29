package me.moltea.newhorizon.client.fx;

import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.imageio.ImageIO;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.rocket.RocketKind;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * 实时软光栅渲染器的资源装配层：
 * 从 kubejs 的 {@code unbound:geo/rocket/*.geo.json} 与 {@code unbound:textures/rocket/*.png}
 * （与 GeckoLib 实体渲染同一批模型，资源管理器直接可读）加载分段模型，并按火箭型号 / 变体 /
 * 当前分级位掩码组装成整箭（偏移与 {@link RocketKind.StageDef#offsetPx()} 完全一致）。
 *
 * <p>模型按 modelId 缓存；整箭按 (kind, variant, stageMask) 缓存 —— 分级抛离只在掩码变化时重新装配，
 * 渲染循环里零 IO。</p>
 */
public final class SoftRocketAssets {

    private SoftRocketAssets() {
    }

    private static final Map<String, SoftRocketModel.Model> MODELS = new HashMap<>();
    private static final Map<String, SoftRocketRenderer.Assembly> ASSEMBLIES = new HashMap<>();
    private static final Map<String, SoftRocketRenderer.Assembly> CHUTE_ASSEMBLIES = new HashMap<>();
    /** 质子号仅返回舱（proton_*_return，已剔除静态伞衣/伞绳）：键 v:fillQ。 */
    private static final Map<String, SoftRocketRenderer.Assembly> CAPSULE_ASSEMBLIES = new HashMap<>();
    /** 紧急逃逸驾驶舱（带逃逸塔组合 或 抛塔后的普通驾驶舱）：键 kind:v:state:fillQ。 */
    private static final Map<String, SoftRocketRenderer.Assembly> ESCAPE_CAPSULE_ASSEMBLIES = new HashMap<>();
    /** 质子号仅荷载段（proton_*_landed，已抛弃三级推进级）：键 v:solar0/1。 */
    private static final Map<String, SoftRocketRenderer.Assembly> PAYLOAD_ASSEMBLIES = new HashMap<>();
    private static final Map<String, Boolean> FAILED = new HashMap<>();

    /**
     * 虚空近距渲染的另一枚飞行器描述（相对本机的真实位置差，单位米；坐标轴：
     * dx=东向/惯性X、dzUp=天顶/惯性Z、dyNorth=北向/惯性Y）。模型竖直方向对应世界天顶。
     */
    public record NearbySpec(String kind, int variant, int mask, float chuteFill, int outfitCode,
                             double dxEastM, double dyNorthM, double dzUpM,
                             boolean docked, int partnerVariant, int partnerMask,
                             double[] rot9) {
    }
    /** 伞衣合成贴图：8×8 橙白竖条 + 深色下缘（与实体渲染器同配色）。 */
    private static final SoftRocketModel.Tex CHUTE_TEX = makeChuteTex();
    /** 着陆腿合成贴图（金属灰 + 深色脚垫边，三渲二体素风）。 */
    private static final SoftRocketModel.Tex LEG_TEX = makeLegTex();

    private static SoftRocketModel.Tex makeLegTex() {
        int[] px = new int[16];
        for (int y = 0; y < 4; y++) {
            for (int x = 0; x < 4; x++) {
                int rgb;
                if (y == 3) {
                    rgb = 0xFF3A3F48;
                } else if (x == 0) {
                    rgb = 0xFFC9CED6;
                } else if (x == 3) {
                    rgb = 0xFF7A828E;
                } else {
                    rgb = 0xFFA7AEB8;
                }
                px[y * 4 + x] = rgb;
            }
        }
        return new SoftRocketModel.Tex(4, 4, px);
    }

    private static SoftRocketModel.Tex makeChuteTex() {
        int[] px = new int[64];
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                int rgb;
                if (y >= 7) {
                    rgb = 0xFF5C5854; // 伞缘
                } else if (y == 0) {
                    rgb = 0xFFBE3A26; // 伞顶
                } else {
                    rgb = (x % 2 == 0) ? 0xFFF5F2E8 : 0xFFE06A30;
                }
                px[y * 8 + x] = rgb;
            }
        }
        return new SoftRocketModel.Tex(8, 8, px);
    }

    /** 资源重载 / 退出世界时可清理（当前不强制调用，模型只读不变）。 */
    public static synchronized void clear() {
        MODELS.clear();
        ASSEMBLIES.clear();
        CHUTE_ASSEMBLIES.clear();
        CAPSULE_ASSEMBLIES.clear();
        ESCAPE_CAPSULE_ASSEMBLIES.clear();
        FAILED.clear();
        plumePuffTex = null;
    }

    /** 尾焰光斑贴图（mod 自带 assets/new_horizoncore/textures/entity/plume_puff.png，32×32 白色径向 alpha）。 */
    private static SoftRocketModel.Tex plumePuffTex;

    public static synchronized SoftRocketModel.Tex plumeSpriteTex() {
        if (plumePuffTex != null) {
            return plumePuffTex;
        }
        try {
            ResourceManager rm = Minecraft.getInstance().getResourceManager();
            ResourceLocation rl = ResourceLocation.fromNamespaceAndPath(
                    NewHorizonCore.MODID, "textures/entity/plume_puff.png");
            Resource res = rm.getResource(rl).orElse(null);
            if (res == null) {
                NewHorizonCore.LOG.error("[SoftRocket] 尾焰贴图缺失：{}", rl);
                return null;
            }
            try (InputStream in = res.open()) {
                BufferedImage bi = ImageIO.read(in);
                if (bi == null) {
                    return null;
                }
                int w = bi.getWidth(), h = bi.getHeight();
                int[] argb = new int[w * h];
                bi.getRGB(0, 0, w, h, argb, 0, w);
                plumePuffTex = new SoftRocketModel.Tex(w, h, argb);
            }
            return plumePuffTex;
        } catch (Throwable t) {
            NewHorizonCore.LOG.error("[SoftRocket] 加载尾焰贴图失败", t);
            return null;
        }
    }

    private static SoftRocketModel.Model loadModel(String modelId) {
        SoftRocketModel.Model cached = MODELS.get(modelId);
        if (cached != null) {
            return cached;
        }
        if (Boolean.TRUE.equals(FAILED.get(modelId))) {
            return null;
        }
        try {
            ResourceManager rm = Minecraft.getInstance().getResourceManager();
            ResourceLocation geoRl = ResourceLocation.fromNamespaceAndPath("unbound", "geo/rocket/" + modelId + ".geo.json");
            ResourceLocation texRl = ResourceLocation.fromNamespaceAndPath("unbound", "textures/rocket/" + modelId + ".png");
            Resource geoRes = rm.getResource(geoRl).orElse(null);
            Resource texRes = rm.getResource(texRl).orElse(null);
            if (geoRes == null || texRes == null) {
                FAILED.put(modelId, Boolean.TRUE);
                NewHorizonCore.LOG.error("[SoftRocket] 模型资源缺失：{} / {}", geoRl, texRl);
                return null;
            }
            SoftRocketModel.Model m;
            try (InputStream gi = geoRes.open(); InputStream ti = texRes.open()) {
                m = SoftRocketModel.load(gi, ti);
            }
            MODELS.put(modelId, m);
            NewHorizonCore.LOG.info("[SoftRocket] 已加载模型 {}：{} 立方体", modelId, m.prims.size());
            return m;
        } catch (Throwable t) {
            FAILED.put(modelId, Boolean.TRUE);
            NewHorizonCore.LOG.error("[SoftRocket] 加载模型 {} 失败", modelId, t);
            return null;
        }
    }

    /**
     * 按虚空记录里的火箭型号字符串 / 变体 / 分级位掩码装配整箭。
     *
     * @return null 表示资源缺失（调用方回退到旧着色器火箭）
     */
    public static synchronized SoftRocketRenderer.Assembly assemble(String kindStr, int variant, int stageMask) {
        return assemble(kindStr, variant, stageMask, 0.0F, 0);
    }

    public static synchronized SoftRocketRenderer.Assembly assemble(String kindStr, int variant, int stageMask,
                                                                     float chuteFill) {
        return assemble(kindStr, variant, stageMask, chuteFill, 0);
    }

    /**
     * 装配整箭（带返回舱降落伞 + 已安装的模块模型）。{@code outfitCode} 决定挂载骨骼显示哪一套
     * （{@code mount{slot}_{module.id()} / _empty}）；{@code chuteFill > 0.03} 时附加体素化伞衣。
     */
    /** 质子号太阳能板展开形态装配：stage3 使用 *_stage3_solar（真模型太阳翼展开，不再用程序化附加板）。 */
    public static synchronized SoftRocketRenderer.Assembly assembleSolar(String kindStr, int variant, int stageMask,
                                                                          float chuteFill, int outfitCode) {
        RocketKind kind = "proton".equalsIgnoreCase(kindStr) ? RocketKind.PROTON : RocketKind.LUNAR;
        int v = (kind == RocketKind.PROTON && variant == 1) ? 1 : 0;
        int mask = stageMask == 0 ? kind.allMask() : stageMask;
        String key = kind.idName + ":" + v + ":" + mask + ":" + outfitCode + ":solar";
        SoftRocketRenderer.Assembly base = assembleBase(key, kind, v, mask, outfitCode, true);
        return base;
    }

    public static synchronized SoftRocketRenderer.Assembly assemble(String kindStr, int variant, int stageMask,
                                                                     float chuteFill, int outfitCode) {
        RocketKind kind = "proton".equalsIgnoreCase(kindStr) ? RocketKind.PROTON : RocketKind.LUNAR;
        int v = (kind == RocketKind.PROTON && variant == 1) ? 1 : 0;
        // 掩码可能因数据异常为空：兜底为满箭，至少能画出东西
        int mask = stageMask == 0 ? kind.allMask() : stageMask;
        float fill = Math.max(0.0F, Math.min(1.0F, chuteFill));
        int fillQ = Math.round(fill * 20.0F);
        float qFill = fillQ / 20.0F;
        String key = kind.idName + ":" + v + ":" + mask + ":" + outfitCode;
        SoftRocketRenderer.Assembly base = assembleBase(key, kind, v, mask, outfitCode);
        if (base == null || qFill <= 0.03F) {
            return base;
        }
        String ckey = key + ":" + fillQ;
        SoftRocketRenderer.Assembly cached = CHUTE_ASSEMBLIES.get(ckey);
        if (cached != null) {
            return cached;
        }
        List<SoftRocketModel.Prim> prims = new ArrayList<>(base.prims);
        double top = Double.NEGATIVE_INFINITY;
        for (SoftRocketModel.Prim p : base.prims) {
            for (int i = 0; i < 8; i++) {
                top = Math.max(top, p.corners[i * 3 + 1]);
            }
        }
        float grow = 0.35F + 0.65F * qFill;
        double w = 84.0 * grow, h = 44.0 * grow, gap = 10.0 + 14.0 * (1.0 - qFill);
        double y0 = top + gap;
        // 三层阶梯方盒近似伞衣半球（三渲二体素风）
        prims.add(SoftRocketModel.boxPrim(-w * 0.5, y0, -w * 0.34, w * 0.5, y0 + h * 0.34, w * 0.34, CHUTE_TEX));
        prims.add(SoftRocketModel.boxPrim(-w * 0.33, y0 + h * 0.34, -w * 0.23, w * 0.33, y0 + h * 0.68, w * 0.23, CHUTE_TEX));
        prims.add(SoftRocketModel.boxPrim(-w * 0.17, y0 + h * 0.68, -w * 0.12, w * 0.17, y0 + h, w * 0.12, CHUTE_TEX));
        SoftRocketRenderer.Assembly asm = new SoftRocketRenderer.Assembly(prims);
        CHUTE_ASSEMBLIES.put(ckey, asm);
        return asm;
    }

    /**
     * 2026-12-24 用户定稿：质子号返回地球到大气层附近抛弃着陆级 → 只画返回舱（proton_ship_mars_return /
     * proton_lander_venus_return 的 body + cabin 骨骼；静态 chute/cord 骨骼剔除，伞衣由 chuteFill 程序化附加）。
     */
    public static synchronized SoftRocketRenderer.Assembly assembleCapsule(int variant, float chuteFill) {
        int v = variant == 1 ? 1 : 0;
        float fill = Math.max(0.0F, Math.min(1.0F, chuteFill));
        int fillQ = Math.round(fill * 20.0F);
        float qFill = fillQ / 20.0F;
        String key = v + ":" + fillQ;
        SoftRocketRenderer.Assembly cached = CAPSULE_ASSEMBLIES.get(key);
        if (cached != null) {
            return cached;
        }
        SoftRocketModel.Model m = loadModel(v == 1 ? "proton_lander_venus_return" : "proton_ship_mars_return");
        if (m == null) {
            return null;
        }
        List<SoftRocketModel.Prim> prims = new ArrayList<>();
        for (SoftRocketModel.Prim p : m.prims) {
            String bone = p.bone;
            if (bone != null && (bone.contains("mount") || "chute".equals(bone) || bone.startsWith("cord_"))) {
                continue;
            }
            prims.add(p);
        }
        if (prims.isEmpty()) {
            return null;
        }
        if (qFill > 0.03F) {
            double top = Double.NEGATIVE_INFINITY;
            for (SoftRocketModel.Prim p : prims) {
                for (int i = 0; i < 8; i++) {
                    top = Math.max(top, p.corners[i * 3 + 1]);
                }
            }
            float grow = 0.35F + 0.65F * qFill;
            double w = 84.0 * grow, h = 44.0 * grow, gap = 10.0 + 14.0 * (1.0 - qFill);
            double y0 = top + gap;
            prims.add(SoftRocketModel.boxPrim(-w * 0.5, y0, -w * 0.34, w * 0.5, y0 + h * 0.34, w * 0.34, CHUTE_TEX));
            prims.add(SoftRocketModel.boxPrim(-w * 0.33, y0 + h * 0.34, -w * 0.23, w * 0.33, y0 + h * 0.68, w * 0.23, CHUTE_TEX));
            prims.add(SoftRocketModel.boxPrim(-w * 0.17, y0 + h * 0.68, -w * 0.12, w * 0.17, y0 + h, w * 0.12, CHUTE_TEX));
        }
        SoftRocketRenderer.Assembly asm = new SoftRocketRenderer.Assembly(prims);
        CAPSULE_ASSEMBLIES.put(key, asm);
        return asm;
    }

    /**
     * 2026-12-25 紧急逃逸驾驶舱（虚空表现层）：
     * state=1 → 带逃逸塔的驾驶舱组合模型（lunar_escape_capsule / proton_*_escape_capsule）；
     * state=2 → 逃逸塔抛离后的普通驾驶舱（登月=lunar_rocket；质子号=proton_*_return）。
     * 静态伞衣/伞绳骨骼一律剔除（虚空内不开伞；伞衣如需要由 chuteFill 程序化附加）。
     */
    public static synchronized SoftRocketRenderer.Assembly assembleEscapeCapsule(String kindStr, int variant,
                                                                                int escapeState, float chuteFill) {
        boolean proton = "proton".equalsIgnoreCase(kindStr);
        int v = variant == 1 ? 1 : 0;
        if (escapeState == 2 && proton) {
            return assembleCapsule(v, chuteFill);
        }
        float fill = Math.max(0.0F, Math.min(1.0F, chuteFill));
        int fillQ = Math.round(fill * 20.0F);
        float qFill = fillQ / 20.0F;
        String key = (proton ? "p" : "l") + ":" + v + ":" + escapeState + ":" + fillQ;
        SoftRocketRenderer.Assembly cached = ESCAPE_CAPSULE_ASSEMBLIES.get(key);
        if (cached != null) {
            return cached;
        }
        String modelId;
        if (escapeState == 1) {
            if (proton) {
                modelId = v == 1 ? "proton_venus_escape_capsule" : "proton_mars_escape_capsule";
            } else {
                modelId = "lunar_escape_capsule";
            }
        } else {
            modelId = "lunar_rocket";
        }
        SoftRocketModel.Model m = loadModel(modelId);
        if (m == null) {
            return null;
        }
        List<SoftRocketModel.Prim> prims = new ArrayList<>();
        for (SoftRocketModel.Prim p : m.prims) {
            String bone = p.bone;
            if (bone != null && (bone.contains("mount") || "chute".equals(bone) || bone.startsWith("cord_"))) {
                continue;
            }
            prims.add(p);
        }
        if (prims.isEmpty()) {
            return null;
        }
        if (qFill > 0.03F && !proton) {
            double top = Double.NEGATIVE_INFINITY;
            for (SoftRocketModel.Prim p : prims) {
                for (int i = 0; i < 8; i++) {
                    top = Math.max(top, p.corners[i * 3 + 1]);
                }
            }
            float grow = 0.35F + 0.65F * qFill;
            double w = 84.0 * grow, h = 44.0 * grow, gap = 10.0 + 14.0 * (1.0 - qFill);
            double y0 = top + gap;
            prims.add(SoftRocketModel.boxPrim(-w * 0.5, y0, -w * 0.34, w * 0.5, y0 + h * 0.34, w * 0.34, CHUTE_TEX));
            prims.add(SoftRocketModel.boxPrim(-w * 0.33, y0 + h * 0.34, -w * 0.23, w * 0.33, y0 + h * 0.68, w * 0.23, CHUTE_TEX));
            prims.add(SoftRocketModel.boxPrim(-w * 0.17, y0 + h * 0.68, -w * 0.12, w * 0.17, y0 + h, w * 0.12, CHUTE_TEX));
        }
        SoftRocketRenderer.Assembly asm = new SoftRocketRenderer.Assembly(prims);
        ESCAPE_CAPSULE_ASSEMBLIES.put(key, asm);
        return asm;
    }

    /**
     * 2026-12-24 用户定稿：质子号抛弃三级推进级后仅荷载段（着陆器）飞行/着陆 →
     * proton_ship_mars_landed / proton_lander_venus_landed（太阳翼展开用 *_landed_solar）。
     */
    public static synchronized SoftRocketRenderer.Assembly assemblePayloadOnly(int variant, boolean solar) {
        int v = variant == 1 ? 1 : 0;
        String key = v + ":" + (solar ? 1 : 0);
        SoftRocketRenderer.Assembly cached = PAYLOAD_ASSEMBLIES.get(key);
        if (cached != null) {
            return cached;
        }
        String base = v == 1 ? "proton_lander_venus_landed" : "proton_ship_mars_landed";
        SoftRocketModel.Model m = solar ? loadModel(base + "_solar") : null;
        if (m == null) {
            m = loadModel(base);
        }
        if (m == null) {
            return null;
        }
        List<SoftRocketModel.Prim> prims = new ArrayList<>();
        for (SoftRocketModel.Prim p : m.prims) {
            if (p.bone != null && p.bone.contains("mount")) {
                continue;
            }
            prims.add(p);
        }
        if (prims.isEmpty()) {
            return null;
        }
        SoftRocketRenderer.Assembly asm = new SoftRocketRenderer.Assembly(prims);
        PAYLOAD_ASSEMBLIES.put(key, asm);
        return asm;
    }

    /**
     * 组装「本机 + 对接搭档 + 附近其他玩家飞行器」的虚空场景模型。
     * 对接搭档倒扣在本机对接口上（绕对接口 Rx180°）；附近飞行器按真实相对位置（米→模型像素，按型号整箭
     * 模型高度/真实长度换算）平移进同一模型坐标；渲染器相机仍以本机为中心。
     */
    public static synchronized SoftRocketRenderer.Assembly assembleScene(String kindStr, int variant, int stageMask,
                                                                        float chuteFill, int outfitCode,
                                                                        boolean ownDocked,
                                                                        int ownPartnerVariant, int ownPartnerMask,
                                                                        List<NearbySpec> nearby) {
        return assembleScene(kindStr, variant, stageMask, chuteFill, outfitCode, ownDocked,
                ownPartnerVariant, ownPartnerMask, nearby, false);
    }

    /**
     * 组装虚空场景模型（完整版）。
     *
     * @param firstPerson 舱内第一人称：本机只保留载人舱内壁骨骼（cabin / cabin_shell），
     *                    其余（箭体外壳、伞衣、挂载模块）剔除；对接搭档与近距飞行器照常保留。
     *                    返回的 Assembly 枢轴/取景尺寸始终用本机整箭数据（不随近距飞行器漂移）。
     */
    public static synchronized SoftRocketRenderer.Assembly assembleScene(String kindStr, int variant, int stageMask,
                                                                        float chuteFill, int outfitCode,
                                                                        boolean ownDocked,
                                                                        int ownPartnerVariant, int ownPartnerMask,
                                                                        List<NearbySpec> nearby, boolean firstPerson) {
        return assembleScene(kindStr, variant, stageMask, chuteFill, outfitCode, ownDocked,
                ownPartnerVariant, ownPartnerMask, nearby, firstPerson, false);
    }

    public static synchronized SoftRocketRenderer.Assembly assembleScene(String kindStr, int variant, int stageMask,
                                                                        float chuteFill, int outfitCode,
                                                                        boolean ownDocked,
                                                                        int ownPartnerVariant, int ownPartnerMask,
                                                                        List<NearbySpec> nearby, boolean firstPerson,
                                                                        boolean gearDeployed) {
        return assembleScene(kindStr, variant, stageMask, chuteFill, outfitCode, ownDocked,
                ownPartnerVariant, ownPartnerMask, nearby, firstPerson, gearDeployed, false);
    }

    public static synchronized SoftRocketRenderer.Assembly assembleScene(String kindStr, int variant, int stageMask,
                                                                        float chuteFill, int outfitCode,
                                                                        boolean ownDocked,
                                                                        int ownPartnerVariant, int ownPartnerMask,
                                                                        List<NearbySpec> nearby, boolean firstPerson,
                                                                        boolean gearDeployed, boolean solarOpen) {
        return assembleScene(kindStr, variant, stageMask, chuteFill, outfitCode, ownDocked,
                ownPartnerVariant, ownPartnerMask, nearby, firstPerson, gearDeployed, solarOpen, false, false);
    }

    public static synchronized SoftRocketRenderer.Assembly assembleScene(String kindStr, int variant, int stageMask,
                                                                        float chuteFill, int outfitCode,
                                                                        boolean ownDocked,
                                                                        int ownPartnerVariant, int ownPartnerMask,
                                                                        List<NearbySpec> nearby, boolean firstPerson,
                                                                        boolean gearDeployed, boolean solarOpen,
                                                                        boolean capsuleOnly) {
        return assembleScene(kindStr, variant, stageMask, chuteFill, outfitCode, ownDocked,
                ownPartnerVariant, ownPartnerMask, nearby, firstPerson, gearDeployed, solarOpen, capsuleOnly, false);
    }

    public static synchronized SoftRocketRenderer.Assembly assembleScene(String kindStr, int variant, int stageMask,
                                                                        float chuteFill, int outfitCode,
                                                                        boolean ownDocked,
                                                                        int ownPartnerVariant, int ownPartnerMask,
                                                                        List<NearbySpec> nearby, boolean firstPerson,
                                                                        boolean gearDeployed, boolean solarOpen,
                                                                        boolean capsuleOnly, boolean payloadOnly) {
        return assembleScene(kindStr, variant, stageMask, chuteFill, outfitCode, ownDocked,
                ownPartnerVariant, ownPartnerMask, nearby, firstPerson, gearDeployed, solarOpen,
                capsuleOnly, payloadOnly, 0);
    }

    public static synchronized SoftRocketRenderer.Assembly assembleScene(String kindStr, int variant, int stageMask,
                                                                        float chuteFill, int outfitCode,
                                                                        boolean ownDocked,
                                                                        int ownPartnerVariant, int ownPartnerMask,
                                                                        List<NearbySpec> nearby, boolean firstPerson,
                                                                        boolean gearDeployed, boolean solarOpen,
                                                                        boolean capsuleOnly, boolean payloadOnly,
                                                                        int escapeState) {
        boolean hasNearby = nearby != null && !nearby.isEmpty();
        if (escapeState > 0) {
            SoftRocketRenderer.Assembly esc = assembleEscapeCapsule(kindStr, variant, escapeState, chuteFill);
            if (esc != null) {
                if (firstPerson) {
                    List<SoftRocketModel.Prim> fp = keepCabinPrims(esc.prims, esc.prims.size());
                    if (!fp.isEmpty()) {
                        return new SoftRocketRenderer.Assembly(fp, esc.cx, esc.cy, esc.cz, esc.objH, esc.rad);
                    }
                }
                return esc;
            }
        }
        boolean protonCapsule = capsuleOnly && "proton".equalsIgnoreCase(kindStr);
        boolean protonPayload = payloadOnly && !protonCapsule && "proton".equalsIgnoreCase(kindStr);
        boolean ownDock = ownDocked && "proton".equalsIgnoreCase(kindStr) && !protonCapsule && !protonPayload;
        SoftRocketRenderer.Assembly base = protonCapsule
                ? assembleCapsule(variant, chuteFill)
                : (protonPayload ? assemblePayloadOnly(variant, solarOpen)
                : assemble(kindStr, variant, stageMask, chuteFill, outfitCode));
        RocketKind ownKind = "proton".equalsIgnoreCase(kindStr) ? RocketKind.PROTON : RocketKind.LUNAR;
        int sceneMask = stageMask == 0 ? ownKind.allMask() : stageMask;
        // 2026-12-24 登月火箭统一通用外观（与主世界渲染器/座位眼位同一条件、同一模型）：
        // 一级+逃逸塔抛离、二级+三级在位且着陆腿展开 → 直接画整块 lunar_rocket_landed（含腿/脚垫/舱段），
        // 不再是「分段模型上只叠四条腿」——主世界与虚空外观完全一致。
        boolean lunarLanded = !protonCapsule && ownKind == RocketKind.LUNAR
                && RocketKind.lunarLandedConfig(sceneMask, gearDeployed, true);
        if (lunarLanded) {
            SoftRocketRenderer.Assembly l = assembleLunarLanded(outfitCode);
            if (l != null) {
                base = l;
            }
        }
        if (ownDock && (stageMask & PROTON_STAGE3_BIT) == 0) {
            SoftRocketRenderer.Assembly ship = assembleProtonDockCraft(variant, stageMask);
            if (ship != null) {
                base = ship;
            }
        }
        boolean protonSolarDock = !protonCapsule && !protonPayload && ownDock && solarOpen && "proton".equalsIgnoreCase(kindStr) && (stageMask & PROTON_STAGE3_BIT) != 0;
        if (base == null) {
            return null;
        }
        // 质子号火星/金星荷载的太阳能板：仅在程序电量<50%展开充电时显示展开模型
        boolean protonSolar = !protonCapsule && !protonPayload && solarOpen && !firstPerson && "proton".equalsIgnoreCase(kindStr);
        if (protonSolar) {
            SoftRocketRenderer.Assembly sol = assembleSolar("proton", variant, stageMask, chuteFill, outfitCode);
            if (sol != null) {
                base = sol;
            } else {
                base = withSolarPanels(base);
            }
        } else if (solarOpen && !firstPerson) {
            base = withSolarPanels(base);
        }
        // 枢轴/取景尺寸/近距定位锚点统一用「不带伞衣的整箭」：伞衣只是附加在箭顶的充气物，
        // 不应该让整箭旋转中心/第一人称相机基准随开伞漂移（第一人称相机也用同一份无伞数据计算）。
        SoftRocketRenderer.Assembly ref = base;
        if (chuteFill > 0.03F) {
            SoftRocketRenderer.Assembly noChute = protonCapsule
                    ? assembleCapsule(variant, 0.0F)
                    : (protonPayload ? assemblePayloadOnly(variant, solarOpen)
                    : (protonSolar ? assembleSolar("proton", variant, stageMask, 0.0F, outfitCode)
                    : assemble(kindStr, variant, stageMask, 0.0F, outfitCode)));
            if (noChute != null) {
                ref = noChute;
            }
        }
        if (!ownDock && !hasNearby) {
            if (!firstPerson) {
                return ref == base ? base
                        : new SoftRocketRenderer.Assembly(base.prims, ref.cx, ref.cy, ref.cz, ref.objH, ref.rad);
            }
            return new SoftRocketRenderer.Assembly(keepCabinPrims(base.prims, base.prims.size()),
                    ref.cx, ref.cy, ref.cz, ref.objH, ref.rad);
        }
        int ownCount = base.prims.size();
        List<SoftRocketModel.Prim> merged = new ArrayList<>(base.prims);
        if (ownDock && ownPartnerMask != 0) {
            SoftRocketRenderer.Assembly pa = protonSolarDock
                    ? assembleSolar("proton", ownPartnerVariant, ownPartnerMask, 0.0F, 0)
                    : assembleProtonDockCraft(ownPartnerVariant, ownPartnerMask);
            if (pa != null) {
                merged.addAll(mergeDocked(base, pa));
            }
        }
        double ppm = pxPerMeter(ownKind);
        if (hasNearby) {
            for (NearbySpec n : nearby) {
                if (n == null) {
                    continue;
                }
                SoftRocketRenderer.Assembly oa = assemble(n.kind(), n.variant(), n.mask(), n.chuteFill(), n.outfitCode());
                if (oa == null) {
                    continue;
                }
                List<SoftRocketModel.Prim> src = oa.prims;
                if (n.docked() && n.partnerMask() != 0 && "proton".equalsIgnoreCase(n.kind())) {
                    SoftRocketRenderer.Assembly npa = assembleProtonDockCraft(n.partnerVariant(), n.partnerMask());
                    if (npa != null) {
                        List<SoftRocketModel.Prim> both = new ArrayList<>(oa.prims);
                        both.addAll(mergeDocked(oa, npa));
                        src = both;
                    }
                }
                double tx = ref.cx + n.dxEastM() * ppm - oa.cx;
                double ty = ref.cy + n.dzUpM() * ppm - oa.cy;
                double tz = ref.cz + n.dyNorthM() * ppm - oa.cz;
                double[] nr = n.rot9();
                for (SoftRocketModel.Prim p : src) {
                    double[] c = p.corners.clone();
                    SoftRocketModel.Face[] nf = p.faces;
                    if (nr != null && nr.length == 9) {
                        for (int i = 0; i < 8; i++) {
                            double x = c[i * 3] - oa.cx, y = c[i * 3 + 1] - oa.cy, z = c[i * 3 + 2] - oa.cz;
                            c[i * 3] = oa.cx + nr[0] * x + nr[1] * y + nr[2] * z;
                            c[i * 3 + 1] = oa.cy + nr[3] * x + nr[4] * y + nr[5] * z;
                            c[i * 3 + 2] = oa.cz + nr[6] * x + nr[7] * y + nr[8] * z;
                        }
                        nf = new SoftRocketModel.Face[p.faces.length];
                        for (int fi = 0; fi < nf.length; fi++) {
                            SoftRocketModel.Face f = p.faces[fi];
                            float nx = (float) (nr[0] * f.nx + nr[1] * f.ny + nr[2] * f.nz);
                            float ny = (float) (nr[3] * f.nx + nr[4] * f.ny + nr[5] * f.nz);
                            float nz = (float) (nr[6] * f.nx + nr[7] * f.ny + nr[8] * f.nz);
                            nf[fi] = new SoftRocketModel.Face(f.a, f.b, f.c, f.d, nx, ny, nz,
                                    f.u0, f.v0, f.u1, f.v1);
                        }
                    }
                    for (int i = 0; i < 8; i++) {
                        c[i * 3] += tx;
                        c[i * 3 + 1] += ty;
                        c[i * 3 + 2] += tz;
                    }
                    merged.add(new SoftRocketModel.Prim(c, nf, p.tex, p.bone));
                }
            }
        }
        if (firstPerson) {
            List<SoftRocketModel.Prim> fp = keepCabinPrims(merged, ownCount);
            fp.addAll(merged.subList(ownCount, merged.size()));
            return new SoftRocketRenderer.Assembly(fp, ref.cx, ref.cy, ref.cz, ref.objH, ref.rad);
        }
        // 枢轴/取景尺寸用本机整箭（无伞）的中心与尺寸：近距飞行器只按相对位置摆进场景，不改变镜头/旋转中心
        return new SoftRocketRenderer.Assembly(merged, ref.cx, ref.cy, ref.cz, ref.objH, ref.rad);
    }

    /** 只保留本机 [0, ownCount) 里属于载人舱内部（cabin / cabin_shell）的立方体。 */
    private static List<SoftRocketModel.Prim> keepCabinPrims(List<SoftRocketModel.Prim> prims, int ownCount) {
        List<SoftRocketModel.Prim> out = new ArrayList<>();
        int n = Math.min(ownCount, prims.size());
        for (int i = 0; i < n; i++) {
            SoftRocketModel.Prim p = prims.get(i);
            if (p.bone != null && ("cabin".equals(p.bone) || "cabin_shell".equals(p.bone))) {
                out.add(p);
            }
        }
        return out;
    }

    /** 模型像素/真实米：按该型号整箭模型高度 / 各级真实长度之和（与模型比例一致）。 */
    public static double pxPerMeter(RocketKind kind) {
        double realLen = 0.0;
        for (double l : kind.spec.stageLenM) {
            realLen += l;
        }
        if (realLen <= 1.0E-6) {
            realLen = 1.0;
        }
        return kind.topPx(kind.allMask()) / realLen;
    }

    /** 质子号三级（载荷段）位：带着三级时对接外形 = stage3 飞船组合体（顶部新增对接环）。 */
    private static final int PROTON_STAGE3_BIT = 1 << 2;

    /**
     * 质子号对接外形（2026-12-23 用户定稿）：
     * <ul>
     *   <li>带着三级：{@code proton_*_stage3}（ПУЛКА 载荷/飞船组合体，顶头部有对接环），同级对接；</li>
     *   <li>纯飞船（已不带三级）：{@code proton_ship_mars_landed / proton_lander_venus_landed} 飞船本体
     *       （返回舱+服务段/着陆器，不带发射级），飞船对飞船同级对接。</li>
     * </ul>
     */
    private static SoftRocketRenderer.Assembly assembleProtonDockCraft(int variant, int mask) {
        return assembleProtonDockCraft(variant, mask, false);
    }

    private static SoftRocketRenderer.Assembly assembleProtonDockCraft(int variant, int mask, boolean solar) {
        if ((mask & PROTON_STAGE3_BIT) != 0 || mask == 0) {
            return solar ? assembleSolar("proton", variant, mask == 0 ? PROTON_STAGE3_BIT : mask, 0.0F, 0)
                    : assemble("proton", variant, mask == 0 ? PROTON_STAGE3_BIT : mask, 0.0F);
        }
        String shipId = solar
                ? (variant == 1 ? "proton_lander_venus_landed_solar" : "proton_ship_mars_landed_solar")
                : (variant == 1 ? "proton_lander_venus_landed" : "proton_ship_mars_landed");
        SoftRocketModel.Model m = loadModel(shipId);
        if (m == null) {
            return null;
        }
        List<SoftRocketModel.Prim> prims = new ArrayList<>();
        for (SoftRocketModel.Prim p : m.prims) {
            if (p.bone != null && p.bone.contains("mount")) {
                continue;
            }
            prims.add(p);
        }
        return prims.isEmpty() ? null : new SoftRocketRenderer.Assembly(prims);
    }

    /**
     * 把 partner（follower）倒扣装配到 base（leader）顶部对接口：绕 leader 对接口 (cx, topY, cz)
     * 做 X 轴 180° 翻转，使 partner 的对接口（其顶部中心）与 leader 对接口重合，箭体向上。
     * 返回变换后的 partner prim（坐标已在 base 坐标系中）。
     */
    private static List<SoftRocketModel.Prim> mergeDocked(SoftRocketRenderer.Assembly base,
                                                          SoftRocketRenderer.Assembly partner) {
        List<SoftRocketModel.Prim> out = new ArrayList<>(partner.prims.size());
        double baseTop = maxY(base.prims);
        double partnerTop = maxY(partner.prims);
        double pcx = partner.cx, pcz = partner.cz;
        double bcx = base.cx, bcz = base.cz;
        for (SoftRocketModel.Prim p : partner.prims) {
            double[] c = p.corners.clone();
            for (int i = 0; i < 8; i++) {
                double x = c[i * 3] - pcx;
                double y = c[i * 3 + 1] - partnerTop;
                double z = c[i * 3 + 2] - pcz;
                c[i * 3] = bcx + x;
                c[i * 3 + 1] = baseTop - y;
                c[i * 3 + 2] = bcz - z;
            }
            SoftRocketModel.Face[] faces = new SoftRocketModel.Face[p.faces.length];
            for (int fi = 0; fi < faces.length; fi++) {
                SoftRocketModel.Face f = p.faces[fi];
                faces[fi] = new SoftRocketModel.Face(f.a, f.b, f.c, f.d, f.nx, -f.ny, -f.nz,
                        f.u0, f.v0, f.u1, f.v1);
            }
            out.add(new SoftRocketModel.Prim(c, faces, p.tex));
        }
        return out;
    }

    private static double maxY(List<SoftRocketModel.Prim> prims) {
        double top = Double.NEGATIVE_INFINITY;
        for (SoftRocketModel.Prim p : prims) {
            for (int i = 0; i < 8; i++) {
                top = Math.max(top, p.corners[i * 3 + 1]);
            }
        }
        return top;
    }

    /**
     * 三渲二软光栅不播 GeckoLib 动画，所以这里按 outfit 手动过滤挂载骨骼：
     * 只保留每个槽位当前安装模块对应名称的骨骼（或空槽的 empty）；其余模块骨骼全部剔除，
     * 避免虚空里同时画出所有模块/未安装模块。
     */
    private static boolean mountBoneVisible(String bone, String[] mountSuffix) {
        if (bone == null || !bone.startsWith("mount")) {
            return true;
        }
        if (bone.length() > 7 && Character.isDigit(bone.charAt(5)) && bone.charAt(6) == '_') {
            int slot = bone.charAt(5) - '0';
            if (slot < 0 || slot >= 6) {
                return false;
            }
            return bone.substring(7).equals(mountSuffix[slot]);
        }
        return false;
    }

    /**
     * 登月火箭落月整模（统一通用外观用，2026-12-24）：读取 {@code lunar_rocket_landed} 全部几何，
     * 整体上移 56px 与整箭分段栈坐标对齐（引擎底 y=16 + 56 = 整箭 stage2 底 72），
     * 与主世界 {@code LunarRocketRenderer.lunarLanded} 渲染的模型完全同源。
     */
    private static volatile SoftRocketRenderer.Assembly LUNAR_LANDED_CACHE;

    public static synchronized SoftRocketRenderer.Assembly assembleLunarLanded(int outfitCode) {
        if (LUNAR_LANDED_CACHE != null) {
            return LUNAR_LANDED_CACHE;
        }
        SoftRocketModel.Model landed = loadModel("lunar_rocket_landed");
        if (landed == null) {
            return null;
        }
        List<SoftRocketModel.Prim> prims = new ArrayList<>(landed.prims.size());
        for (SoftRocketModel.Prim p : landed.prims) {
            double[] c = p.corners.clone();
            for (int i = 0; i < 8; i++) {
                c[i * 3 + 1] += 56.0;
            }
            prims.add(new SoftRocketModel.Prim(c, p.faces, p.tex, p.bone));
        }
        if (prims.isEmpty()) {
            return null;
        }
        LUNAR_LANDED_CACHE = new SoftRocketRenderer.Assembly(prims);
        return LUNAR_LANDED_CACHE;
    }

    /**
     * 登月火箭展开着陆腿（2026-12-23 用户要求恢复旧设计）：直接复用旧「落月构型」模型
     * {@code unbound:geo/rocket/lunar_rocket_landed.geo.json} 里的 leg_0..3 / gear_mount 立方体
     * （含真实三渲二贴图与 8 段支撑/脚垫造型），按 stage2 在整箭里的偏移放进当前模型；
     * 不再用程序化简单斜杆。质子号模型自带着陆腿，不叠加。
     */
    private static SoftRocketRenderer.Assembly withLandingLegs(SoftRocketRenderer.Assembly base, int mask, String kindStr) {
        RocketKind kind = "proton".equalsIgnoreCase(kindStr) ? RocketKind.PROTON : RocketKind.LUNAR;
        if (kind != RocketKind.LUNAR) {
            return base;
        }
        RocketKind.StageDef[] stages = kind.stages();
        // 着陆腿装在二级底部：二级被抛离后不再显示
        RocketKind.StageDef stage2 = stages[1];
        if ((mask & stage2.bit()) == 0) {
            return base;
        }
        SoftRocketModel.Model landed = loadModel("lunar_rocket_landed");
        if (landed == null) {
            return base;
        }
        // 旧 landed 模型是「着陆态完整二次+三次组合体」：其坐标系里 stage2 发动机底在 y=16，
        // 而整箭里 stage2 底在 offsetPx=72；所以局部（含腿，y=0 为脚垫）整体上移 72-16=56 px 即可对位。
        double shiftY = stage2.offsetPx() - 16.0;
        List<SoftRocketModel.Prim> prims = new ArrayList<>(base.prims);
        for (SoftRocketModel.Prim p : landed.prims) {
            String bone = p.bone;
            if (bone == null || !(bone.startsWith("leg_") || "gear_mount".equals(bone))) {
                continue;
            }
            double[] c = p.corners.clone();
            for (int i = 0; i < 8; i++) {
                c[i * 3 + 1] += shiftY;
            }
            prims.add(new SoftRocketModel.Prim(c, p.faces, p.tex, p.bone));
        }
        return new SoftRocketRenderer.Assembly(prims, base.cx, base.cy, base.cz, base.objH, base.rad);
    }

    private static SoftRocketModel.Tex SOLAR_TEX;
    private static SoftRocketModel.Tex solarTex() {
        if (SOLAR_TEX == null) {
            int w = 8, h = 8;
            int[] px = new int[w * h];
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    boolean border = x == 0 || y == 0 || x == w - 1 || y == h - 1;
                    boolean grid = x == 4 || y == 4;
                    px[y * w + x] = border ? 0xFF9AA8B8 : (grid ? 0xFF143A78 : 0xFF2D63C8);
                }
            }
            SOLAR_TEX = new SoftRocketModel.Tex(w, h, px);
        }
        return SOLAR_TEX;
    }

    /** 在质子号上部载荷两侧附加展开的太阳能板（纯视觉；模块外挂模型统一不渲染之后单独做的展开板）。 */
    private static SoftRocketRenderer.Assembly withSolarPanels(SoftRocketRenderer.Assembly base) {
        if (base == null) {
            return null;
        }
        SoftRocketModel.Tex tex = solarTex();
        List<SoftRocketModel.Prim> prims = new ArrayList<>(base.prims);
        double cx = base.cx, cz = base.cz;
        double yMid = base.cy + base.objH * 0.30;
        double halfH = Math.max(20.0, base.objH * 0.048);
        double y0 = yMid - halfH, y1 = yMid + halfH;
        double inner = Math.max(18.0, base.rad * 0.65);
        double outer = inner + Math.max(74.0, base.rad * 1.55);
        double th = Math.max(2.5, base.rad * 0.035);
        prims.add(SoftRocketModel.boxPrim(cx + inner, y0, cz - th, cx + outer, y1, cz + th, tex));
        prims.add(SoftRocketModel.boxPrim(cx - outer, y0, cz - th, cx - inner, y1, cz + th, tex));
        // 连接横梁
        prims.add(SoftRocketModel.boxPrim(cx - inner - 4.0, yMid - th, cz - th, cx + inner + 4.0, yMid + th, cz + th, tex));
        return new SoftRocketRenderer.Assembly(prims, base.cx, base.cy, base.cz, base.objH, base.rad);
    }

    private static SoftRocketRenderer.Assembly assembleBase(String key, RocketKind kind, int v, int mask, int outfitCode) {
        return assembleBase(key, kind, v, mask, outfitCode, false);
    }

    private static SoftRocketRenderer.Assembly assembleBase(String key, RocketKind kind, int v, int mask, int outfitCode, boolean solar) {
        if (ASSEMBLIES.containsKey(key)) {
            return ASSEMBLIES.get(key);
        }
        // 模块挂载槽位 → 显示哪一套挂载骨骼：有模块显示 mount{s}_{module.id()}，空槽显示 mount{s}_empty
        String[] mountSuffix = new String[6];
        for (int i = 0; i < 6; i++) {
            mountSuffix[i] = "empty";
        }
        if (outfitCode != 0) {
            try {
                me.moltea.unbound.rocket.Outfit o = me.moltea.unbound.rocket.Outfit.decode(outfitCode);
                for (int i = 0; i < 6; i++) {
                    me.moltea.unbound.rocket.RocketModule m = o.at(i);
                    if (m != null) {
                        mountSuffix[i] = m.id();
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        List<SoftRocketModel.Prim> merged = new ArrayList<>();
        // 2026-12-24 通用外观：整流罩在位时，三级只画油箱本体与舱内（cabin/cabin_shell），
        // 不把着陆器外壳（太阳能板/支腿等）硬塞进整流罩，避免穿模；抛罩后三级才画完整着陆器。
        boolean protonFairingOn = kind == RocketKind.PROTON && (mask & kind.fairing().bit()) != 0;
        for (RocketKind.StageDef stage : kind.stages()) {
            if ((mask & stage.bit()) == 0) {
                continue;
            }
            SoftRocketModel.Model m = loadModel(solar && kind == RocketKind.PROTON && "stage3".equals(stage.id())
                ? stage.modelId(v) + "_solar" : stage.modelId(v));
            if (m == null) {
                return null;
            }
            double yoff = stage.offsetPx();
            for (SoftRocketModel.Prim p : m.prims) {
                // 2026-12-23 用户要求：所有外挂模块模型（着陆缓冲器/电池组/太阳能板模块等）全部不再渲染；
                // 只保留箭体本体（骨骼名含 mount 的模块/挂点骨骼及其子骨骼全部跳过）
                if (p.bone != null && p.bone.contains("mount")) {
                    continue;
                }
                if (protonFairingOn && "stage3".equals(stage.id())) {
                    boolean cabinBone = p.bone != null && p.bone.contains("cabin");
                    if (!cabinBone) {
                        double maxY = Double.NEGATIVE_INFINITY;
                        for (int i = 0; i < 8; i++) {
                            maxY = Math.max(maxY, p.corners[i * 3 + 1]);
                        }
                        if (maxY + yoff > 356.01) {
                            continue; // 着陆器外壳：整流罩在位时不显示
                        }
                    }
                }
                if (yoff == 0.0) {
                    merged.add(p);
                } else {
                    double[] c = p.corners.clone();
                    for (int i = 0; i < 8; i++) {
                        c[i * 3 + 1] += yoff;
                    }
                    merged.add(new SoftRocketModel.Prim(c, p.faces, p.tex, p.bone));
                }
            }
        }
        if (merged.isEmpty()) {
            return null;
        }
        SoftRocketRenderer.Assembly asm = new SoftRocketRenderer.Assembly(merged);
        ASSEMBLIES.put(key, asm);
        NewHorizonCore.LOG.info("[SoftRocket] 装配整箭 {}：{} 立方体，高 {} px，半径 {} px",
                key, merged.size(), String.format("%.1f", asm.objH), String.format("%.1f", asm.rad));
        return asm;
    }
}
