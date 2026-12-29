package me.moltea.newhorizon.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.rocket.LunarRocketEntity;
import me.moltea.newhorizon.rocket.PlanetAtmosphere;
import me.moltea.newhorizon.rocket.RocketKind;
import me.moltea.newhorizon.rocket.RocketPlume;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.renderer.GeoRenderer;
import software.bernie.geckolib.renderer.layer.GeoRenderLayer;

/**
 * 火箭实体渲染器：把型号对应的分段模型（{@link RocketKind#stages()}）按整箭偏移堆叠绘制。
 *
 * <ul>
 *   <li>登月火箭：stage1 / stage2 / stage3（载人段）/ tower，偏移 0 / 72 / 156 / 179 px；</li>
 *   <li>质子号（变体 0=火星 mars、1=金星 venus）：stage1（6 助推束）/ stage2（芯级）/ stage3（三级+整流罩），
 *       偏移 0 / 0 / 288 px。</li>
 * </ul>
 *
 * <p>为什么不合成一个 BakedGeoModel：各段各自有同名的 {@code root/body/...} 骨骼，合成后骨骼名冲突，
 * 动画会错乱。这里用「调度器 + 分段 GeoEntityRenderer 子渲染器」：每个子渲染器自带一段模型/贴图/动画/
 * 发光层，按 (型号, 变体) 懒加载缓存；按 stage 位掩码决定画哪几段（被抛离的分级不再画），并按
 * {@link RocketKind.StageDef#offsetBlocks()} 在实体原点（火箭底部中心）之上平移。</p>
 *
 * <p>朝向：与 unbound {@code RocketEntity} 一致 —— 实体 yaw 存方块朝向的 {@code facing.toYRot()}，
 * GeckoLib 默认的 {@code 180 - yaw} 正好和方块渲染器的 {@code rotateBlock(facing)} 对齐。</p>
 *
 * <p>舱内视角：本地玩家正骑乘本实体且第一人称时（见 {@link #cabinView}），只画舱段（登月 stage3 / 质子号 stage3）
 * 的 {@code cabin} / {@code cabin_shell} 两个骨骼（与 unbound 的 {@code SeatCabinLayer} 同一做法），
 * 其余段整段跳过，避免近裁剪面切到外壳。</p>
 */
public final class LunarRocketRenderer extends EntityRenderer<LunarRocketEntity> {

