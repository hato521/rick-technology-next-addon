/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 反向引用（改接口/语义时同步核对）：
 * {@code config/AddonConfigFile.java}、{@code portal/EmergencyOpening.java}
 * {@code mixin/PortalEntityMixin.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.core;

/** Zero delegates to the native duration. An emergency override can only shorten it. */
public final class OpeningTicks {
    public static final int DEFAULT=5;
    public static final int MAX=5;
    private OpeningTicks() {}
    public static int validOverride(int ticks) { return ticks>=1&&ticks<=MAX?ticks:0; }
    public static int select(int nativeTicks,int requested) {
        return validOverride(requested)!=0&&requested<nativeTicks?requested:0;
    }
    public static int effective(int nativeTicks,int override) {
        return validOverride(override)==0?nativeTicks:Math.min(nativeTicks,override);
    }
}
