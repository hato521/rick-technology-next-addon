/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 反向引用（改接口/语义时同步核对）：
 * {@code mixin/BtcEmergencyMixin.java}、{@code server/EmergencyService.java}
 * {@code mixin/ItemCooldownsMixin.java}、{@code mixin/ModNetworkingMixin.java}、{@code server/FailureFeedback.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.compat;

import net.minecraft.world.item.Item;

/** Cause metadata only; native cooldown duration and enforcement remain untouched. */
public interface CooldownAccess {
    void rtaddon$markBtc(Item item);
    boolean rtaddon$isBtc(Item item);
    default void rtaddon$markBlast(Item item){}
    default boolean rtaddon$isBlast(Item item){return false;}
}
