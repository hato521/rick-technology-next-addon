/** 【主附属】接收 ModuleStackMixin/本体 PortalFluidAccounts 的原生库存和液量事件，到期经 ModuleOverload 向本体枪补液。
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code config/AddonConfig.java}、{@code network/AddonNetwork.java}、{@code Diagnostics.java}
 * {@code upgrade/ModuleClockAccess.java}、{@code config/ModuleOptions.java}
 * {@code upgrade/ModuleOverload.java}、{@code upgrade/ModuleStore.java}、{@code upgrade/RefillSchedule.java}
 * {@code phase/VoidPhase.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code upgrade/ModuleClockAccess.java}、{@code mixin/ModuleInventoryMixin.java}
 * {@code mixin/ModuleStackMixin.java}、{@code upgrade/ModuleStore.java}、{@code server/ServerEvents.java}
 * {@code upgrade/UpgradeEvents.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.upgrade;

import cn.zzydd.mcmod.rick_technology.api.PortalFluidBilling;

import cn.zzydd.mcmod.rick_technology.item.gun.*;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.config.*;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import java.lang.ref.*;
import java.util.*;

/** Server-thread active-time queue. Native inventory callbacks only establish presence.
 * The existing fluid setter notifies changes: no extra per-gun tick resource reads/countdowns.
 * Each gun has one weak job, one deadline and at most one queued change notification.
 */
