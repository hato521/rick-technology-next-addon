package cn.zzydd.ricktechnology.addon.logging;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import java.nio.file.*;
import java.util.concurrent.atomic.AtomicLong;

/** Real file assertions with a deterministic clock: no sleeping or simulated game world. */
public final class PerformanceTrackerTest {
    public static void main(String[] args)throws Exception {
        Path root=Files.createTempDirectory("rtaddon-performance-");
        cn.zzydd.mcmod.rick_technology.Diagnostics.initialize(root,"server");
        AtomicLong now=new AtomicLong(1),reads=new AtomicLong();
        var tracker=new PerformanceTracker(()->{reads.incrementAndGet();return now.get();});
        tracker.tickStarted();tracker.end(PerformanceTracker.Task.Y_SEARCH,1);tracker.tickFinished();
        assert reads.get()==0&&PerformanceTracker.begin()==0 : "quiet mode must not sample clocks";
        cn.zzydd.mcmod.rick_technology.Diagnostics.setDebug(true);
        for(int i=0;i<200;i++) {
            tracker.tickStarted();long begin=now.get();now.addAndGet(i==0?6_000_000:1000);
            tracker.end(PerformanceTracker.Task.Y_SEARCH,begin);tracker.tickFinished();now.addAndGet(50_000_000);
        }
        tracker.tickStarted();now.addAndGet(120_000_000);tracker.tickFinished();now.addAndGet(200_000_000);
        tracker.tickStarted();now.addAndGet(1000);tracker.tickFinished();tracker.flush("test_stop");
        String logs;
        try(var files=Files.list(root)){logs=Files.readString(files.filter(p->p.toString().endsWith(".log")).findFirst().orElseThrow());}
        assert logs.contains("event=PERF_WINDOW")&&logs.contains("event=PERF_ADDON_SLOW task=Y_SEARCH");
        assert logs.contains("event=PERF_TICK_DELAY")&&logs.contains("skippedTicks=not_measured");
        assert logs.contains("nativePortalFireIncluded=false");
        cn.zzydd.mcmod.rick_technology.Diagnostics.setDebug(false);tracker.tickStarted();long before=reads.get();
        for(int i=0;i<200;i++){tracker.tickStarted();tracker.tickFinished();tracker.end(PerformanceTracker.Task.REFUND,0);}
        assert reads.get()==before;
        System.out.println("PASS performance logs: quiet-mode zero clock reads, bounded window output, addon slow warning, unattributed tick delay, no invented skipped ticks, reset on disable");
    }
}
