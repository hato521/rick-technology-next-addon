package cn.zzydd.ricktechnology.addon.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/** UpgradeScreen -> UpgradeMenu.TOGGLE_WEAPON -> WeaponService.toggle.
 * Both console views use the same glass control and fit long translations. */
class WeaponToggleButton extends PanelIconButton {
    private Boolean enabled;
    WeaponToggleButton(int x,int y,OnPress press){this(x,y,76,20,press);}
    WeaponToggleButton(int x,int y,int width,int height,OnPress press){super(x,y,width,height,Component.empty(),press);}
    void enabled(boolean value){
        if(enabled!=null&&enabled==value)return;
        enabled=value;setMessage(Component.translatable("gui.rick_technology_addon.weapon_toggle",
            Component.translatable(value?"options.on":"options.off")));
    }
    @Override public void renderString(GuiGraphics graphics,Font font,int color){
        int width=font.width(getMessage());float scale=Math.min(1f,(getWidth()-8f)/Math.max(1,width));
        graphics.pose().pushPose();
        try{
            graphics.pose().translate(getX()+getWidth()/2f,getY()+getHeight()/2f,0);
            graphics.pose().scale(scale,scale,1);
            graphics.drawString(font,getMessage(),-width/2,-font.lineHeight/2,color,true);
        }finally{graphics.pose().popPose();}
    }
}
