/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code config/AddonConfig.java}、{@code network/AddonNetwork.java}、{@code client/ClientNotices.java}
 * {@code Diagnostics.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code client/ClientTargetState.java}、{@code client/EmergencyControls.java}
 * {@code mixin/WaypointListMixin.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import java.util.UUID;

public final class ClientEmergencyState {
    private static UUID pinned;
    private ClientEmergencyState() {}
    public static UUID pinned() {return pinned;}
    public static void clear(){pinned=null;}
    public static void receive(Object message) {
        if(message instanceof AddonNetwork.PinState state) {
            UUID previous=pinned;pinned=state.id();
            Diagnostics.info("EMERGENCY_PIN_SYNCED","previous",previous,"waypoint",pinned);
        }
        else if(message instanceof AddonNetwork.ModuleRefilled refill) {
            var mc=Minecraft.getInstance();if(mc.player==null)return;
            var settings=cn.zzydd.ricktechnology.addon.config.AddonConfig.settings();
            // Server authorizes the notification; the local switch can additionally hide it.
            if(!settings.modules().showRefillNotice(refill.added(),settings.moreDebugInfo()))return;
            ClientNotices.show(Component.translatable("message.rick_technology_addon.module_refilled",refill.added()).withStyle(ChatFormatting.GREEN));
        }
        else if(message instanceof AddonNetwork.Notice notice) {
            var mc=Minecraft.getInstance();if(mc.player==null)return;
            boolean height=notice.reason().startsWith("y_");
            if(height&&!notice.reason().equals("y_blocked")&&!cn.zzydd.ricktechnology.addon.config.AddonConfig.settings().moreDebugInfo())return;
            String prefix=height||notice.reason().startsWith("ping_")?"":"emergency_";
            ClientNotices.show(Component.translatable("message.rick_technology_addon."+prefix+notice.reason()).withStyle(ChatFormatting.RED));
        }
    }
}
