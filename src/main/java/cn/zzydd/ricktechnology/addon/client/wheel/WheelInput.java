package cn.zzydd.ricktechnology.addon.client.wheel;

import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.mcmod.rick_technology.client.screen.WaypointPreview;
import cn.zzydd.mcmod.rick_technology.waypoint.PortalWaypoint;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.client.ClientEvents;
import cn.zzydd.ricktechnology.addon.client.WeaponInput;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import cn.zzydd.ricktechnology.addon.network.WheelPackets.*;
import cn.zzydd.ricktechnology.addon.sound.AddonSounds;
import cn.zzydd.ricktechnology.addon.upgrade.ModuleStore;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.Util;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;
import java.util.List;

@Mod.EventBusSubscriber(modid="rick_technology_addon",value=Dist.CLIENT)
public final class WheelInput {
    public static final KeyMapping KEY=new KeyMapping("key.rick_technology_addon.waypoint_wheel",InputConstants.Type.KEYSYM,-1,"key.categories.rick_technology");
    private static boolean open,spaceHeld,keyHeld,locked;
    private static int swallowed,token,sequence,page,capacity=8,slot;
    private static final WheelAim aim=new WheelAim();
    private static InteractionHand hand;
    private static ItemStack gun=ItemStack.EMPTY;
    private static Object world,connection;
    private static Data cache;
    private static List<PortalWaypoint> points=List.of();
    private static PortalWaypoint preview;
    private static long previewAt;
    private record Pending(Select request,Object connection,Object level,InteractionHand hand,net.minecraft.world.item.Item item,int slot) {}
    private static Pending pending;

    /** GLFW can report release just before an emergency press in the same batch. The normal
     * choice leaves at the next input tick, after physical emergency edges had a chance to preempt it. */
    private static void flushSelection(boolean commit) {
        var next=pending; pending=null;
        if(next==null)return;
        var mc=Minecraft.getInstance();
        if(next.connection()!=mc.getConnection() || mc.getConnection()==null)return;
        if(commit && mc.screen==null && mc.level==next.level() && mc.player!=null && mc.player.isAlive()
                && mc.isWindowActive() && mc.player.getItemInHand(next.hand()).getItem()==next.item()
                && (next.hand()!=InteractionHand.MAIN_HAND || next.slot()==mc.player.getInventory().selected))
            AddonNetwork.send(next.request());
        else AddonNetwork.send(new End(next.request().token()));
    }

