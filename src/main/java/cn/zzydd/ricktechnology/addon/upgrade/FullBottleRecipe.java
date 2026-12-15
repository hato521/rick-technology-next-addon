package cn.zzydd.ricktechnology.addon.upgrade;

import cn.zzydd.mcmod.rick_technology.item.PortalFluidItem;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import com.google.gson.JsonObject;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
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
