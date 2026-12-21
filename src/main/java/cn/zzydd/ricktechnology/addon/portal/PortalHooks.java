/** 【主附属】本体发射作用域与单端事件共用门元数据。退款、紧急、标点、高度与模块入口互相定位于本文件。
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code config/AddonConfig.java}、{@code Diagnostics.java}、{@code portal/EmergencyFall.java}
 * {@code portal/EmergencyOpening.java}、{@code server/EmergencyService.java}
 * {@code compat/EntityIdentity.java}、{@code server/EntityResolver.java}
 * {@code upgrade/ModuleStore.java}、{@code upgrade/DiceBilling.java}、{@code weapon/PortalWeaponService.java}
 * {@code logging/PerformanceTracker.java}、{@code portal/PingBlockPolicy.java}
 * {@code portal/PingPlacement.java}、{@code server/PingService.java}、{@code portal/PortalAccess.java}
 * {@code server/PortalLedger.java}、{@code server/RefundService.java}、{@code server/SelectionService.java}
 * {@code server/ServerRuntime.java}、{@code upgrade/UpgradePortals.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code portal/EmergencyFall.java}、{@code emergency/EmergencyHeat.java}
 * {@code emergency/EmergencyPassage.java}：下方 configured 的两端元数据独立持久化其首次穿越收据。
 * {@code portal/EmergencyOpening.java}、{@code portal/HeightCorrection.java}
 * {@code mixin/PortalEntityMixin.java}、{@code portal/NativePortalEvents.java}
 * {@code upgrade/ModuleOpeningAccount.java}、{@code upgrade/UpgradePortals.java}
 * {@code upgrade/UpgradePower.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */

package cn.zzydd.ricktechnology.addon.portal;

import cn.zzydd.mcmod.rick_technology.api.PortalEndpoint;
import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle.Requested;
import cn.zzydd.mcmod.rick_technology.item.gun.*;
import cn.zzydd.mcmod.rick_technology.portal.*;
import cn.zzydd.mcmod.rick_technology.history.PortalHistoryEntry;
import cn.zzydd.mcmod.rick_technology.waypoint.PortalWaypointStore;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.logging.PerformanceTracker;
import cn.zzydd.ricktechnology.addon.compat.EntityIdentity;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.server.*;
import cn.zzydd.ricktechnology.addon.upgrade.ModuleStore;
import cn.zzydd.ricktechnology.addon.upgrade.UpgradePortals;
import cn.zzydd.ricktechnology.addon.weapon.PortalWeaponService;
import net.minecraft.core.Direction;
import net.minecraft.nbt.*;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.*;
import java.util.function.Supplier;

