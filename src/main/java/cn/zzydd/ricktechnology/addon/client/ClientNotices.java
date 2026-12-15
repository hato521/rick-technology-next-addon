/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 反向引用（改接口/语义时同步核对）：
 * {@code client/BindingNotices.java}、{@code client/ClientEmergencyState.java}、{@code client/UniverseToast.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.client;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** One native actionbar slot: a new message immediately replaces the old, then fades normally. */
final class ClientNotices {
    private static int remainingTicks;
    private static Component lastMessage;
    private ClientNotices(){}
    static void show(Component message) {
        var mc=Minecraft.getInstance();
        if(mc.player!=null){
            mc.gui.setOverlayMessage(message,false);
            lastMessage=message;remainingTicks=60;
        }
    }
    static void tick(){if(remainingTicks>0)remainingTicks--;}
    static boolean busy(){return remainingTicks>0;}
    static boolean lastWas(Component message){return lastMessage==message;}
    static void clear(){lastMessage=null;remainingTicks=0;}
}
