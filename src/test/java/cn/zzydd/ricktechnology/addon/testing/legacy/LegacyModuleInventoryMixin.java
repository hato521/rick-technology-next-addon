package cn.zzydd.ricktechnology.addon.testing.legacy;

import com.llamalad7.mixinextras.injector.wrapoperation.*;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Negative regression fixture: the exact 1.3.0 selector that fails on Forge's inventory route. */
@Mixin(value=Inventory.class,remap=false)
public abstract class LegacyModuleInventoryMixin {
    @WrapOperation(method="m_36068_",at=@At(value="INVOKE",target="Lnet/minecraft/world/item/ItemStack;m_41666_(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;IZ)V"),remap=false)
    private void rtaddon$moduleTick(ItemStack stack,Level level,Entity entity,int slot,boolean selected,Operation<Void> original) {
        original.call(stack,level,entity,slot,selected);
    }
}