public final class ModuleClock {
    private static final ThreadLocal<Scheduler> STATE=new ThreadLocal<>();
    public static final class Handle extends WeakReference<ItemStack> {
        final long id;
        final Object generation;
        final PortalGunTier tier;
        WeakReference<ServerPlayer> owner;
        int slot,fluid,capacity,bucket;
        long lastSeen;
        CarriedContainers.Session container;
        boolean active=true,dirty,processing;
        RefillSchedule plan;
        Handle(ItemStack gun,ServerPlayer player,int slot,long now,long id,RefillSchedule plan,ReferenceQueue<ItemStack> collected,Object generation) {
            super(gun,collected);owner=new WeakReference<>(player);this.slot=slot;lastSeen=now;this.id=id;this.plan=plan;
            this.generation=generation;tier=((PortalGunItem)gun.getItem()).tier();
        }
    }
    private static final class Scheduler {
        final Object generation=new Object();
        final ReferenceQueue<ItemStack> collected=new ReferenceQueue<>();
        final NavigableSet<Handle> queue=new TreeSet<>(Comparator.<Handle>comparingLong(j->j.plan.nextTick()).thenComparingLong(j->j.id));
        final ArrayDeque<Handle> changes=new ArrayDeque<>();
        ModuleOptions options=AddonConfig.settings().modules();
        long now,nextId;
        int lastTick,rickCapacity,mortyCapacity;
        boolean initialized;
        long time(MinecraftServer server) {
            int tick=server.getTickCount();
            if(!initialized){initialized=true;lastTick=tick;}
            // Signed subtraction also handles native tickCount wrapping at Integer.MAX_VALUE.
            int elapsed=tick-lastTick;if(elapsed>0){now+=elapsed;lastTick=tick;}return now;
        }
        void remove(Handle job) {queue.remove(job);detach(job);}
        void detach(Handle job) {
            job.active=false;ItemStack gun=job.get();
            if((Object)gun instanceof ModuleClockAccess access&&access.rtaddon$refillClock()==job)access.rtaddon$refillClock(null);
        }
        void changed(Handle job) {if(!job.dirty&&job.active){job.dirty=true;changes.addLast(job);}}
        void cleanCollected() {for(int i=0;i<64;i++){Handle job=(Handle)collected.poll();if(job==null)break;queue.remove(job);job.active=false;}}
        void policy(ModuleOptions latest) {
            boolean intervals=options!=latest&&(options.periodTicks(0)!=latest.periodTicks(0)||options.periodTicks()!=latest.periodTicks());
            options=latest;
            boolean capacities=false;
            if(!latest.fixedInterval()&&!queue.isEmpty()) {
                // Two cached native config reads per tick, shared by all guns. The base mod's
                // ModConfigEvent is dispatched to its own container, not to our mod event bus.
                int rick=PortalGunTier.RICK.defaultFuelCapacity(),morty=PortalGunTier.EVIL_MORTY.defaultFuelCapacity();
                capacities=rick!=rickCapacity||morty!=mortyCapacity;rickCapacity=rick;mortyCapacity=morty;
            }
            if(intervals||capacities)for(Handle job:queue)changed(job);
        }
    }
    private ModuleClock(){}
    public static void clear(){CarriedContainers.clear();STATE.remove();}
    static long time(MinecraftServer server) {
        Scheduler state=STATE.get();
        if(state==null){state=new Scheduler();STATE.set(state);}
        return state.time(server);
    }
    // A transient per-stack handle replaces the hot WeakHashMap lookup. The queue still weakly
    // references the gun/player; copies never inherit handles, and generations reject old worlds.
    private static Handle handle(Scheduler state,ItemStack gun) {
        if(!((Object)gun instanceof ModuleClockAccess access))return null;
        Handle job=access.rtaddon$refillClock();
        return job!=null&&job.active&&job.generation==state.generation&&job.get()==gun?job:null;
    }
    /** Base integer reservoir only; overload and phase fractional credit are excluded. */
    static int percentBucket(int fluid,int capacity) {
        if(capacity<=0)return -1;
        int f=Math.max(0,Math.min(fluid,capacity));
        return f==0?0:f==capacity?100:Math.max(1,(int)(f*100L/capacity));
    }
    private static long period(ModuleOptions options,int bucket) {return bucket<0?options.periodTicks():options.periodTicks(bucket);}
    static void reset(ItemStack gun,boolean installed) {
        Scheduler state=STATE.get();if(state!=null){Handle job=handle(state,gun);if(job!=null)state.remove(job);}
        var tag=ModuleStore.writable(gun);RefillSchedule.erase(tag);
        if(installed) {
            var options=AddonConfig.settings().modules();
            long period=options.fixedInterval()?options.periodTicks():period(options,percentBucket(PortalGunData.fluid(gun),((PortalGunItem)gun.getItem()).tier().defaultFuelCapacity()));
            tag.putLong(RefillSchedule.PERIOD,period);tag.putLong(RefillSchedule.REMAINING,period);
        }
    }
    /** Item edits retain one existing random plan. Settle time at its previous module count before
     * applying the new count; reached attempts stay pending until a valid inventory END tick. */
    static void modulesChanged(ItemStack gun) {
        Scheduler state=STATE.get();if(state==null)return;
        Handle job=handle(state,gun);if(job==null)return;
        ServerPlayer player=job.owner.get();long now=player==null?state.now:state.time(player.server);
        beforeSnapshot(state,job,gun,Math.min(now,job.lastSeen+1));
        state.changed(job);logPlan("MODULE_REFILL_SPEED_CHANGED",job,now);
    }
    /** Called after PortalGunData updates either the account or NBT with the native clamped value.
     * Do not execute gameplay inside nested setters, including during our own refill.
     */
    public static void fluidChanged(ItemStack gun,int fluid) {
        Scheduler state=STATE.get();if(state==null||state.options.fixedInterval())return;
        Handle job=handle(state,gun);if(job==null||job.fluid==fluid)return;
        job.fluid=fluid;
        if(!job.processing&&percentBucket(fluid,job.capacity)!=job.bucket)state.changed(job);
    }
    public static void inventoryTick(ServerPlayer player,ItemStack gun,int reportedSlot) {
        var inventory=player.getInventory();
        int slot=reportedSlot>=0&&reportedSlot<36&&inventory.getItem(reportedSlot)==gun?reportedSlot:inventory.getItem(40)==gun?40:-1;
        if(slot<0)return;
        observe(player,gun,slot,null);
    }
    static void containedTick(ServerPlayer player,ItemStack gun,CarriedContainers.Session container) {
        observe(player,gun,-1,container);
    }
    private static void observe(ServerPlayer player,ItemStack gun,int slot,CarriedContainers.Session container) {
        Scheduler state=STATE.get();Handle job=state==null?null:handle(state,gun);
        if(job==null) {
            if(!ModuleStore.reagent(gun))return;
            if(state==null){state=new Scheduler();STATE.set(state);}
            long now=state.time(player.server);var options=AddonConfig.settings().modules();var tag=ModuleStore.data(gun);
            int fluid=PortalGunData.fluid(gun),capacity=((PortalGunItem)gun.getItem()).tier().defaultFuelCapacity();
            int bucket=percentBucket(fluid,capacity);
            if(RefillSchedule.hasPlan(tag)&&!RefillSchedule.validPlan(tag,tag.getLong(RefillSchedule.REMAINING)))
                Diagnostics.warn("MODULE_PLAN_INVALID","fallback","new_bounded_cycle");
            var plan=RefillSchedule.restore(tag,now,period(options,bucket),ModuleStore.reagentCount(gun),options,player.getRandom());
            job=new Handle(gun,player,slot,now,++state.nextId,plan,state.collected,state.generation);
            job.container=container;
            job.fluid=fluid;job.capacity=capacity;job.bucket=bucket;
            if(bucket<0)invalidCapacity(job);
            ((ModuleClockAccess)(Object)gun).rtaddon$refillClock(job);state.queue.add(job);
            logPlan(RefillSchedule.hasPlan(tag)?"MODULE_TIMER_RESUMED":"MODULE_CYCLE_SCHEDULED",job,now);
            return;
        }
        long now=state.time(player.server);
        if(now-job.lastSeen>1||job.owner.get()!=player) {
            state.queue.remove(job);job.plan.shift(Math.max(0,now-job.lastSeen));state.queue.add(job);
            job.owner=new WeakReference<>(player);state.changed(job);logPlan("MODULE_TIMER_RESUMED",job,now);
        }
        job.slot=slot;job.lastSeen=now;job.container=container;
    }
    /** Queue-head processing after native inventories. No per-gun catch-up loop. */
    public static void serverTick(MinecraftServer server) {
        Scheduler state=STATE.get();if(state==null)return;
        long now=state.time(server);state.cleanCollected();var options=AddonConfig.settings().modules();state.policy(options);
        CarriedContainers.finishObservations(now);
        while(!state.changes.isEmpty()) {
            Handle job=state.changes.removeFirst();job.dirty=false;
            if(!job.active)continue;
            ItemStack gun=job.get();ServerPlayer player=job.owner.get();
            if(!present(job,gun,player,now)){pause(state,job,Math.min(now,job.lastSeen),"absent_at_change");continue;}
            advance(state,job,gun,player,now,options);
        }
        while(!state.queue.isEmpty()&&state.queue.first().plan.nextTick()<=now) {
            Handle job=state.queue.first();ItemStack gun=job.get();ServerPlayer player=job.owner.get();
            if(!present(job,gun,player,now)){pause(state,job,Math.min(now,job.lastSeen),"absent_at_deadline");continue;}
            advance(state,job,gun,player,now,options);
        }
        CarriedContainers.flush();
    }
    private static long readPeriod(Handle job,ItemStack gun,ModuleOptions options) {
        if(options.fixedInterval())return options.periodTicks();
        int oldCapacity=job.capacity;
        job.fluid=PortalGunData.fluid(gun);job.capacity=job.tier.defaultFuelCapacity();job.bucket=percentBucket(job.fluid,job.capacity);
        if(job.capacity<=0&&job.capacity!=oldCapacity)invalidCapacity(job);
        return period(options,job.bucket);
    }
    private static void invalidCapacity(Handle job) {
        Diagnostics.warn("MODULE_CAPACITY_INVALID","job",job.id,"capacity",job.capacity,"fallback","maximum_period_no_division");
    }
    private static void advance(Scheduler state,Handle job,ItemStack gun,ServerPlayer player,long now,ModuleOptions options) {
        long wanted=readPeriod(job,gun,options);
        int count=ModuleStore.reagentCount(gun);
        if(job.plan.nextTick()>now&&wanted==job.plan.period&&count==job.plan.rate())return;
        // Remove BEFORE changing the comparator's deadline key.
        state.queue.remove(job);
        if(count==0){state.detach(job);return;}
        job.processing=true;
        try {
            // First process events reached at the OLD speed, then scale the remaining cycle.
            if(job.plan.pending()&&job.plan.nextTick()<=now) {
                int drawn=job.plan.amount();job.plan.refilled();
                var filled=ModuleOverload.refill(gun,drawn,options);int added=filled.added();
                if(added>0) {
                    player.getInventory().setChanged();
                    if(job.container!=null)job.container.refilled();
                }
                if(Diagnostics.isDetailed())Diagnostics.info("MODULE_REFILL","owner",player.getUUID(),"job",job.id,"drawn",drawn,"added",added,
                    "fluid",PortalGunData.fluid(gun),"baseAdded",filled.base(),"overloadAdded",filled.overload(),
                    "overload",ModuleOverload.stored(gun),"overloadCapacity",ModuleOverload.capacity(gun,options),"energyAdded",0);
                var settings=AddonConfig.settings();
                if(options.showRefillNotice(added,settings.moreDebugInfo()))AddonNetwork.send(player,new AddonNetwork.ModuleRefilled(added));
                wanted=readPeriod(job,gun,options);
            }
            if(job.plan.cycleEnd()<=now) {
                job.plan=RefillSchedule.start(now,wanted,count,options,player.getRandom());logPlan("MODULE_CYCLE_SCHEDULED",job,now);
            } else if(job.plan.rescale(now,wanted,count))logPlan("MODULE_CYCLE_RESCALED",job,now);
        } finally {job.processing=false;state.queue.add(job);}
    }
    private static boolean present(Handle job,ItemStack gun,ServerPlayer player,long now) {
        return gun!=null&&!gun.isEmpty()&&player!=null&&job.lastSeen==now
            &&(job.container==null?player.getInventory().getItem(job.slot)==gun:job.container.present(player,now));
    }
    private static void logPlan(String event,Handle job,long now) {
        if(!Diagnostics.isDetailed())return;
        Diagnostics.info(event,"job",job.id,"bucket",job.bucket,"periodTicks",job.plan.period,"refillSpeed",job.plan.rate(),
            "progress",job.plan.progress(now),"refillPosition",job.plan.refillPosition(),"pendingRefill",job.plan.pending(),
            "remainingToRefill",job.plan.pending()?Math.max(0,job.plan.nextTick()-now):0,
            "remainingToEnd",Math.max(0,job.plan.cycleEnd()-now),"preDrawnAmount",job.plan.amount(),"offlineTicksCounted",0);
    }
    /** Saves may precede END in the same tick as a fluid/config change. Settle that change while
     * leaving reached pending attempts for the next valid tick, matching the old pause boundary.
     */
    private static void beforeSnapshot(Scheduler state,Handle job,ItemStack gun,long now) {
        long wanted=readPeriod(job,gun,AddonConfig.settings().modules());
        int count=ModuleStore.reagentCount(gun);
        if(count==0||wanted==job.plan.period&&count==job.plan.rate())return;
        state.queue.remove(job);job.plan.rescale(now,wanted,count);state.queue.add(job);
    }
    private static void pause(Scheduler state,Handle job,long now,String reason) {
        ItemStack gun=job.get();
        if(gun!=null&&ModuleStore.reagent(gun)) {
            beforeSnapshot(state,job,gun,now);job.plan.snapshot(ModuleStore.writable(gun),now);
        }
        state.remove(job);logPlan("MODULE_TIMER_PAUSED",job,now);
        if(Diagnostics.isDetailed())Diagnostics.info("MODULE_TIMER_RELEASED","job",job.id,"reason",reason);
    }
    private static long snapshotTime(Scheduler state,Handle job) {
        ServerPlayer player=job.owner.get();long now=player==null?state.now:state.time(player.server);
        return Math.min(now,job.lastSeen+1);
    }
    public static void beforeTransfer(ItemStack gun) {
        CarriedContainers.beforeTransfer(gun);
        DiceLaser.finish(gun);
        PortalFluidBilling.checkpoint(gun);
        Scheduler state=STATE.get();if(state==null)return;Handle job=handle(state,gun);if(job==null)return;
        pause(state,job,snapshotTime(state,job),"native_item_transfer");
    }
    public static ItemStack forSave(ItemStack gun) {
        // Capacity providers, inventory saves and expedition capture all serialize the same
        // running fuel balance and module timer. Both snapshots share at most one gun copy.
        return PortalFluidBilling.forSave(gun, clockSnapshot(gun));
    }

    private static ItemStack clockSnapshot(ItemStack gun) {
        ItemStack portable=CarriedContainers.forSave(gun);if(portable!=gun)return portable;
        Scheduler state=STATE.get();if(state==null)return gun;Handle job=handle(state,gun);if(job==null)return gun;
        long now=snapshotTime(state,job);beforeSnapshot(state,job,gun,now);
        ItemStack copy=gun.copy();job.plan.snapshot(ModuleStore.writable(copy),now);return copy;
    }
    public static void loggedOut(ServerPlayer player) {
        CarriedContainers.loggedOut(player);
        Scheduler state=STATE.get();if(state==null)return;
        for(Handle job:new ArrayList<>(state.queue))if(job.owner.get()==player)pause(state,job,snapshotTime(state,job),"logout");
    }
}
