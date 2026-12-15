/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 【本体】cn.zzydd.mcmod.rick_technology.client.screen.PortalWaypointListScreen.visibleEntries；置顶排序，行控件位置与文字宽度由本体页面提供。
 * 该修改通过附属运行时 Hook/Accessor 接入；本体与 BTC 原始 JAR 不改写。
 * 注入注册见 src/main/resources/rick_technology_addon.mixins.json；方法名、描述符与位置见本类注解。
 * 本类直接引用：
 * {@code client/ClientEmergencyState.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.mcmod.rick_technology.waypoint.PortalWaypoint;
import cn.zzydd.ricktechnology.addon.client.ClientEmergencyState;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import java.util.*;

@Mixin(targets="cn.zzydd.mcmod.rick_technology.client.screen.PortalWaypointListScreen",remap=false)
public abstract class WaypointListMixin {
    @ModifyReturnValue(method="visibleEntries",at=@At("RETURN"),remap=false)
    private List<PortalWaypoint> rtaddon$pinFirst(List<PortalWaypoint> entries) {
        UUID pin=ClientEmergencyState.pinned();if(pin==null||entries.size()<2)return entries;
        for(int i=1;i<entries.size();i++)if(entries.get(i).id().equals(pin)) {
            List<PortalWaypoint> result=new ArrayList<>(entries);result.add(0,result.remove(i));return result;
        }
        return entries;
    }
}
