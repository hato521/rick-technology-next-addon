package cn.zzydd.ricktechnology.addon.citadel.resident;

import cn.zzydd.mcmod.rick_technology.api.RickTechnologyApi;
import cn.zzydd.mcmod.rick_technology.config.ServerConfig;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import cn.zzydd.mcmod.rick_technology.portal.PersonalPassage;
import cn.zzydd.mcmod.rick_technology.portal.PortalPairService;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.citadel.CitadelAccess;
import cn.zzydd.ricktechnology.addon.citadel.trade.PassagePrices;
import cn.zzydd.ricktechnology.addon.citadel.trade.RescueTrade;
import cn.zzydd.ricktechnology.addon.compat.EntityIdentity;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import cn.zzydd.ricktechnology.addon.network.FieldPassagePackets;
import cn.zzydd.ricktechnology.addon.network.FieldPassagePackets.State;
import cn.zzydd.ricktechnology.addon.parallel.ExpeditionService;
import cn.zzydd.ricktechnology.addon.parallel.NativeReturnPoints;
import cn.zzydd.ricktechnology.addon.parallel.UniverseCatalog;
import cn.zzydd.ricktechnology.addon.parallel.UniverseDimension;
import cn.zzydd.ricktechnology.addon.parallel.UniversePortals;
import cn.zzydd.ricktechnology.addon.parallel.UniverseRuntime;
import cn.zzydd.ricktechnology.addon.parallel.WorldMountAdapter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;

/** A permanent merchant action, never a takeable result. The buyer accepts the
 * quote in CitadelMerchantMenu. The base owns collision, movement and the payment boundary. */
final class FieldPassage implements PersonalPassage.Terms {
    static final int FIRE_TICK=40, ANIMATION_TICKS=44;
    private static final Map<ServerPlayer,FieldPassage> ACTIVE=new IdentityHashMap<>();
    private final ServerPlayer buyer;
    private final CitadelResident resident;
    private final ServerLevel from, to;
    private final NativeReturnPoints.Origin origin;
    private final UniverseDimension child;
    private final boolean city;
    private final PassagePrices.Fare fare;
    private final ItemStack fee;
    private final long nonce=ThreadLocalRandom.current().nextLong(1,Long.MAX_VALUE);
    private CompletableFuture<UniversePortals.Area> area;
    private BlockPos landing;
    private int requestedAt;
    private boolean submitted, sponsored;

    // CitadelResidents.join observes both endpoints after the base links them. A
    // rejected spawn is removed by the base, so the same release path also covers it.
    static void track(ServerLevel level,cn.zzydd.mcmod.rick_technology.portal.PortalEntity endpoint){
        var player=level.getServer().getPlayerList().getPlayer(endpoint.ownerId());
        var order=ACTIVE.get(player);
        if(order!=null&&order.submitted&&(level==order.from||level==order.to))order.resident.trackPassage(endpoint);
    }

    private FieldPassage(CitadelResident resident,ServerPlayer buyer,ServerLevel to,NativeReturnPoints.Origin origin,
                         UniverseDimension child,PassagePrices.Fare fare) {
        this.resident=resident;
        this.buyer=buyer;
        this.from=buyer.serverLevel();
        this.to=to;
        this.origin=origin;
        this.child=child;
        this.city=!resident.isFieldResident();
        this.fare=fare;
        this.fee=PassagePrices.base(child).copyWithCount(fare.count());
    }

    static FieldPassage offer(CitadelResident resident,ServerPlayer buyer,int menu) {
        boolean city=!resident.isFieldResident();
        var child=city ? UniverseDimension.OVERWORLD : UniverseDimension.of(buyer.level());
        var data=EntityIdentity.data(buyer);
        // City passage is a public route, independent of guns, beds and saved expedition
        // origins. In the field never infer an old origin, use a teammate, or bridge an external save.
        var origin=city ? new NativeReturnPoints.Origin(Level.OVERWORLD.location(),buyer.server.overworld().getSharedSpawnPos())
                : NativeReturnPoints.origin(data).orElse(null);
        State state=State.AVAILABLE;
        if(ACTIVE.containsKey(buyer))state=State.BUSY;
        else if(child==null)state=State.NO_ROUTE;
        else if(!city&&RescueTrade.hasCarriedGun(buyer))state=State.CARRIED;
        else if(!city&&!ExpeditionService.record(buyer).eligibleForPassage())state=State.ASSIGNMENT;
        else if(origin==null||!city&&NativeReturnPoints.externalDeparture(data).isPresent()
                ||RickTechnologyApi.isExternalDimension(origin.dimension()))state=State.NO_ROUTE;
        if(child==null)child=UniverseDimension.OVERWORLD;
        var fare=PassagePrices.quote(child,resident.pricePercent(),resident.reputation(buyer.getUUID()));
        FieldPassage offer=null;
        if(state==State.AVAILABLE) {
            var level=buyer.server.getLevel(ResourceKey.create(Registries.DIMENSION,origin.dimension()));
            if(level!=null) {
                var candidate=new FieldPassage(resident,buyer,level,origin,child,fare);
                if(candidate.current()&&candidate.allowedRoute())offer=candidate;
            }
            if(offer==null)state=State.NO_ROUTE;
        }
        String destination=offer==null ? "" : origin.dimension()+"  "+origin.pos().toShortString();
        AddonNetwork.send(buyer,new FieldPassagePackets.Quote(menu,offer==null?0:offer.nonce,child,destination,city,state,fare));
        return offer;
    }

