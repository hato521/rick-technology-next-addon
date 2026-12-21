/** 【主附属】由 NativePortalEvents 在本体 Intent 消费一次性目标，异步校验只看本次真实胜出的来源。
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code network/AddonNetwork.java}、{@code server/FailureFeedback.java}、{@code server/Binding.java}
 * {@code Diagnostics.java}、{@code server/EmergencyService.java}、{@code server/EntityResolver.java}
 * {@code logging/PerformanceTracker.java}、{@code portal/PingPlacement.java}、{@code server/PingService.java}
 * {@code core/SelectionBook.java}、{@code server/ServerRuntime.java}、{@code upgrade/UpgradePower.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code portal/PortalHooks.java}
 * {@code portal/NativePortalEvents.java}、{@code server/ServerRuntime.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.server;

import cn.zzydd.mcmod.rick_technology.waypoint.PlayerPortalTarget;
import cn.zzydd.mcmod.rick_technology.api.PortalFire;
import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle.Requested;
import cn.zzydd.mcmod.rick_technology.api.RickTechnologyApi;
import cn.zzydd.mcmod.rick_technology.config.ServerConfig;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.logging.PerformanceTracker;
import cn.zzydd.ricktechnology.addon.core.SelectionBook;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import cn.zzydd.ricktechnology.addon.portal.PingPlacement;
import cn.zzydd.ricktechnology.addon.upgrade.UpgradePower;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import java.util.*;

/**
 * Owns intent and target resolution, never energy/cooldowns/portal creation.
 * The base fire method is called exactly once for an accepted shot.
 * Target overrides are read-scoped; the gun's stored target is never written.
 */
public final class SelectionService {
    private static final TicketType<Long> LOOKUP_TICKET = TicketType.create(
        "rick_technology_addon_lookup",Comparator.<Long>naturalOrder(),80);
    private final ServerRuntime runtime;
    private final SelectionBook<Pending> book=new SelectionBook<>();
    private final Map<SelectionBook.Key,Lookup> lookups=new HashMap<>();
    private final Map<SelectionBook.Key,Lease> leases=new HashMap<>();
    private final Map<SelectionBook.Key,Long> lastSelect=new HashMap<>();

    record Pending(UUID bindingId, UUID entityId, ItemStack gun, PortalGunData.Target baseline,
                           boolean hadTarget, int sourceDistance, long expires, long trace, long sequence, PingService.Mark ping) {}
    private record Lookup(SelectionBook.Token token, Pending pending, ServerLevel level,
                          ChunkPos chunk, long deadline) {}
    private record Lease(SelectionBook.Token token, Pending pending, ServerLevel level, ChunkPos chunk) {}
    public static final class Shot {
        final SelectionService service;
        final SelectionBook.Token token;
        final Pending pending;
        final ServerPlayer player;
        final PortalGunData.Target liveTarget;
        UUID boundEntity;
        private String addonBlockReason;
        private boolean failureNotified;
        Shot(SelectionService service, SelectionBook.Token token, Pending pending,
             ServerPlayer player, PortalGunData.Target target) {
            this.service=service;this.token=token;this.pending=pending;this.player=player;this.liveTarget=target;
        }
        void offer(PortalFire.Intent event) {
            if (player==event.player && pending.gun()==event.stack && service.book.isCurrent(token))
                event.offer(PortalFire.Kind.EXPLICIT,pending.sequence(),liveTarget,this);
        }
        public boolean isEntity() { return pending.entityId()!=null; }
        public boolean isPing() { return pending.ping()!=null; }
        public boolean hasPingFailure() { return addonBlockReason!=null; }
        public PingService.Mark pointPing() { return isEntity()?null:pending.ping(); }
        public UUID boundEntity() { return boundEntity; }
        public boolean matches(ServerPlayer owner,ItemStack gun,PortalGunData.Target target) {
            return player==owner && pending.gun()==gun && liveTarget.equals(target);
        }
        private boolean current() {
            return service.book.isCurrent(token) && player.server.getPlayerList().getPlayer(player.getUUID())==player;
        }
    }
    public SelectionService(ServerRuntime runtime) { this.runtime=runtime; }
    private static SelectionBook.Key key(ServerPlayer player,int hand) { return new SelectionBook.Key(player.getUUID(),hand); }

