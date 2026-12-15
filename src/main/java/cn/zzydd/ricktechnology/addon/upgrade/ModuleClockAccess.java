/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code upgrade/ModuleClock.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code upgrade/ModuleClock.java}、{@code mixin/ModuleStackMixin.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.upgrade;

/** Transient clock identity on the original stack only. Never serialized or copied with NBT. */
public interface ModuleClockAccess {
    ModuleClock.Handle rtaddon$refillClock();
    void rtaddon$refillClock(ModuleClock.Handle value);
}
