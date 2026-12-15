/** 【本体】扩展本体保存点页面的紧急置顶控件，服务端由 EmergencyService 鉴权。
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 外部入口：Forge 事件订阅；维护事件优先级和注册位置时一并核对以下服务调用。
 * 本类直接引用：
 * {@code network/AddonNetwork.java}、{@code client/ClientEmergencyState.java}、{@code client/PinButton.java}
 * {@code RickTechnologyAddon.java}、{@code mixin/WaypointListAccess.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.client.screen.PortalWaypointListScreen;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.mixin.WaypointListAccess;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.*;

/** Small native buttons occupy the reserved end of the existing waypoint name column. */
@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID,bus=Mod.EventBusSubscriber.Bus.FORGE,value=Dist.CLIENT)
public final class EmergencyControls {
    private static final Map<PortalWaypointListScreen,List<PinButton>> BUTTONS=new WeakHashMap<>();
    @SubscribeEvent public static void init(ScreenEvent.Init.Post event) {
        if(!(event.getScreen() instanceof PortalWaypointListScreen screen))return;
        if (screen.picking()) return;
        int x=screen.reserveNameAction(PinButton.WIDTH);
        List<PinButton> buttons=new ArrayList<>();
        for(int row=0;row<PortalWaypointListScreen.VISIBLE_ROWS;row++) {
            // Buttons retain only the displayed waypoint identity, never the weakly keyed screen.
            PinButton button=new PinButton(x,screen.rowY(row));
            event.addListener(button);buttons.add(button);
        }
        BUTTONS.put(screen,List.copyOf(buttons));AddonNetwork.send(new AddonNetwork.PinRequest());
    }
    @SubscribeEvent public static void render(ScreenEvent.Render.Pre event) {
        if(!(event.getScreen() instanceof PortalWaypointListScreen screen))return;
        List<PinButton> buttons=BUTTONS.get(screen);if(buttons==null)return;
        var access=(WaypointListAccess)(Object)screen;var entries=access.rtaddon$entries();
        UUID pinned=ClientEmergencyState.pinned();
        screen.fixedFirst(pinned);
        for(int row=0;row<buttons.size();row++) {
            PinButton button=buttons.get(row);button.setY(screen.rowY(row));int i=access.rtaddon$scroll()+row;
            if(i>=0&&i<entries.size()) {
                var point=entries.get(i);button.bind(point.id(),point.name(),point.id().equals(pinned));
            } else button.clearEntry();
        }
    }
}