    public boolean armed(ServerPlayer player,InteractionHand hand,ItemStack gun) {
        var slot=book.peek(key(player,hand.ordinal()));
        return slot!=null && slot.armed() && slot.value().gun()==gun && slot.value().ping()==null;
    }
    public void select(ServerPlayer player, AddonNetwork.Select request) {
        if(cn.zzydd.ricktechnology.addon.weapon.WeaponService.locked(player.getItemInHand(InteractionHand.values()[request.hand()])))return;
        long started=PerformanceTracker.begin();
        try{selectOnce(player,request);}finally{runtime.performance.end(PerformanceTracker.Task.ENTITY_SELECTION,started);}
    }
    private void selectOnce(ServerPlayer player, AddonNetwork.Select request) {
        SelectionBook.Key key=key(player,request.hand());
        long sequence=beginChoice(player,"entity_selection");
        if(sequence==0) {
            reply(player,request.hand(),request.requestId(),"CANCELED","NEW_INTENT");return;
        }
        if (runtime.tick-lastSelect.getOrDefault(key,-100L)<2) {
            reply(player,request.hand(),request.requestId(),"REJECTED","RATE_LIMIT"); return;
        }
        lastSelect.put(key,runtime.tick);
        ItemStack gun=player.getItemInHand(InteractionHand.values()[request.hand()]);
        if (!EntityResolver.supportedGun(gun)) { reject(player,request,"UNSUPPORTED_GUN"); return; }
        if (request.bindingId().equals(player.getUUID())) { reject(player,request,"SELF"); return; }
        Binding binding=runtime.store().get(player.getUUID(),request.bindingId());
        if (binding==null) { reject(player,request,"NOT_BOUND"); return; }
        UUID entityId=binding.entityId;
        Entity entity=EntityResolver.loaded(runtime.server,entityId);
        if (!EntityResolver.live(entity) && binding!=null && !binding.availability.visible) {
            reject(player,request,binding.availability.name()); return;
        }
        PortalGunData.Target baseline=PlayerPortalTarget.target(player,gun,player.level().dimension().location());
        Pending pending=new Pending(request.bindingId(),entityId,gun,baseline,PlayerPortalTarget.hasTarget(player),
            PlayerPortalTarget.distance(player),runtime.tick+1200,Diagnostics.nextTrace(),sequence,null);
        SelectionBook.Token token=book.begin(key,request.requestId(),pending);
        Diagnostics.info("SELECT_RECEIVED","trace",pending.trace(),"owner",player.getUUID(),
            "request",request.requestId(),"binding",request.bindingId(),"hand",request.hand(),"generation",token.generation());
        if (EntityResolver.live(entity)) { arm(player,token,pending,entity); return; }
        if (binding==null || binding.player || !binding.locatorKnown) {
            fail(player,token,pending,binding!=null&&binding.player?"OFFLINE":"NO_LOCATOR");return;
        }
        ServerLevel level=EntityResolver.level(runtime.server,binding.dimension);
        if (level==null) { fail(player,token,pending,"DIMENSION_UNAVAILABLE");return; }
        ChunkPos chunk=new ChunkPos(binding.chunkX,binding.chunkZ);
        try {
            level.getChunkSource().addRegionTicket(LOOKUP_TICKET,chunk,2,pending.trace());
            // Tickets drive normal loading; getChunkFuture would managed-block this server thread.
            lookups.put(key,new Lookup(token,pending,level,chunk,runtime.tick+60));
            reply(player,request.hand(),request.requestId(),"RESOLVING","CHUNK_LOOKUP");
            Diagnostics.info("LOOKUP_START","trace",pending.trace(),"dimension",binding.dimension,"chunk",chunk);
        } catch (RuntimeException e) {
            level.getChunkSource().removeRegionTicket(LOOKUP_TICKET,chunk,2,pending.trace());
            Diagnostics.warn("LOOKUP_ERROR",e,"trace",pending.trace()); fail(player,token,pending,"LOOKUP_ERROR");
        }
    }