    private final EntityRendererProvider.Context context;
    /** key = kind.id * 8 + variant */
    private final Map<Integer, SegmentRenderer[]> cache = new HashMap<>();
    /** 旧版登月火箭落月构型整体模型（含二级底部旧设计的 4 条着陆腿 + 三级上升舱）。 */
    private final SegmentRenderer lunarLanded;
    /** 质子号整箭装配模型（带整流罩阶段使用：整流罩未抛离前必须显示完整火箭外观+舱内，不再用分段拼）。 */
    private final Map<Integer, SegmentRenderer> protonWhole = new HashMap<>();
    /** 质子号整箭已抛逃逸塔（整流罩仍在）：同整箭贴图，去掉逃逸塔几何（2026-12-24 用户反馈）。 */
    private final Map<Integer, SegmentRenderer> protonWholeNoTower = new HashMap<>();
    /** 质子号抛弃三级后仅荷载段（着陆器）模型 proton_*_landed（2026-12-24）。 */
    private final Map<Integer, SegmentRenderer> protonPayload = new HashMap<>();
    /** 质子号「抛弃着陆级、仅返回舱再入」模型（2026-12-24）：proton_ship_mars_return / proton_lander_venus_return。 */
    private final Map<Integer, SegmentRenderer> protonCapsule = new HashMap<>();
    /** 紧急逃逸（2026-12-25）：登月 逃逸塔+驾驶舱 / 抛塔后的普通驾驶舱。 */
    private final SegmentRenderer lunarEscape;
    private final SegmentRenderer lunarCapsule;
    /** 质子号紧急逃逸：逃逸塔+返回舱复合模型（proton_*_escape_capsule）。 */
    private final Map<Integer, SegmentRenderer> protonEscape = new HashMap<>();
    /** 紧急逃逸残骸：登月一级+二级（无驾驶舱/逃逸塔/模块）+ 质子号带整流罩无驾驶舱箭体。 */
    private final SegmentRenderer lunarRemnant;
    private final Map<Integer, SegmentRenderer> protonRemnant = new HashMap<>();
    /** 返回舱降落伞伞衣贴图（64×64，白/橙戈片）。 */
    private static final ResourceLocation PARACHUTE_TEX =
            ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, "textures/entity/parachute.png");
    /** 尾焰贴图光斑（32×32 白色径向 alpha；模型自带尾焰几何已删除，尾焰全部由贴图光斑 + 粒子绘出）。 */
    private static final ResourceLocation PLUME_TEX =
            ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, "textures/entity/plume_puff.png");
    /**
     * 2026-12-24 尾焰修正：RenderType.eyes 是 (ONE, ONE) 加法混合，不乘贴图 alpha → 原白色贴图整片方形全亮（白块/偏移错觉）。
     * 预乘贴图（RGB=白*alpha，A=255）配合把光斑 alpha 乘进 vertexColor，与虚空 SoftRocketRenderer 的 tr*ca 加法光斑完全一致。
     */
    private static final ResourceLocation PLUME_TEX_ADD =
            ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, "textures/entity/plume_puff_add.png");
    /** 每帧尾焰光斑缓冲（渲染线程复用）。 */
    private static final List<RocketPlume.Sprite> PLUME_SPRITES = new ArrayList<>();

    public LunarRocketRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.context = context;
        this.shadowRadius = 0.0F;
        // 预先建好常用组合（登月 / 质子号火星 / 质子号金星）
        segmentsFor(RocketKind.LUNAR, 0);
        this.lunarLanded = new SegmentRenderer(context, RocketKind.LUNAR.stages()[1], 0, "lunar_rocket_landed", true);
        this.lunarEscape = new SegmentRenderer(context, RocketKind.LUNAR.stages()[2], 0, "lunar_escape_capsule", true);
        this.lunarCapsule = new SegmentRenderer(context, RocketKind.LUNAR.stages()[2], 0, "lunar_rocket", true);
        this.lunarRemnant = new SegmentRenderer(context, RocketKind.LUNAR.stages()[1], 0,
                "lunar_rocket_stage1_stage2", false, "lunar_rocket_assembled");
        segmentsFor(RocketKind.PROTON, 0);
        segmentsFor(RocketKind.PROTON, 1);
    }

    private static int variantOf(RocketKind kind, int variant) {
        return kind == RocketKind.PROTON && variant == 1 ? 1 : 0;
    }

    private SegmentRenderer[] segmentsFor(RocketKind kind, int variant) {
        int v = variantOf(kind, variant);
        int key = kind.id * 8 + v;
        return cache.computeIfAbsent(key, k -> {
            RocketKind.StageDef[] stages = kind.stages();
            SegmentRenderer[] arr = new SegmentRenderer[stages.length];
            for (int i = 0; i < stages.length; i++) {
                arr[i] = new SegmentRenderer(context, stages[i], v);
            }
            return arr;
        });
    }

    /** 质子号整箭装配外观（带整流罩/逃逸塔的完整火箭，含统一返回舱舱内骨骼）。 */
    private SegmentRenderer protonWholeRenderer(int variant) {
        int v = variantOf(RocketKind.PROTON, variant);
        return protonWhole.computeIfAbsent(v, k -> new SegmentRenderer(context, RocketKind.PROTON.stages()[2], v,
                v == 1 ? "proton_lander_venus_assembled" : "proton_ship_mars_assembled", true));
    }

    /** 质子号整箭（逃逸塔已抛离、整流罩仍在）：用 no_tower 几何 + 整箭图集。 */
    private SegmentRenderer protonWholeNoTowerRenderer(int variant) {
        int v = variantOf(RocketKind.PROTON, variant);
        return protonWholeNoTower.computeIfAbsent(v, k -> {
            String base = v == 1 ? "proton_lander_venus_assembled" : "proton_ship_mars_assembled";
            return new SegmentRenderer(context, RocketKind.PROTON.stages()[2], v, base + "_no_tower", true, base);
        });
    }

    /** 质子号仅荷载段（着陆器）外观（抛弃三级推进级后）。 */
    private SegmentRenderer protonPayloadRenderer(int variant) {
        int v = variantOf(RocketKind.PROTON, variant);
        return protonPayload.computeIfAbsent(v, k -> new SegmentRenderer(context, RocketKind.PROTON.stages()[2], v,
                v == 1 ? "proton_lander_venus_landed" : "proton_ship_mars_landed", true));
    }

    /** 质子号仅返回舱再入外观（抛弃着陆级后）。 */
    private SegmentRenderer protonCapsuleRenderer(int variant) {
        int v = variantOf(RocketKind.PROTON, variant);
        return protonCapsule.computeIfAbsent(v, k -> new SegmentRenderer(context, RocketKind.PROTON.stages()[2], v,
                v == 1 ? "proton_lander_venus_return" : "proton_ship_mars_return", true));
    }

    /** 质子号紧急逃逸：带逃逸塔的返回舱复合模型（state=1；逃逸塔+返回舱合图贴图）。 */
    private SegmentRenderer protonEscapeRenderer(int variant) {
        int v = variantOf(RocketKind.PROTON, variant);
        return protonEscape.computeIfAbsent(v, k -> new SegmentRenderer(context, RocketKind.PROTON.stages()[2], v,
                v == 1 ? "proton_venus_escape_capsule" : "proton_mars_escape_capsule", true));
    }

    /** 质子号紧急逃逸残骸：带整流罩、无驾驶舱/逃逸塔（共用整箭 assembled 图集）。 */
    private SegmentRenderer protonRemnantRenderer(int variant) {
        int v = variantOf(RocketKind.PROTON, variant);
        return protonRemnant.computeIfAbsent(v, k -> new SegmentRenderer(context, RocketKind.PROTON.stages()[2], v,
                v == 1 ? "proton_venus_escape_remnant" : "proton_mars_escape_remnant", false,
                v == 1 ? "proton_lander_venus_assembled" : "proton_ship_mars_assembled"));
    }

    @Override
    public ResourceLocation getTextureLocation(LunarRocketEntity entity) {
        return segmentsFor(RocketKind.LUNAR, 0)[0].textureLocation();
    }

    /** 本地玩家正骑在这枚火箭上且第一人称 → 舱内视角。 */
    static boolean cabinView(LunarRocketEntity entity) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options == null) {
            return false;
        }
        return mc.player.getVehicle() == entity && mc.options.getCameraType().isFirstPerson();
    }

    @Override
    public void render(LunarRocketEntity entity, float entityYaw, float partialTick, PoseStack poseStack,
                       MultiBufferSource buffer, int packedLight) {
        if (entity.externalView()) {
            return; // 外部实时动画表现层接管中：世界里的实体隐藏（体素模型不再画，由三渲二动画层绘制）
        }
        if (entity.isDockedFollower()) {
            return; // 对接 follower 由 leader 的渲染器按对接姿态（倒扣在箭尖对接口上）一起绘制
        }
        if (entity.clientVoidQuat != null) {
            // 虚空 EVA 假实体：按真实飞行姿态四元数（含滚转）旋转整箭，绕箭体视觉重心
            RocketKind kind = entity.kind();
            SegmentRenderer[] segs = segmentsFor(kind, entity.variant());
            RocketKind.StageDef[] stages = kind.stages();
            float centerPx = kind.centerPx(entity.stageMask());
            poseStack.pushPose();
            poseStack.mulPose(entity.clientVoidQuat);
            if (kind == RocketKind.LUNAR
                    && RocketKind.lunarLandedConfig(entity.stageMask(), entity.gearDeployed(), true)) {
                // 虚空 EVA 假实体也走统一落月整模（与主世界/虚空场景同一套外观）
                poseStack.pushPose();
                poseStack.translate(0.0D, (56.0F - centerPx) / 16.0D, 0.0D);
                lunarLanded.render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);
                poseStack.popPose();
                poseStack.popPose();
                return;
            }
            // 2026-12-27 修复虚空 EVA 模型：质子号仅荷载段/仅返回舱在虚空 EVA 中需与主世界同一套专用外观
            // （原先此分支无视 payloadOnly/capsuleOnly，按 stageMask=4 直接画三级分段模型，
            // 导致 EVA 看到的还是带 БУЛКА 三级的整段，而不是着陆器/返回舱）。
            if (kind == RocketKind.PROTON && entity.capsuleOnly()) {
                poseStack.pushPose();
                poseStack.translate(0.5D, (0.0F - entity.capsuleCenterPx()) / 16.0D, 0.5D);
                protonCapsuleRenderer(entity.variant()).render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);
                poseStack.popPose();
                poseStack.popPose();
                return;
            }
            if (kind == RocketKind.PROTON && entity.payloadOnly()) {
                poseStack.pushPose();
                poseStack.translate(0.5D, (0.0F - 40.0F) / 16.0D, 0.5D);
                protonPayloadRenderer(entity.variant()).render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);
                poseStack.popPose();
                poseStack.popPose();
                return;
            }
            for (int i = 0; i < stages.length; i++) {
                RocketKind.StageDef spec = stages[i];
                if (!entity.hasStage(spec)) {
                    continue;
                }
                poseStack.pushPose();
                float dyPx = spec.offsetPx() - centerPx;
                if (dyPx != 0.0F) {
                    poseStack.translate(0.0D, dyPx / 16.0D, 0.0D);
                }
                segs[i].render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);
                poseStack.popPose();
            }
            poseStack.popPose();
            return;
        }
        RocketKind kind = entity.kind();
        SegmentRenderer[] segs = segmentsFor(kind, entity.variant());
        boolean inside = cabinView(entity);
        RocketKind.StageDef[] stages = kind.stages();
        // 2026-12-25：紧急逃逸分出的特殊残骸（原地悬停，远离 3 区块才销毁）：登月一二级 / 质子号带整流罩无驾驶舱箭体
        if (entity.escapeRemnant()) {
            float ryaw = Mth.rotLerp(partialTick, entity.yRotO, entity.getYRot());
            float remCenterPx = kind.centerPx(entity.stageMask());
            poseStack.pushPose();
            poseStack.mulPose(Axis.YP.rotationDegrees(180.0F - ryaw));
            poseStack.translate(0.0D, -remCenterPx / 16.0D, 0.0D);
            if (kind == RocketKind.PROTON) {
                protonRemnantRenderer(entity.variant()).render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);
            } else {
                lunarRemnant.render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);
            }
            poseStack.popPose();
            return;
        }

        // 整箭姿态 = 绕实体原点（箭体底部中心）做一次刚体旋转：先偏航、再俯仰倾斜，然后逐段平移堆叠。
        // 1) 偏航：GeoEntityRenderer 只从 LivingEntity 取 yaw，非生物实体传 0（恒定转 180°、根本不随航向转），
        //    所以偏航必须在这里按 Axis.YP.rotationDegrees(180 − yaw) 应用（与方块模型/RocketSeats 同一约定）。
        // 2) 俯仰倾斜：以前写在每段 SegmentRenderer.applyRotations 里 → 每段绕各自段底旋转，段与段散开错位
        //    （"旋转时解体"）；现在整箭外层转一次，所有分段刚性跟随。
        float yaw = Mth.rotLerp(partialTick, entity.yRotO, entity.getYRot());
        float tilt = entity.tiltForRender(partialTick);
        // 2026-12-23 用户要求恢复旧「落月构型」模型：登月火箭一级/逃逸塔抛离后展开着陆腿（gearDeployed）
        // 渲染 unbound:geo/rocket/lunar_rocket_landed（旧设计 4 条腿 + 脚垫/支撑杆/整体上升舱），
        // 不再用分段模型 + 程序化支腿（以前着陆后世界里根本看不到腿）。
        // 2026-12-24：登月火箭统一外观（主世界/虚空同一套）：落月整模条件由 RocketKind 统一给出。
        boolean landedConfig = kind == RocketKind.LUNAR
                && RocketKind.lunarLandedConfig(entity.stageMask(), entity.gearDeployed(), entity.launched());
        if (landedConfig) {
            float centerPx = kind.centerPx(entity.stageMask());
            // landed 模型坐标 = 整箭坐标下移 56px（其 stage2 发动机底在 16px，整箭 stage2 底在 72px）
            poseStack.pushPose();
            poseStack.mulPose(Axis.YP.rotationDegrees(180.0F - yaw));
            if (tilt > 0.01F || tilt < -0.01F) {
                poseStack.mulPose(Axis.XP.rotationDegrees(-tilt));
            }
            poseStack.pushPose();
            poseStack.translate(0.0D, (56.0F - centerPx) / 16.0D, 0.0D);
            lunarLanded.render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);
            // 2026-12-26 修复：落月整模（着陆腿已展开、二级+返回舱在位）以前在这里直接 return，
            // 把尾焰整段跳过了 —— 月面着陆/月面起飞等「实机实体飞行」全程看不到尾焰。
            // 整模坐标 = 整箭坐标下移 56px（stage2 发动机底 16px ↔ 整箭 72px）：
            // 先把整模的平移撤掉，再留在这个已做偏航/俯仰的箭体坐标系里按整箭坐标画尾焰，
            // 保证尾焰与整模喷口位置、箭体姿态严格一致。
            poseStack.popPose();
            if (!inside) {
                renderPlume(entity, kind, centerPx, poseStack, buffer, partialTick, false, false);
            }
            poseStack.popPose();
            return;
        }
        // 2026-12-22：旋转支点 = 当前剩余分级栈的视觉重心（实体位置）；各段按相对重心的偏移堆叠，
        // 分级抛离后剩余箭体自动回到新的重心/旋转中心，而不是一直绕整箭旧重心转。
        float centerPx = kind.centerPx(entity.stageMask());
        poseStack.pushPose();
        poseStack.mulPose(Axis.YP.rotationDegrees(180.0F - yaw));
        if (tilt > 0.01F || tilt < -0.01F) {
            poseStack.mulPose(Axis.XP.rotationDegrees(-tilt));
        }
        // 2026-12-25：紧急逃逸（state1 = 逃逸塔+驾驶舱复合模型；state2 = 普通驾驶舱；星球维度 5 秒后自动开伞）
        if (entity.escapeState() > 0) {
            int emask = entity.stageMask();
            float anchorPx = (kind.topPx(emask) - kind.bottomPx(emask)) / 2.0F;
            if (kind == RocketKind.LUNAR) {
                // 登月组合模型：驾驶舱原始底 y=-4 → 对齐到实体底部（实体原点位于底部之上 anchorPx）
                poseStack.pushPose();
                poseStack.translate(0.0D, -(anchorPx + 4.0F) / 16.0D, 0.0D);
                (entity.escapeState() == 1 ? lunarEscape : lunarCapsule)
                        .render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);
                poseStack.popPose();
            } else {
                // 质子号返回舱原始 x 中心 +8（箭轴 -8）→ X 平移 -1 格；原始底 y=0 → -anchorPx
                poseStack.pushPose();
                poseStack.translate(-1.0D, -anchorPx / 16.0D, 0.0D);
                (entity.escapeState() == 1 ? protonEscapeRenderer(entity.variant())
                        : protonCapsuleRenderer(entity.variant()))
                        .render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);
                poseStack.popPose();
            }
            float efill = entity.chuteFill();
            boolean echuteLanded = !entity.launched();
            if (!inside && entity.chuteDeployed() && (efill > 0.03F || echuteLanded)) {
                float etopDy = (float) ((entity.escapeCanopyTopPx() - anchorPx) / 16.0);
                renderCanopy(poseStack, buffer, etopDy, Math.min(1.0F, Math.max(efill, 0.55F)),
                        packedLight, echuteLanded);
            }
            poseStack.popPose();
            return;
        }
        boolean wholeProton = kind == RocketKind.PROTON && entity.hasStage(kind.fairing());
        if (wholeProton) {
            // 2026-12-24：整流罩/逃逸塔仍在（地面登乘~上升段）时直接画整箭装配模型：
            // 与方块状态外观完全一致（含整流罩与统一返回舱舱内），避免分段模型缺罩/双对接口/舱内错位。
            // 2026-12-24：逃逸塔抛离后（本体掩码去掉 tower 位，但整流罩还在）必须换成无逃逸塔整箭模型
            SegmentRenderer wr = entity.hasStage(kind.tower())
                    ? protonWholeRenderer(entity.variant())
                    : protonWholeNoTowerRenderer(entity.variant());
            poseStack.pushPose();
            poseStack.translate(0.0D, -centerPx / 16.0D, 0.0D);
            wr.render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);
            poseStack.popPose();
        } else if (kind == RocketKind.PROTON && entity.capsuleOnly()) {
            // 2026-12-24 用户定稿：质子号返回地球到大气层附近抛弃着陆级 → 只画返回舱（proton_*_return），
            // 坐标落到箭体地面基准（原整箭坐标系 y=0），再入伞降由下方程序化伞衣负责。
            // 2026-12-27 修正：返回舱模型 raw 轴心 x=+8（GeckoLib 镜像后 local -0.5）→ 平移 +1 格对齐
            // 到整箭系列统一 local +0.5（原 -1 格使返回舱模型与玩家/尾焰偏离 2 格）。
            // ⚠ 2026-12-27 实机 bug：capsuleOnly 必须先于 payloadOnly 判断 —— 返回舱是「抛弃着陆级」，
            // 此前两者同时为 true，这里先命中 payloadOnly 分支仍画整个着陆器模型且坐标/眼位错位。
            poseStack.pushPose();
            // 返回舱 geo：GeckoLib 烘焙镜像 X（raw +8 → 本地 -0.5），z 不镜像（raw -8 → 本地 -0.5），
            // y 0..42/0..30 中心 21/15。整体平移到几何中心落在实体原点（与伞衣/旋转枢轴/座位同一中心，
            // 修复「模型偏离模型中心 0.5 格」：之前只对齐到座位本地 +0.5 约定，伞衣/枢轴仍在原点 → 舱偏一侧）。
            poseStack.translate(0.5D, (0.0F - entity.capsuleCenterPx()) / 16.0D, 0.5D);
            protonCapsuleRenderer(entity.variant()).render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);
            poseStack.popPose();
        } else if (kind == RocketKind.PROTON && entity.payloadOnly()) {
            // 2026-12-27 修正：着陆器模型（proton_*_landed / * _return）raw 轴心 x=+8，而 GeckoLib 烘焙时
            // 会把模型 X 镜像（geo-local x = -raw_x/16）→ 轴心落在 local x=-0.5。要把它对齐到整箭系列
            // 统一的 local x=+0.5（与座位眼位/尾焰一致），必须平移 +1 格（原来 -1 格把模型甩到 -1.5，
            // 相机在 +0.5 → 模型整体偏到旁边 2 格）。raw 中心 y=40px 对到实体原点。
            poseStack.pushPose();
            // 荷载段模型同一套对齐：raw 中心 (8,40,-8) → 几何中心落实体原点
            poseStack.translate(0.5D, (0.0F - 40.0F) / 16.0D, 0.5D);
            protonPayloadRenderer(entity.variant()).render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);
            poseStack.popPose();
        } else {
            for (int i = 0; i < stages.length; i++) {
                RocketKind.StageDef spec = stages[i];
                if (!entity.hasStage(spec)) {
                    continue;
                }
                if (inside && !spec.cabin()) {
                    continue; // 舱内视角只保留载人舱段（cabin / cabin_shell）
                }
                poseStack.pushPose();
                float dyPx = spec.offsetPx() - centerPx;
                if (dyPx != 0.0F) {
                    poseStack.translate(0.0D, dyPx / 16.0D, 0.0D);
                }
                segs[i].render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);
                poseStack.popPose();
            }
        }
        // 对接组合体：质子号 leader 绘制倒扣在自身对接口上的 follower（端口对端口，平行伴飞锁定）
        if (!wholeProton && !inside && entity.isDockedLeader()) {
            renderDockedPartner(entity, kind, centerPx, poseStack, buffer, entityYaw, partialTick, packedLight);
        }
        // 尾焰（贴图光斑 + 粒子；模型上没有尾焰几何）：大气内收束线束 → 真空扩散羽流，随机身姿态
        if (!inside) {
            boolean capsuleModel = kind == RocketKind.PROTON && entity.capsuleOnly();
            boolean payloadModel = kind == RocketKind.PROTON && entity.payloadOnly() && !capsuleModel;
            float plumeCenter = capsuleModel ? entity.capsuleCenterPx()
                    : (payloadModel ? 40.0F : centerPx);
            renderPlume(entity, kind, plumeCenter,
                    poseStack, buffer, partialTick, payloadModel, entity.capsuleOnly());
        }
        // 返回舱降落伞伞衣：只在已开伞且伞衣充气时绘制（真空/无大气伞衣未充气不画）
        float fill = entity.chuteFill();
        boolean chuteLanded = !entity.launched(); // 已完全触地：伞衣变成瘪掉垂在返回舱上
        if (!inside && entity.chuteDeployed() && (fill > 0.03F || chuteLanded)) {
            boolean capsuleModel = kind == RocketKind.PROTON && entity.capsuleOnly();
            float topPxNow = capsuleModel ? entity.capsuleTopPx() : kind.topPx(entity.stageMask());
            float originPx = capsuleModel ? entity.capsuleCenterPx() : centerPx;
            float topDy = (topPxNow - originPx) / 16.0F;
            renderCanopy(poseStack, buffer, topDy, Math.min(1.0F, Math.max(fill, 0.55F)), packedLight, chuteLanded);
        }
        poseStack.popPose();
    }

    /**
     * 主世界实体尾焰：贴图光斑（相机朝向 billboard）+ 粒子（由实体客户端 tick 生成）。
     *
     * <p>光斑位置来自 {@link RocketPlume#buildSprites}（模型像素坐标），按当前 poseStack 帧转换到
     * 箭体局部坐标（1 格 = 16px，Y 以视觉重心为原点），再面向相机摆放；叠加发光用 eyes 渲染层，
     * 烟尘用半透明发光层。喷口/扩张随环境压力比连续变化（见 {@link RocketPlume#expansion}）。</p>
     */
    private static void renderPlume(LunarRocketEntity entity, RocketKind kind, float centerPx,
                                    PoseStack poseStack, MultiBufferSource buffer, float partialTick) {
        renderPlume(entity, kind, centerPx, poseStack, buffer, partialTick, false, false);
    }

    private static void renderPlume(LunarRocketEntity entity, RocketKind kind, float centerPx,
                                    PoseStack poseStack, MultiBufferSource buffer, float partialTick,
                                    boolean payloadOnly, boolean capsuleOnly) {
        if (entity.isDebris() || !entity.burning()) {
            return;
        }
        int mask = entity.stageMask();
        if (RocketPlume.activeEngineIndex(mask) < 0) {
            return;
        }
        float th = entity.throttle() / 100.0F;
        if (th <= 0.015F) {
            return;
        }
        PlanetAtmosphere atmo = PlanetAtmosphere.byDimensionId(
                entity.level().dimension().location().toString());
        double pressure = atmo.pressureRatio(Math.max(0.0, entity.altM()));
        float tsec = (entity.level().getGameTime() + partialTick) / 20.0F;
        RocketPlume.buildSprites(kind, mask, pressure, th, tsec, PLUME_SPRITES,
                payloadOnly, capsuleOnly, entity.fuelType());
        if (PLUME_SPRITES.isEmpty()) {
            return;
        }
        // 相机在当前 poseStack 帧（箭体局部系）中的位置：视图空间里相机在原点，乘逆矩阵即得
        Matrix4f inv = new Matrix4f(poseStack.last().pose()).invert();
        Vector3f camLocal = inv.transformPosition(new Vector3f(0.0F, 0.0F, 0.0F));
        PoseStack.Pose pose = poseStack.last();
        VertexConsumer glow = buffer.getBuffer(RenderType.eyes(PLUME_TEX_ADD));
        VertexConsumer smoke = null;
        // 2026-12-27 统一坐标：GeckoLib 模型把 raw X 镜像（local = -raw/16），z 不镜像（local = raw/16），
        // 尾焰光斑同为 raw 模型坐标。整箭/分段 raw 轴心 (-8,-8) → 本地 (+0.5,-0.5)；
        // 着陆器/返回舱（proton_*_landed / *_return）raw 轴心 (+8,-8) → 渲染分支平移 (0.5, ·, 0.5)
        // 后几何中心落在本地 (0,0)，这里同样 +0.5（x/z 都要，原只补 x 导致尾焰偏 z 半格）。
        boolean moduleModel = kind == RocketKind.PROTON && (payloadOnly || capsuleOnly);
        for (RocketPlume.Sprite s : PLUME_SPRITES) {
            float lx = (float) (-s.x / 16.0) + (moduleModel ? 0.5F : 0.0F);
            float ly = (float) ((s.y - centerPx) / 16.0);
            float lz = (float) (s.z / 16.0) + (moduleModel ? 0.5F : 0.0F);
            float dx = camLocal.x - lx, dy = camLocal.y - ly, dz = camLocal.z - lz;
            float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (len < 1.0E-4F) {
                continue;
            }
            dx /= len;
            dy /= len;
            dz /= len;
            // right = normalize(cross(viewDir, up))；视线接近竖直时换一个参考轴
            float ux = 0.0F, uy = 1.0F, uz = 0.0F;
            if (Math.abs(dy) > 0.98F) {
                ux = 1.0F;
                uy = 0.0F;
            }
            float rx = dy * uz - dz * uy;
            float ry = dz * ux - dx * uz;
            float rz = dx * uy - dy * ux;
            float rl = (float) Math.sqrt(rx * rx + ry * ry + rz * rz);
            if (rl < 1.0E-5F) {
                continue;
            }
            rx /= rl;
            ry /= rl;
            rz /= rl;
            // up2 = cross(right, viewDir)
            float a2x = ry * dz - rz * dy;
            float a2y = rz * dx - rx * dz;
            float a2z = rx * dy - ry * dx;
            float cr = (float) Math.cos(s.roll), sr = (float) Math.sin(s.roll);
            float hwB = s.hw / 16.0F, hhB = s.hh / 16.0F;
            float rX = (rx * cr + a2x * sr) * hwB, rY = (ry * cr + a2y * sr) * hwB, rZ = (rz * cr + a2z * sr) * hwB;
            float uX = (-rx * sr + a2x * cr) * hhB, uY = (-ry * sr + a2y * cr) * hhB, uZ = (-rz * sr + a2z * cr) * hhB;
            int ai = Math.max(0, Math.min(255, (int) (s.a * 255.0F)));
            int ri, gi, bi;
            VertexConsumer vc;
            if (s.additive) {
                // 加法层：预乘贴图 + 颜色乘光斑 alpha（等价虚空软件光栅 additive: tr*ca）
                ri = Math.max(0, Math.min(255, (int) (s.r * s.a * 255.0F)));
                gi = Math.max(0, Math.min(255, (int) (s.g * s.a * 255.0F)));
                bi = Math.max(0, Math.min(255, (int) (s.b * s.a * 255.0F)));
                ai = 255;
                vc = glow;
            } else {
                ri = Math.max(0, Math.min(255, (int) (s.r * 255.0F)));
                gi = Math.max(0, Math.min(255, (int) (s.g * 255.0F)));
                bi = Math.max(0, Math.min(255, (int) (s.b * 255.0F)));
                if (smoke == null) {
                    smoke = buffer.getBuffer(RenderType.entityTranslucentEmissive(PLUME_TEX));
                }
                vc = smoke;
            }
            // 2026-12-24 修复：原顶点序在相机侧是顺时针（背面），RenderType.eyes 默认背面剔除 → 整片尾焰完全不可见；
            // 改为逆时针 BL→BR→TR→TL（r 轴反向），贴图 UV 对应转正。
            plumeVertex(vc, pose, lx + rX - uX, ly + rY - uY, lz + rZ - uZ, 0.0F, 1.0F, ri, gi, bi, ai, dx, dy, dz);
            plumeVertex(vc, pose, lx - rX - uX, ly - rY - uY, lz - rZ - uZ, 1.0F, 1.0F, ri, gi, bi, ai, dx, dy, dz);
            plumeVertex(vc, pose, lx - rX + uX, ly - rY + uY, lz - rZ + uZ, 1.0F, 0.0F, ri, gi, bi, ai, dx, dy, dz);
            plumeVertex(vc, pose, lx + rX + uX, ly + rY + uY, lz + rZ + uZ, 0.0F, 0.0F, ri, gi, bi, ai, dx, dy, dz);
        }
    }

    private static void plumeVertex(VertexConsumer vc, PoseStack.Pose pose,
                                    float x, float y, float z, float u, float v,
                                    int r, int g, int b, int a, float nx, float ny, float nz) {
        vc.addVertex(pose, x, y, z)
                .setColor(r, g, b, a)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT)
                .setNormal(pose, nx, ny, nz);
    }

    /** 绘制对接在 leader 顶部对接口上的 follower（绕对接口翻转 180°，鼻锥/对接口对接，箭体朝上倒扣）。 */
    private void renderDockedPartner(LunarRocketEntity entity, RocketKind kind, float centerPx,
                                     PoseStack poseStack, MultiBufferSource buffer, float entityYaw,
                                     float partialTick, int packedLight) {
        int pmask = entity.dockPartnerMask();
        if (pmask == 0) {
            return;
        }
        RocketKind pkind = RocketKind.PROTON; // 只有质子号（火星/金星载荷）有对接口
        SegmentRenderer[] psegs = segmentsFor(pkind, entity.dockPartnerVariant());
        RocketKind.StageDef[] pstages = pkind.stages();
        float leaderTopDy = (kind.topPx(entity.stageMask()) - centerPx) / 16.0F;
        float pCenter = pkind.centerPx(pmask);
        float pPortRel = (pkind.topPx(pmask) - pCenter) / 16.0F;
        poseStack.pushPose();
        poseStack.translate(0.0D, leaderTopDy, 0.0D);       // leader 对接口位置（箭体顶部）
        poseStack.mulPose(Axis.XP.rotationDegrees(180.0F)); // 翻转 180°：两箭对接口对接口、倒扣
        poseStack.translate(0.0D, -pPortRel, 0.0D);          // 让 follower 的对接口也落到原点
        for (int i = 0; i < pstages.length; i++) {
            RocketKind.StageDef sp = pstages[i];
            if ((pmask & sp.bit()) == 0) {
                continue;
            }
            poseStack.pushPose();
            float dy = (sp.offsetPx() - pCenter) / 16.0F;
            if (dy != 0.0F) {
                poseStack.translate(0.0D, dy, 0.0D);
            }
            psegs[i].render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);
            poseStack.popPose();
        }
        poseStack.popPose();
    }

    /**
     * 绘制三渲二风格的伞衣半球（顶点胶囊 + 橙白戈片）：伞衣位于剩余箭体顶部上方，
     * 随充气比例从小到大展开；伞绳用 8 条细长浅色面片连接到舱顶，未充气（真空）不绘制。
     */
    private static void renderCanopy(PoseStack poseStack, MultiBufferSource buffer, float topDy,
                                     float fill, int packedLight, boolean collapsed) {
        // 2026-12-23 用户定稿：登月火箭落地伞改用质子号同款方形阶梯伞衣（原程序化半球圆形伞废除）。
        // 质子号 chute 模型：方形阶梯层层收口、每层封顶、层间紧贴无缝；这里按同样比例/配色程序化绘制，
        // 同时用于登月火箭与质子号主世界实体，保证「同款」。
        float grow = collapsed ? 1.0F : (0.35F + 0.65F * fill);
        float half0 = collapsed ? 1.9F : 2.25F * grow;           // 底层伞衣半宽（质子号 72px≈4.5 格）
        float gap = collapsed ? 0.05F : (0.45F + 0.75F * (1.0F - fill));
        float baseY = topDy + gap;
        float totalH = collapsed ? 0.22F : 1.25F * grow;
        float droopX = collapsed ? 0.9F : 0.0F;
        VertexConsumer vc = buffer.getBuffer(RenderType.entityCutoutNoCull(PARACHUTE_TEX));
        PoseStack.Pose pose = poseStack.last();
        float[] ws = { half0, half0 * 0.93F, half0 * 0.80F, half0 * 0.65F, half0 * 0.48F, half0 * 0.30F, half0 * 0.10F };
        float[] hfrac = { 0.24F, 0.22F, 0.22F, 0.16F, 0.10F, 0.06F };
        // 白色/橙色小块 UV（parachute.png 8px 方格）：u0,v0,u1,v1
        float[] uw = { 0.015F, 0.13F, 0.105F, 0.215F };
        float[] uo = { 0.14F, 0.13F, 0.23F, 0.215F };
        float y = baseY;
        for (int t = 0; t < ws.length; t++) {
            float w = ws[t];
            float h = (t < hfrac.length) ? totalH * hfrac[t] : 0.0F;
            float y1 = y + h;
            float[] uv = (t % 2 == 0) ? uw : uo;
            // 四壁：每面一整块，层高紧贴；法线向外
            emitSquareWall(vc, pose, droopX, y, y1, w, uv[0], uv[1], uv[2], uv[3], packedLight);
            if (t + 1 < ws.length) {
                float wn = ws[t + 1];
                // 顶部封顶：外圈到下一层根部的环形水平面（实心环带，无洞；层间紧贴）
                emitSquareCapRing(vc, pose, droopX, y1, w, wn, uv[0], uv[1], uv[2], uv[3], packedLight);
                y = y1;
            }
        }
        // 最顶层实心封顶（无开孔）
        float wTop = ws[ws.length - 1];
        float yTop = baseY + totalH;
        float[] uvt = uw;
        emitSquareCap(vc, pose, droopX, yTop, wTop, uvt[0], uvt[1], uvt[2], uvt[3], packedLight);
        // 伞绳：8 条细带从底层伞沿 8 点连到箭体顶部
        float attachY = topDy + 0.08F;
        float rimY = baseY + 0.02F;
        for (int k = 0; k < 8; k++) {
            double a = k * Math.PI / 4.0;
            float cx = (float) Math.cos(a), sz = (float) Math.sin(a);
            // 方形伞沿点：角点用 (±w,±w)，边中点用 (±w,0)/(0,±w)
            float ex = Math.abs(cx) > 0.7F ? Math.signum(cx) * ws[0] : 0.0F;
            float ez = Math.abs(sz) > 0.7F ? Math.signum(sz) * ws[0] : 0.0F;
            if (Math.abs(ex) < 0.01F) { ex = cx * ws[0]; }
            if (Math.abs(ez) < 0.01F) { ez = sz * ws[0]; }
            // 角点修正到方角
            if (Math.abs(cx) > 0.7F && Math.abs(sz) > 0.7F) { ex = Math.signum(cx) * ws[0]; ez = Math.signum(sz) * ws[0]; }
            else if (Math.abs(cx) > 0.7F) { ex = Math.signum(cx) * ws[0]; ez = 0.0F; }
            else { ex = 0.0F; ez = Math.signum(sz) * ws[0]; }
            float px = droopX + ex, pz = ez;
            float wdt = 0.045F;
            float wx = -pz / Math.max(0.001F, (float) Math.hypot(px - droopX, pz)) * wdt;
            float wz = (px - droopX) / Math.max(0.001F, (float) Math.hypot(px - droopX, pz)) * wdt;
            float ax = 0.25F * cx, az = 0.25F * sz;
            float ax2 = 0.25F * cx * (Math.abs(cx) > 0.7F ? 1.0F : 0.2F);
            float az2 = 0.25F * sz * (Math.abs(sz) > 0.7F ? 1.0F : 0.2F);
            canopyVertex(vc, pose, px - wx, rimY, pz - wz, 0.02F, 0.98F, cx, 0.2F, sz, packedLight);
            canopyVertex(vc, pose, px + wx, rimY, pz + wz, 0.08F, 0.98F, cx, 0.2F, sz, packedLight);
            canopyVertex(vc, pose, ax2 + wx * 0.25F, attachY, az2 + wz * 0.25F, 0.08F, 0.90F, cx, 0.2F, sz, packedLight);
            canopyVertex(vc, pose, ax2 - wx * 0.25F, attachY, az2 - wz * 0.25F, 0.02F, 0.90F, cx, 0.2F, sz, packedLight);
        }
    }

    /** 方形伞单层外壁（四面，底/顶 y0→y1，半宽 w；法线朝外）。 */
    private static void emitSquareWall(VertexConsumer vc, PoseStack.Pose pose, float ox,
                                       float y0, float y1, float w,
                                       float u0, float v0, float u1, float v1, int light) {
        // 四面分别画出（每面法线沿轴）
        // +z 面
        quad(vc, pose, ox - w, y0, w, ox + w, y0, w, ox + w, y1, w, ox - w, y1, w, u0, v0, u1, v1, 0, 0, 1, light);
        // -z 面
        quad(vc, pose, ox + w, y0, -w, ox - w, y0, -w, ox - w, y1, -w, ox + w, y1, -w, u0, v0, u1, v1, 0, 0, -1, light);
        // +x 面
        quad(vc, pose, ox + w, y0, w, ox + w, y0, -w, ox + w, y1, -w, ox + w, y1, w, u0, v0, u1, v1, 1, 0, 0, light);
        // -x 面
        quad(vc, pose, ox - w, y0, -w, ox - w, y0, w, ox - w, y1, w, ox - w, y1, -w, u0, v0, u1, v1, -1, 0, 0, light);
    }

    /** 方形环带水平面（外半宽 wo → 内半宽 wi），位于 y，四块梯形板，封住阶梯层间口。 */
    private static void emitSquareCapRing(VertexConsumer vc, PoseStack.Pose pose, float ox, float y,
                                          float wo, float wi, float u0, float v0, float u1, float v1, int light) {
        if (wi < 0.001F) { emitSquareCap(vc, pose, ox, y, wo, u0, v0, u1, v1, light); return; }
        // +z 侧（z=wo 到 z=wi，x 宽 wo→wi）
        quad(vc, pose, ox - wo, y, wo, ox + wo, y, wo, ox + wi, y, wi, ox - wi, y, wi, u0, v0, u1, v1, 0, 1, 0, light);
        // -z 侧
        quad(vc, pose, ox + wo, y, -wo, ox - wo, y, -wo, ox - wi, y, -wi, ox + wi, y, -wi, u0, v0, u1, v1, 0, 1, 0, light);
        // +x 侧
        quad(vc, pose, ox + wo, y, wo, ox + wo, y, -wo, ox + wi, y, -wi, ox + wi, y, wi, u0, v0, u1, v1, 0, 1, 0, light);
        // -x 侧
        quad(vc, pose, ox - wo, y, -wo, ox - wo, y, wo, ox - wi, y, wi, ox - wi, y, -wi, u0, v0, u1, v1, 0, 1, 0, light);
    }

    /** 方形实心封顶（半宽 w 的整块水平方板）。 */
    private static void emitSquareCap(VertexConsumer vc, PoseStack.Pose pose, float ox, float y, float w,
                                      float u0, float v0, float u1, float v1, int light) {
        if (w < 0.02F) { return; }
        quad(vc, pose, ox - w, y, w, ox + w, y, w, ox + w, y, -w, ox - w, y, -w, u0, v0, u1, v1, 0, 1, 0, light);
    }

    private static void quad(VertexConsumer vc, PoseStack.Pose pose,
                             float x0, float y0, float z0, float x1, float y1, float z1,
                             float x2, float y2, float z2, float x3, float y3, float z3,
                             float u0, float v0, float u1, float v1,
                             float nx, float ny, float nz, int light) {
        canopyVertex(vc, pose, x0, y0, z0, u0, v1, nx, ny, nz, light);
        canopyVertex(vc, pose, x1, y1, z1, u1, v1, nx, ny, nz, light);
        canopyVertex(vc, pose, x2, y2, z2, u1, v0, nx, ny, nz, light);
        canopyVertex(vc, pose, x3, y3, z3, u0, v0, nx, ny, nz, light);
    }

    private static void canopyVertex(VertexConsumer vc, PoseStack.Pose pose,
                                     float x, float y, float z, float u, float v,
                                     float nx, float ny, float nz, int light) {
        vc.addVertex(pose, x, y, z)
                .setColor(255, 255, 255, 255)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light)
                .setNormal(pose, nx, ny, nz);
    }

    /** 单段渲染器：一段模型 + 发光层 + 舱内骨骼裁剪。 */
    private static final class SegmentRenderer extends GeoEntityRenderer<LunarRocketEntity> {

        private final RocketKind.StageDef spec;
        private final LunarSegmentModel segmentModel;

        /** 舱内第一人称过滤：本段是否含载人舱骨骼（cabin / cabin_shell）。 */
        private final boolean cabinFilter;
        /** 2026-12-23：实体飞行也不渲染所有外挂模块模型（骨骼名含 mount 的模块挂载，落月构型 gear_mount 着陆腿除外）。 */
        private final boolean hideModuleMounts;
        /** 返回舱模型（*_return）自带静态伞衣/伞绳骨骼：渲染时跳过，伞衣统一由程序化 canopy 表现。 */
        private final boolean hideChuteBones;

        SegmentRenderer(EntityRendererProvider.Context context, RocketKind.StageDef spec, int variant) {
            this(context, spec, variant, spec.modelId(variant), spec.cabin());
        }

        SegmentRenderer(EntityRendererProvider.Context context, RocketKind.StageDef spec, int variant,
                        String modelId, boolean cabinFilter) {
            this(context, spec, variant, modelId, cabinFilter, modelId);
        }

        /** 2026-12-24：模型几何与贴图/发光遮罩分离（无逃逸塔整箭沿用 assembled 图集）。 */
        SegmentRenderer(EntityRendererProvider.Context context, RocketKind.StageDef spec, int variant,
                        String modelId, boolean cabinFilter, String textureModelId) {
            super(context, new LunarSegmentModel(modelId, textureModelId));
            this.spec = spec;
            this.cabinFilter = cabinFilter;
            this.hideModuleMounts = !"lunar_rocket_landed".equals(modelId);
            this.hideChuteBones = modelId != null && (modelId.endsWith("_return")
                    || modelId.contains("escape_capsule") || "lunar_rocket".equals(modelId));
            this.segmentModel = (LunarSegmentModel) this.getGeoModel();
            this.shadowRadius = 0.0F;
            this.addRenderLayer(new GlowLayer(this, this.segmentModel.glowResource()));
        }

        @Override
        protected void applyRotations(LunarRocketEntity animatable, PoseStack poseStack, float ageInTicks,
                                      float bodyYaw, float partialTick, float scale) {
            // 整箭偏航 + 俯仰倾斜统一由外层 LunarRocketRenderer.render 绕实体原点做（一次刚体旋转）。
            // 这里不复用 GeoEntityRenderer 的实现：它只对 LivingEntity 取 yaw，非生物实体 bodyYaw=0 会恒定转 180°。
            // 保持空实现，分段只做「沿箭体轴平移 offset」，不再各自旋转。
        }

        ResourceLocation textureLocation() {
            return this.segmentModel.textureResource();
        }

        @Override
        public void renderRecursively(PoseStack poseStack, LunarRocketEntity animatable, GeoBone bone,
                                      RenderType renderType, MultiBufferSource bufferSource, VertexConsumer buffer,
                                      boolean isReRender, float partialTick, int packedLight, int packedOverlay,
                                      int colour) {
            if (this.hideModuleMounts && bone.getName() != null && bone.getName().contains("mount")) {
                return;
            }
            if (this.hideChuteBones && bone.getName() != null
                    && ("chute".equals(bone.getName()) || bone.getName().startsWith("cord_"))) {
                return;
            }
            if (this.cabinFilter
                    && LunarRocketRenderer.cabinView(animatable)
                    && !isCabinBone(bone)) {
                // 注意：setHidden(true) 会连带 setChildrenHidden(true) 隐藏整棵子树。
                // 舱段的骨骼树里 cabin/cabin_shell 挂在祖先 body 下，
                // 若直接对 root/body 调 setHidden(true)，cabin 也会被一起藏掉（第一人称一片空白）。
                // 正确做法：只隐藏该骨骼自己的立方体（setHidden=true），若子树里还挂着 cabin/cabin_shell
                // 则把 childrenHidden 复位成 false 继续往子骨递归，不相关分支整棵隐藏。
                boolean keepSubtree = containsCabinBone(bone);
                boolean wasHidden = bone.isHidden();
                boolean wasHidingChildren = bone.isHidingChildren();
                bone.setHidden(true);
                bone.setChildrenHidden(!keepSubtree);
                super.renderRecursively(poseStack, animatable, bone, renderType, bufferSource, buffer,
                        isReRender, partialTick, packedLight, packedOverlay, colour);
                bone.setHidden(wasHidden);
                bone.setChildrenHidden(wasHidingChildren);
            } else {
                super.renderRecursively(poseStack, animatable, bone, renderType, bufferSource, buffer,
                        isReRender, partialTick, packedLight, packedOverlay, colour);
            }
        }

        /** 舱内视角下要保留的骨骼（与 unbound SeatCabinLayer 一致）。 */
        private static boolean isCabinBone(GeoBone bone) {
            String name = bone.getName();
            return "cabin".equals(name) || "cabin_shell".equals(name);
        }

        /** 该骨骼子树里是否包含 cabin / cabin_shell（含其祖先链，祖先只隐藏自身立方体、保留向下递归）。 */
        private static boolean containsCabinBone(GeoBone bone) {
            if (isCabinBone(bone)) {
                return true;
            }
            for (GeoBone child : bone.getChildBones()) {
                if (containsCabinBone(child)) {
                    return true;
                }
            }
            return false;
        }
    }

    /** 发光层：用 {@code *_glowmask.png} 走全亮 {@link RenderType#eyes} 再画一遍（引擎灯/舱窗/刻线）。 */
    private static final class GlowLayer extends GeoRenderLayer<LunarRocketEntity> {

        private final ResourceLocation glowTexture;

        GlowLayer(GeoRenderer<LunarRocketEntity> renderer, ResourceLocation glowTexture) {
            super(renderer);
            this.glowTexture = glowTexture;
        }

        @Override
        public void render(PoseStack poseStack, LunarRocketEntity animatable, BakedGeoModel bakedModel,
                           RenderType renderType, MultiBufferSource bufferSource, VertexConsumer buffer,
                           float partialTick, int packedLight, int packedOverlay) {
            RenderType glow = RenderType.eyes(this.glowTexture);
            getRenderer().reRender(bakedModel, poseStack, bufferSource, animatable, glow,
                    bufferSource.getBuffer(glow), partialTick, LightTexture.FULL_BRIGHT,
                    OverlayTexture.NO_OVERLAY,
                    getRenderer().getRenderColor(animatable, partialTick, packedLight).argbInt());
        }
    }
}
