/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 注入注册见 src/main/resources/rick_technology_addon.mixins.json；方法名、描述符与位置见本类注解。
 * 本类直接引用：
 * {@code client/GunHeatDisplay.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.client.GunHeatDisplay;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** GUI-only hook: hotbar, inventory and callers using GuiGraphics share this leaf exactly once. */
@Mixin(value=GuiGraphics.class,remap=false)
public abstract class GunHeatIconMixin {
    @Inject(method="m_280405_(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;IIII)V",
        at=@At("HEAD"),remap=false)
    private void rtaddon$heatBackground(LivingEntity entity,Level level,ItemStack stack,int x,int y,int seed,int offset,CallbackInfo ci) {
        GunHeatDisplay.background((GuiGraphics)(Object)this,stack,x,y);
    }
}
