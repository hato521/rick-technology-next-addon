package cn.zzydd.ricktechnology.addon.upgrade;

import cn.zzydd.mcmod.rick_technology.item.PortalFluidItem;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import com.google.gson.JsonObject;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.Level;
import net.minecraftforge.registries.*;

/** Keep the displayed ingredient grid and ordinary shaped recipe wire format, then check each actual bottle. */
public final class FullBottleRecipe extends ShapedRecipe {
    public static final DeferredRegister<RecipeSerializer<?>> SERIALIZERS =
            DeferredRegister.create(ForgeRegistries.RECIPE_SERIALIZERS, RickTechnologyAddon.ID);
    private static final RegistryObject<RecipeSerializer<?>> SERIALIZER =
            SERIALIZERS.register("full_bottle_shaped", FullBottleSerializer::new);

    private FullBottleRecipe(ShapedRecipe template) {
        super(template.getId(), template.getGroup(), template.category(), template.getWidth(), template.getHeight(),
                template.getIngredients(), template.getResultItem(RegistryAccess.EMPTY), template.showNotification());
    }

    @Override
    public boolean matches(CraftingContainer grid, Level level) {
        if (!super.matches(grid, level)) return false;
        for (int i = 0; i < grid.getContainerSize(); i++) {
            var stack = grid.getItem(i);
            if (stack.getItem() instanceof PortalFluidItem bottle && !bottle.isFull(stack)) return false;
        }
        return true;
    }

    /** 原版工作台的 GunUpgradeWarning 只解释同步配方，能否取物仍由服务端 matches 决定。 */
    public BottleIssue workbenchIssue(CraftingContainer grid, Level level, PortalFluidItem fluid) {
        if (getWidth() != 3 || getHeight() != 3 || !super.matches(grid, level)) return null;
        return BottleIssue.inspect(grid, fluid);
    }

    public record BottleIssue(int lowSlots, int highSlots, long missingUses) {
        static BottleIssue inspect(Container grid, PortalFluidItem fluid) {
            if (grid.getContainerSize() != 9) return null;
            int low = 0, high = 0;
            long missing = 0;
            int capacity = fluid.capacity();
            for (int i = 0; i < 9; i++) {
                var stack = grid.getItem(i);
                if (stack.isEmpty() || !stack.is(fluid)) return null;
                // 每次合成每格只取一瓶。降容后超量的一瓶不能抵另一格的缺口。
                int uses = fluid.contents(stack);
                if (uses < capacity) {
                    low |= 1 << i;
                    missing += capacity - uses;
                } else if (uses > capacity) {
                    high |= 1 << i;
                }
            }
            return (low | high) == 0 ? null : new BottleIssue(low, high, missing);
        }
    }

    @Override
    public RecipeSerializer<?> getSerializer() { return SERIALIZER.get(); }

    private static final class FullBottleSerializer extends ShapedRecipe.Serializer {
        @Override
        public ShapedRecipe fromJson(ResourceLocation id, JsonObject json) {
            return new FullBottleRecipe(super.fromJson(id, json));
        }

        @Override
        public ShapedRecipe fromNetwork(ResourceLocation id, FriendlyByteBuf buffer) {
            return new FullBottleRecipe(super.fromNetwork(id, buffer));
        }
    }
}
