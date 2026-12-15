package cn.zzydd.ricktechnology.addon.client.wheel;

import cn.zzydd.mcmod.rick_technology.client.waypoint.WaypointColors;
import cn.zzydd.mcmod.rick_technology.client.api.RickTechnologyClientApi;
import cn.zzydd.mcmod.rick_technology.waypoint.PortalWaypoint;
import cn.zzydd.ricktechnology.addon.network.WheelPackets;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.chat.Component;
import org.joml.Matrix4f;
import java.util.*;

/** Only the editor uses the drawn ring as its physical hit area. Both use the same sector centers. */
final class WheelDraw {
    static final double TAU=Math.PI*2, INNER=.45;
    static String text(String key,Object... args) { return Component.translatable("wheel.rick_technology_addon."+key,args).getString(); }
    static List<PortalWaypoint> points(WheelPackets.Layout layout,List<PortalWaypoint> all) {
        if(!layout.custom()) return all;
        Map<UUID,PortalWaypoint> byId=new HashMap<>();
        for(var point:all) byId.put(point.id(),point);
        return layout.order().stream().map(byId::get).filter(Objects::nonNull).toList();
    }
    static int pages(int size,int capacity) { return Math.max(1,(size+capacity-1)/capacity); }
    static List<PortalWaypoint> page(List<PortalWaypoint> all,int p,int cap) {
        int start=Math.min(all.size(),p*cap);
        return all.subList(start,Math.min(start+cap,all.size()));
    }
    static int editorHit(double x,double y,int radius,int count) {
        double distance=Math.hypot(x,y);
        return distance<radius*INNER || distance>radius ? -1 : WheelAim.sector(x,y,count);
    }
    static int hudRadius(int w,int h) {return Math.max(32,Math.min(155, Math.min(w*43/100,h*44/100)));}

