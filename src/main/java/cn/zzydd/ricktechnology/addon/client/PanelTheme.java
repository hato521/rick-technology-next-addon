/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 反向引用（改接口/语义时同步核对）：
 * {@code client/TargetScreen.java}、{@code client/UpgradeScreen.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.client;

import net.minecraft.client.gui.GuiGraphics;

/** Exact panel colours from the supplied PortalGunScreen/PortalWaypointListScreen. */
final class PanelTheme {
    static final int FRAME=0xF0131B22, PANEL=0xFF24343D, INSET=0xFF10191E;
    static final int ACCENT=0xFF4F7786, MUTED=0xFFB9CED7, DISABLED=0xFF7C858A;
    private PanelTheme() {}
    static void draw(GuiGraphics graphics,int left,int top,int width,int height) {
        graphics.fill(left,top,left+width,top+height,FRAME);
        graphics.fill(left+3,top+3,left+width-3,top+height-3,PANEL);
        graphics.fill(left+10,top+28,left+width-10,top+30,ACCENT);
    }
}
