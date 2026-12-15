package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.client.UniverseVisuals;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** 【主附属】仅包装原版天空绘制的颜色读取。
 * Linked: UniverseVisuals. Not ClientLevel#getSkyColor globally: fog's sky sampling must not tint twice.
 * 1.20.1 SRG names verified against the prepared mapping and actual LevelRenderer bytecode. */
@Mixin(value=LevelRenderer.class, remap=false)
public abstract class UniverseSkyMixin {
    @WrapOperation(method="m_202423_", at=@At(value="INVOKE",
        target="Lnet/minecraft/client/multiplayer/ClientLevel;m_171660_(Lnet/minecraft/world/phys/Vec3;F)Lnet/minecraft/world/phys/Vec3;"), remap=false)
    private Vec3 rtaddon$universeSky(ClientLevel level, Vec3 camera, float partial, Operation<Vec3> original) {
        return UniverseVisuals.sky(level, original.call(level, camera, partial));
    }
}
