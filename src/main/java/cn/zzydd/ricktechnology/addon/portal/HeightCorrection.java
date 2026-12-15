/** 【主附属】NativePortalEvents 在原生目标票据之后、目标spawn之前调用有界Y修正。
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code config/AddonConfig.java}、{@code Diagnostics.java}、{@code portal/HeightColumn.java}
 * {@code server/HeightFeedback.java}、{@code core/HeightSearch.java}、{@code logging/PerformanceTracker.java}
 * {@code portal/PortalHooks.java}、{@code portal/SafeBlockPolicy.java}、{@code server/ServerRuntime.java}
 * {@code logging/ThreadCpuTime.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code portal/PortalHooks.java}、{@code portal/NativePortalEvents.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.portal;

import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.portal.PortalPlacementService;
import cn.zzydd.mcmod.rick_technology.portal.PortalExitSpace;
import net.minecraft.core.Direction;
import cn.zzydd.mcmod.rick_technology.portal.PortalStyle;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.core.HeightSearch;
import cn.zzydd.ricktechnology.addon.logging.PerformanceTracker;
import cn.zzydd.ricktechnology.addon.logging.ThreadCpuTime;
import cn.zzydd.ricktechnology.addon.server.HeightFeedback;
import cn.zzydd.ricktechnology.addon.server.ServerRuntime;
import net.minecraft.server.level.ServerLevel;

/** One bounded search between native target-ticket acquisition and target entity insertion.
 * No chunk requests, polling, deferred jobs or retained worlds. The X/Z cell and native ticket footprint
 * are fixed, including when a vertical door is set against the inside of a shaft. The ticketed event retains native validation and rollback.
 */
public final class HeightCorrection {
    public record Request(PortalGunData.Target target,ServerLevel sourceLevel,
            PortalPlacementService.Placement source,PortalStyle style,boolean bypassInterference) {}
    private HeightCorrection() {}

    /** Build only immutable player offsets before the first shot. No terrain or live world is retained. */
    public static void serverStarted() {
        if (!AddonConfig.settings().ySearchEnabled()) return;
        int wall = PortalExitSpace.standingCandidateCount(Direction.NORTH);
        int floor = PortalExitSpace.standingCandidateCount(Direction.UP);
        Diagnostics.info("Y_SEARCH_GRID_READY","wallCandidates",wall,"floorCandidates",floor);
    }

    public static void prepare(PortalHooks.Scope scope,PortalGunData.Target target,ServerLevel sourceLevel,
            PortalPlacementService.Placement source,PortalStyle style,boolean bypass) {
        if(scope==null)return;
        scope.heightRequest=null;
        if(!AddonConfig.settings().ySearchEnabled()||scope.metadata.getBoolean("emergency")||scope.metadata.getBoolean("skipY")
            ||cn.zzydd.ricktechnology.addon.citadel.CitadelAccess.isCitadel(target.dimension()))return;
        scope.heightRequest=new Request(target,sourceLevel,source,style,bypass);
    }

    public static PortalPlacementService.Placement resolve(ServerLevel level,PortalPlacementService.Placement original,PortalHooks.Scope scope) {
        if(scope==null||scope.heightRequest==null||!AddonConfig.settings().ySearchEnabled())return original;
        long started=PerformanceTracker.begin();
        try {
            var target=scope.heightRequest.target();
            var settings=AddonConfig.settings();
            int minimum=level.getMinBuildHeight();
            int ceiling=level.getMaxBuildHeight();
            if(level.dimensionType().hasCeiling())
                ceiling=Math.min(ceiling,minimum+level.dimensionType().logicalHeight());
            // Existing exceptional coordinates belong to the base. Do not search out of a dimension.
            if(target.y()<minimum || target.y()>=ceiling || original.center().y>=ceiling)return original;
            var view=new HeightTerrain(level);
            var column=new HeightColumn(view,original,target.y(),ceiling,SafeBlockPolicy.resolve(settings.ySafeBlocks()));
            boolean detailed=Diagnostics.isDetailed();
            long start=detailed?System.nanoTime():0, cpu=detailed?ThreadCpuTime.read():-1;
            HeightSearch.Result result;
            try {
                result=HeightSearch.search(target.y(),ceiling-1,settings.ySearchMaxDistance(),
                    settings.ySearchMaxAttempts(),settings.ySearchMaxTicks(),column,
                    level.getServer()::getTickCount,System::nanoTime);
            } catch(LoadedBlockView.ReadLimit limit) {
                result=new HeightSearch.Result(target.y(),0,0,"read_limit");
            }
            if(detailed)record(scope,target,result,view,start,cpu);
            if(!result.matched())HeightFeedback.failed(scope.player,result.reason(),scope.trace());
            // Only a complete negative result may veto the shot. Missing terrain keeps native placement.
            if(result.rejected())return null;
            scope.correctedY=result.y();
            if (!result.matched()) return original;
            var placement=column.placement(result.y());
            if(detailed && (placement.center().x!=original.center().x || placement.center().z!=original.center().z))
                Diagnostics.info("Y_SHAFT_PLACEMENT","trace",scope.trace(),"target",target,"placement",placement);
            return placement;
        } finally {
            if(started!=0)ServerRuntime.get(level.getServer()).performance.end(PerformanceTracker.Task.Y_SEARCH,started);
        }
    }

    private static void record(PortalHooks.Scope scope,PortalGunData.Target target,HeightSearch.Result result,
                               LoadedBlockView view,long start,long cpu) {
        long endCpu=cpu<0?-1:ThreadCpuTime.read();
        Diagnostics.info("Y_SEARCH_FINISHED","trace",scope.trace(),"owner",scope.player.getUUID(),
            "inputY",target.y(),"outputY",result.y(),"samples",result.samples(),"extraChecks",result.checks(),
            "matched",result.matched(),"reason",result.reason(),"reads",view.reads,
            "searchThreadCpuMs",endCpu<0?"unavailable":(endCpu-cpu)/1_000_000.0,
            "prepareMs",scope.metadata.contains("startNanos")?(start-scope.metadata.getLong("startNanos"))/1_000_000.0:"unavailable",
            "searchMs",(System.nanoTime()-start)/1_000_000.0,"stage","after_native_target_tickets");
    }
}
