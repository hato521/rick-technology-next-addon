package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.client.screen.PortalConsole;
import cn.zzydd.mcmod.rick_technology.client.screen.PortalDashboard;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/** The menu's effective reserve capacity already accounts for every installed, matching enchantment. */
final class ModuleGauges implements PortalDashboard.Layer {
    private static final int HEAT_WIDTH=15;
    private final java.util.function.BooleanSupplier atLimit;
    ModuleGauges(java.util.function.BooleanSupplier atLimit){this.atLimit=atLimit;}
    @Override public int auxiliaryMeterWidth(){return HEAT_WIDTH;}
    @Override public void draw(PortalDashboard panel, GuiGraphics g, Font font, long millis) {
        var values=panel.readings();
        int top=panel.top(),bottom=top+39;
        if(values.capacity()>0 && values.reserve()>0){
            int height=Math.max(1,Math.round(37*Mth.clamp(values.reserve()/(float)values.capacity(),0,1)));
            // Keep a visible bottom-up outline even at the dim end of the 1.8 second pulse.
            double phase=2*Math.PI*(millis%1800)/1800.0;
            int brightness=160+(int)Math.round(95*(1-Math.cos(phase))/2);
            int color=0xFF000000 | brightness<<16 | brightness<<8 | brightness;
            int x=panel.tubeX();
            g.fill(x,bottom-height,x+2,bottom,color);
            g.fill(x+21,bottom-height,x+23,bottom,color);
        }
        int x=panel.auxiliaryX(),w=HEAT_WIDTH;
        boolean locked=values.lockSeconds()>0;
        boolean glass=cn.zzydd.mcmod.rick_technology.client.screen.ConsoleAppearance.glass();
        if(glass) {
            cn.zzydd.mcmod.rick_technology.client.screen.GlassControls.surface(g,x,top,w,bottom-top,4,
                    0xae9dbdc4,0xde152a32,0xdf18282f);
        } else {
            g.fill(x,top,x+w,bottom,PortalConsole.EDGE);
            g.fill(x+2,top+2,x+w-2,bottom-2,PortalConsole.FRAME);
        }
        float intensity=locked?1:Mth.clamp(values.heat()/10000f,0,1);
        if(intensity>0){
            int h=Math.max(1,Math.round(35*intensity)),y=bottom-2-h;
            // The native animated fire sprite follows the resource pack. Drawing it inside the
            // current fill preserves the authoritative height and keeps even full flames inside the glass.
            g.fillGradient(x+2,y,x+w-2,bottom-2,0xFF612D25,0xFF983A26);
            g.blit(x+2,y,0,w-4,h,ModelBakery.FIRE_0.sprite(),
                    1f,Mth.lerp(intensity,.70f,1f),Mth.lerp(intensity,.52f,1f),1f);
        }
        String heat=Component.translatable("gui.rick_technology_addon.panel_heat").getString();
        String reading=locked?values.lockSeconds()+"s":values.heat()/100+"%";
        if(glass) {
            panel.drawMeterText(g,font,heat,x,w,bottom+3,0xFFFFAC86);
            panel.drawMeterText(g,font,reading,x,w,bottom+14,PortalConsole.TEXT);
        } else {
            PortalDashboard.fit(g,font,heat,x-1,bottom+3,20,0xFFFFAC86);
            PortalDashboard.fit(g,font,reading,x-1,bottom+14,20,PortalConsole.TEXT);
        }
    }

    @Override public Component tooltip(PortalDashboard panel,int x,int y) {
        if(y<panel.top() || y>=panel.top()+63)return null;
        var v=panel.readings();
        if(x>=panel.switchX() && x<panel.powerX()-2 && v.capacity()>0)
            return Component.translatable("gui.rick_technology_addon.fluid_reserve_detail",
                    panel.fluid(),panel.fluidCapacity(),v.reserve(),v.capacity());
        if(x<panel.auxiliaryX()-1 || x>=panel.right())return null;
        if(v.lockSeconds()>0)return Component.translatable("gui.rick_technology_addon.heat_locked",v.lockSeconds());
        var reading=Component.translatable("gui.rick_technology_addon.heat",v.heat()/100);
        return atLimit.getAsBoolean()?reading.append(" · ").append(Component.translatable("gui.rick_technology_addon.heat_full")):reading;
    }
}
