package cn.zzydd.ricktechnology.addon.mixin;

import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** WeaponPresentation reads both real native FOVs; no camera/world behavior is replaced.
 * 【主附属】读取原版相机投影，供主附属枪口特效对齐持枪模型。
 */
@Mixin(value=GameRenderer.class,remap=false)
public interface WeaponCameraAccess {
    @Invoker(value="m_109141_",remap=false)
    double rtaddon$weaponFov(Camera camera,float partialTick,boolean changingFov);
}
