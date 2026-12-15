package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.weapon.WeaponMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/** Same 11-pixel stencils as the held gun screen. The menu synchronizes the selected physical gun. */
final class WeaponModeButton extends PanelIconButton {
    private WeaponMode mode;
    WeaponModeButton(int x,int y,OnPress press){super(x,y,76,20,Component.empty(),press);}
    void mode(int id){
        WeaponMode next=WeaponMode.fromId(id);
        if(next==mode)return;
        mode=next;
        setMessage(Component.literal("   ").append(Component.translatable(next.translationKey())));
    }
    @Override public void renderWidget(GuiGraphics g,int mouseX,int mouseY,float partial){
        super.renderWidget(g,mouseX,mouseY,partial);
        if(mode==null)return;
        int x=getX()+(getWidth()-Minecraft.getInstance().font.width(getMessage()))/2-1;
        float shade=active?1f:.5f;
        g.setColor(shade,shade,shade,1f);
        try{g.blit(WeaponModeIcons.page(mode).texture(),x,getY()+5,0,0,11,11,11,11);}
        finally{g.setColor(1f,1f,1f,1f);}
    }
}