    public void tick() {
        long started=PerformanceTracker.begin();
        try{tickOnce();}finally{runtime.performance.end(PerformanceTracker.Task.ENTITY_SELECTION,started);}
    }
    private void tickOnce() {
        for (Lease lease : List.copyOf(leases.values())) {
            var key=lease.token().key();
            if (!book.isCurrent(lease.token()) || book.peek(key)==null || runtime.tick>lease.pending().expires()) {
                releaseLease(key);continue;
            }
            ServerPlayer owner=runtime.server.getPlayerList().getPlayer(key.player());
            if (owner==null) { releaseLease(key);continue; }
            Entity target=resolveCurrent(owner,lease.pending());
            if (EntityResolver.live(target) && target.level() instanceof ServerLevel level) {
                ChunkPos chunk=target.chunkPosition();
                if (level!=lease.level() || !chunk.equals(lease.chunk())) {
                    releaseLease(key);hold(lease.token(),lease.pending(),level,chunk);
                } else if (runtime.tick%40==0) {
                    level.getChunkSource().addRegionTicket(LOOKUP_TICKET,chunk,2,lease.pending().trace());
                }
            } else {
                Binding binding=runtime.store().get(key.player(),lease.pending().bindingId());
                if (binding!=null && !binding.availability.visible) releaseLease(key);
            }
        }
        for (Lookup lookup : List.copyOf(lookups.values())) {
            ServerPlayer player=runtime.server.getPlayerList().getPlayer(lookup.token().key().player());
            if (player==null || !book.isCurrent(lookup.token())) { releaseLookup(lookup.token().key()); continue; }
            Entity target=resolveCurrent(player,lookup.pending());
            if (EntityResolver.live(target)) {
                releaseLookup(lookup.token().key());arm(player,lookup.token(),lookup.pending(),target);
            } else if (runtime.tick>=lookup.deadline()) {
                Diagnostics.warn("LOOKUP_TIMEOUT","trace",lookup.pending().trace(),"chunk",lookup.chunk(),"budgetTicks",60,
                    "chunkReady",lookup.level().getChunkSource().getChunkNow(lookup.chunk().x,lookup.chunk().z)!=null);
                releaseLookup(lookup.token().key());fail(player,lookup.token(),lookup.pending(),"UNRESOLVED_AFTER_LOAD");
            }
        }
    }
    private Entity resolveCurrent(ServerPlayer player, Pending pending) {
        if(pending.entityId()==null)return null;
        Binding current=pending.bindingId()==null?null:runtime.store().get(player.getUUID(),pending.bindingId());
        return EntityResolver.loaded(runtime.server,current==null?pending.entityId():current.entityId);
    }
    private void arm(ServerPlayer player, SelectionBook.Token token, Pending pending, Entity target) {
        if (!book.isCurrent(token)) return;
        if (!sameGunAndPanel(player,token,pending)) { fail(player,token,pending,"PANEL_OR_GUN_CHANGED");return; }
        if (!allowed(player,pending.gun(),target)) { fail(player,token,pending,"DESTINATION_REJECTED");return; }
        if (!book.arm(token)) return;
        cn.zzydd.mcmod.rick_technology.api.GunDisplay.operated(player,pending.gun(),AddonGunDisplay.ENTITY);
        runtime.observe(target);
        if (target.level() instanceof ServerLevel level) hold(token,pending,level,target.chunkPosition());
        reply(player,token.key().hand(),token.requestId(),"ARMED","READY");
        Diagnostics.info("SELECT_ARMED","trace",pending.trace(),"binding",pending.bindingId(),"entity",target.getUUID());
    }
    private static boolean allowed(ServerPlayer player, ItemStack stack, Entity target) {
        if (!EntityResolver.supportedGun(stack) || !EntityResolver.live(target)) return false;
        PortalGunItem gun=(PortalGunItem)stack.getItem();
        var dimension=target.level().dimension();
        if (gun.tier()!=PortalGunTier.EVIL_MORTY && RickTechnologyApi.isExternalDimension(dimension.location())) return false;
        return ServerConfig.allowsPortalDimensions(gun.tier(),player.level().dimension(),dimension);
    }

