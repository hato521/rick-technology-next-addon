/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code config/AddonConfig.java}、{@code network/AddonNetwork.java}、{@code Diagnostics.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code portal/HeightCorrection.java}、{@code mixin/ModNetworkingMixin.java}
 * {@code server/ServerEvents.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.server;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import net.minecraft.server.level.ServerPlayer;
import java.util.*;

/** Blocked exits and debug-only fallbacks, flushed after native fire/callback messages at tick end.
 * At most one record per player until that END event; no timers, world reads or retained searches.
 */
public final class HeightFeedback {
    private record Failure(String key,long trace){}
    private static final ThreadLocal<Map<ServerPlayer,Failure>> PENDING=new ThreadLocal<>();
    private HeightFeedback(){}
    public static String key(boolean moreDebugInfo,boolean matched,String reason) {
        if(matched)return null;
        if("blocked".equals(reason))return "y_blocked";
        if(!moreDebugInfo)return null;
        return switch(reason){case "deadline"->"y_deadline";case "attempt_limit"->"y_attempt_limit";
            case "coordinate_limit"->"y_coordinate_limit";case "chunk_not_ready"->"y_chunk_not_ready";default->"y_failed";};
    }
    public static void failed(ServerPlayer player,String reason,long trace) {
        if(!AddonConfig.settings().ySearchEnabled())return;
        String key=key(AddonConfig.settings().moreDebugInfo(),false,reason);if(key==null)return;
        var pending=PENDING.get();if(pending==null){pending=new LinkedHashMap<>();PENDING.set(pending);}
        pending.put(player,new Failure(key,trace));
    }
    public static void newShot(ServerPlayer player) {var pending=PENDING.get();if(pending!=null)pending.remove(player);}
    public static void flush() {
        var pending=PENDING.get();if(pending==null)return;PENDING.remove();
        if(!AddonConfig.settings().ySearchEnabled())return;
        pending.forEach((player,failure)->{
            if(!failure.key().equals("y_blocked")&&!AddonConfig.settings().moreDebugInfo())return;
            if(player.server.getPlayerList().getPlayer(player.getUUID())!=player)return;
            AddonNetwork.send(player,new AddonNetwork.Notice(failure.key()));
            Diagnostics.info("Y_FAILURE_NOTICE","owner",player.getUUID(),"trace",failure.trace(),"reason",failure.key(),"channel","actionbar");
        });
    }
    public static void clear(){PENDING.remove();}
}
