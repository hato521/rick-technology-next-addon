/** 【主附属】由 GunHeatIconMixin/GunHeatReequipMixin 联动黄绿枪图标背景与抬枪判定；蓝枪除外。
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 反向引用（改接口/语义时同步核对）：
 * {@code mixin/GunHeatIconMixin.java}、{@code mixin/GunHeatReequipMixin.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */

package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import java.util.Objects;

/** Client presentation of the server-owned, 0..10000 heat fraction. Never writes gun data. */
public final class GunHeatDisplay {
    public static final String HEAT_TAG="rick_technology_addon:heat";
    private GunHeatDisplay() {}

    public static boolean supported(ItemStack stack) {
        return !stack.isEmpty()&&stack.getItem() instanceof PortalGunItem gun
            &&(gun.tier()==PortalGunTier.RICK||gun.tier()==PortalGunTier.EVIL_MORTY);
    }

    public static int heat(ItemStack stack) {
        if(!supported(stack)||!stack.hasTag()||!stack.getTag().contains(HEAT_TAG,Tag.TAG_INT))return 0;
        return Math.max(0,Math.min(10000,stack.getTag().getInt(HEAT_TAG)));
    }

    /** GuiGraphics' single item-render leaf draws this before the original model and decorations. */
    public static void background(GuiGraphics graphics,ItemStack stack,int x,int y) {
        int heat=heat(stack);if(heat==0)return;
        int alpha=(heat*255+5000)/10000;
        graphics.fill(x,y,x+16,y+16,(alpha<<24)|0xE52222);
    }

    /** Preserve ordinary item, slot, NBT and Forge-capability changes; ignore only our own heat key. */
    public static boolean onlyHeatChanged(ItemStack before,ItemStack after,boolean slotChanged) {
        if(slotChanged||before==after||!supported(before)||before.getItem()!=after.getItem()
                ||before.getCount()!=after.getCount())return false;
        var oldHeat=before.hasTag()?before.getTag().get(HEAT_TAG):null;
        var newHeat=after.hasTag()?after.getTag().get(HEAT_TAG):null;
        if(Objects.equals(oldHeat,newHeat))return false;
        ItemStack oldCopy=before.copy(),newCopy=after.copy();
        oldCopy.removeTagKey(HEAT_TAG);newCopy.removeTagKey(HEAT_TAG);
        // Forge's real ItemStack.matches also compares capabilities; copies retain capability NBT.
        return ItemStack.matches(oldCopy,newCopy);
    }
}