    /** Called on a real server input. Emergency offers skip consumption until accepted. */
    public void offer(PortalFire.Intent event) {
        var player=event.player;
        SelectionBook.Key key=key(player,event.hand.ordinal());
        armLatestPing(player,key,event.stack);
        var slot=book.take(key);
        if (slot==null) return;
        releaseResources(key);
        var pending=slot.value();
        Diagnostics.info("FIRE_CONSUMED","trace",pending.trace(),"owner",player.getUUID(),"binding",pending.bindingId());
        if (useNewerPanel(player,slot)) return;
        if (!event.accepts(PortalFire.Kind.EXPLICIT,pending.sequence())) {
            if (pending.ping()==null) reply(player,key.hand(),slot.token().requestId(),"CANCELED","NEW_INTENT");
            return;
        }
        Shot shot=resolveShot(player,slot);
        if (shot==null) { event.reject();return; }
        if (!shot.isPing()) reply(player,key.hand(),slot.token().requestId(),"CONSUMED","ORIGINAL_FIRE");
        shot.offer(event);
    }

    private void armLatestPing(ServerPlayer player,SelectionBook.Key key,ItemStack held) {
        if (!EntityResolver.supportedGun(held)) return;
        PingService.Mark ping=runtime.pings.take(player);
        if (ping==null) return;
        PortalGunData.Target baseline=PlayerPortalTarget.target(player,held,player.level().dimension().location());
        Pending pending=new Pending(null,ping.entity(),held,baseline,PlayerPortalTarget.hasTarget(player),
            PlayerPortalTarget.distance(player),runtime.tick+1,ping.trace(),ping.sequence(),ping);
        var token=book.begin(key,0,pending);
        book.arm(token);
    }

    private boolean useNewerPanel(ServerPlayer player,SelectionBook.Slot<Pending> slot) {
        Pending pending=slot.value();
        if (sameGunAndPanel(player,slot.token(),pending)) return false;
        SelectionBook.Key key=slot.token().key();
        if (!book.cancel(slot.token())) return true;
        if (pending.ping()==null)
            reply(player,key.hand(),slot.token().requestId(),"CANCELED","PANEL_OR_GUN_CHANGED");
        Diagnostics.info("FIRE_NATIVE","trace",pending.trace(),"reason","newer_gun_or_panel");
        return true;
    }

    private Shot resolveShot(ServerPlayer player,SelectionBook.Slot<Pending> slot) {
        Pending pending=slot.value();
        if (!slot.armed() || runtime.tick>pending.expires()) {
            return rejectShot(player,slot,slot.armed()?"SELECTION_EXPIRED":"STILL_RESOLVING");
        }
        Entity target=resolveCurrent(player,pending);
        PortalGunData.Target destination;
        if(pending.ping()!=null&&pending.entityId()==null) {
            destination=PingPlacement.target(pending.ping().seed().point(),
                pending.ping().dimension(),pending.baseline().horizontal());
        } else {
            if(target==player||!EntityResolver.live(target)||!allowed(player,pending.gun(),target)) {
                return rejectShot(player,slot,target==player?"SELF":target==null?"TARGET_UNLOADED_AT_FIRE":"TARGET_INVALID_AT_FIRE");
            }
            var pos=target.blockPosition();
            destination=new PortalGunData.Target(pos.getX(),pos.getY(),pos.getZ(),
                target.level().dimension().location(),pending.baseline().horizontal());
        }
        if(pending.bindingId()!=null)
            destination=cn.zzydd.ricktechnology.addon.portal.BoundPlacement.choose(player,target,
                ((PortalGunItem)pending.gun().getItem()).tier(),destination);
        Diagnostics.info("TARGET_INJECTED","trace",pending.trace(),"entity",target==null?null:target.getUUID(),"source",pending.ping()==null?"bound_entity":"own_ping",
            "dimension",destination.dimension(),"x",destination.x(),"y",destination.y(),"z",destination.z(),
            "horizontal",destination.horizontal(),"orientationSource","firing_gun_panel");
        var shot=new Shot(this,slot.token(),pending,player,destination);
        if(pending.bindingId()!=null)shot.boundEntity=target.getUUID();
        return shot;
    }

    /** A rejected input has its own specific notice. Selection in the UI alone stays silent. */
    private Shot rejectShot(ServerPlayer player,SelectionBook.Slot<Pending> slot,String reason) {
        if (fail(player,slot.token(),slot.value(),reason))
            FailureFeedback.sound(player,slot.value().gun(),reason);
        return null;
    }

