/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 反向引用（改接口/语义时同步核对）：
 * {@code config/AddonConfigFile.java}、{@code config/ConfigValues.java}、{@code upgrade/ModuleClock.java}
 * {@code upgrade/ModuleOverload.java}、{@code upgrade/RefillSchedule.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.config;

import java.util.Objects;

/** Immutable module snapshot. Its one shared period table is built only on config publication. */
public final class ModuleOptions {
    public static final int DEFAULT_FUEL_EXTRA_USES=2,MAX_FUEL_EXTRA_USES=10000;
    public static final int DEFAULT_OVERLOAD_PER_LEVEL=2,MAX_OVERLOAD_PER_LEVEL=114514;
    public static final double MIN_INTERVAL_MINUTES=.1,MAX_INTERVAL_MINUTES=10080;
    public static final ModuleOptions DEFAULTS=new ModuleOptions(.5,10,0,2,1,true);
    private final double refillMinIntervalMinutes,refillMaxIntervalMinutes,ancientCityChancePercent;
    private final int refillMin,refillMax,overloadCapacity,fuelExtraUses,overloadCapacityPerLevel;
    private final boolean refillToast;
    private final long[] intervalTicks=new long[101];

    // Source-compatible fixed-period constructors retain the original schedule/test semantics.
    public ModuleOptions(int minutes,int min,int max,double chance,boolean toast){this(minutes,min,max,chance,toast,10);}
    public ModuleOptions(int minutes,int min,int max,double chance,boolean toast,int capacity){this(minutes,min,max,chance,toast,capacity,DEFAULT_FUEL_EXTRA_USES);}
    public ModuleOptions(int minutes,int min,int max,double chance,boolean toast,int capacity,int extra){this(minutes,min,max,chance,toast,capacity,extra,DEFAULT_OVERLOAD_PER_LEVEL);}
    public ModuleOptions(int minutes,int min,int max,double chance,boolean toast,int capacity,int extra,int increment){this(minutes,minutes,min,max,chance,toast,capacity,extra,increment);}
    public ModuleOptions(double minMinutes,double maxMinutes,int min,int max,double chance,boolean toast){this(minMinutes,maxMinutes,min,max,chance,toast,10,DEFAULT_FUEL_EXTRA_USES,DEFAULT_OVERLOAD_PER_LEVEL);}
    public ModuleOptions(double minMinutes,double maxMinutes,int min,int max,double chance,boolean toast,int capacity,int extra,int increment){
        if(!Double.isFinite(minMinutes)||!Double.isFinite(maxMinutes)||minMinutes<MIN_INTERVAL_MINUTES||maxMinutes>MAX_INTERVAL_MINUTES||minMinutes>maxMinutes)
            throw new IllegalArgumentException("Invalid refill interval pair");
        refillMinIntervalMinutes=minMinutes;refillMaxIntervalMinutes=maxMinutes;
        refillMin=min;refillMax=max;ancientCityChancePercent=chance;refillToast=toast;
        overloadCapacity=capacity;fuelExtraUses=extra;overloadCapacityPerLevel=increment;
        // Quantize endpoints once to nearest tick (positive ties round up), then square the bucket.
        long first=Math.round(minMinutes*1200),last=Math.round(maxMinutes*1200),span=last-first;
        for(int bucket=0;bucket<=100;bucket++)intervalTicks[bucket]=first+(span*bucket*bucket+5000)/10000;
    }
    public double refillMinIntervalMinutes(){return refillMinIntervalMinutes;}
    public double refillMaxIntervalMinutes(){return refillMaxIntervalMinutes;}
    public int refillMin(){return refillMin;}
    public int refillMax(){return refillMax;}
    public double ancientCityChancePercent(){return ancientCityChancePercent;}
    public boolean refillToast(){return refillToast;}
    public int overloadCapacity(){return overloadCapacity;}
    public int fuelExtraUses(){return fuelExtraUses;}
    public int overloadCapacityPerLevel(){return overloadCapacityPerLevel;}
    public int fuelCost(){return 1+fuelExtraUses;}
    /** Legacy no-bucket callers use the longest period. */
    public long periodTicks(){return intervalTicks[100];}
    public long periodTicks(int bucket){return intervalTicks[bucket];}
    public boolean fixedInterval(){return intervalTicks[0]==intervalTicks[100];}
    public boolean showRefillNotice(int added,boolean moreDebugInfo){return refillToast&&added>=0&&(added>0||moreDebugInfo);}
    @Override public boolean equals(Object other){
        if(this==other)return true;
        return other instanceof ModuleOptions o
            &&Double.compare(refillMinIntervalMinutes,o.refillMinIntervalMinutes)==0&&Double.compare(refillMaxIntervalMinutes,o.refillMaxIntervalMinutes)==0
            &&refillMin==o.refillMin&&refillMax==o.refillMax&&Double.compare(ancientCityChancePercent,o.ancientCityChancePercent)==0
            &&refillToast==o.refillToast&&overloadCapacity==o.overloadCapacity&&fuelExtraUses==o.fuelExtraUses&&overloadCapacityPerLevel==o.overloadCapacityPerLevel;
    }
    @Override public int hashCode(){return Objects.hash(refillMinIntervalMinutes,refillMaxIntervalMinutes,refillMin,refillMax,ancientCityChancePercent,refillToast,overloadCapacity,fuelExtraUses,overloadCapacityPerLevel);}
}