    static void draw(GuiGraphics g,int x,int y,int radius,List<PortalWaypoint> points,int hot,
                     int page,int pages,boolean editor,boolean locked,boolean loading) {
        int n=points.size(), inner=(int)(radius*INNER);
        g.flush();
        RenderSystem.enableBlend();RenderSystem.defaultBlendFunc();RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder buf=Tesselator.getInstance().getBuilder();
        buf.begin(VertexFormat.Mode.QUADS,DefaultVertexFormat.POSITION_COLOR);
        Matrix4f mat=g.pose().last().pose();
        band(buf,mat,x,y,0,inner,0,TAU,0x9C071016,0xBB101A20);
        band(buf,mat,x,y,inner-1,inner,0,TAU,0xD9B3C6CD,0xD9B3C6CD);
        for(int i=0;i<n;i++){
            double half=Math.PI/n,center=TAU*i/n;
            double gap=n==1?0:Math.min(.009,half*.035);
            boolean selected=i==hot;
            band(buf,mat,x,y,inner+1,radius,center-half+gap,center+half-gap,
                    selected?0xE9C17B27:0xBE182931,selected?0xA88C5624:0x92101B22);
            band(buf,mat,x,y,inner+1,inner+(selected?4:2),center-half+gap,center+half-gap,
                    selected?0xFFFFE1A1:0xAA8EA4AB,selected?0xFFFFD58A:0xAA8EA4AB);
        }
        BufferUploader.drawWithShader(buf.end());RenderSystem.enableCull();RenderSystem.disableBlend();
        var font=Minecraft.getInstance().font;
        for(int i=0;i<n;i++){
            var point=points.get(i);
            double angle=TAU*i/n, r=radius*.76;
            int lx=x+(int)Math.round(Math.sin(angle)*r),ly=y-(int)Math.round(Math.cos(angle)*r);
            int width=(int)Math.max(14,Math.min(.62*radius,2*r*Math.sin(Math.PI/Math.max(n,2))*.89));
            String title=point.name();
            if(font.width(title)>width) title=font.plainSubstrByWidth(title,Math.max(3,width-font.width("…")))+"…";
            g.fill(lx-4,ly-8,lx+4,ly-6,0xFF000000|WaypointColors.argb(point.color()));
            g.drawCenteredString(font,title,lx,ly-2,i==hot?0xFFFFE3AA:0xFFF2F6F7);
        }
        int room=Math.max(20,inner*2-8);
        if(hot>=0 && hot<n){
            var point=points.get(hot);
            label(g,point.name(),x,y-inner*.52,room,0xFFFFFFFF);
            String place=dimensionName(point);
            if(font.width(place)>room)place=font.plainSubstrByWidth(place,Math.max(1,room-font.width("…")))+"…";
            label(g,place,x,y-inner*.27,room,0xFFB9CBCA);
            label(g,point.x()+"  "+point.y()+"  "+point.z(),x,y+inner*(locked?.25:.035),room,0xFFE7EDEB);
        } else if(n==0) label(g,text(loading?"loading":"empty"),x,y-inner*.26,room,0xFFEEF3F5);
        if(locked) label(g,text("locked"),x,y,room,0xFFFF5151);
        if(pages>1) label(g,text(editor?"preview_page":"page",page+1,pages),x,y+inner*.46,room,0xFFF0DFBB);
        if(!editor) cancelHint(g,x,(int)(y+inner*.70),room);
    }
    /** Keep UUIDs and save paths out of the center label, including before a name reply arrives. */
    private static String dimensionName(PortalWaypoint point){
        var id=point.dimension();
        for(var provider:RickTechnologyClientApi.panelDimensions()){
            var name=provider.label(id);
            if(name!=null)return name.getString();
        }
        var visible=RickTechnologyClientApi.displayDimension(id);
        String path=visible.getPath();
        String key="dimension.rick_technology."+visible.getNamespace()+"."+path.replace('/','.');
        String fallback=path.substring(path.lastIndexOf('/')+1).replace('_',' ');
        String name=Component.translatableWithFallback(key,
                Component.translatableWithFallback(visible.toLanguageKey("dimension"),fallback).getString()).getString();
        return RickTechnologyClientApi.externalSaveDisplayInfo(id)
                .map(info->info.name()+" · "+name).orElse(name);
    }
    private static void cancelHint(GuiGraphics g,int x,int y,int width){
        var font=Minecraft.getInstance().font;String title=text("cancel");int length=font.width(title)+10;
        float scale=Math.min(1f,(float)width/length);
        g.pose().pushPose();g.pose().translate(x,y,0);g.pose().scale(scale,scale,1);
        int left=-length/2;
        g.fill(left,-4,left+6,4,0xFFE7ECEF);
        g.fill(left+1,-3,left+5,3,0xFF24313A);
        g.fill(left+3,-3,left+5,0,0xFFFFD691);
        g.drawString(font,title,left+9,-4,0xFFECF0F2,false);
        g.pose().popPose();
    }
    private static void label(GuiGraphics g,String text,int x,double y,int width,int color) {
        var font=Minecraft.getInstance().font;
        float scale=Math.min(1f,(float)width/Math.max(1,font.width(text)));
        g.pose().pushPose();g.pose().translate(x,y,0);g.pose().scale(scale,scale,1);
        g.drawCenteredString(font,text,0,-4,color);g.pose().popPose();
    }
    private static void band(BufferBuilder b,Matrix4f m,int x,int y,double r0,double r1,double start,double end,int c0,int c1) {
        int steps=Math.max(1,(int)Math.ceil((end-start)*20));
        for(int i=0;i<steps;i++){
            double a=start+(end-start)*i/steps, z=start+(end-start)*(i+1)/steps;
            vertex(b,m,x,y,r0,a,c0);vertex(b,m,x,y,r1,a,c1);vertex(b,m,x,y,r1,z,c1);vertex(b,m,x,y,r0,z,c0);
        }
    }
    private static void vertex(BufferBuilder b,Matrix4f m,int x,int y,double radius,double angle,int argb) {
        b.vertex(m,(float)(x+Math.sin(angle)*radius),(float)(y-Math.cos(angle)*radius),0)
                .color(argb>>16&255,argb>>8&255,argb&255,argb>>>24).endVertex();
    }
    private WheelDraw(){}
}
