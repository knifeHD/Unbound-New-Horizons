package me.moltea.newhorizon.mixin;

import liedge.limacore.menu.LimaMenu;
import liedge.limacore.network.sync.DataWatcherHolder;
import liedge.ltxindustries.menu.AutoFabricatorMenu;
import me.moltea.newhorizon.ltx.LTXCircuitMenuSupport;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 精英电路芯片自动装配机的菜单（AutoFabricatorMenu）注册电路号同步 watcher。 */
@Mixin(value = AutoFabricatorMenu.class, remap = false)
public abstract class LTXAutoFabricatorMenuMixin {

    @Inject(method = "defineDataWatchers", at = @At("TAIL"))
    private void nh$registerCircuitWatcher(DataWatcherHolder.DataWatcherCollector collector, CallbackInfo ci) {
        Object ctx = ((LimaMenu<?>) (Object) this).menuContext();
        LTXCircuitMenuSupport.registerWatcher(collector, ctx);
    }
}
