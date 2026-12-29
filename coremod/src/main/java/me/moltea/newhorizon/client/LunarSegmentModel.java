package me.moltea.newhorizon.client;

import me.moltea.newhorizon.rocket.LunarRocketEntity;
import me.moltea.newhorizon.rocket.RocketKind;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

/**
 * 火箭某一段的 GeckoLib 模型（每个「型号 × 变体 × 分段」一个实例）。
 *
 * <p>资源全部走 unbound 命名空间下 kubejs 的分段模型（modelId 由 {@link RocketKind.StageDef#modelId(int)} 解析，
 * 登月火箭忽略变体，质子号按变体填 mars / venus）：</p>
 * <ul>
 *   <li>几何：{@code unbound:geo/rocket/<modelId>.geo.json}</li>
 *   <li>贴图：{@code unbound:textures/rocket/<modelId>.png}</li>
 *   <li>动画：{@code unbound:animations/rocket/<modelId>.animation.json}</li>
 *   <li>发光遮罩：{@code unbound:textures/rocket/<modelId>_glowmask.png}</li>
 * </ul>
 */
public final class LunarSegmentModel extends GeoModel<LunarRocketEntity> {

    private final ResourceLocation modelResource;
    private final ResourceLocation textureResource;
    private final ResourceLocation animationResource;
    private final ResourceLocation glowResource;

    public LunarSegmentModel(RocketKind.StageDef spec, int variant) {
        this(spec.modelId(variant));
    }

    /** 直接按模型资源名构造（用于落月构型 lunar_rocket_landed / 返回构型等整体模型）。 */
    public LunarSegmentModel(String modelId) {
        this(modelId, modelId);
    }

    /**
     * 2026-12-24：模型与贴图分离（用于抛离逃逸塔后的质子号整箭 proton_*_assembled_no_tower：
     * 几何用无塔变体，贴图/发光遮罩/动画仍共用整箭 assembled 图集，避免复制大图）。
     */
    public LunarSegmentModel(String modelId, String textureModelId) {
        this.modelResource = ResourceLocation.fromNamespaceAndPath("unbound",
                "geo/rocket/" + modelId + ".geo.json");
        this.textureResource = ResourceLocation.fromNamespaceAndPath("unbound",
                "textures/rocket/" + textureModelId + ".png");
        this.animationResource = ResourceLocation.fromNamespaceAndPath("unbound",
                "animations/rocket/" + textureModelId + ".animation.json");
        this.glowResource = ResourceLocation.fromNamespaceAndPath("unbound",
                "textures/rocket/" + textureModelId + "_glowmask.png");
    }

    public ResourceLocation textureResource() {
        return textureResource;
    }

    public ResourceLocation glowResource() {
        return glowResource;
    }

    @Override
    public ResourceLocation getModelResource(LunarRocketEntity animatable) {
        return modelResource;
    }

    @Override
    public ResourceLocation getTextureResource(LunarRocketEntity animatable) {
        return textureResource;
    }

    @Override
    public ResourceLocation getAnimationResource(LunarRocketEntity animatable) {
        return animationResource;
    }
}
