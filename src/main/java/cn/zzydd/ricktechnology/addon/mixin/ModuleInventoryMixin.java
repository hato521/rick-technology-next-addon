/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 注入注册见 src/main/resources/rick_technology_addon.mixins.json；方法名、描述符与位置见本类注解。
 * 本类直接引用：
 * {@code upgrade/ModuleClock.java}、{@code phase/VoidPhase.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.upgrade.ModuleClock;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

/** Checkpoint native transfers/saves. ItemStack owns the Forge-compatible tick observation. */
@Mixin(value=Inventory.class,remap=false)
public abstract class ModuleInventoryMixin {
    @Inject(method="m_7407_",at=@At("HEAD"),remap=false)
    private void rtaddon$remove(int slot,int count,CallbackInfoReturnable<ItemStack> ci){ModuleClock.beforeTransfer(((Inventory)(Object)this).getItem(slot));}
    @Inject(method="m_8016_",at=@At("HEAD"),remap=false)
    private void rtaddon$removeAll(int slot,CallbackInfoReturnable<ItemStack> ci){ModuleClock.beforeTransfer(((Inventory)(Object)this).getItem(slot));}
    @Inject(method="m_6836_",at=@At("HEAD"),remap=false)
    private void rtaddon$replace(int slot,ItemStack incoming,CallbackInfo ci){ModuleClock.beforeTransfer(((Inventory)(Object)this).getItem(slot));}
    @WrapOperation(method="m_36026_",at=@At(value="INVOKE",target="Lnet/minecraft/world/item/ItemStack;m_41739_(Lnet/minecraft/nbt/CompoundTag;)Lnet/minecraft/nbt/CompoundTag;"),remap=false)
    private CompoundTag rtaddon$save(ItemStack stack,CompoundTag tag,Operation<CompoundTag> original) {
        return original.call(ModuleClock.forSave(stack),tag);
    }
    @WrapOperation(method="m_36071_",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/player/Player;m_7197_(Lnet/minecraft/world/item/ItemStack;ZZ)Lnet/minecraft/world/entity/item/ItemEntity;"),remap=false)
    private ItemEntity rtaddon$drop(Player player,ItemStack stack,boolean random,boolean retain,Operation<ItemEntity> original) {
        ModuleClock.beforeTransfer(stack);return original.call(player,stack,random,retain);
    }
}
