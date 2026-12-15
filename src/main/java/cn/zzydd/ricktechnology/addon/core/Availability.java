/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 反向引用（改接口/语义时同步核对）：
 * {@code network/AddonNetwork.java}、{@code server/Binding.java}、{@code compat/MaidCompatibility.java}
 * {@code server/SelectionService.java}、{@code server/ServerRuntime.java}、{@code network/TargetRow.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.core;

/** A missing lookup is UNLOADED, never proof of death. Hidden records remain bound. */
public enum Availability {
    LIVE(true), UNLOADED(true), DEAD(false), OFFLINE(false), STORED(false), REMOVED(false);

    public final boolean visible;
    Availability(boolean visible) { this.visible = visible; }
}
