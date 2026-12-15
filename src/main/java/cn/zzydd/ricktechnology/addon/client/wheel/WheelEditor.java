package cn.zzydd.ricktechnology.addon.client.wheel;

import cn.zzydd.mcmod.rick_technology.client.screen.PortalGunScreen;
import cn.zzydd.mcmod.rick_technology.client.screen.PortalConsole;
import cn.zzydd.mcmod.rick_technology.client.screen.GlassControls;
import cn.zzydd.mcmod.rick_technology.client.screen.GlassMaterial;
import cn.zzydd.mcmod.rick_technology.client.screen.PortalWaypointListScreen;
import cn.zzydd.mcmod.rick_technology.client.api.RickTechnologyClientApi;
import cn.zzydd.mcmod.rick_technology.waypoint.PortalWaypoint;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import cn.zzydd.ricktechnology.addon.network.WheelPackets.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.util.*;

/** An explicit picker writes a layout UUID only. Returning from the list never commits a gun target. */
public final class WheelEditor extends Screen {
    private final PortalGunScreen parent;
    private final int token=WheelInput.nextToken();
    private static WheelEditor current;
    private Layout layout=new Layout(8,false,List.of());
    private List<PortalWaypoint> favorites=List.of(), points=List.of();
    private int page,revision,pressed=-1;
    private double pressX,pressY;
    private boolean dragged,ready;
    private Button minus,plus,prev,next,add,mode;
    private WheelEditor(PortalGunScreen parent){super(Component.translatable("key.rick_technology_addon.waypoint_wheel"));this.parent=parent;}
    public static void install(){
        RickTechnologyClientApi.registerGunSettings((screen,form)->form.page(WheelDraw.text("settings"))
                .action(WheelDraw.text("edit"),WheelDraw.text("edit_tip"),()->open(screen)));
    }
    public static void open(PortalGunScreen parent){
        var editor=new WheelEditor(parent);current=editor;
        Minecraft.getInstance().setScreen(editor);
        AddonNetwork.send(new Open(editor.token,parent.getMenu().hand(),parent.getMenu().containerId));
    }
    static boolean receive(Data data){
        if(current==null || current.token!=data.token())return false;
        if(data.revision()<current.revision)return true;
        current.favorites=data.favorites().waypoints();current.layout=data.layout();current.ready=true;current.refresh();
        return true;
    }
    static void forgetClosedMenu(Minecraft mc) {
        if (current!=null && (mc.player==null || mc.player.containerMenu!=current.parent.getMenu())) current=null;
    }
    private int cx(){return width/2;}
    private int cy(){return (height+9)/2;}
    private int radius(){return Math.max(30,Math.min(126,Math.min(width/3,(height-93)/2)));}
    private int pages(){return WheelDraw.pages(points.size(),layout.capacity());}
    private List<PortalWaypoint> visible(){return WheelDraw.page(points,page,layout.capacity());}
    private void refresh(){
        points=WheelDraw.points(layout,favorites);page=Math.min(pages()-1,page);pressed=-1;
        if(minus!=null){
            minus.active=ready && layout.capacity()>1;plus.active=ready && layout.capacity()<12;
            prev.active=next.active=ready && pages()>1;add.active=ready && !favorites.isEmpty();
            mode.active=ready;mode.setMessage(Component.literal(WheelDraw.text(layout.custom()?"follow":"manual")));
        }
    }
    @Override protected void init(){
        int x=cx();
        minus=button(x-80,23,22,"−",()->capacity(-1));plus=button(x+58,23,22,"+",()->capacity(1));
        prev=button(x-110,23,24,"‹",()->turn(-1));next=button(x+86,23,24,"›",()->turn(1));
        add=button(x-147,height-25,89,WheelDraw.text("add"),()->choose(-1));
        mode=button(x-54,height-25,108,"",()->save(new Layout(layout.capacity(),!layout.custom(),List.of())));
        button(x+58,height-25,89,WheelDraw.text("done"),this::onClose);refresh();
    }
    private Button button(int x,int y,int width,String label,Runnable action){
        return addRenderableWidget(GlassControls.button(x,y,width,18,Component.literal(label),b->action.run()));
    }
    private void capacity(int delta){save(new Layout(layout.capacity()+delta,layout.custom(),layout.order()));}
    private void turn(int step){page=Math.floorMod(page+step,pages());pressed=-1;}
    private void save(Layout changed){
        if(!ready)return;
        layout=changed;refresh();AddonNetwork.send(new Save(token,++revision,changed));
    }
    private List<UUID> visibleOrder(){return new ArrayList<>(points.stream().map(PortalWaypoint::id).toList());}
    private void choose(int slot){
        var purpose=Component.literal(slot<0?WheelDraw.text("add"):WheelDraw.text("slot",slot+1));
        minecraft.setScreen(PortalWaypointListScreen.picker(parent,this,purpose,point->{
            // Adding starts an explicit shortlist. Editing an existing sector preserves its neighbors.
            var ids=!layout.custom() && slot<0 ? new ArrayList<UUID>() : visibleOrder();
            int old=ids.indexOf(point.id());
            if(slot<0){if(old<0)ids.add(point.id());}
            else if(slot<ids.size()){if(old>=0)Collections.swap(ids,old,slot);else ids.set(slot,point.id());}
            save(new Layout(layout.capacity(),true,ids));
        }));
    }
    private int position(double x,double y){
        int local=WheelDraw.editorHit(x-cx(),y-cy(),radius(),visible().size());
        return local<0?-1:page*layout.capacity()+local;
    }
    @Override public boolean mouseClicked(double x,double y,int button){
        if(super.mouseClicked(x,y,button))return true;
        int pos=position(x,y);if(!ready||pos<0)return false;
        if(button==1){var ids=visibleOrder();ids.remove(pos);save(new Layout(layout.capacity(),true,ids));return true;}
        if(button!=0)return false;
        pressed=pos;pressX=x;pressY=y;dragged=false;return true;
    }
    @Override public boolean mouseDragged(double x,double y,int button,double mx,double my){
        if(pressed>=0 && button==0){dragged|=Math.hypot(x-pressX,y-pressY)>4;return true;}
        return super.mouseDragged(x,y,button,mx,my);
    }
    @Override public boolean mouseReleased(double x,double y,int button){
        if(pressed<0 || button!=0)return super.mouseReleased(x,y,button);
        int from=pressed,to=position(x,y);pressed=-1;
        if(to>=0 && dragged && to!=from){var ids=visibleOrder();Collections.swap(ids,from,to);save(new Layout(layout.capacity(),true,ids));}
        else if(!dragged && from==to)choose(to);
        return true;
    }
    @Override public void render(GuiGraphics g,int mx,int my,float partial){
        // Only the settings screen draws these lenses. The in-world wheel shares its usual sectors and hit tests.
        if(cn.zzydd.mcmod.rick_technology.client.screen.ConsoleAppearance.glass()){
            PortalConsole.backdrop(g);
            GlassMaterial.panel(g,cx()-116,3,232,40,10,parent.console().accent,.24f);
            GlassMaterial.panel(g,cx()-151,height-45,302,43,10,parent.console().accent,.24f);
        }else{
            renderBackground(g);
            g.fill(cx()-150,height-43,cx()+150,height-3,0xE7182329);
        }
        g.drawCenteredString(font,title,cx(),8,0xFFE6F1ED);
        g.drawCenteredString(font,WheelDraw.text("capacity",layout.capacity()),cx(),28,0xFFE5E9E8);
        var entries=visible();int hot=WheelDraw.editorHit(mx-cx(),my-cy(),radius(),entries.size());
        if(dragged && pressed>=0 && hot>=0) {
            entries=new ArrayList<>(entries);
            Collections.swap(entries,pressed-page*layout.capacity(),hot);
        }
        WheelDraw.draw(g,cx(),cy(),radius(),entries,hot,page,pages(),true,false,!ready);
        if(dragged && pressed>=0 && pressed<points.size())g.drawString(font,points.get(pressed).name(),mx+6,my-9,0xFFFFDE9D);
        g.drawCenteredString(font,WheelDraw.text("gestures"),cx(),height-39,0xFFBAC9CB);
        super.render(g,mx,my,partial);
    }
    @Override public void onClose(){current=null;AddonNetwork.send(new End(token));minecraft.setScreen(parent);}
    @Override public boolean isPauseScreen(){return false;}
}