    boolean matches(long value){return value==nonce;}
    boolean samePrice(){return fare.equals(PassagePrices.quote(child,resident.pricePercent(),resident.reputation(buyer.getUUID())));}
    Component price(){return FieldPassagePackets.describe(child,fare.count());}
    static void notice(ServerPlayer p,String key,Object... args){
        p.displayClientMessage(Component.translatable("message.rt.passage."+key,args),true);
    }

    @Override public boolean current() {
        if(!resident.isAlive()||resident.level()!=from||from.getEntity(resident.getUUID())!=resident
                ||resident.journey.busy()||resident.citadelPhased()||!resident.atHome(from)
                ||buyer.level()!=from||buyer.server.getLevel(to.dimension())!=to
                ||from.getDifficulty()!=Difficulty.PEACEFUL&&resident.security.hostileTo(buyer.getUUID(),ResidentSecurity.now(from)))return false;
        if(city)return CitadelAccess.isCitadel(from.dimension())&&CitadelAccess.open(buyer.server)
                &&to==buyer.server.overworld()&&!ExpeditionService.active(buyer);
        if(!ExpeditionService.record(buyer).eligibleForPassage())return false;
        var entry=UniverseRuntime.get(buyer.server).catalog().get(WorldMountAdapter.mountedId(from));
        return entry!=null&&entry.state()==UniverseCatalog.State.READY&&!entry.blocked()
                &&(!CitadelAccess.isCitadel(to.dimension())||CitadelAccess.open(buyer.server));
    }

    private boolean allowedRoute() {
        if(!buyer.isAlive()||buyer.isSpectator()||buyer.isPassenger()||buyer.isVehicle()
                ||!ServerConfig.allowsPortalDimensions(PortalGunTier.RICK,from.dimension(),to.dimension())
                ||!CitadelAccess.admits(buyer,to.dimension()))return false;
        if(city)return origin.pos().equals(to.getSharedSpawnPos())&&to.getWorldBorder().isWithinBounds(origin.pos());
        var data=EntityIdentity.data(buyer);
        if(NativeReturnPoints.externalDeparture(data).isPresent()
                ||!origin.equals(NativeReturnPoints.origin(data).orElse(null)))return false;
        if(CitadelAccess.isCitadel(to.dimension())) {
            var pos=origin.pos();
            var bounded=CitadelAccess.bound(to.dimension(),pos.getX(),pos.getY(),pos.getZ());
            if(!BlockPos.containing(bounded).equals(pos))return false;
        }
        return true;
    }

    boolean validOrder(){
        return current()&&allowedRoute()&&(city||!RescueTrade.hasCarriedGun(buyer));
    }
    boolean affordable(){return FieldFare.affordable(buyer,fee);}
    @Override public boolean permits(){
        return buyer.containerMenu==buyer.inventoryMenu&&buyer.containerMenu.getCarried().isEmpty()
                &&validOrder()&&affordable()&&(!city||CitadelLanding.clear(to,landing));
    }
    @Override public boolean reserve(UUID pair){return FieldFare.reserve(buyer,pair,child,fare.count());}

