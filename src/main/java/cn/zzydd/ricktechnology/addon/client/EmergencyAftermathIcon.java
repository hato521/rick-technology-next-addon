/** 与本体联动：直接复用 ModItems.RICK_PORTAL_GUN 的模型/纹理；只绘制附属状态图标，不改本体素材。
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 反向引用（改接口/语义时同步核对）：
 * {@code emergency/AftermathEffects.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.registry.ModItems;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.EffectRenderingInventoryScreen;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.client.extensions.common.IClientMobEffectExtensions;

/** Registered by the aftermath MobEffect's initializeClient; uses the base mod's unchanged gun model. */
public final class EmergencyAftermathIcon implements IClientMobEffectExtensions {
    private ItemStack icon=ItemStack.EMPTY;

    @Override public boolean renderInventoryIcon(MobEffectInstance effect,EffectRenderingInventoryScreen<?> screen,
            GuiGraphics graphics,int x,int y,int blitOffset) {
        // Forge passes the inventory row top; the native 18px icon starts seven pixels below it.
        render(graphics,x+1,y+8,1f);return true;
    }

    @Override public boolean renderGuiIcon(MobEffectInstance effect,Gui gui,GuiGraphics graphics,
            int x,int y,float z,float alpha) {
        // Forge passes the HUD frame corner. Center our 16px item inside its native 18px icon area.
        render(graphics,x+4,y+4,alpha);return true;
    }

    private void render(GuiGraphics graphics,int x,int y,float alpha) {
        if(icon.isEmpty())icon=new ItemStack(ModItems.RICK_PORTAL_GUN.get());
        graphics.setColor(1f,1f,1f,alpha);
        try {graphics.renderFakeItem(icon,x,y);}
        finally {graphics.setColor(1f,1f,1f,1f);}
        int opacity=Math.max(0,Math.min(255,Math.round(alpha*255)));
        graphics.pose().pushPose();
        try {
            // Item models use a depth offset of 150; the warning must be above the model, like decorations.
            graphics.pose().translate(0,0,200);
            warning(graphics,x+9,y-1,opacity);
        } finally {graphics.pose().popPose();}
    }

    private static void warning(GuiGraphics graphics,int x,int y,int alpha) {
        int red=(alpha<<24)|0xED2424,white=(alpha<<24)|0xFFFFFF;
        for(int row=0;row<8;row++) {
            int half=row==7?4:row/2;
            graphics.fill(x+4-half,y+row,x+5+half,y+row+1,red);
        }
        graphics.fill(x+4,y+2,x+5,y+5,white);
        graphics.fill(x+4,y+6,x+5,y+7,white);
    }
}
