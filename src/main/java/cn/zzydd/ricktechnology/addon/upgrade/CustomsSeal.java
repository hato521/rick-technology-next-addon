package cn.zzydd.ricktechnology.addon.upgrade;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraftforge.registries.RegistryObject;

/** CitadelResident supplies these at birth. Only ExpeditionService can spend a seal. */
public final class CustomsSeal extends Item {
    public static final RegistryObject<Item> ITEM = UpgradeRegistry.CUSTOMS_SEAL;

    CustomsSeal() { super(new Properties().stacksTo(1)); }

    @Override public void appendHoverText(ItemStack stack, Level level, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable("customs.rt.rule").withStyle(ChatFormatting.GOLD));
        lines.add(Component.translatable("customs.rt.hands").withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("customs.rt.limit").withStyle(ChatFormatting.GREEN));
        lines.add(Component.translatable("customs.rt.cost").withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("customs.rt.inspect").withStyle(ChatFormatting.AQUA));
    }
}
