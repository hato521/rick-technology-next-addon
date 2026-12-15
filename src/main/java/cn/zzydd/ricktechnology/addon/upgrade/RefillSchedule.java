/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code config/ModuleOptions.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code upgrade/ModuleClock.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.upgrade;

import cn.zzydd.ricktechnology.addon.config.ModuleOptions;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.util.RandomSource;

/** One active-time cycle: draw once, refill once, then quiet until the complete cycle ends.
 * The original single-module integer deadlines remain the fast path. A changed period or module
 * count settles normalized progress at the old speed; snapshots never mutate the live schedule.
 */
final class RefillSchedule {
    static final String REMAINING="refillRemainingTicks", PERIOD="refillPeriod";
    static final String DELAY="refillDelayTicks", AMOUNT="refillAmount", PENDING="refillPending";
    static final String VERSION="refillVersion", PROGRESS="refillProgress";
    static final String POSITION="refillPositionTick", POSITION_PERIOD="refillPositionPeriod";
    private static final int SCHEMA=1;
    private static final long MAX_PERIOD=10080L*1200;
    // Far below one game tick; removes floating-point noise at mathematically integral deadlines.
    private static final double TICK_EPSILON=1.0e-7;

    long period;
    private int rate=1;
    private long cycleEnd,refillAt,anchorTick;
    private double anchorProgress,progressError;
    private final long positionTick,positionPeriod;
    private final int amount;
    private boolean pending;

    private RefillSchedule(long now,long period,long remaining,long delay,int amount,boolean pending,
                           double progress,long positionTick,long positionPeriod) {
        this.period=period;cycleEnd=now+remaining;refillAt=now+delay;anchorTick=now;
        this.amount=amount;this.pending=pending;anchorProgress=progress;
        this.positionTick=positionTick;this.positionPeriod=positionPeriod;
    }
    static RefillSchedule start(long now,ModuleOptions options,RandomSource random) {
        return start(now,options.periodTicks(),options,random);
    }
    static RefillSchedule start(long now,long period,ModuleOptions options,RandomSource random) {
        requirePeriod(period);
        return draw(now,period,period,options,random);
    }
    static RefillSchedule start(long now,long period,int rate,ModuleOptions options,RandomSource random) {
        var plan=start(now,period,options,random);plan.rescale(now,period,rate);return plan;
    }
    /** Also retains the historical period/remaining-only migration, drawing its missing plan once. */
    private static RefillSchedule draw(long now,long period,long remaining,ModuleOptions options,RandomSource random) {
        long delay=1L+random.nextInt((int)remaining);
        int amount=options.refillMin()+random.nextInt(options.refillMax()-options.refillMin()+1);
        long elapsed=period-remaining;
        return new RefillSchedule(now,period,remaining,delay,amount,true,
            (double)elapsed/period,elapsed+delay,period);
    }
    static RefillSchedule restore(CompoundTag tag,long now,ModuleOptions options,RandomSource random) {
        return restore(tag,now,options.periodTicks(),options,random);
    }
    static RefillSchedule restore(CompoundTag tag,long now,long period,ModuleOptions options,RandomSource random) {
        requirePeriod(period);
        long remaining=tag.getLong(REMAINING),oldPeriod=tag.getLong(PERIOD);
        if(validPlan(tag,remaining)) {
            boolean versioned=tag.contains(VERSION);
            long elapsed=oldPeriod-remaining;
            boolean pending=tag.getBoolean(PENDING);
            // Legacy quiet cycles need no old random point. R=1 is a harmless sentinel;
            // pending is retained and can never be reactivated by rescale or restore.
            long position=versioned?tag.getLong(POSITION):pending?elapsed+tag.getLong(DELAY):oldPeriod;
            var plan=new RefillSchedule(now,oldPeriod,remaining,tag.getLong(DELAY),tag.getInt(AMOUNT),pending,
                versioned?tag.getDouble(PROGRESS):(double)elapsed/oldPeriod,
                position,versioned?tag.getLong(POSITION_PERIOD):oldPeriod);
            plan.rescale(now,period);
            return plan;
        }
        if(validCycle(tag,remaining)&&!hasPlan(tag)) {
            // Before pre-draw metadata existed, a complete remaining cycle was the entire contract.
            // An unstarted/finished cycle draws uniformly over the current full period.
            // Only partial progress needs the old-period reconstruction; never replay history.
            if(remaining==0||remaining==oldPeriod)return start(now,period,options,random);
            var plan=draw(now,oldPeriod,remaining,options,random);
            plan.rescale(now,period);
            return plan;
        }
        return start(now,period,options,random);
    }
    static RefillSchedule restore(CompoundTag tag,long now,long period,int rate,ModuleOptions options,RandomSource random) {
        var plan=restore(tag,now,period,options,random);plan.rescale(now,period,rate);return plan;
    }
    static boolean validPlan(CompoundTag tag,long remaining) {
        if(!validCycle(tag,remaining)||!tag.contains(PENDING,Tag.TAG_BYTE)
            ||!tag.contains(DELAY,Tag.TAG_LONG)||!tag.contains(AMOUNT,Tag.TAG_INT))return false;
        long delay=tag.getLong(DELAY);int amount=tag.getInt(AMOUNT);byte pending=tag.getByte(PENDING);
        if((pending!=0&&pending!=1)||delay<0||delay>remaining||amount<0||amount>1000000)return false;
        if(!hasNormalizedPlan(tag))
            return pending==0||tag.getLong(PERIOD)-remaining+delay>0;
        if(!tag.contains(VERSION,Tag.TAG_INT)||tag.getInt(VERSION)!=SCHEMA
            ||!tag.contains(PROGRESS,Tag.TAG_DOUBLE)||!tag.contains(POSITION,Tag.TAG_LONG)
            ||!tag.contains(POSITION_PERIOD,Tag.TAG_LONG))return false;
        double progress=tag.getDouble(PROGRESS);
        long numerator=tag.getLong(POSITION),denominator=tag.getLong(POSITION_PERIOD);
        if(!Double.isFinite(progress)||progress<0||progress>1||!validPeriod(denominator)
            ||numerator<1||numerator>denominator)return false;
        // Integer mirrors retain exact fixed-mode deadlines. They must agree with the precise
        // state within one tick of ceil quantization, rather than trusting arbitrary NBT.
        long period=tag.getLong(PERIOD);
        if(Math.abs(remaining-remainingTicks(1-progress,period))>1)return false;
        return pending==0?delay==0:Math.abs(delay-remainingTicks((double)numerator/denominator-progress,period))<=1;
    }
    static boolean hasPlan(CompoundTag tag) {
        return tag.contains(PENDING)||tag.contains(DELAY)||tag.contains(AMOUNT)||hasNormalizedPlan(tag);
    }
    private static boolean hasNormalizedPlan(CompoundTag tag) {
        return tag.contains(VERSION)||tag.contains(PROGRESS)||tag.contains(POSITION)||tag.contains(POSITION_PERIOD);
    }
    private static boolean validCycle(CompoundTag tag,long remaining) {
        return tag.contains(PERIOD,Tag.TAG_LONG)&&tag.contains(REMAINING,Tag.TAG_LONG)
            &&validPeriod(tag.getLong(PERIOD))&&remaining==tag.getLong(REMAINING)
            &&remaining>=0&&remaining<=tag.getLong(PERIOD);
    }
    private static boolean validPeriod(long period){return period>0&&period<=MAX_PERIOD;}
    private static void requirePeriod(long period) {
        if(!validPeriod(period))throw new IllegalArgumentException("Invalid refill period: "+period);
    }