    public long revision(ServerPlayer player,InteractionHand hand) { return book.revision(key(player,hand.ordinal())); }

    /** Only this exact offer may contribute geometry, initial overlap or ping provenance to PortalHooks. */
    public static Shot selected(Requested request,PortalGunData.Target target) {
        return request.source instanceof Shot shot && shot.matches(request.player,request.stack,target)
            && shot.liveTarget.equals(request.selected) ? shot : null;
    }

    /** Linked to PortalHooks.pointDestination. Keep the first cause on the winning request only. */
    public static void pingCreationBlocked(Shot shot,String reason) {
        if (shot!=null && shot.pointPing()!=null && shot.addonBlockReason==null)
            shot.addonBlockReason=reason;
    }

    /** Called by NativePortalEvents only for a terminal generic failure. Specific native reasons win. */
    public static boolean suppressNativeFailure(Object source) {
        if (!(source instanceof Shot shot)) return false;
        if (shot.failureNotified || !shot.current()) return true;
        if (shot.addonBlockReason==null || !UpgradePower.canPayForShot(shot.pending.gun())) return false;
        shot.failureNotified=true;
        PingService.failed(shot.player,shot.pending.trace(),shot.addonBlockReason);
        return true;
    }

    /** Native ownsExactStack already permits changing hotbar slots. Never undo an earlier veto or
     * bind an unrelated request to a different selection on the same gun, even at the same address. */
    public static PortalGunData.Target asyncValidationTarget(Requested request,PortalGunData.Target current) {
        if (current==null || !(request.source instanceof Shot)) return current;
        Shot shot=selected(request,request.selected);
        if (shot==null || !shot.current() || !shot.pending.baseline().equals(current)
                || !shot.service.samePanel(shot.player,shot.token,shot.pending)) {
            if (shot!=null) Diagnostics.info("ASYNC_INTENT_SUPERSEDED","trace",shot.pending.trace());
            return null;
        }
        Diagnostics.debug("ASYNC_INTENT_CHECK","trace",shot.pending.trace(),"unchanged",true);
        return shot.liveTarget;
    }
    private boolean sameGunAndPanel(ServerPlayer player, SelectionBook.Token token, Pending pending) {
        ItemStack current=player.getItemInHand(InteractionHand.values()[token.key().hand()]);
        return current==pending.gun()&&samePanel(player,token,pending);
    }
    private boolean samePanel(ServerPlayer player,SelectionBook.Token token,Pending pending) {
        return book.isCurrent(token)
            && PlayerPortalTarget.hasTarget(player)==pending.hadTarget()
            && PlayerPortalTarget.target(player,pending.gun(),pending.baseline().dimension()).equals(pending.baseline())
            && PlayerPortalTarget.distance(player)==pending.sourceDistance();
    }

