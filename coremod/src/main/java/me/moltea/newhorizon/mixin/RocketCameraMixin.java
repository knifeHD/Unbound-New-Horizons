package me.moltea.newhorizon.mixin;

import me.moltea.newhorizon.client.LunarSeatClient;
import me.moltea.newhorizon.rocket.LunarRocketEntity;
import me.moltea.newhorizon.rocket.RocketKind;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 骑乘火箭时的舱外环绕相机（按 F5 切到第三人称后生效）。
 *
 * <p>原版第三人称以乘客眼位（舱内座位）为轴后拉 4 格：视角紧贴箭体、容易被外壳内壁挡住。
 * 这里在 {@code Camera.setup} 末尾接管：以火箭几何中心为轴心，按玩家当前视角 yaw/pitch
 * 环绕，距离随火箭高度自适应（登月约 15 格 / 质子号约 24 格），并从轴心向相机做方块遮挡
 * 射线，被地形挡住时自动拉近。第三人称正面（F5 第二次）则放在箭体前方回看。</p>
 */
@Mixin(Camera.class)
public abstract class RocketCameraMixin {

    @Shadow
    protected abstract void setRotation(float yaw, float pitch);

    @Shadow
    protected abstract void setPosition(Vec3 pos);

    @Inject(method = "setup", at = @At("TAIL"))
    private void nh$rocketOrbitCamera(BlockGetter level, Entity entity, boolean detached, boolean thirdPersonReverse,
                                      float partialTick, CallbackInfo ci) {
        if (!(entity.getVehicle() instanceof LunarRocketEntity rocket) || rocket.isDebris()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || entity != mc.player || mc.options == null) {
            return;
        }
        float tilt = rocket.tiltForRender(partialTick);
        if (!detached) {
            // 第一人称舱内：机位直接由箭体「逐帧插值的实体位置 + 倾角 + 偏航」算出座椅眼位——与舱体模型渲染
            // 用同一份插值，相机与舱内模型严格刚性同步。之前相机位置来自乘客实体的骑乘位置（positionRider 每 tick
            // 用未插值的实体位置写入），与模型的插值来源/时序不同，两者差一个 tick 位移并在帧间变化 →
            // 飞行时舱内 20 Hz 上下抖动（火箭本体停掉 rumble 后仍震，2026-12-21 用户实报）。
            int idx = Math.max(0, rocket.getPassengers().indexOf(entity));
            setPosition(rocket.seatEyeInterpolated(idx, partialTick));
            float yawOff = LunarSeatClient.cabinYawOffset(partialTick);
            float pitch = net.minecraft.util.Mth.clamp(entity.getViewXRot(partialTick) + tilt, -90.0F, 90.0F);
            setRotation(entity.getViewYRot(partialTick) + yawOff, pitch);
            return;
        }
        if (mc.options.getCameraType().isFirstPerson()) {
            return;
        }
        float yaw = entity.getViewYRot(partialTick);
        float pitch = entity.getViewXRot(partialTick);
        RocketKind kind = rocket.kind();
        double topBlocks = Math.max(3.0D, kind.topPx(rocket.stageMask()) / 16.0D);
        // 用逐帧插值位置做轴心：之前用 rocket.getY()（每 tick 跳一次的当前值），
        // 相机 20 Hz 阶梯移动而箭体模型逐帧平滑插值 → 相对上下抖动（"上下震动/起飞更厉害"）。
        net.minecraft.world.phys.Vec3 rp = rocket.getPosition(partialTick);
        // 轴心 = 箭体轴中点（随俯仰/偏航刚体旋转）：先 R_x(−tilt) 把 (0, h, 0) 转到倾斜后的局部坐标，
        // 再 R_y(180 − yaw) 转到世界（与 LunarRocketRenderer / seatEyeWorld 完全同一约定）。
        double h = topBlocks * 0.5D;
        double tr = Math.toRadians(tilt);
        double uy = h * Math.cos(tr);
        double uz = -h * Math.sin(tr);
        float yawDeg = net.minecraft.util.Mth.rotLerp(partialTick, rocket.yRotO, rocket.getYRot());
        double th = Math.toRadians(180.0 - yawDeg);
        Vec3 target = new Vec3(rp.x + uz * Math.sin(th), rp.y + uy, rp.z + uz * Math.cos(th));
        double dist = Math.max(9.0D, topBlocks * 0.72D + 5.0D);

        double yr = Math.toRadians(yaw);
        double pr = Math.toRadians(pitch);
        // 玩家视线前向（MC 约定：pitch 正 = 低头）
        double fx = -Math.sin(yr) * Math.cos(pr);
        double fy = -Math.sin(pr);
        double fz = Math.cos(yr) * Math.cos(pr);

        Vec3 dir;
        float camYaw;
        float camPitch;
        if (thirdPersonReverse) {
            // 正面视角：相机在箭体前方回头看
            dir = new Vec3(fx, fy, fz);
            camYaw = yaw + 180.0F;
            camPitch = -pitch;
        } else {
            // 背后环绕：沿视线反方向后退，镜头正对箭体中心
            dir = new Vec3(-fx, -fy, -fz);
            camYaw = yaw;
            camPitch = pitch;
        }

        Vec3 camPos = target.add(dir.scale(dist));
        // 地形遮挡：轴心 → 相机 的方块射线，命中则把相机拉到命中点前
        if (level != null) {
            HitResult hit = level.clip(new ClipContext(target, camPos,
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, entity));
            if (hit.getType() != HitResult.Type.MISS) {
                double hitDist = hit.getLocation().distanceTo(target) - 0.4D;
                if (hitDist < dist) {
                    camPos = target.add(dir.scale(Math.max(1.2D, hitDist)));
                }
            }
        }
        setRotation(camYaw, camPitch);
        setPosition(camPos);
    }
}
