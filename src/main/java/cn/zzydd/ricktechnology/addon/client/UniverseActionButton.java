package cn.zzydd.ricktechnology.addon.client;

import com.mojang.blaze3d.systems.RenderSystem;
import cn.zzydd.mcmod.rick_technology.client.api.UnavailableIcon;
import cn.zzydd.mcmod.rick_technology.client.screen.ConsoleAppearance;
import cn.zzydd.mcmod.rick_technology.client.screen.PortalConsole.TabIcon;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import java.util.function.Supplier;

/** Native row buttons; their labels remain available to tooltips and narration. */
final class UniverseActionButton extends PanelIconButton {
    static final int SIZE=18, STEP=19;
    enum Icon { STAR_OFF, STAR_ON, SHARE, CONFIRM, OPEN, BLOCKED }
    private static final ResourceLocation SHARE = new ResourceLocation("rick_technology_addon","textures/gui/universe_share.png");
    private static final ResourceLocation STARS = new ResourceLocation("rick_technology_addon","textures/gui/waypoint_stars.png");
    private final Supplier<Icon> icon;

    UniverseActionButton(int x,int y,Component label,Supplier<Icon> icon,Runnable action) {
        super(x,y,SIZE,SIZE,label,button -> action.run());
        this.icon=icon;
        setTooltip(Tooltip.create(label));
    }

    /** Both ☆ and ★ share one pentagram outline, independent of the active font pack. */
    static void drawStar(GuiGraphics g,int x,int y,int width,int height,boolean selected,boolean active) {
        if(ConsoleAppearance.glass()){
            int size=Math.min(width,height)-2;
            glassIcon(g,selected?ConsoleIcons.FAVORITED:ConsoleIcons.FAVORITE,x+(width-size)/2,y+(height-size)/2,size,active);
            return;
        }
        int size=Math.min(width,height)-2;
        boolean blended=org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_BLEND);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        if(!active)g.setColor(1,1,1,.5f);
        try {
            g.blit(STARS,x+(width-size)/2,y+(height-size)/2,size,size,selected?64f:0f,0f,64,64,128,64);
        } finally {
            if(!active)g.setColor(1,1,1,1);
            if(!blended)RenderSystem.disableBlend();
        }
    }

    @Override public void renderString(GuiGraphics g,Font font,int color) {
        switch(icon.get()) {
            case STAR_OFF -> drawStar(g,getX(),getY(),width,height,false,active);
            case STAR_ON -> drawStar(g,getX(),getY(),width,height,true,active);
            case SHARE -> {
                if(ConsoleAppearance.glass()){
                    glassIcon(g,ConsoleIcons.SHARE,getX()+1,getY()+1,16,active);
                    break;
                }
                float shade=active?1f:.5f;
                g.setColor(shade,shade,shade,1);
                try { g.blit(SHARE,getX()+1,getY()+1,0,0,16,16,16,16); }
                finally { g.setColor(1,1,1,1); }
            }
            case CONFIRM -> g.drawCenteredString(font,"?",getX()+width/2,getY()+(height-font.lineHeight)/2,0xffff5555);
            case OPEN -> UnavailableIcon.draw(g,getX()+4,getY()+4,active?0xffe4e4e4:0xff777777);
            case BLOCKED -> UnavailableIcon.draw(g,getX()+4,getY()+4,active?0xffff6565:0xff777777);
        }
    }

    private static void glassIcon(GuiGraphics g,TabIcon icon,int x,int y,int size,boolean enabled){
        if(!enabled)g.setColor(.65f,.65f,.65f,.65f);
        try { icon.draw(g,x,y,size,0xffffffff); }
        finally { if(!enabled)g.setColor(1,1,1,1); }
    }
}
