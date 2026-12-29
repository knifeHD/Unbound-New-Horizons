package me.moltea.newhorizon.compat;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.function.Supplier;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.registry.NHItems;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;

/**
 * 宇航服毒气过滤模块桥接（纯反射，零 {@code me.moltea.unbound.*} 编译期依赖）。
 *
 * <p>把 coremod 自有的 {@code new_horizoncore:venus_gas_filter} 注册成 unbound
 * 宇航服附加模块（{@code SuitAddons.add}），毒烟伤害判定用 {@code Spacesuit.hasModule}
 * 检查玩家是否装了该模块。unbound 不在时整类静默降级，火山机制照常运行。
 */
public final class VenusSuitModuleBridge {

    public static final String MODULE_ID = "new_horizoncore:venus_gas_filter";
    private static volatile boolean registered = false;
    private static volatile boolean broken = false;
    private static volatile Method hasModuleMethod;
    private static volatile Method wornMethod;

    private VenusSuitModuleBridge() {
    }

    /** 在 common setup 阶段注册模块（物品注册表已冻结，SuitAddons 已初始化）。 */
    public static void onCommonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(VenusSuitModuleBridge::registerModule);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void registerModule() {
        if (registered || broken) {
            return;
        }
        try {
            Class<?> specCls = Class.forName("me.moltea.unbound.api.life.SuitModuleSpec");
            Class<?> protCls = Class.forName("me.moltea.unbound.api.life.SuitProtection");
            Class<?> entryCls = Class.forName("me.moltea.unbound.life.SuitAddons$Entry");
            Class<?> addonsCls = Class.forName("me.moltea.unbound.life.SuitAddons");
            Class<?> suitCls = Class.forName("me.moltea.unbound.api.life.Spacesuit");

            Supplier<?> itemSupplier = NHItems.VENUS_GAS_FILTER::get;
            Method of = specCls.getMethod("of", Supplier.class);
            Object spec = of.invoke(null, itemSupplier);
            Object acid = Enum.valueOf((Class) protCls, "ACID");
            // 防毒份额 1.0，HUD 显示「滤」（1~3 字符）
            Method protects = specCls.getMethod("protects", protCls, float.class);
            protects.invoke(spec, acid, 1.0F);
            Method hud = specCls.getMethod("hud", int.class, String.class);
            hud.invoke(spec, 0x9CA880, "滤");

            ResourceLocation id = ResourceLocation.parse(MODULE_ID);
            Constructor<?> entryCtor = entryCls.getConstructor(ResourceLocation.class, specCls);
            Object entry = entryCtor.newInstance(id, spec);
            Method add = addonsCls.getMethod("add", entryCls);
            add.invoke(null, entry);

            hasModuleMethod = suitCls.getMethod("hasModule", LivingEntity.class, String.class);
            wornMethod = suitCls.getMethod("worn", LivingEntity.class);
            registered = true;
            NewHorizonCore.LOG.info("[venus] 已注册宇航服毒气过滤模块 {}", MODULE_ID);
        } catch (ClassNotFoundException e) {
            // unbound 不在，属预期降级
            broken = true;
        } catch (Throwable e) {
            broken = true;
            NewHorizonCore.LOG.warn("[venus] 宇航服过滤模块注册失败，毒烟防护降级：{}", e.toString());
        }
    }

    /** 玩家是否穿戴宇航服并安装了金星毒气过滤模块。 */
    public static boolean hasFilter(LivingEntity entity) {
        if (entity == null || entity.isSpectator()) {
            return false;
        }
        Method hm = hasModuleMethod;
        Method wn = wornMethod;
        if (hm != null && wn != null) {
            try {
                if (Boolean.TRUE.equals(wn.invoke(null, entity))
                        && Boolean.TRUE.equals(hm.invoke(null, entity, MODULE_ID))) {
                    return true;
                }
            } catch (Throwable ignored) {
                // 静默降级
            }
        }
        // 兜底：未加载到 unbound API 时，检查宇航服装备栏是否携带该物品
        for (var stack : entity.getArmorSlots()) {
            if (stack != null && stack.getItem() == NHItems.VENUS_GAS_FILTER.get()) {
                return true;
            }
        }
        return false;
    }
}
