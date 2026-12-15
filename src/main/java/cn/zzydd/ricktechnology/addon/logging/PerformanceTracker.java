/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code Diagnostics.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code server/EmergencyService.java}、{@code portal/HeightCorrection.java}、{@code server/PingService.java}
 * {@code portal/PortalHooks.java}、{@code server/RefundService.java}、{@code server/SelectionService.java}
 * {@code server/ServerEvents.java}、{@code server/ServerRuntime.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.logging;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import java.util.Arrays;
import java.util.function.LongSupplier;

/** Server-thread wall-clock observations, not a CPU profiler or a count of skipped game ticks. */
public final class PerformanceTracker {
    public enum Task { RUNTIME_TICK, ENTITY_SELECTION, Y_SEARCH, EMERGENCY_PLAN, CHUNK_TICKETS, REFUND, PING_TARGET, PING_CAPTURE }
    private static final Task[] TASKS=Task.values();
    private static final long WINDOW_NANOS=10_000_000_000L, SLOW_ADDON_NANOS=5_000_000L;
    private final LongSupplier clock;
    private final long[] calls=new long[TASKS.length],total=new long[TASKS.length],max=new long[TASKS.length];
    private long tickStart,lastStart,windowStart,tickTotal,tickMax,intervalMax;
    private int ticks,over50ms,gapsOver100ms;
    private boolean enabled;
    public PerformanceTracker(){this(System::nanoTime);}
    PerformanceTracker(LongSupplier clock){this.clock=clock;}
    public static long begin(){return Diagnostics.isDetailed()?System.nanoTime():0;}

    public void end(Task task,long started) {
        if(started==0||!Diagnostics.isDetailed())return;
        enabled=true;
        long elapsed=Math.max(0,clock.getAsLong()-started);int i=task.ordinal();
        calls[i]++;total[i]+=elapsed;max[i]=Math.max(max[i],elapsed);
    }
    public void tickStarted() {
        if(!Diagnostics.isDetailed()) {if(enabled){clear();lastStart=0;enabled=false;}return;}
        long now=clock.getAsLong();enabled=true;
        if(windowStart==0)windowStart=now;
        if(lastStart!=0) {
            long gap=Math.max(0,now-lastStart);intervalMax=Math.max(intervalMax,gap);
            if(gap>100_000_000L)gapsOver100ms++;
        }
        lastStart=now;tickStart=now;
    }
    public void tickFinished() {
        if(!Diagnostics.isDetailed()||tickStart==0)return;
        long now=clock.getAsLong(),elapsed=Math.max(0,now-tickStart);tickStart=0;
        ticks++;tickTotal+=elapsed;tickMax=Math.max(tickMax,elapsed);if(elapsed>50_000_000L)over50ms++;
        if(ticks>=200||now-windowStart>=WINDOW_NANOS)flush("window");
    }
    public void flush(String reason) {
        if(Diagnostics.isDetailed()&&ticks>0) {
            Diagnostics.info("PERF_WINDOW","reason",reason,"observedTicks",ticks,
                "observedTickAvgMs",millis(tickTotal/ticks),"observedTickMaxMs",millis(tickMax),
                "ticksOver50ms",over50ms,"startIntervalMaxMs",millis(intervalMax),"gapsOver100ms",gapsOver100ms,
                "scope","Forge_tick_events","skippedTicks","not_measured");
            if(tickMax>=100_000_000L||gapsOver100ms>0)
                Diagnostics.warn("PERF_TICK_DELAY","observedTickMaxMs",millis(tickMax),"startIntervalMaxMs",millis(intervalMax),
                    "attribution","unknown_base_other_mods_IO_GC_or_pause","skippedTicks","not_measured");
            for(Task task:TASKS) {
                int i=task.ordinal();if(calls[i]==0)continue;
                Diagnostics.info("PERF_ADDON","task",task,"calls",calls[i],"totalMs",millis(total[i]),
                    "avgMs",millis(total[i]/calls[i]),"maxMs",millis(max[i]),"measurement","wall_clock",
                    "nested",task==Task.RUNTIME_TICK,"nativePortalFireIncluded",false);
                if(max[i]>=SLOW_ADDON_NANOS)Diagnostics.warn("PERF_ADDON_SLOW","task",task,"maxMs",millis(max[i]),
                    "thresholdMs",5,"cause","requires_investigation");
            }
        }
        clear();
    }
    private static double millis(long nanos){return Math.round(nanos/1000.0)/1000.0;}
    private void clear() {
        Arrays.fill(calls,0);Arrays.fill(total,0);Arrays.fill(max,0);
        tickStart=0;windowStart=0;tickTotal=0;tickMax=0;intervalMax=0;ticks=0;over50ms=0;gapsOver100ms=0;
    }
}
