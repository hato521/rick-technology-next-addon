/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 反向引用（改接口/语义时同步核对）：
 * {@code server/RefundService.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.core;

/** Settlement is limited to free space in the two native reservoirs. No overload credit or IO. */
public final class RefundCapacity {
    private RefundCapacity(){}
    public record Payment(int energy,int fluid){}
    public static Payment fit(long energy,long fluid,int storedEnergy,int storedFluid,int energyCap,int fluidCap) {
        return new Payment((int)Math.min(Math.max(0,energy),Math.max(0L,(long)energyCap-storedEnergy)),
            (int)Math.min(Math.max(0,fluid),Math.max(0L,(long)fluidCap-storedFluid)));
    }
}
