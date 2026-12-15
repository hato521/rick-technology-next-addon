/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 反向引用（改接口/语义时同步核对）：
 * {@code config/AddonConfigFile.java}、{@code portal/EmergencyFall.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.core;

/** Ordinary vanilla free fall only. Bounded arithmetic, no clocks or retained player state. */
public final class FallPrediction {
    public static final int DEFAULT_MIN_HEIGHT=15;
    public static final double MAX_SPEED=4.0;
    private FallPrediction() {}
    public static boolean validSpeed(double speed){return Double.isFinite(speed)&&speed>.01&&speed<=MAX_SPEED;}
    public static int horizon(double height,int minimum) {
        return 2+(int)Math.max(0,Math.min(4,Math.floor((height-minimum)/10.0)));
    }
    public static double distance(double speed,int ticks) {
        double distance=0;
        for(int i=0;i<Math.min(6,Math.max(0,ticks));i++) {
            distance+=speed;speed=(speed+.08)*.98;
        }
        return distance;
    }
    public static double requested(int original,int ticks,double speed,double down) {
        return original + Math.ceil(distance(speed,ticks)/down);
    }
    public static double clearance(double speed){return Math.max(.5,distance(speed,2))+.25;}
}