/** NativePortalEvents restores this request's scope on the server thread for a delayed exit. */
@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID)
public final class PortalHooks {
    public static final String META="rick_technology_addon:portal";
    // Linked: PortalAdvancements attaches provenance to the real completed pair.
    private static final ThreadLocal<Scope> ACTIVE=new ThreadLocal<>();
    public static final class Scope {
        public final ServerPlayer player;
        public final ItemStack gun;
        public final CompoundTag metadata;
        public UUID pair;
        public UUID boundEntity;
        private SelectionService.Shot pointShot;
        PortalGunData.Target heightTarget;
        public Integer correctedY;
        public PortalGunData.Target correctedTarget;
        public PortalEntity emergencySource,emergencyTarget;
        public PortalEntity weaponSource,weaponTarget;
        public PortalEntity advancementSource;
        public boolean advancementFuelPaid;
        public boolean emergencyReadyChecked;
        /** Captured before native charging; zero is ordinary, one is zero-extra compensation. */
        public int fuelCost;
        // 首门倍率只属于本次请求。收据由实际扣款账户填写，禁止从当前手持物或穿越者反推。
        public UUID openingUniverse;
        public int openingUses = 1;
        public int emergencyQuote;
        public boolean foreignAccount;
        public cn.zzydd.mcmod.rick_technology.api.PortalLifecycle.Receipt debit;
        public boolean refundOverload;
        public EmergencyFall.Snapshot fallSnapshot;
        public long trace(){return metadata.getLong("trace");}
        public Scope(ServerPlayer player,ItemStack gun,CompoundTag metadata) {this.player=player;this.gun=gun;this.metadata=metadata;}
    }
    private PortalHooks() {}
    public static <T> T scoped(Scope scope,Supplier<T> action) {
        try (var ignored = enter(scope)) { return action.get(); }
    }
    public static cn.zzydd.mcmod.rick_technology.api.PortalLifecycle.Scope enter(Scope scope) {
        Scope previous = ACTIVE.get();
        ACTIVE.set(scope);
        return () -> { if (previous == null) ACTIVE.remove(); else ACTIVE.set(previous); };
    }
    public static Scope active() { return ACTIVE.get(); }
    public static CompoundTag data(PortalEntity portal) {return EntityIdentity.data(portal).getCompound(META);}
    public static Scope opening(Requested request,PortalGunData.Target target) {
        var player=request.player;
        var stack=request.stack;
        CompoundTag meta=new CompoundTag();
        // Only the actual winning offer can supply a pin, hit face or bound entity. No hand lookup
        // here: another provider may have won with exactly the same coordinates.
        boolean emergency=EmergencyService.selected(request,target);
        var selected=emergency?null:SelectionService.selected(request,target);
        boolean entity=selected!=null && selected.isEntity();
        PingService.Mark ping=selected==null?null:selected.pointPing();
        boolean skipY=emergency || ping!=null || entity
            || !AddonConfig.settings().ySearchEnabled() || !EntityResolver.supportedGun(stack) || isSavedTarget(player,target);
        meta.putLong("trace",Diagnostics.nextTrace());
        meta.putBoolean("skipY",skipY);
        if (!skipY && Diagnostics.isDetailed()) meta.putLong("startNanos", System.nanoTime());
        meta.putBoolean("emergency",emergency);
        if(selected!=null && selected.isPing())
            meta.putBoolean(cn.zzydd.ricktechnology.addon.advancement.PortalAdvancements.PING,true);
        // Linked: PortalWeaponService binds identity at creation, never from a later mode switch.
        meta.putBoolean(PortalWeaponService.TRAP,!emergency&&PortalWeaponService.mode(stack));
        // Linked: UniverseBorders persists a personal pass only after this coordinate/Ping route
        // actually traverses a yellow portal to the outside of an owned universe's border.
        meta.putBoolean(cn.zzydd.ricktechnology.addon.parallel.UniverseBorders.ROUTE,
            !emergency && !entity
            && cn.zzydd.ricktechnology.addon.parallel.UniverseBorders.yellow(stack));
        // Linked to EmergencyHeat: only this exact supported gun heats after its owner traverses.
        meta.putBoolean("heatSupported",emergency && EntityResolver.supportedGun(stack));
        captureModules(meta,stack);
        if(ping!=null) {meta.put("ping",PingPlacement.encode(ping.seed()));meta.putLong("pingTrace",ping.trace());}
        if(emergency) captureEmergency(meta,player);
        Scope scope=new Scope(player,stack,meta);
        if(ping!=null)scope.pointShot=selected;
        if(entity && !meta.getBoolean(PortalWeaponService.TRAP))scope.boundEntity=selected.boundEntity();
        if(emergency)scope.fallSnapshot=EmergencyService.fallSnapshot(request,target);
        return scope;
    }
    private static boolean isSavedTarget(ServerPlayer player,PortalGunData.Target target) {
        return PortalWaypointStore.get(player).stream().anyMatch(p->p.x()==target.x()&&p.y()==target.y()&&p.z()==target.z()
            &&p.horizontal()==target.horizontal()&&p.dimension().equals(target.dimension()));
    }
    private static void captureModules(CompoundTag meta,ItemStack stack) {
        if (!ModuleStore.supported(stack)) return;
        meta.putUUID(UpgradePortals.GUN,RefundService.identify(stack));
        meta.putBoolean(UpgradePortals.SAFE,ModuleStore.antiCrush(stack));
    }
    private static void captureEmergency(CompoundTag meta,ServerPlayer player) {
        EmergencyOpening.capture(meta,player);
        ListTag ids=new ListTag();
        for(UUID id:ServerRuntime.get(player.server).emergencyAllowed(player))ids.add(NbtUtils.createUUID(id));
        meta.put("allowed",ids);
    }
    /** The entrance can exist alone. Attach its own snapshot before tracking, never charge here. */
    @SubscribeEvent public static void configured(PortalEndpoint.Configured event) {
        PortalEntity portal=event.portal;
        ((PortalAccess)(Object)portal).rtaddon$resetPolicy();
        Scope scope=ACTIVE.get();
        // A nested personal passage can have the same player and a different pair.
        if(scope==null || !portal.pairId().equals(scope.pair) || !portal.ownerId().equals(scope.player.getUUID()))return;
        // A module may have been removed while native asynchronous preparation was pending.
        if(scope.metadata.hasUUID(UpgradePortals.GUN))
            scope.metadata.putBoolean(UpgradePortals.SAFE,ModuleStore.antiCrush(scope.gun));
        // EmergencyPassage writes only the real endpoints later. Every new opening starts
        // from a fresh scope, so another pair opened by the same gun gets a new first use.
        if(scope.advancementSource==null)scope.advancementSource=portal;
        EntityIdentity.data(portal).put(META,scope.metadata.copy());
        // UpgradeEvents.joined indexes admitted endpoints, including restored ones. A ticket
        // refusal here can otherwise leave an unspawned exit in the live gun index.
        PortalWeaponService.configured(scope,portal);
        if(scope.metadata.getBoolean("emergency")) {
            if(scope.emergencySource==null)scope.emergencySource=portal;
            else scope.emergencyTarget=portal;
            int ticks=scope.metadata.getInt(EmergencyOpening.META_KEY);
            portal.openingOverride(ticks);
            Diagnostics.info("EMERGENCY_ANIMATION_ATTACHED","trace",scope.trace(),"pair",portal.pairId(),
                "portal",portal.getUUID(),"dimension",portal.level().dimension().location(),"overrideTicks",ticks,
                "decision",ticks==0?"keep_native":"entity_scoped","traversalChecks","native");
        }
    }
    /** UpgradeEvents still owns world leave and NBT re-entry. A real removal needs the live partner. */
    @SubscribeEvent public static void removing(PortalEndpoint.Removing event) {
        PortalWeaponService.removed(event.portal);
    }
    public static void chargedReceipt(ServerPlayer player, ItemStack stack, int energy, int fluid,
                                      int spentOverload, boolean refundOverload) {
        Scope scope=ACTIVE.get();
        int overload=refundOverload?spentOverload:0;
        if(energy==0&&fluid==0&&spentOverload==0)return;
        if(scope==null || scope.pair==null || scope.gun!=stack) {
            Diagnostics.error("REFUND_RECEIPT_MISSING",null,"owner",player.getUUID(),"energy",energy,"fluid",fluid);return;
        }
        UUID gun=RefundService.identify(stack);
        if(PortalWeaponService.trap(scope)){
            cn.zzydd.ricktechnology.addon.upgrade.DiceBilling.prepaid(player,stack,fluid,
                    cn.zzydd.ricktechnology.addon.upgrade.DiceBilling.roll(stack,fluid));
            Diagnostics.info("PORTAL_WEAPON_CHARGED","trace",scope.trace(),"pair",scope.pair,"owner",player.getUUID(),
                "gun",gun,"energy",energy,"baseFluid",fluid,"overload",spentOverload,
                "compensatedFluidCost",scope.fuelCost,"refundEligible",false);
            return;
        }
        if(scope.fuelCost>0) {
            scope.advancementFuelPaid=!scope.metadata.getBoolean("emergency")&&scope.fuelCost>1
                &&fluid+spentOverload>=scope.fuelCost;
            Diagnostics.info("MODULE_FUEL_POWER_CHARGED","trace",scope.trace(),"pair",scope.pair,"owner",player.getUUID(),
                "gun",gun,"energy",energy,"baseFluid",fluid,"extraUses",scope.fuelCost-1,"totalFluidCost",scope.fuelCost,"refundEligible",false);return;
        }
        if(energy==0&&fluid==0&&overload==0)return;
        if (scope.openingUses > 1) {
            // 超载先付固定开拓费，最后一次才是普通票。固定部分连同对应 FE 永不进退款或骰池。
            int fixed = scope.openingUses - 1;
            int ticketReserve = Math.max(0, spentOverload - fixed);
            fluid -= fixed - Math.min(fixed, spentOverload);
            overload = refundOverload ? ticketReserve : 0;
            energy /= scope.openingUses;
        }
        PortalLedger.get(player.server).charged(scope.pair,player.getUUID(),gun,energy,fluid,overload,ModuleStore.dice(stack));
        Diagnostics.info("PORTAL_CHARGED","trace",scope.trace(),"pair",scope.pair,"owner",player.getUUID(),"gun",gun,"energy",energy,"fluid",fluid,"overload",overload);
    }
    public static void closed(PortalEntity portal) {
        if(!(portal.level() instanceof ServerLevel level) || level.getServer().isStopped())return;
        if(PortalLedger.get(level.getServer()).closed(portal.pairId())) {
            Diagnostics.info("REFUND_QUEUED","pair",portal.pairId(),"owner",portal.ownerId());
            ServerPlayer owner=level.getServer().getPlayerList().getPlayer(portal.ownerId());if(owner!=null)RefundService.pay(owner);
        }
    }
    public static Set<UUID> restoreAllowed(PortalEntity portal) {
        CompoundTag tag=data(portal);if(!tag.getBoolean("emergency"))return null;
        Set<UUID> result=new HashSet<>();result.add(portal.ownerId());
        ListTag rows=tag.getList("allowed",Tag.TAG_INT_ARRAY);
        for(int i=0;i<Math.min(rows.size(),1025);i++) {
            try{result.add(NbtUtils.loadUUID(rows.get(i)));}catch(IllegalArgumentException ignored){}
        }
        return Set.copyOf(result);
    }
    public static boolean allowed(Entity entity,PortalEntity portal) {
        Set<UUID> allowed=((PortalAccess)(Object)portal).rtaddon$allowed();if(allowed==null)return true;
        if(entity.getPassengers().isEmpty())return allowedOne(entity,allowed);
        // Reject disallowed passengers as well; a permitted vehicle must not smuggle another entity.
        ArrayDeque<Entity> queue=new ArrayDeque<>();queue.add(entity);int checked=0;
        while(!queue.isEmpty()) {
            Entity next=queue.removeFirst();if(++checked>256)return false;
            if(!allowedOne(next,allowed))return false;
            if(next.getPassengers().size()>256-checked-queue.size())return false;
            queue.addAll(next.getPassengers());
        }
        return true;
    }
    private static boolean allowedOne(Entity entity,Set<UUID> allowed) {
        return entity instanceof ItemEntity||entity instanceof ExperienceOrb||allowed.contains(entity.getUUID())
            ||allowed.contains(EntityIdentity.existing(entity));
    }
    public record Destination(PortalGunData.Target target,PortalPlacementService.Placement placement,boolean usable) {}
    /** Runs at native placement preparation, before its normal required-chunk computation. */
    public static PortalPlacementService.Placement initialPlacement(PortalPlacementService.Placement original) {
        Scope scope=ACTIVE.get();
        return hasPointPing(scope)?PingPlacement.initial(scope.metadata.getCompound("ping"),original):original;
    }
    private static boolean hasPointPing(Scope scope) {
        return scope!=null && !scope.metadata.getBoolean("emergency") && scope.metadata.contains("ping",Tag.TAG_COMPOUND);
    }
    /** Recheck only the local marker geometry after the original chunk preparation has finished. */
    public static Destination destination(ServerLevel level,PortalGunData.Target target,PortalPlacementService.Placement original,Scope scope) {
        if (hasPointPing(scope)) return pointDestination(level,target,original,scope);
        // Ordinary Y correction runs later, after native target tickets have loaded the terrain.
        return new Destination(target,original,true);
    }
    private static Destination pointDestination(ServerLevel level,PortalGunData.Target target,
            PortalPlacementService.Placement original,Scope scope) {
        long started=PerformanceTracker.begin();
        try {
            var result=PingPlacement.resolve(PingPlacement.loaded(level),PingPlacement.decode(scope.metadata.getCompound("ping")),
                original.normal(),PingBlockPolicy.resolve(AddonConfig.settings().pingBlockedBlocks()));
            logPointPlacement(scope,original,result);
            if(!result.usable()) {
                if(result.rejection()!=null)Diagnostics.info("PING_PLACEMENT_REJECTED","trace",scope.trace(),
                    "pingTrace",scope.metadata.getLong("pingTrace"),"owner",scope.player.getUUID(),"detail",result.rejection());
                SelectionService.pingCreationBlocked(scope.pointShot,result.reason());return new Destination(target,original,false);
            }
            var placement=result.placement();
            var corrected=PingPlacement.target(placement.center(),target.dimension(),placement.normal().getAxis()==Direction.Axis.Y);
            scope.correctedTarget=corrected;
            return new Destination(corrected,result.placement(),true);
        } catch(RuntimeException error) {
            Diagnostics.error("PING_PLACEMENT_ERROR",error,"trace",scope.trace());
            SelectionService.pingCreationBlocked(scope.pointShot,"failed");return new Destination(target,original,false);
        } finally {
            if(started!=0)ServerRuntime.get(level.getServer()).performance.end(PerformanceTracker.Task.PING_TARGET,started);
        }
    }
    private static void logPointPlacement(Scope scope,PortalPlacementService.Placement original,PingPlacement.Result result) {
        Diagnostics.info("PING_PLACEMENT","trace",scope.trace(),"pingTrace",scope.metadata.getLong("pingTrace"),"stage","after_native_preparation",
            "reason",result.reason(),"usable",result.usable(),"candidates",result.candidates(),"reads",result.reads(),
            "placement",result.placement(),"requestedNormal",original.normal(),
            "orientationPolicy","wall_vertical_else_native",
            "orientationChanged",result.usable()&&result.placement().normal()!=original.normal(),
            "ordinaryYSearch",false,"nativeCollisionUnchanged",true);
        if(result.safeFooting()!=null)Diagnostics.info("PING_SAFE_FOOTING","trace",scope.trace(),
            "pingTrace",scope.metadata.getLong("pingTrace"),"owner",scope.player.getUUID(),
            "detail",result.safeFooting(),"nativeTraversalUnchanged",true);
    }
    public static PortalHistoryEntry history(PortalHistoryEntry entry) {
        Scope scope=ACTIVE.get();if(scope==null)return entry;
        if(scope.correctedTarget!=null) {
            var t=scope.correctedTarget;
            return new PortalHistoryEntry(entry.id(),entry.source(),new PortalHistoryEntry.Endpoint(t.x(),t.y(),t.z(),t.dimension(),t.horizontal()),entry.style(),entry.createdAt());
        }
        if(scope.correctedY==null)return entry;
        var d=entry.destination();
        return new PortalHistoryEntry(entry.id(),entry.source(),new PortalHistoryEntry.Endpoint(d.x(),scope.correctedY,d.z(),d.dimension(),d.horizontal()),entry.style(),entry.createdAt());
    }
    public static PortalPlacementService.Placement shiftY(PortalPlacementService.Placement original,int from,int to) {
        return from==to?original:new PortalPlacementService.Placement(original.center().add(0,(double)to-from,0),original.normal());
    }
}