    /** NativePortalEvents.committed also receives same-address manual confirmations. */
    public void panelCommitted(ServerPlayer player, InteractionHand hand) {
        // PlayerPortalTarget.commit already canceled the native request and stamped this confirmation.
        clearChoices(player,"panel_confirmed");
        Diagnostics.info("PANEL_COMMITTED","owner",player.getUUID(),"hand",hand);
    }
    /** A nested choice made during cancellation outranks this caller, even at the same address. */
    long beginChoice(ServerPlayer player,String reason) {
        clearChoices(player,reason);
        return PortalFire.supersede(player) ? PortalFire.nextSequence() : 0;
    }
    public void newIntent(ServerPlayer player,String reason) {
        clearChoices(player,reason);
        PortalFire.supersede(player);
    }
    void emergencyAccepted(ServerPlayer player) {
        // The base has already cancelled its old request. This only invalidates addon-owned choices.
        clearChoices(player,"emergency");
    }
    private void clearChoices(ServerPlayer player,String reason) {
        cn.zzydd.ricktechnology.addon.parallel.UniverseTravel.newIntent(player);
        runtime.pings.clear(player.getUUID(),reason);
        for(int hand=0;hand<2;hand++) {
            var key=key(player,hand);var previous=book.override(key);releaseResources(key);
            if(previous!=null) {
                if(previous.value().ping()==null)reply(player,hand,previous.token().requestId(),"CANCELED","NEW_INTENT");
                Diagnostics.info("SELECT_CANCELED","trace",previous.value().trace(),"reason",reason);
            }
        }
        Diagnostics.info("TARGET_INTENT_CHANGED","owner",player.getUUID(),"source",reason);
    }
    public void cancelRequest(ServerPlayer player, AddonNetwork.Cancel request) {
        SelectionBook.Key key=key(player,request.hand());var slot=book.peek(key);
        if (slot!=null && slot.token().requestId()==request.requestId()) {
            book.override(key);releaseResources(key);
            Diagnostics.info("SELECT_CANCELED","trace",slot.value().trace(),"reason","client_cancel");
        }
    }
    public void forget(ServerPlayer player, UUID binding) {
        for (int hand=0;hand<2;hand++) {
            var key=key(player,hand);var slot=book.peek(key);
            if (slot!=null && binding.equals(slot.value().bindingId())) {
                book.override(key);releaseResources(key);reply(player,hand,slot.token().requestId(),"CANCELED","UNBOUND");
            }
        }
    }
    public void clearPlayer(UUID player) {
        book.clearPlayer(player);
        for (var key:List.copyOf(lookups.keySet())) if (key.player().equals(player)) releaseLookup(key);
        for (var key:List.copyOf(leases.keySet())) if (key.player().equals(player)) releaseLease(key);
        lastSelect.keySet().removeIf(key->key.player().equals(player));
    }
    public void clear() {
        for (var key:List.copyOf(lookups.keySet())) releaseLookup(key);
        for (var key:List.copyOf(leases.keySet())) releaseLease(key);
        book.clear();lastSelect.clear();
    }
    private void releaseLookup(SelectionBook.Key key) {
        Lookup lookup=lookups.remove(key);
        if (lookup!=null) {
            lookup.level().getChunkSource().removeRegionTicket(LOOKUP_TICKET,lookup.chunk(),2,lookup.pending().trace());
            Diagnostics.debug("LOOKUP_RELEASED","trace",lookup.pending().trace(),"chunk",lookup.chunk());
        }
    }
    private void hold(SelectionBook.Token token,Pending pending,ServerLevel level,ChunkPos chunk) {
        level.getChunkSource().addRegionTicket(LOOKUP_TICKET,chunk,2,pending.trace());
        leases.put(token.key(),new Lease(token,pending,level,chunk));
        Diagnostics.debug("SELECTION_LEASE","trace",pending.trace(),"chunk",chunk,"untilTick",pending.expires());
    }
    private void releaseLease(SelectionBook.Key key) {
        Lease lease=leases.remove(key);
        if (lease!=null) {
            lease.level().getChunkSource().removeRegionTicket(LOOKUP_TICKET,lease.chunk(),2,lease.pending().trace());
            Diagnostics.debug("SELECTION_LEASE_RELEASED","trace",lease.pending().trace());
        }
    }
    private void releaseResources(SelectionBook.Key key) { releaseLookup(key);releaseLease(key); }
    private boolean fail(ServerPlayer player, SelectionBook.Token token, Pending pending, String reason) {
        if (!book.cancel(token)) return false;
        releaseResources(token.key());
        if(pending.ping()!=null)PingService.failed(player,pending.trace(),reason.equals("SELF")?"self":
            reason.equals("TARGET_UNLOADED_AT_FIRE")?"target_missing":"failed");
        else {reply(player,token.key().hand(),token.requestId(),"REJECTED",reason);ServerRuntime.message(player,"target_failed");}
        Diagnostics.info("SELECT_REJECTED","trace",pending.trace(),"reason",reason,"binding",pending.bindingId());
        return true;
    }
    private void reject(ServerPlayer player, AddonNetwork.Select request, String reason) {
        reply(player,request.hand(),request.requestId(),"REJECTED",reason);ServerRuntime.message(player,"target_failed");
        Diagnostics.info("SELECT_REJECTED","owner",player.getUUID(),"request",request.requestId(),"reason",reason);
    }
    private static void reply(ServerPlayer player,int hand,long request,String state,String reason) {
        AddonNetwork.send(player,new AddonNetwork.Reply(hand,request,state,reason));
    }
}
