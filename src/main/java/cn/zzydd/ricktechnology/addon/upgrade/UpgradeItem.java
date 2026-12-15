/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code upgrade/UpgradeKind.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code upgrade/OverloadEnchantment.java}、{@code upgrade/UpgradeMenu.java}
 * {@code upgrade/UpgradeRegistry.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.upgrade;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;

public final class UpgradeItem extends Item {
    public final UpgradeKind kind;
    public UpgradeItem(UpgradeKind kind){super(new Properties().stacksTo(1).rarity(Rarity.RARE));this.kind=kind;}
    @Override public void appendHoverText(ItemStack stack,Level level,List<Component> lines,TooltipFlag flag) {
        lines.add(Component.translatable("tooltip.rick_technology_addon.module_install").withStyle(ChatFormatting.GRAY));
        String key=switch(kind){
            case INTERDIMENSIONAL_ANCHOR -> "anchor";
            case LETHAL -> "lethal";
            case DICE -> "dice";
            case VOID -> "void";
            case ANTI_CRUSH -> "anti_crush";
            case GREEN_REAGENT, YELLOW_REAGENT -> "reagent";
        };
        lines.add(Component.translatable("tooltip.rick_technology_addon.module_"+key).withStyle(ChatFormatting.GRAY));
        if (kind==UpgradeKind.DICE) {
            for (String line : List.of("roll", "prizes", "plate", "receipt", "stain", "morty", "rick"))
                lines.add(Component.translatable("tooltip.rick_technology_addon.dice_"+line)
                        .withStyle(line.equals("plate") ? ChatFormatting.GOLD : ChatFormatting.GRAY));
        }
        if(kind==UpgradeKind.GREEN_REAGENT||kind==UpgradeKind.YELLOW_REAGENT){
            lines.add(Component.translatable("tooltip.rick_technology_addon.module_fuel_power").withStyle(ChatFormatting.GOLD));
            lines.add(Component.translatable("tooltip.rick_technology_addon.module_overload").withStyle(ChatFormatting.GRAY));
        }
    }
}
