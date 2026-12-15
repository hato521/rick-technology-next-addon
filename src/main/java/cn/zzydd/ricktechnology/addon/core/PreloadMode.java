/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 反向引用（改接口/语义时同步核对）：
 * {@code config/AddonConfigFile.java}、{@code config/ConfigValues.java}、{@code server/EmergencyService.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.core;

/** Distance is part of a lease: a mode change must remove the original ticket level. */
public enum PreloadMode {
    OFF(-1), WEAK(0), STRONG(2);
    private final int distance;
    PreloadMode(int distance){this.distance=distance;}
    public int distance(){return distance;}
    public boolean ticking(){return this==STRONG;}
}
