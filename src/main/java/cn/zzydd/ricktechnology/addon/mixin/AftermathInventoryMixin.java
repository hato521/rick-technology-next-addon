/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 注入注册见 src/main/resources/rick_technology_addon.mixins.json；方法名、描述符与位置见本类注解。
 * 本类直接引用：
 * {@code client/ClientAftermath.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.client.ClientAftermath;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.gui.screens.inventory.EffectRenderingInventoryScreen;
import net.minecraft.world.effect.MobEffectInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import java.util.Collection;

/** Linked to ClientAftermath / AftermathEffects: inventory list only; HUD uses native showIcon.
 * 【主附属】局部调整原版背包状态列表，不修改原版药水行为。
 */
@Mixin(value=EffectRenderingInventoryScreen.class,remap=false)
public abstract class AftermathInventoryMixin {
    @ModifyExpressionValue(method="m_280113_",at=@At(value="INVOKE",
        target="Lnet/minecraft/client/player/LocalPlayer;m_21220_()Ljava/util/Collection;"),remap=false)
    private Collection<MobEffectInstance> rtaddon$aftermathList(Collection<MobEffectInstance> original){return ClientAftermath.visible(original);}
}
