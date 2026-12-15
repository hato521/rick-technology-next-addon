package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.client.screen.PortalGunScreen;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

/** 【本体】杀伤模块启用时面板全禁用，允许升级入口与仪表杀伤开关；关闭后恢复本体面板。
 * ClientEvents/UpgradeControls add the entry; server packet gates independently enforce the same rule.
 */
@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID,value=Dist.CLIENT)
public final class WeaponPanelLocks {
    private WeaponPanelLocks(){}
    public static boolean locked(PortalGunScreen screen){
        return screen.getMenu().value(cn.zzydd.ricktechnology.addon.upgrade.PanelExtension.WEAPON) != 0;
    }
    private static boolean allowed(AbstractWidget widget){
        return widget instanceof WeaponToggleButton || widget.getMessage().getContents() instanceof TranslatableContents text
            &&text.getKey().equals("gui.rick_technology_addon.upgrades");
    }
    private static void lock(PortalGunScreen screen){
        if(!locked(screen)){
            var previous=disabled.remove(screen);
            if(previous!=null)previous.forEach((widget,active)->widget.active=active);
            return;
        }
        var previous=disabled.computeIfAbsent(screen,key->new java.util.IdentityHashMap<>());
        if(screen.getFocused() instanceof AbstractWidget focused && !allowed(focused))screen.setFocused(null);
        for(var child:screen.children())if(child instanceof AbstractWidget widget&&!allowed(widget)){
            previous.putIfAbsent(widget,widget.active);widget.active=false;
        }
    }
    private static final java.util.Map<PortalGunScreen,java.util.Map<AbstractWidget,Boolean>> disabled=new java.util.WeakHashMap<>();
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void init(ScreenEvent.Init.Post event){
        if(event.getScreen() instanceof PortalGunScreen screen){disabled.remove(screen);lock(screen);}
    }
    @SubscribeEvent public static void render(ScreenEvent.Render.Pre event){
        if(event.getScreen() instanceof PortalGunScreen screen)lock(screen);
    }
    @SubscribeEvent public static void closed(ScreenEvent.Closing event){
        if(event.getScreen() instanceof PortalGunScreen screen)disabled.remove(screen);
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void mouse(ScreenEvent.MouseButtonPressed.Pre event){
        if(!(event.getScreen() instanceof PortalGunScreen screen)||!locked(screen))return;
        if(cn.zzydd.mcmod.rick_technology.client.screen.GearOverlay.captures(screen,event.getMouseX(),event.getMouseY()))return;
        lock(screen);
        for(var child:screen.children())if(child instanceof AbstractWidget widget&&allowed(widget)
                &&widget.isMouseOver(event.getMouseX(),event.getMouseY()))return;
        event.setCanceled(true);
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void key(ScreenEvent.KeyPressed.Pre event){
        if(event.getScreen() instanceof PortalGunScreen screen&&locked(screen)&&!cn.zzydd.mcmod.rick_technology.client.screen.GearOverlay.open(screen)&&event.getKeyCode()!=GLFW.GLFW_KEY_ESCAPE
                &&event.getKeyCode()!=GLFW.GLFW_KEY_TAB
                && !(screen.getFocused() instanceof AbstractWidget focused && allowed(focused) && (event.getKeyCode()==GLFW.GLFW_KEY_SPACE || event.getKeyCode()==GLFW.GLFW_KEY_ENTER)))
            event.setCanceled(true);
    }
}