    // No currency is held during the animation or the 15-second walk-up window.
    // One buyer cannot start a second order at another Rick during the wind-up.
    void open() {
        if(ACTIVE.putIfAbsent(buyer,this)!=null){notice(buyer,"busy");return;}
        requestedAt=buyer.server.getTickCount();
        try {
            if(city)area=UniversePortals.load(to,origin.pos(),CitadelLanding.RADIUS+2,()->ACTIVE.get(buyer)==this&&!submitted);
            sponsored=true;
            resident.startPassage();
            face();
            Diagnostics.debug("FIELD_RETURN_REQUEST","player",buyer.getUUID(),"resident",resident.getUUID(),
                    "from",from.dimension().location(),"origin",origin,"fee",fee);
            notice(buyer,"preparing",price());
        } catch(RuntimeException failure){fail(failure);}
    }

    private void face(){
        var point=Vec3.atBottomCenterOf(buyer.blockPosition().relative(buyer.getDirection(),2)).add(0,1.5,0);
        resident.facePassage(point);
    }

    static void tick(TickEvent.ServerTickEvent event){
        if(event.phase!=TickEvent.Phase.END||ACTIVE.isEmpty())return;
        for(var request:List.copyOf(ACTIVE.values())){
            if(request.buyer.server!=event.getServer()||request.submitted)continue;
            try{request.advance();}catch(RuntimeException failure){request.fail(failure);}
        }
    }
    static void stop(ServerStoppingEvent event){
        for(var request:List.copyOf(ACTIVE.values()))if(request.buyer.server==event.getServer())request.release();
    }
    private void advance(){
        int age=buyer.server.getTickCount()-requestedAt;
        if(!current()||buyer.server.getPlayerList().getPlayer(buyer.getUUID())!=buyer
                ||!buyer.isAlive()||buyer.isRemoved()||buyer.isPassenger()||buyer.isVehicle()||buyer.isSpectator()
                ||resident.distanceToSqr(buyer)>64||buyer.containerMenu!=buyer.inventoryMenu) {
            abort("cancelled");return;
        }
        if(age<FIRE_TICK) {face();return;}
        // A slow load cannot keep the actor busy indefinitely or fire a late, invisible shot.
        if(city) {
            if(area==null||!area.isDone()||area.isCompletedExceptionally()){abort("no_landing");return;}
            landing=CitadelLanding.find(to,origin.pos());
            if(landing==null){abort("no_landing");return;}
        }else landing=origin.pos();
        face();
        if(!permits()){abort("cancelled");return;}
        submitted=true;
        if(!PortalPairService.openPersonal(buyer,to,landing,300,this)){abort("unavailable");return;}
        closeArea();
        Diagnostics.debug("FIELD_RETURN_FIRED","player",buyer.getUUID(),"merchant",resident.getUUID(),"ticks",age,"target",landing);
    }
    private void closeArea(){
        var old=area;
        area=null;
        if(old!=null)old.thenAccept(UniversePortals.Area::close);
    }
    private void release(){
        ACTIVE.remove(buyer,this);
        if(sponsored){resident.releaseOrder();sponsored=false;}
        closeArea();
    }
    private void abort(String key){
        release();
        resident.endPassage();
        if(buyer.server.getPlayerList().getPlayer(buyer.getUUID())==buyer)notice(buyer,key);
        Diagnostics.debug("FIELD_RETURN_ABORT","player",buyer.getUUID(),"reason",key);
    }
    private void fail(RuntimeException failure){
        abort("cancelled");
        Diagnostics.error("FIELD_RETURN_FAILED",failure,"player",buyer.getUUID());
    }
    @Override public void ready(UUID pair){
        notice(buyer,"ready",price());
        Diagnostics.debug("FIELD_RETURN_READY","player",buyer.getUUID(),"pair",pair,"fee",fee);
    }
    @Override public void arrived(UUID pair){
        // ITeleporter has registered the real arrival. Settle before inventory observers and decay.
        FieldFare.finish(buyer,pair,true);
        release();
        resident.security.traded(buyer.getUUID());
        buyer.getInventory().setChanged();
        buyer.inventoryMenu.broadcastChanges();
        notice(buyer,city?"home_paid":"paid",price());
        Diagnostics.info("FIELD_RETURN_PAID","player",buyer.getUUID(),"pair",pair,"fee",fee);
    }
    @Override public void cancelled(UUID pair,boolean expired){
        release();
        boolean returned=FieldFare.finish(buyer,pair,false);
        if(buyer.server.getPlayerList().getPlayer(buyer.getUUID())==buyer)
            notice(buyer,!returned?"pending":expired?"expired":"cancelled");
        Diagnostics.debug("FIELD_RETURN_CANCELLED","player",buyer.getUUID(),"pair",pair,"expired",expired);
    }
}
