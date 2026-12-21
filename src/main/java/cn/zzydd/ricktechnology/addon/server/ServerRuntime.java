/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code config/AddonConfig.java}、{@code network/AddonNetwork.java}、{@code core/Availability.java}
 * {@code server/Binding.java}、{@code server/BindingStore.java}、{@code Diagnostics.java}
 * {@code server/EmergencyService.java}、{@code compat/EntityIdentity.java}
 * {@code server/EntityResolver.java}、{@code logging/PerformanceTracker.java}
 * {@code server/PingService.java}、{@code server/RefundService.java}、{@code server/SelectionService.java}
 * {@code network/TargetRow.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code network/AddonNetwork.java}、{@code server/EmergencyService.java}
 * {@code portal/HeightCorrection.java}、{@code compat/MaidCompatibility.java}
 * {@code mixin/ModNetworkingMixin.java}、{@code server/PingService.java}
 * {@code compat/PingWheelCompatibility.java}、{@code portal/PortalHooks.java}
 * {@code server/RefundService.java}、{@code server/SelectionService.java}、{@code server/ServerEvents.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.server;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.compat.EntityIdentity;
import cn.zzydd.ricktechnology.addon.core.Availability;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import cn.zzydd.ricktechnology.addon.network.TargetRow;
import cn.zzydd.ricktechnology.addon.logging.PerformanceTracker;
import cn.zzydd.ricktechnology.addon.upgrade.ModuleStore;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

/** One runtime per server/world session; all mutable gameplay state runs on the server thread. */
public final class ServerRuntime {
    private static final Map<MinecraftServer, ServerRuntime> RUNTIMES = new ConcurrentHashMap<>();
    public final MinecraftServer server;
    public final SelectionService selections;
    public final EmergencyService emergency;
    public final PingService pings;
    public final PerformanceTracker performance=new PerformanceTracker();
    public long tick;
    private final Queue<Entity> observations = new ConcurrentLinkedQueue<>();
    private final Queue<Entity> deathChecks = new ConcurrentLinkedQueue<>();
    private final Queue<Removal> removals = new ConcurrentLinkedQueue<>();
    private final Map<UUID,Long> subscribers = new HashMap<>();
    private final Map<UUID,Long> lastRequest = new HashMap<>();
    private final Map<UUID,List<TargetRow>> lastSent = new HashMap<>();
    private final Map<UUID,Entity> liveIncarnations = new HashMap<>();
    private final Set<UUID> trackedEntityIds = ConcurrentHashMap.newKeySet();
    private final Set<UUID> dirtyOwners = new HashSet<>();
    private BindingStore bindingStore;
    private record Removal(Entity entity, Entity.RemovalReason reason) {}

    private ServerRuntime(MinecraftServer server) { this.server=server; selections=new SelectionService(this);emergency=new EmergencyService(this);pings=new PingService(this); }
    public static ServerRuntime get(MinecraftServer server) { return RUNTIMES.computeIfAbsent(server,ServerRuntime::new); }
    public static void prepareStop(MinecraftServer server) {
        ServerRuntime runtime=RUNTIMES.get(server);if(runtime!=null){runtime.emergency.stop();runtime.selections.clear();runtime.pings.clear();runtime.performance.flush("server_stopping");}
    }
    public static void unload(net.minecraft.server.level.ServerLevel level) {
        ServerRuntime runtime=RUNTIMES.get(level.getServer());if(runtime!=null)runtime.emergency.unload(level);
    }
    public static void stop(MinecraftServer server) {
        ServerRuntime runtime = RUNTIMES.remove(server);
        if (runtime != null) { runtime.selections.clear();runtime.emergency.stop();runtime.pings.clear(); }
        Diagnostics.info("SERVER_STOP","remainingSessions",RUNTIMES.size());
    }
    public BindingStore store() {
        if (bindingStore==null) bindingStore=BindingStore.get(server);
        return bindingStore;
    }
    public void queueObservation(Entity entity) { observations.add(entity); }
    public void queueMovement(Entity entity) { if (trackedEntityIds.contains(entity.getUUID())) observations.add(entity); }
    public void queueDeath(Entity entity) { if (trackedEntityIds.contains(entity.getUUID())) deathChecks.add(entity); }
    public void queueRemoval(Entity entity) { if (trackedEntityIds.contains(entity.getUUID())) removals.add(new Removal(entity,entity.getRemovalReason())); }

    public void tick() {
        if (server.overworld() == null) return;
        tick++;
        Entity entity;
        if((entity=observations.poll())!=null) {
            Set<Entity> distinct = Collections.newSetFromMap(new IdentityHashMap<>());
            do {distinct.add(entity);}while((entity=observations.poll())!=null);
            distinct.forEach(this::observe);
        }
        while ((entity=deathChecks.poll()) != null) {
            // LOWEST listeners can still cancel/resurrect afterwards. Check actual health next tick.
            if (entity instanceof LivingEntity living && living.getHealth() <= 0)
                markState(entity,Availability.DEAD,"death_confirmed");
        }
        Removal removal;
        while ((removal=removals.poll()) != null) {
            Entity removed=removal.entity();
            if (!removed.isRemoved()) continue;
            if (removal.reason() == Entity.RemovalReason.KILLED)
                markState(removed,Availability.DEAD,"removed_killed");
            else if (removal.reason() == Entity.RemovalReason.DISCARDED)
                markState(removed,Availability.REMOVED,"removed_discarded");
            else markState(removed,Availability.UNLOADED,"unloaded_or_dimension_transfer");
            liveIncarnations.remove(EntityIdentity.existing(removed),removed);
            Entity replacement=EntityResolver.loaded(server,removed.getUUID());
            if (!EntityResolver.live(replacement)) trackedEntityIds.remove(removed.getUUID());
        }
        selections.tick();emergency.tick();pings.tick();
        subscribers.entrySet().removeIf(entry -> entry.getValue() < tick);
        if (tick % 20 == 0) dirtyOwners.addAll(subscribers.keySet());
        for (UUID owner : List.copyOf(dirtyOwners)) {
            if (subscribers.containsKey(owner)) {
                ServerPlayer player=server.getPlayerList().getPlayer(owner);
                if (player != null) sendSnapshot(player,false);
            }
        }
        dirtyOwners.clear();
    }

    public void observe(Entity entity) {
        if (!EntityResolver.live(entity)) return;
        UUID id=EntityIdentity.existing(entity);
        if (!store().tracks(id)) return;
        Entity existing=liveIncarnations.get(id);
        if (existing != null && existing != entity && EntityResolver.live(existing)
                && !existing.getUUID().equals(entity.getUUID())) {
            Diagnostics.warn("DUPLICATE_BINDING_ID","binding",id,"kept",existing.getUUID(),"ignored",entity.getUUID());
            // A cloned maid/item must not steal another living entity's binding.
            EntityIdentity.data(entity).putUUID(EntityIdentity.KEY,entity.getUUID());
            return;
        }
        liveIncarnations.put(id,entity);
        trackedEntityIds.add(entity.getUUID());
        EntityIdentity.mark(entity);
        boolean changed=false;
        for (Binding binding : store().incarnations(id)) {
            Availability previous=binding.availability; UUID oldEntity=binding.entityId;
            if (binding.update(entity)) {
                changed=true;
                if (previous != Availability.LIVE || !oldEntity.equals(binding.entityId))
                    Diagnostics.info("TARGET_LIVE","binding",id,"oldEntity",oldEntity,"entity",binding.entityId,"from",previous);
            }
        }
        if (changed) changed(id);
    }

    public void markState(Entity entity, Availability state, String reason) {
        UUID id=EntityIdentity.existing(entity);
        if (!store().tracks(id)) return;
        Entity current=EntityResolver.loaded(server,entity.getUUID());
        if (current != null && current != entity && EntityResolver.live(current)) return;
        boolean changed=false;
        for (Binding binding : store().incarnations(id)) {
            if (!binding.entityId.equals(entity.getUUID())) continue; // old incarnation died after resurrection
            // Capture conversion takes precedence over its later DISCARD/death-removal notification.
            if (binding.availability == Availability.STORED && state != Availability.LIVE) continue;
            if (binding.availability != state) {
                binding.availability=state; changed=true;
                Diagnostics.info("TARGET_STATE","binding",id,"entity",binding.entityId,"state",state,"reason",reason);
            }
        }
        if (changed) changed(id);
    }

    private void changed(UUID id) { store().setDirty(); dirtyOwners.addAll(store().owners(id)); }
    public void loggedIn(ServerPlayer player) {
        emergency.sync(player);RefundService.pay(player);
        queueObservation(player); dirtyOwners.addAll(subscribers.keySet());
        sendSnapshot(player,true);
    }
    public void loggedOut(ServerPlayer player) {
        markState(player,Availability.OFFLINE,"player_logout");
        cn.zzydd.ricktechnology.addon.network.GearSettings.logout(player);
        UUID owner=player.getUUID(); selections.clearPlayer(owner);emergency.logout(owner);pings.clear(owner,"logout");
        subscribers.remove(owner); lastRequest.remove(owner); lastSent.remove(owner);
        dirtyOwners.addAll(subscribers.keySet());
    }
    public void requestList(ServerPlayer player) {
        if(bindingsLocked(player))return;
        UUID id=player.getUUID();
        if (tick-lastRequest.getOrDefault(id,-100L)<10) return;
        lastRequest.put(id,tick); subscribers.put(id,tick+60); sendSnapshot(player,true);
    }

    public void bind(ServerPlayer player, UUID targetId) {
        if(bindingsLocked(player))return;
        if (!EntityResolver.supportedGun(player.getMainHandItem()) && !EntityResolver.supportedGun(player.getOffhandItem())) {
            rejectBinding(player,AddonNetwork.BindRejection.NO_GUN);return;
        }
        Entity target=player.serverLevel().getEntity(targetId);
        if (!EntityResolver.live(target)) { rejectBinding(player,AddonNetwork.BindRejection.INVALID_TARGET);return; }
        if (target==player) { rejectBinding(player,AddonNetwork.BindRejection.SELF);return; }
        if (player.distanceToSqr(target)>4096) {
            rejectBinding(player,AddonNetwork.BindRejection.TOO_FAR);return;
        }
        UUID id=EntityIdentity.existing(target);
        Binding binding=new Binding(id,target);
        if (!store().put(player.getUUID(),binding)) {
            int limit=AddonConfig.maxBindingsPerPlayer();
            rejectBinding(player,AddonNetwork.BindRejection.LIMIT);
            Diagnostics.info("BIND_LIMIT_REACHED","owner",player.getUUID(),"limit",limit,
                "existing",store().bindings(player.getUUID()).size(),"oldBindingsPreserved",true);
            return;
        }
        EntityIdentity.mark(target); // A rejected binding does not write identity data to the target.
        observe(target);
        message(player, target instanceof net.minecraft.world.entity.player.Player ? "bound_player" : "bound_entity");
        sendSnapshot(player,true);
        Diagnostics.info("BOUND","owner",player.getUUID(),"binding",id,"entity",targetId);
    }
    private void rejectBinding(ServerPlayer player,AddonNetwork.BindRejection reason) {
        AddonNetwork.send(player,new AddonNetwork.BindingRejected(reason,AddonConfig.maxBindingsPerPlayer()));
        Diagnostics.info("BIND_REJECTED","owner",player.getUUID(),"reason",reason);
    }
    public void unbind(ServerPlayer player, UUID id) {
        if(bindingsLocked(player))return;
        store().remove(player.getUUID(),id);
        if (!store().tracks(id)) {
            Entity old=liveIncarnations.remove(id);
            if (old!=null) trackedEntityIds.remove(old.getUUID());
        }
        selections.forget(player,id);
        sendSnapshot(player,true); Diagnostics.info("UNBOUND","owner",player.getUUID(),"binding",id);
    }
    public void sendSnapshot(ServerPlayer player, boolean force) {
        List<TargetRow> rows=snapshotRows(player.getUUID());
        if (force || !rows.equals(lastSent.get(player.getUUID()))) {
            AddonNetwork.send(player,new AddonNetwork.Snapshot(rows));
            lastSent.put(player.getUUID(),rows);
            if (Diagnostics.isDetailed()) Diagnostics.debug("LIST_SYNC","owner",player.getUUID(),"records",rows.size(),
                "visible",rows.stream().filter(r->r.availability().visible).count());
        }
    }
    /** Only persisted manual bindings are listed. Logging in never creates an implicit player row. */
    List<TargetRow> snapshotRows(UUID owner) {
        List<TargetRow> rows=new ArrayList<>();
        for (Binding binding : store().bindings(owner)) {
            Entity entity=EntityResolver.loaded(server,binding.entityId);
            if (EntityResolver.live(entity)) observe(entity);
            else if (binding.player) {
                Availability state=entity==null?Availability.OFFLINE:Availability.DEAD;
                if (binding.availability!=state) { binding.availability=state; store().setDirty(); }
            } else if (binding.availability == Availability.LIVE) {
                binding.availability=Availability.UNLOADED; store().setDirty();
            }
            rows.add(new TargetRow(binding.id,binding.entityId,binding.name,binding.translateName,binding.player,true,binding.availability,binding.dimension));
        }
        return List.copyOf(rows);
    }
    public Set<UUID> emergencyAllowed(ServerPlayer owner) {
        Set<UUID> ids=new HashSet<>();ids.add(owner.getUUID());
        for(Binding binding:store().bindings(owner.getUUID())) {
            ids.add(binding.id);ids.add(binding.entityId);
        }
        return Set.copyOf(ids);
    }
    /** PortalWeaponService reads the SAME live binding records as emergencyAllowed, never a copied list.
     * Stable identity and current incarnation are both authoritative allowed-object identities. */
    public boolean allowedEntity(UUID owner,Entity entity){
        if(owner.equals(entity.getUUID()))return true;
        UUID identity=EntityIdentity.existing(entity),current=entity.getUUID();
        for(Binding binding:store().bindings(owner))
            if(binding.id.equals(identity)||binding.id.equals(current)||binding.entityId.equals(current))return true;
        return false;
    }
    private static boolean bindingsLocked(ServerPlayer player){
        return ModuleStore.targetingLocked(player.getMainHandItem(),player.getOffhandItem());
    }
    public static void message(ServerPlayer player, String key,Object... args) {
        player.displayClientMessage(Component.translatable("message.rick_technology_addon."+key,args),true);
    }
}