    public static void emergencyPressed() { close(false); flushSelection(false); }
    static int nextToken(){return ++sequence;}
    public static boolean active(){return open;}
    public static void receive(Data data){
        if(WheelEditor.receive(data)) {cache=data;connection=Minecraft.getInstance().getConnection();return;}
        if(!open || data.token()!=token) return;
        cache=data;connection=Minecraft.getInstance().getConnection();locked=data.locked();use(data);
    }
    private static void use(Data data){
        capacity=data.layout().capacity();points=WheelDraw.points(data.layout(),data.favorites().waypoints());
        page=Math.min(page,WheelDraw.pages(points.size(),capacity)-1);
    }
    private static boolean begin() {
        var mc=Minecraft.getInstance();var player=mc.player;
        if(player==null || mc.screen!=null || !player.isAlive() || player.isSpectator() || !mc.isWindowActive()) return false;
        hand=player.getMainHandItem().getItem() instanceof PortalGunItem?InteractionHand.MAIN_HAND:InteractionHand.OFF_HAND;
        gun=player.getItemInHand(hand);if(!(gun.getItem() instanceof PortalGunItem))return false;
        if(connection!=mc.getConnection())cache=null;
        connection=mc.getConnection();world=mc.level;slot=player.getInventory().selected;
        flushSelection(true);
        token=nextToken();page=0;aim.reset();open=true;keyHeld=true;locked=ModuleStore.lethalActive(gun);
        points=List.of();if(cache!=null)use(cache);
        WeaponInput.stop();
        if(InputConstants.isKeyDown(mc.getWindow().getWindow(),GLFW.GLFW_KEY_SPACE)) {
            spaceHeld=true;releaseSpaceJump();
        }
        // A hotbar key can precede the wheel within a single vanilla input tick.
        // Send the same selected slot before the server snapshots the held stack.
        mc.getConnection().send(new net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket(slot));
        AddonNetwork.send(new Open(token,hand,-1));return true;
    }
    private static boolean valid() {
        var mc=Minecraft.getInstance();var player=mc.player;
        // The server binds the actual stack. Client inventory synchronization may replace its mirror.
        return player!=null && player.isAlive() && !player.isSpectator() && mc.screen==null && mc.isWindowActive()
                && world==mc.level && (hand!=InteractionHand.MAIN_HAND || slot==player.getInventory().selected)
                && player.getItemInHand(hand).getItem()==gun.getItem();
    }
    private static void close(boolean confirm) {
        if(!open)return;
        var choices=WheelDraw.page(points,page,capacity);
        int hot=aim.selected(choices.size());
        boolean send=confirm && valid() && !locked && !ModuleStore.lethalActive(Minecraft.getInstance().player.getItemInHand(hand)) && hot>=0;
        if(send) {
            var destination=choices.get(hot).dimension();
            send=cn.zzydd.mcmod.rick_technology.client.api.RickTechnologyClientApi.panelDimensions().stream().allMatch(source->source.confirm(destination));
        }
        open=false;
        if(connection==Minecraft.getInstance().getConnection() && connection!=null) {
            if(send){
                var p=choices.get(hot);
                var choice=new Select(token,p.id(),p.dimension(),p.x(),p.y(),p.z(),p.horizontal());
                pending=new Pending(choice,connection,world,hand,gun.getItem(),slot);
            }
            else AddonNetwork.send(new End(token));
        }
        aim.reset();gun=ItemStack.EMPTY;points=List.of();preview=null;
    }
    private static int radius(){
        var w=Minecraft.getInstance().getWindow();
        return WheelDraw.hudRadius(w.getGuiScaledWidth(),w.getGuiScaledHeight());
    }
    public static void motion(double mx,double my){
        if(open)aim.move(mx,my);
    }
    private static void releaseSpaceJump(){
        var jump=Minecraft.getInstance().options.keyJump;
        if(jump.matches(GLFW.GLFW_KEY_SPACE,GLFW.glfwGetKeyScancode(GLFW.GLFW_KEY_SPACE))){
            jump.setDown(false);while(jump.consumeClick()){}
        }
    }
    public static boolean key(long window,int key,int scan,int action){
        var mc=Minecraft.getInstance();if(window!=mc.getWindow().getWindow())return false;
        boolean binding=KEY.matches(key,scan), emergency=ClientEvents.emergencyKey(key,scan);
        if((open || binding && mc.screen==null) && emergency){
            if(action==GLFW.GLFW_PRESS){close(false);ClientEvents.wheelEmergency();if(key==GLFW.GLFW_KEY_SPACE){spaceHeld=true;releaseSpaceJump();}}
            if(action==GLFW.GLFW_RELEASE && key==GLFW.GLFW_KEY_SPACE)spaceHeld=false;
            return true;
        }
        if(binding && (keyHeld || mc.screen==null)){
            if(action==GLFW.GLFW_PRESS && !keyHeld)return begin();
            if(keyHeld){if(action==GLFW.GLFW_RELEASE){close(true);keyHeld=false;}return true;}
        }
        if(key==GLFW.GLFW_KEY_SPACE && (open || spaceHeld)){
            if(action==GLFW.GLFW_PRESS && !spaceHeld && open)page=(page+1)%WheelDraw.pages(points.size(),capacity);
            spaceHeld=action!=GLFW.GLFW_RELEASE;
            releaseSpaceJump();return true;
        }
        if(open && key==GLFW.GLFW_KEY_ESCAPE){if(action==GLFW.GLFW_PRESS)close(false);return true;}
        return false;
    }
    public static boolean mouse(long window,int button,int action){
        var mc=Minecraft.getInstance();if(window!=mc.getWindow().getWindow())return false;
        boolean binding=KEY.matchesMouse(button);
        int bit=button>=0&&button<16?1<<button:0;
        if((swallowed&bit)!=0 && action==GLFW.GLFW_RELEASE){swallowed&=~bit;return true;}
        if((open || binding && mc.screen==null) && ClientEvents.emergencyMouse(button)){
            if(action==GLFW.GLFW_PRESS){close(false);swallowed|=bit;ClientEvents.wheelEmergency();}return true;
        }
        if(binding && (keyHeld || mc.screen==null)){
            if(action==GLFW.GLFW_PRESS && !keyHeld)return begin();
            if(keyHeld && action==GLFW.GLFW_RELEASE){close(true);keyHeld=false;return true;}
        }
        if(open && (button==0 || button==1)){
            if(action==GLFW.GLFW_PRESS){
                swallowed|=bit;
                if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
                    // Other close paths include emergency takeover, focus loss and releasing over the circle center.
                    if (valid()) {
                        mc.player.playNotifySound(AddonSounds.WHEEL_CANCEL.get(), SoundSource.PLAYERS, 1.0F, 1.0F);
                        Diagnostics.debug("WHEEL_CANCEL", "token", token, "hand", hand);
                    }
                    close(false);
                } else if(aim.selected(WheelDraw.page(points,page,capacity).size())>=0)close(true);
            }
            return true;
        }
        return false;
    }
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent e){
        if(e.phase!=TickEvent.Phase.START)return;
        var mc=Minecraft.getInstance();
        flushSelection(true);
        WheelEditor.forgetClosedMenu(mc);
        if(open && !valid())close(false);
        if(!mc.isWindowActive() || mc.player==null){spaceHeld=false;keyHeld=false;swallowed=0;}
        if(mc.getConnection()!=connection){cache=null;connection=mc.getConnection();}
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void interact(InputEvent.InteractionKeyMappingTriggered e){
        if(open){e.setSwingHand(false);e.setCanceled(true);}
    }
    @SubscribeEvent public static void crosshair(net.minecraftforge.client.event.RenderGuiOverlayEvent.Pre e) {
        if ((open || Minecraft.getInstance().screen instanceof WheelEditor)
                && e.getOverlay().id().equals(net.minecraftforge.client.gui.overlay.VanillaGuiOverlay.CROSSHAIR.id())) e.setCanceled(true);
    }
    @SubscribeEvent public static void overlay(RenderGuiEvent.Post e){
        if(!open)return;
        var mc=Minecraft.getInstance();var w=mc.getWindow();int r=radius();
        var choices=WheelDraw.page(points,page,capacity);
        int width=w.getGuiScaledWidth(),height=w.getGuiScaledHeight();
        int hot=aim.selected(choices.size());
        WheelDraw.draw(e.getGuiGraphics(),width/2,height/2,r,choices,
                hot,page,WheelDraw.pages(points.size(),capacity),false,
                locked || (mc.player!=null && ModuleStore.lethalActive(mc.player.getItemInHand(hand))),cache==null);
        // 旧清单仍可用于即时选址。只有本轮回包里的条目才能向本体请求照片，翻页不能沿用同扇区的旧图。
        PortalWaypoint point=hot<0 || cache==null || cache.token()!=token ? null : choices.get(hot);
        if (point!=preview) {
            preview=point;
            previewAt=Util.getMillis()+200;
        }
        if (point!=null && Util.getMillis()>=previewAt)
            WaypointPreview.wheel(e.getGuiGraphics(),mc.font,point,width/2,height/2,r,width,height);
    }
    private WheelInput(){}
}
