/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 【本体】cn.zzydd.mcmod.rick_technology.client.screen.PortalWaypointListScreen.visibleEntries/scroll；读取可见列表与滚动位置供置顶控件使用。
 * 该修改通过附属运行时 Hook/Accessor 接入；本体与 BTC 原始 JAR 不改写。
 * 注入注册见 src/main/resources/rick_technology_addon.mixins.json；方法名、描述符与位置见本类注解。
 * 反向引用（改接口/语义时同步核对）：
 * {@code client/EmergencyControls.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.mixin;
import cn.zzydd.mcmod.rick_technology.waypoint.PortalWaypoint;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.*;
import java.util.List;

@Mixin(targets="cn.zzydd.mcmod.rick_technology.client.screen.PortalWaypointListScreen",remap=false)
public interface WaypointListAccess {
    @Invoker("visibleEntries") List<PortalWaypoint> rtaddon$entries();
    @Accessor("scroll") int rtaddon$scroll();
}
