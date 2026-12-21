/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code config/AddonConfig.java}、{@code network/AddonNetwork.java}、{@code compat/CooldownAccess.java}
 * {@code Diagnostics.java}、{@code portal/EmergencyFall.java}、{@code server/EntityResolver.java}
 * {@code server/FailureFeedback.java}、{@code core/GunPriority.java}、{@code upgrade/ModuleOverload.java}
 * {@code upgrade/ModuleStore.java}、{@code logging/PerformanceTracker.java}、{@code server/PortalLedger.java}
 * {@code core/PreloadMode.java}、{@code server/RefundService.java}、{@code server/ServerRuntime.java}
 * {@code upgrade/UpgradePower.java}、{@code emergency/EmergencyHeat.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code mixin/ModNetworkingMixin.java}、{@code portal/PortalHooks.java}
 * {@code portal/NativePortalEvents.java}、{@code server/SelectionService.java}
 * {@code server/ServerRuntime.java}、{@code phase/VoidPhase.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.server;

import cn.zzydd.mcmod.rick_technology.waypoint.PlayerPortalTarget;
import cn.zzydd.mcmod.rick_technology.item.gun.*;
import cn.zzydd.mcmod.rick_technology.menu.PortalGunMenu;
import cn.zzydd.mcmod.rick_technology.network.*;
import cn.zzydd.mcmod.rick_technology.api.PortalFire;
import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle.Requested;
import cn.zzydd.mcmod.rick_technology.portal.PortalEntity;
import cn.zzydd.mcmod.rick_technology.api.RickTechnologyApi;
import cn.zzydd.mcmod.rick_technology.waypoint.*;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.citadel.CitadelAccess;
import cn.zzydd.ricktechnology.addon.core.GunPriority;
import cn.zzydd.ricktechnology.addon.core.PreloadMode;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.compat.CooldownAccess;
import cn.zzydd.ricktechnology.addon.compat.BtcEmergencyBridge;
import net.minecraft.resources.ResourceLocation;
import cn.zzydd.ricktechnology.addon.logging.PerformanceTracker;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import cn.zzydd.ricktechnology.addon.portal.EmergencyFall;
import cn.zzydd.ricktechnology.addon.parallel.WorldMountAdapter;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import java.util.*;

/** One key press, one authoritative swap, one call to the original fire method. */
public final class EmergencyService {
    private static final TicketType<UUID> WARM=TicketType.create("rick_technology_addon_emergency",Comparator.comparing(UUID::toString));
    private static final ThreadLocal<Shot> ACTIVE=new ThreadLocal<>();
    private final ServerRuntime runtime;
    private final Map<UUID,Long> lastFire=new HashMap<>();
    private final Set<UUID> warmUnavailable=new HashSet<>();
    private final Map<UUID,Long> warmRetryAfter=new HashMap<>();
    private final Map<UUID,Lease> leases=new HashMap<>();
    // Exists while BTC is preparing as well as after our ordinary chunk tickets are available.
    private final Map<UUID, ResourceLocation> externalPins = new HashMap<>();
    private PreloadMode loadMode;
    private static final class Lease {
        final ServerLevel level;
        final Set<ChunkPos> chunks;
        final PortalGunData.Target target;
        final long requestedAt;
        final PreloadMode mode;
        boolean ready,reportedWait;
        Lease(ServerLevel level,Set<ChunkPos> chunks,PortalGunData.Target target,long requestedAt,PreloadMode mode) {
            this.level=level;this.chunks=chunks;this.target=target;this.requestedAt=requestedAt;this.mode=mode;
        }
    }
    /** Admission happens after the request is created. Only EmergencyAccepted advances this revision. */
    private static final class Shot {
        final EmergencyService service;
        final ServerPlayer player;
        final ItemStack gun;
        final UUID waypoint;
        final PortalGunData.Target target,baseline;
        final boolean hadTarget;
        final int distance;
        final long sequence=PortalFire.nextSequence();
        final EmergencyFall.Snapshot fallSnapshot;
        long acceptedRevision=-1;
        Shot(EmergencyService service,ServerPlayer player,ItemStack gun,PortalWaypoint point,EmergencyFall.Snapshot fallSnapshot) {
            this.service=service;this.player=player;this.gun=gun;this.fallSnapshot=fallSnapshot;
            waypoint=point.id();target=target(point);
            baseline=PlayerPortalTarget.target(player,gun,player.level().dimension().location());
            hadTarget=PlayerPortalTarget.hasTarget(player);distance=PlayerPortalTarget.distance(player);
        }
    }
    public EmergencyService(ServerRuntime runtime){this.runtime=runtime;}
    public void sync(ServerPlayer player) {AddonNetwork.send(player,new AddonNetwork.PinState(PortalLedger.get(runtime.server).pin(player.getUUID())));}
    /** PrimeRetaliation resolves the same saved pin without requesting a chunk ticket. */
    public static PortalWaypoint pinned(ServerPlayer player) {
        UUID id=PortalLedger.get(player.server).pin(player.getUUID());
        if(id==null)return null;
        return PortalWaypointStore.get(player).stream().filter(p->p.id().equals(id)).findFirst().orElse(null);
    }
    public void pin(ServerPlayer player,UUID id) {
        if(!(player.containerMenu instanceof PortalGunMenu menu) || !EntityResolver.supportedGun(player.getItemInHand(menu.hand())))return;
        PortalWaypoint point=PortalWaypointStore.get(player).stream().filter(p->p.id().equals(id)).findFirst().orElse(null);
        if(point==null){notice(player,"point_missing");return;}
        var store=PortalLedger.get(runtime.server);
        // WorldMountAdapter's persistent key also identifies dormant/deleted addon universes.
        // Coordinates remain in the native waypoint store; only emergency pinning is restricted.
        if(!id.equals(store.pin(player.getUUID()))&&WorldMountAdapter.id(point.dimension())!=null){
            notice(player,"parallel_point");
            Diagnostics.info("EMERGENCY_PIN_REJECTED","owner",player.getUUID(),"reason","parallel_universe","dimension",point.dimension());
            return;
        }
        store.pin(player.getUUID(),id.equals(store.pin(player.getUUID()))?null:id);
        sync(player);release(player.getUUID(),"pin_changed");warmRetryAfter.remove(player.getUUID());warmUnavailable.remove(player.getUUID());
        // Coalesce rapid pin changes: only the final point is warmed on the next periodic tick.
        Diagnostics.info("EMERGENCY_PIN","owner",player.getUUID(),"waypoint",store.pin(player.getUUID()),"loading",AddonConfig.settings().emergencyChunkLoading());
    }
    public void clearExternalPin(ServerPlayer player, ResourceLocation dimension) {
        var point = pinned(player);
        if (point == null || !point.dimension().equals(dimension)) return;
        PortalLedger.get(runtime.server).pin(player.getUUID(), null);
        release(player.getUUID(), "btc_admin_clear");
        sync(player);
    }

    public void fire(ServerPlayer player,EmergencyFall.Input keySnapshot) {
        cn.zzydd.ricktechnology.addon.wheel.WheelService.interrupt(player);
        cn.zzydd.ricktechnology.addon.upgrade.UpgradePower.withCostPolicy(() -> fireWithCostPolicy(player,keySnapshot));
    }
    private void fireWithCostPolicy(ServerPlayer player,EmergencyFall.Input keySnapshot) {
        long tick=runtime.tick;
        if(tick-lastFire.getOrDefault(player.getUUID(),-100L)<10)return;
        lastFire.put(player.getUUID(),tick);
        // One server-authorized key snapshot, before equipment changes or native preparation.
        EmergencyFall.Snapshot fallSnapshot=EmergencyFall.capture(player,keySnapshot);
        long started=PerformanceTracker.begin();Shot shot;
        try {shot=prepare(player,fallSnapshot);}finally{runtime.performance.end(PerformanceTracker.Task.EMERGENCY_PLAN,started);}
        if(shot==null)return;
        Shot previous=ACTIVE.get();ACTIVE.set(shot);
        try {
            Diagnostics.info("EMERGENCY_FIRE","owner",player.getUUID(),"target",shot.target,"loading",AddonConfig.settings().emergencyChunkLoading());
            ModNetworking.fire(new FirePortalPayload(InteractionHand.MAIN_HAND),player);
        } catch(RuntimeException|Error error) {
            Diagnostics.error("EMERGENCY_FIRE_EXCEPTION",error,"owner",player.getUUID(),"target",shot.target);throw error;
        } finally {
            if(previous==null)ACTIVE.remove();else ACTIVE.set(previous);
        }
    }
    private Shot prepare(ServerPlayer player,EmergencyFall.Snapshot fallSnapshot) {
        cn.zzydd.ricktechnology.addon.weapon.WeaponService.stop(player);
        if(!player.isAlive()||player.isSpectator()){rejected(player,"invalid_player",null);return null;}
        // Linked: PortalWeaponService excludes ONLY active portal-mode guns, not other lethal modes.
        // This refusal is a notice only: no equip, resource charge, failure sound or smoke.
        GunChoice available=bestGun(player,false);
        if(available.slot()<0&&available.portalWeapons()>0){notice(player,"portal_weapon");return null;}
        PortalWaypoint point=pinned(player);
        if(point==null){rejected(player,"no_point",null);return null;}
        if(WorldMountAdapter.id(point.dimension())!=null){notice(player,"parallel_point");return null;}
        // Check both endpoints: returning FROM a BTC save must not use a green gun either.
        boolean yellowOnly=RickTechnologyApi.isExternalDimension(player.level().dimension().location())
            ||RickTechnologyApi.isExternalDimension(point.dimension());
        GunChoice choice=bestGun(player,yellowOnly);
        if(choice.slot()<0){
            if(choice.portalWeapons()>0){notice(player,"portal_weapon");return null;}
            rejected(player,yellowOnly&&choice.green()>0?"green_cross_save":"no_gun",null);return null;
        }
        ItemStack stack=player.getInventory().getItem(choice.slot());
        PortalGunItem gun=(PortalGunItem)stack.getItem();GunPriority resources=priority(stack);
        Diagnostics.info("EMERGENCY_GUN_SELECTED","owner",player.getUUID(),"slot",choice.slot(),"tier",gun.tier(),
            "yellowOnly",yellowOnly,"yellow",choice.yellow(),"green",choice.green(),"ready",resources.ready(),
            "energy",resources.energy(),"fluid",resources.fluid(),"cost",resources.cost(),"completeShots",resources.remainingShots(),
            "compensatedFluidCost",resources.compensatedFluidCost());
        if(!equip(player,choice.slot())){rejected(player,"equip_failed",stack);return null;}
        // 与 EmergencyHeat.rejectFire 联动：热惩罚优先白色刷新去抖，保留红字及拒绝音；不在此重算热量。
        if(cn.zzydd.ricktechnology.addon.emergency.EmergencyHeat.rejectFire(player,stack))return null;
        if(player.getCooldowns().isOnCooldown(stack.getItem())&&!((CooldownAccess)player.getCooldowns()).rtaddon$isBlast(stack.getItem())) {
            rejected(player,((CooldownAccess)player.getCooldowns()).rtaddon$isBtc(stack.getItem())?"btc_cooldown":"cooldown",stack);return null;
        }
        // The base cancels the earlier pending shot only after accepting a valid emergency request.
        // Resource checks and their player messages stay with native fire, including an empty best gun.
        if(!resources.ready())Diagnostics.info("EMERGENCY_RESOURCE_CHECK_DEFERRED","owner",player.getUUID(),
            "energy",resources.energy(),"fluid",resources.fluid(),"handler","native_fire");
        return new Shot(this,player,stack,point,fallSnapshot);
    }
    private static void rejected(ServerPlayer player,String reason,ItemStack attemptedGun) {
        notice(player,reason);
        // 与 ModNetworkingMixin/FailureFeedback 的原生去抖合同一致；BTC冷却和热惩罚不是白色刷新。
        if(reason.equals("cooldown")) {
            Diagnostics.debug("FIRE_INPUT_IGNORED","owner",player.getUUID(),"reason","emergency_"+reason);return;
        }
        // 【主附属】紧急意图在进入本体fire前失败，也只为可选黄绿枪反馈一次。
        if(attemptedGun==null) {
            GunChoice choice=bestGun(player,false);
            if(choice.slot()<0)return;
            attemptedGun=player.getInventory().getItem(choice.slot());
        }
        FailureFeedback.sound(player,attemptedGun,"emergency_"+reason);
    }
    private record GunChoice(int slot,int yellow,int green,int portalWeapons) {}
    private static GunChoice bestGun(ServerPlayer player,boolean yellowOnly) {
        int best=-1,yellow=0,green=0,portalWeapons=0;GunPriority rank=null;
        for(int slot=0;slot<=40;slot++) {
            if(slot>=36&&slot<40)continue;
            ItemStack stack=player.getInventory().getItem(slot);if(!EntityResolver.supportedGun(stack))continue;
            if(cn.zzydd.ricktechnology.addon.weapon.PortalWeaponService.mode(stack)){portalWeapons++;continue;}
            GunPriority candidate=priority(stack);
            if(candidate.yellow())yellow++;else green++;
            if(!candidate.eligible(yellowOnly))continue;
            if(best<0||candidate.compareTo(rank)>0){best=slot;rank=candidate;}
        }
        return new GunChoice(best,yellow,green,portalWeapons);
    }
    private static GunPriority priority(ItemStack stack) {
        PortalGunTier tier=((PortalGunItem)stack.getItem()).tier();
        return new GunPriority(tier==PortalGunTier.EVIL_MORTY,PortalGunData.energy(stack),cn.zzydd.ricktechnology.addon.upgrade.ModuleOverload.available(stack),tier.defaultOpenEnergyCost(),
            cn.zzydd.ricktechnology.addon.upgrade.ModuleStore.reagent(stack)
                ?cn.zzydd.ricktechnology.addon.upgrade.UpgradePower.configuredFluidCost():0);
    }

    public static boolean equip(ServerPlayer player,int slot) {
        var inventory=player.getInventory();int main=inventory.selected;
        if(main<0||main>=9){main=0;inventory.selected=0;}
        if(slot==main){Diagnostics.debug("EMERGENCY_EQUIP","owner",player.getUUID(),"result","already_held");return true;}
        ItemStack gun=inventory.getItem(slot),held=inventory.getItem(main);
        // These are vanilla backing lists. Full inventory is safe: this is a swap, not an insertion.
        inventory.items.set(main,gun);
        if(slot==40)inventory.offhand.set(0,held);else inventory.items.set(slot,held);
        if(player.getMainHandItem()!=gun)return false;
        if(inventory.getItem(slot)!=held && !held.isEmpty()) {
            // Bounded recovery for an inventory extension that rejected the return slot.
            // Never drop a second copy if that extension moved the item to another slot.
            boolean stored=false;
            for(int i=0;i<inventory.getContainerSize();i++)if(inventory.getItem(i)==held){stored=true;break;}
            if(!stored) {
                var dropped=player.drop(held,false);
                Diagnostics.warn("EMERGENCY_ITEM_DROP_FALLBACK","owner",player.getUUID(),"spawned",dropped!=null);
                if(dropped==null){inventory.items.set(main,held);inventory.setItem(slot,gun);return false;}
            }
            if(inventory.getItem(slot)==gun)inventory.setItem(slot,ItemStack.EMPTY);
        }
        Diagnostics.info("EMERGENCY_EQUIP","owner",player.getUUID(),"fromSlot",slot,"mainSlot",main,"swapped",true);
        inventory.setChanged();player.containerMenu.broadcastChanges();player.inventoryMenu.broadcastChanges();return true;
    }
    /** Only the input/weapon and blast-cooldown guards run before an Intent can have a winner. */
    public static boolean isActive(ItemStack stack) { Shot s=ACTIVE.get();return s!=null&&s.gun==stack; }
    public static boolean offer(PortalFire.Intent event) {
        Shot shot=ACTIVE.get();
        if (shot==null || shot.player!=event.player || shot.gun!=event.stack) return false;
        event.offer(PortalFire.Kind.EMERGENCY,shot.sequence,shot.target,shot);
        return true;
    }
    public static boolean selected(PortalFire.Route route,PortalGunData.Target target) {
        return route.source instanceof Shot shot && shot.player==route.player && shot.gun==route.stack && shot.target.equals(target);
    }
    private static Shot winner(Requested request) {
        return request.emergency && request.source instanceof Shot shot
            && shot.player==request.player && shot.gun==request.stack && shot.target.equals(request.selected)?shot:null;
    }
    public static boolean selected(Requested request,PortalGunData.Target target) {
        Shot shot=winner(request);
        // The same Citadel trip can be normalized to the safe home coordinates by NativePortalEvents.
        // It remains an emergency (permissions, heat and fall), but the old image no longer applies.
        return shot!=null && (shot.target.equals(target) || CitadelAccess.redirect(shot.target).equals(target));
    }
    /** A later pin change never changes an already accepted pair's photograph or fall snapshot. */
    public static UUID waypoint(Requested request,PortalGunData.Target target) {
        Shot shot=winner(request);
        return shot!=null && shot.target.equals(target)?shot.waypoint:null;
    }
    public static EmergencyFall.Snapshot fallSnapshot(Requested request,PortalGunData.Target target) {
        return selected(request,target)?((Shot)request.source).fallSnapshot:null;
    }
    public static void accepted(Requested request) {
        Shot shot=winner(request);
        if (shot==null || shot.acceptedRevision!=-1) return;
        var selections=shot.service.runtime.selections;
        selections.emergencyAccepted(shot.player);
        shot.acceptedRevision=selections.revision(shot.player,InteractionHand.MAIN_HAND);
    }
    public static PortalGunData.Target asyncTarget(Requested request,PortalGunData.Target current) {
        if (current==null || !(request.source instanceof Shot)) return current;
        Shot shot=winner(request);
        if (shot==null) return null;
        boolean valid=!cn.zzydd.ricktechnology.addon.weapon.PortalWeaponService.mode(shot.gun)
            && shot.service.runtime.server.getPlayerList().getPlayer(shot.player.getUUID())==shot.player
            && shot.service.runtime.selections.revision(shot.player,InteractionHand.MAIN_HAND)==shot.acceptedRevision
            && PlayerPortalTarget.hasTarget(shot.player)==shot.hadTarget && shot.baseline.equals(current)
            && PlayerPortalTarget.distance(shot.player)==shot.distance;
        if(!valid)Diagnostics.info("EMERGENCY_ASYNC_CANCELED","owner",shot.player.getUUID(),"reason","new_intent_or_gun_changed");
        return valid?shot.target:null;
    }
    public void tick() {
        PreloadMode configured=AddonConfig.settings().emergencyChunkLoading();
        if(configured!=loadMode) {
            for(UUID owner:owners())release(owner,"mode_changed");
            warmRetryAfter.clear();warmUnavailable.clear();
            Diagnostics.info("EMERGENCY_LOADING_MODE","previous",loadMode,"mode",configured,"ticking",configured.ticking(),
                "preload",configured!=PreloadMode.OFF,"nativeFireUnchanged",true);
            loadMode=configured;
        }
        if(runtime.tick%20!=0)return;
        for(ServerPlayer player:runtime.server.getPlayerList().getPlayers()){
            long started=PerformanceTracker.begin();
            try{warm(player);}finally{runtime.performance.end(PerformanceTracker.Task.CHUNK_TICKETS,started);}
            RefundService.pay(player);
        }
    }
    private void warm(ServerPlayer player) {
        if(runtime.tick<warmRetryAfter.getOrDefault(player.getUUID(),0L))return;
        PortalWaypoint point=pinned(player);
        if(point==null) {
            release(player.getUUID(),"point_missing");
            if(PortalLedger.get(runtime.server).pin(player.getUUID())!=null){PortalLedger.get(runtime.server).pin(player.getUUID(),null);sync(player);}
            return;
        }
        // A previously pinned point may be edited into a parallel dimension in the native UI.
        if(WorldMountAdapter.id(point.dimension())!=null){release(player.getUUID(),"parallel_point");return;}
        if(loadMode==PreloadMode.OFF)return;
        PortalGunData.Target target=target(point);Lease old=leases.get(player.getUUID());
        ResourceLocation previous = externalPins.get(player.getUUID());
        boolean external = BtcEmergencyBridge.supportsPins() && RickTechnologyApi.isExternalDimension(target.dimension());
        if (previous != null && (!external || !previous.equals(target.dimension()))) release(player.getUUID(), "target_changed");
        if (external && externalPins.putIfAbsent(player.getUUID(), target.dimension()) == null)
            BtcEmergencyBridge.hold(player, target.dimension());
        ServerLevel level=runtime.server.getLevel(ResourceKey.create(Registries.DIMENSION,target.dimension()));
        if(old!=null&&old.level==level&&old.target.equals(target)&&old.mode==loadMode){reportWarm(player.getUUID(),old);return;}
        releaseChunks(player.getUUID(),"target_changed");
        if(level==null) {
            if(warmUnavailable.add(player.getUUID()))Diagnostics.info("EMERGENCY_WARM_SKIPPED","owner",player.getUUID(),"reason","dimension_not_mounted","dimension",target.dimension());
            return; // The base/BTC owns external-world preparation.
        }
        warmUnavailable.remove(player.getUUID());
        Set<ChunkPos> chunks=new HashSet<>();
        // Same footprint formula as base 1.20.1 PortalPairService.requiredChunks (private).
        // Reuse the public radius; the padding is native preparation's 0.75, not a new load radius.
        double radius=PortalEntity.OUTER_RADIUS+0.75;
        int minX=(int)Math.floor(target.x()+0.5-radius)>>4,maxX=(int)Math.floor(target.x()+0.5+radius)>>4;
        int minZ=(int)Math.floor(target.z()+0.5-radius)>>4,maxZ=(int)Math.floor(target.z()+0.5+radius)>>4;
        for(int x=minX;x<=maxX;x++)for(int z=minZ;z<=maxZ;z++)chunks.add(new ChunkPos(x,z));
        Lease lease=new Lease(level,Set.copyOf(chunks),target,runtime.tick,loadMode);
        leases.put(player.getUUID(),lease);
        try {
            for(ChunkPos chunk:chunks) {
                // Weak distance 0 -> FULL; strong distance 2 -> entity ticking. Native scheduler only.
                // getChunkFuture also managed-blocks on the server thread in 1.20.1: do not call it.
                level.getChunkSource().addRegionTicket(WARM,chunk,lease.mode.distance(),player.getUUID());
            }
        } catch(RuntimeException error) {
            release(player.getUUID(),"request_failed");warmRetryAfter.put(player.getUUID(),runtime.tick+1200);Diagnostics.warn("EMERGENCY_WARM_FAILED",error,"owner",player.getUUID(),"mode",loadMode,"retryTicks",1200);return;
        }
        Diagnostics.info("EMERGENCY_WARM_REQUESTED","owner",player.getUUID(),"waypoint",point.id(),"target",target,
            "chunks",chunks.size(),"mode",lease.mode,"distance",lease.mode.distance(),"ticking",lease.mode.ticking());
        reportWarm(player.getUUID(),lease);
    }
    private void reportWarm(UUID owner,Lease lease) {
        if(lease.ready)return;
        for(ChunkPos chunk:lease.chunks)if(lease.level.getChunkSource().getChunkNow(chunk.x,chunk.z)==null) {
            if(!lease.reportedWait&&runtime.tick-lease.requestedAt>=200) {
                lease.reportedWait=true;
                Diagnostics.warn("EMERGENCY_WARM_PENDING","owner",owner,"dimension",lease.target.dimension(),"waitTicks",runtime.tick-lease.requestedAt);
            }
            return;
        }
        lease.ready=true;
        Diagnostics.info("EMERGENCY_WARM_READY","owner",owner,"target",lease.target,"chunks",lease.chunks.size(),"mode",lease.mode,
            "readiness","FULL","entityTickingRequested",lease.mode.ticking());
    }
    private Set<UUID> owners() {
        Set<UUID> owners = new HashSet<>(leases.keySet());
        owners.addAll(externalPins.keySet());
        return owners;
    }
    private void release(UUID owner,String reason) {
        releaseChunks(owner, reason);
        if (externalPins.remove(owner) != null) BtcEmergencyBridge.release(runtime.server, owner);
    }
    private void releaseChunks(UUID owner,String reason) {
        Lease lease=leases.remove(owner);if(lease==null)return;
        for(ChunkPos chunk:lease.chunks)lease.level.getChunkSource().removeRegionTicket(WARM,chunk,lease.mode.distance(),owner);
        Diagnostics.info("EMERGENCY_WARM_RELEASED","owner",owner,"target",lease.target,"chunks",lease.chunks.size(),
            "mode",lease.mode,"distance",lease.mode.distance(),"reason",reason);
    }
    public void logout(UUID owner){release(owner,"logout");lastFire.remove(owner);warmRetryAfter.remove(owner);warmUnavailable.remove(owner);}
    public void unload(ServerLevel level) {
        for(var entry:List.copyOf(leases.entrySet()))if(entry.getValue().level==level)release(entry.getKey(),"level_unload");
    }
    public void stop(){for(UUID owner:owners())release(owner,"server_stop");lastFire.clear();warmRetryAfter.clear();warmUnavailable.clear();}
    public static PortalGunData.Target target(PortalWaypoint p){return new PortalGunData.Target(p.x(),p.y(),p.z(),p.dimension(),p.horizontal());}
    private static void notice(ServerPlayer player,String reason){
        Diagnostics.info("EMERGENCY_REJECTED","owner",player.getUUID(),"reason",reason);
        AddonNetwork.send(player,new AddonNetwork.Notice(reason));
    }
}
