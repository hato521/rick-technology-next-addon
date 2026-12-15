/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 注入注册见 src/main/resources/rick_technology_addon.mixins.json；方法名、描述符与位置见本类注解。
 * 本类直接引用：
 * {@code client/GunHeatDisplay.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.client.GunHeatDisplay;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.client.ForgeHooksClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Forge still tracks the selected slot and decides reequip for every change other than heat alone. */
@Mixin(value=ForgeHooksClient.class,remap=false)
public abstract class GunHeatReequipMixin {
    @WrapOperation(method="shouldCauseReequipAnimation",
        at=@At(value="INVOKE",target="Lnet/minecraft/world/item/Item;shouldCauseReequipAnimation(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;Z)Z"),remap=false)
    private static boolean rtaddon$ignoreHeatOnly(Item item,ItemStack before,ItemStack after,boolean slotChanged,Operation<Boolean> original) {
        boolean animate=original.call(item,before,after,slotChanged);
        return animate&&!GunHeatDisplay.onlyHeatChanged(before,after,slotChanged);
    }
}
