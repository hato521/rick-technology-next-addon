package cn.zzydd.ricktechnology.addon.mixin;

import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.CraftingContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** PrimeInvitation requires both the real table and the specific menu's crafting grid. */
@Mixin(value = CraftingMenu.class, remap = false)
public interface PrimeCraftingMenuAccess {
    @Accessor("f_39350_") ContainerLevelAccess rtaddon$table();
    @Accessor("f_39348_") CraftingContainer rtaddon$grid();
}
