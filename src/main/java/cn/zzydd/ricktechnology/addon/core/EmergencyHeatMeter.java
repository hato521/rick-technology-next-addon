/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 反向引用（改接口/语义时同步核对）：
 * {@code emergency/HeatLedger.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */

package cn.zzydd.ricktechnology.addon.core;

/** Integer leaky bucket: one traversal adds period units; one game tick removes cooling units.
 * Linked to emergency.EmergencyHeat: no wall clock, per-tick NBT writes, or rounding drift.
 */
public record EmergencyHeatMeter(long debt,long tick,long period,int capacity,int cooling) {
    public EmergencyHeatMeter(long debt,long tick,long period,int capacity){this(debt,tick,period,capacity,capacity);}
    public EmergencyHeatMeter {
        // 借出曾累计额外一层的枪时，读者可看见超出自身上限的热量。只截断显示，不能抹掉债务。
        if(period<1||capacity<1||cooling<1||debt<0||period>Long.MAX_VALUE/100/(capacity+1L)
                ||debt>period*(capacity+1L))throw new IllegalArgumentException("heat state");
    }
    public static EmergencyHeatMeter empty(long now,long period,int capacity){return new EmergencyHeatMeter(0,now,period,capacity);}
    public EmergencyHeatMeter at(long now) {
        if(now<=tick)return new EmergencyHeatMeter(debt,now,period,capacity,cooling);
        long elapsed=now-tick;
        long left=elapsed>=remainingTicks()?0:debt-elapsed*cooling;
        return new EmergencyHeatMeter(left,now,period,capacity,cooling);
    }
    public long remainingTicks(){return (debt+cooling-1)/cooling;}
    public int layers(){return (int)((debt+period-1)/period);}
    public int opacity(){return (int)Math.min(100L,(layers()*100L+capacity/2)/capacity)*100;}
    /** Whole percent of the actual remaining cooling debt. Reserve 0 and 100 for the exact endpoints. */
    public int percent() {
        long total=period*capacity;
        if(debt==0)return 0;
        if(debt>=total)return 100;
        return (int)Math.max(1,Math.min(99,(100*debt+total/2)/total));
    }
    public boolean overheats(){return layers()>=capacity;}
    public EmergencyHeatMeter enter(){return new EmergencyHeatMeter(overheats()?0:debt+period,tick,period,capacity,cooling);}
    public EmergencyHeatMeter forHolder(int limit){
        return capacity==limit?this:new EmergencyHeatMeter(debt,tick,period,limit,cooling);
    }
    public EmergencyHeatMeter reconfigure(long newPeriod,int newCapacity) {
        return reconfigure(newPeriod,newCapacity,newCapacity);
    }
    public EmergencyHeatMeter reconfigure(long newPeriod,int newCapacity,int newCooling) {
        if(newPeriod==period&&newCapacity==capacity&&newCooling==cooling)return this;
        long scaled=Math.min(newPeriod*newCapacity,Math.round((double)debt/period*newPeriod));
        return new EmergencyHeatMeter(scaled,tick,newPeriod,newCapacity,newCooling);
    }
}
