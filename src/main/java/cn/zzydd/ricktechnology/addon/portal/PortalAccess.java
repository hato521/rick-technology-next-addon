/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 反向引用（改接口/语义时同步核对）：
 * {@code portal/EmergencyOpening.java}、{@code mixin/PortalEntityMixin.java}、{@code portal/PortalHooks.java}
 * {@code portal/NativePortalEvents.java}、{@code weapon/LaserPath.java}（保留紧急门实体名单边界）
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.portal;
import java.util.Set;
import java.util.UUID;
/** Implemented on each portal: immutable emergency allow-list, lazily restored from its own NBT. */
public interface PortalAccess {
    UUID rtaddon$boundArrival();
    void rtaddon$boundArrival(UUID selected);
    Set<UUID> rtaddon$allowed();
    boolean rtaddon$logDenial(long tick);
}
