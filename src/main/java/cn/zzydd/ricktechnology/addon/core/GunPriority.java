/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 反向引用（改接口/语义时同步核对）：
 * {@code server/EmergencyService.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.core;

/** Ready resources first, then yellow, complete shots, energy, fluid; ties keep the first slot. */
public record GunPriority(boolean yellow,int energy,int fluid,int cost,int compensatedFluidCost) implements Comparable<GunPriority> {
    public GunPriority(boolean yellow,int energy,int fluid,int cost){this(yellow,energy,fluid,cost,0);}
    public long remainingShots(){
        long normal=Math.min(Math.max(0,fluid),Math.max(0,energy)/Math.max(1,cost));
        return normal+(compensatedFluidCost>0?(Math.max(0L,fluid-normal)/compensatedFluidCost):0);
    }
    public boolean ready(){return remainingShots()>0;}
    public boolean eligible(boolean externalRoute){return !externalRoute||yellow;}
    @Override public int compareTo(GunPriority other) {
        int c=Boolean.compare(ready(),other.ready());if(c!=0)return c;
        c=Boolean.compare(yellow,other.yellow);if(c!=0)return c;
        c=Long.compare(remainingShots(),other.remainingShots());if(c!=0)return c;
        c=Integer.compare(energy,other.energy);return c!=0?c:Integer.compare(fluid,other.fluid);
    }
}