    long nextTick(){return pending?refillAt:cycleEnd;}
    long cycleEnd(){return cycleEnd;}
    int amount(){return amount;}
    boolean pending(){return pending;}
    int rate(){return rate;}
    void refilled(){pending=false;}
    double refillPosition(){return (double)positionTick/positionPeriod;}
    double progress(long now) {
        if(now<=anchorTick)return anchorProgress;
        return Math.min(1,anchorProgress+((double)(now-anchorTick)*rate/period-progressError));
    }
    /** Caller removes the queue entry before changing its deadlines. Due phase events remain due;
     * the caller owns pending -> quiet -> next-cycle processing and all resource writes. */
    boolean rescale(long now,long newPeriod) {
        return rescale(now,newPeriod,rate);
    }
    boolean rescale(long now,long newPeriod,int newRate) {
        requirePeriod(newPeriod);
        if(newRate<1)throw new IllegalArgumentException("Invalid refill speed: "+newRate);
        if(period==newPeriod&&rate==newRate)return false;
        boolean endDue=cycleEnd<=now,refillDue=pending&&refillAt<=now;
        settle(now);
        if(endDue){anchorProgress=1;progressError=0;}
        else if(refillDue&&anchorProgress<refillPosition()){anchorProgress=refillPosition();progressError=0;}
        period=newPeriod;rate=newRate;
        cycleEnd=now+remainingTicks(1-anchorProgress,newPeriod,newRate);
        refillAt=pending?now+(refillDue?0:remainingTicks(refillPosition()-anchorProgress,newPeriod,newRate)):now;
        return true;
    }
    private void settle(long now) {
        if(now<=anchorTick)return;
        // Compensated addition bounds error even when every active tick changes the period.
        double increment=(double)(now-anchorTick)*rate/period-progressError;
        double sum=anchorProgress+increment;
        progressError=(sum-anchorProgress)-increment;
        anchorProgress=Math.min(1,sum);anchorTick=now;
    }
    private static long remainingTicks(double fraction,long period) {
        return remainingTicks(fraction,period,1);
    }
    private static long remainingTicks(double fraction,long period,int rate) {
        if(fraction<=0)return 0;
        return Math.max(1,(long)Math.ceil(fraction*period/rate-TICK_EPSILON));
    }
    void shift(long ticks){cycleEnd+=ticks;refillAt+=ticks;anchorTick+=ticks;}
    void snapshot(CompoundTag tag,long now) {
        // Mirrors stay in single-module countdown ticks. Installed items determine speed on resume,
        // so old saves migrate directly and pause/save never rounds away fractional progress.
        double progress=progress(now);
        tag.putLong(PERIOD,period);tag.putLong(REMAINING,rate==1?Math.max(0,cycleEnd-now):remainingTicks(1-progress,period));
        tag.putLong(DELAY,pending?(rate==1?Math.max(0,refillAt-now):remainingTicks(refillPosition()-progress,period)):0);
        tag.putInt(AMOUNT,amount);tag.putBoolean(PENDING,pending);
        tag.putInt(VERSION,SCHEMA);tag.putDouble(PROGRESS,progress);
        tag.putLong(POSITION,positionTick);tag.putLong(POSITION_PERIOD,positionPeriod);
    }
    static void erase(CompoundTag tag) {
        tag.remove(REMAINING);tag.remove(PERIOD);tag.remove(DELAY);tag.remove(AMOUNT);tag.remove(PENDING);
        tag.remove(VERSION);tag.remove(PROGRESS);tag.remove(POSITION);tag.remove(POSITION_PERIOD);
    }
}
