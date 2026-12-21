package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.mcmod.rick_technology.item.UpgradePortalGunRecipe;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.upgrade.GunUpgradeCheck;
import net.minecraft.core.NonNullList;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;

/** 【本体】仅在 UpgradePortalGunRecipe 上覆写继承的两个入口，保留原材料匹配和退壳。 */
@Mixin(value = UpgradePortalGunRecipe.class, remap = false)
abstract class GunUpgradeRecipeMixin extends ShapedRecipe implements GunUpgradeCheck {
    private GunUpgradeRecipeMixin(ResourceLocation id, String group, CraftingBookCategory category,
                                  int width, int height, NonNullList<Ingredient> ingredients, ItemStack result) {
        super(id, group, category, width, height, ingredients, result);
    }

    @Override
    public int rtaddon$checkUpgrade(CraftingContainer grid, Level level) {
        if (!super.matches(grid, level)) return -1;
        return GunUpgradeCheck.atRisk(grid, getResultItem(RegistryAccess.EMPTY));
    }

    @Override
    public boolean matches(CraftingContainer grid, Level level) {
        // 原版在取走结果前就已给出成品。这里让服务端结果格保持为空，普通点击和快移共用。
        int count = rtaddon$checkUpgrade(grid, level);
        if (count > 0 && level != null && !level.isClientSide && Diagnostics.isDetailed()) {
            Diagnostics.debug("GUN_UPGRADE_BLOCKED", "recipe", getId(), "modules", count);
        }
        return count == 0;
    }

    @Override
    public ItemStack assemble(CraftingContainer grid, RegistryAccess access) {
        // 缓存配方的调用方可能在匹配后换入另一把枪。只复核当前实物，不在预览或取物时拆件。
        if (GunUpgradeCheck.atRisk(grid, getResultItem(access)) > 0) return ItemStack.EMPTY;
        return super.assemble(grid, access);
    }
}
