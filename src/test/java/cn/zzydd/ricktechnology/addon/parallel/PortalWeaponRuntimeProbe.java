package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.mcmod.rick_technology.waypoint.PlayerPortalTarget;
import cn.zzydd.mcmod.rick_technology.config.*;
import cn.zzydd.mcmod.rick_technology.item.gun.*;
import cn.zzydd.mcmod.rick_technology.network.*;
import cn.zzydd.mcmod.rick_technology.portal.*;
import cn.zzydd.mcmod.rick_technology.registry.ModItems;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.core.Availability;
import cn.zzydd.ricktechnology.addon.phase.*;
import cn.zzydd.ricktechnology.addon.portal.PortalHooks;
import cn.zzydd.ricktechnology.addon.server.*;
import cn.zzydd.ricktechnology.addon.upgrade.*;
import cn.zzydd.ricktechnology.addon.weapon.*;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.*;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.*;
import net.minecraft.network.protocol.game.ClientboundCustomPayloadPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import cn.zzydd.ricktechnology.addon.advancement.AddonAdvancement;
import net.minecraft.world.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.monster.warden.Warden;
import net.minecraft.world.item.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.*;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** Disposable actual Forge + actual base JAR. No replacement portal, damage, world or base API stub.
 * Hot cases drive the native lifecycle method explicitly; the cold case uses normal server ticks. */
public final class PortalWeaponRuntimeProbe {
    private static int serial;
    private PortalWeaponRuntimeProbe(){}
    public static CompletableFuture<Void> run(MinecraftServer server)throws Exception{
        require(server.getPlayerList().getPlayers().isEmpty(),"No real players may join the disposable probe");
        Object config=ServerConfig.SPEC.getValues().get("portalGun.closingDamageMode");Field cache=ForgeConfigSpec.ConfigValue.class.getDeclaredField("cachedValue");cache.setAccessible(true);
        Object prior=cache.get(config);boolean pvp=server.isPvpAllowed();
        cache.set(config,PortalClosingDamageMode.OFF);
        try{
            server.setPvpAllowed(true);
            hot(server);policies(server);lifetime(server);emergency(server);
            return cold(server).whenComplete((ignored,error)->{
                try{cache.set(config,prior);}catch(IllegalAccessException failure){throw new IllegalStateException(failure);}
                server.setPvpAllowed(pvp);
            });
        }catch(Throwable failure){
            cache.set(config,prior);server.setPvpAllowed(pvp);
            return CompletableFuture.failedFuture(failure);
        }
    }
    static CompletableFuture<Void> advancementProbe(MinecraftServer server)throws Exception {
        try(var f=new Fixture(server,false,true)){
            require(AddonAdvancement.FUEL.pending(f.owner),"No fuel criterion before opening");
            PortalGunData.setEnergy(f.gun,0,f.tier);f.open();f.stable();
            require(AddonAdvancement.FUEL.pending(f.owner),"Opening alone does not complete fuel");
            var guest=f.playerAt(f.a());cross(guest,f.a());
            require(AddonAdvancement.FUEL.pending(guest),"Guest does not get owner's fuel");
            cross(f.owner,f.a());
            require(!AddonAdvancement.FUEL.pending(f.owner),"Paid native crossing completes fuel");

        }
        try(var f=new Fixture(server,false,false)){
            var item=new ItemStack(UpgradeRegistry.VOID.get());
            var modules=ModuleStore.load(f.gun);modules.set(3,item);ModuleStore.save(f.owner,f.gun,modules);
            require(AddonAdvancement.VOID_RESCUE.pending(f.owner),"Module installation is not a lethal rescue");
            net.minecraftforge.fml.util.ObfuscationReflectionHelper.setPrivateValue(
                ServerPlayer.class,f.owner,0,"f_8921_");
            boolean hurt=f.owner.hurt(f.owner.damageSources().fall(),100);
            require(hurt&&f.owner.getHealth()==1F&&!AddonAdvancement.VOID_RESCUE.pending(f.owner),
                "Native lethal damage rescued and awarded: accepted="+hurt+" health="+f.owner.getHealth());
            VoidPhase.logout(f.owner);
        }
        try(var f=new Fixture(server,false,false)){
            var target=new BlockPos(56,279,56);
            f.level.setBlockAndUpdate(target,net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
            var dimension=f.level.dimension().location();
            var mark=new cn.zzydd.ricktechnology.addon.compat.PingWheelCompatibility.Message(
                new Vec3(56.5,280,56.5),null,1,dimension.hashCode());
            ServerRuntime.get(server).pings.receive(f.owner,mark,System.nanoTime());
            require(AddonAdvancement.PING.pending(f.owner),"Mark alone never completes");
            f.open();f.stable();
            require(AddonAdvancement.PING.pending(f.owner),"Opening to the mark alone never completes");
            PortalEntity entrance=f.a().position().distanceToSqr(f.owner.position())<f.b().position().distanceToSqr(f.owner.position())?f.a():f.b();
            PortalEntity terminal=PortalPairService.partner(entrance);
            cross(f.owner,terminal);
            require(AddonAdvancement.PING.pending(f.owner),"Reverse traversal does not reach the mark");
            cross(f.owner,entrance);
            require(!AddonAdvancement.PING.pending(f.owner),"Native forward traversal completes the consumed mark");
        }
        try(var f=new Fixture(server,false,false)){
            var dim=f.level.dimension().location();
            var owner=f.owner;
            require(cn.zzydd.mcmod.rick_technology.waypoint.PortalWaypointStore.create(owner,"probe",56,280,56,dim,false,0),"Native waypoint saved");
            var waypoint=cn.zzydd.mcmod.rick_technology.waypoint.PortalWaypointStore.get(owner).get(0);
            var runtime=ServerRuntime.get(server);
            PortalLedger.get(server).pin(owner.getUUID(),waypoint.id());
            require(AddonAdvancement.EMERGENCY.pending(owner)&&AddonAdvancement.AFTERMATH.pending(owner),"No emergency progress at pin");
            runtime.emergency.fire(owner,null);f.collect();
            require(f.pair.size()==2,"Native emergency pair exists: "+owner.messages);
            f.stable();
            require(AddonAdvancement.EMERGENCY.pending(owner),"Opening alone never awards emergency");
            int limit=AddonConfig.settings().emergencyAftermath().threshold();
            var gunId=RefundService.identify(f.gun);
            var ledger=cn.zzydd.ricktechnology.addon.emergency.HeatLedger.get(server);
            long now=f.level.getGameTime();
            var meter=cn.zzydd.ricktechnology.addon.core.EmergencyHeatMeter.empty(
                now,AddonConfig.settings().emergencyAftermath().windowTicks(),limit);
            for(int i=0;i<limit;i++)meter=meter.enter();
            ledger.put(gunId,new cn.zzydd.ricktechnology.addon.emergency.HeatLedger.State(meter,0));
            require(AddonAdvancement.AFTERMATH.pending(owner),"Full heat alone is not aftermath");
            cross(owner,f.a());
            require(!AddonAdvancement.EMERGENCY.pending(owner)&&!AddonAdvancement.AFTERMATH.pending(owner)
                &&ledger.read(gunId,now,AddonConfig.settings().emergencyAftermath()).penalty()>now,
                "Actual overheated traversal awards emergency and aftermath with gun penalty");
        }
        System.out.println("ADVANCEMENT_PORTALS_PASS native fuel, guest negative, point ping forward only, emergency, aftermath and lethal rescue");
        return cn.zzydd.ricktechnology.probe.citadel.CitadelRuntimeProbe.await(server,
            ()->cn.zzydd.ricktechnology.addon.citadel.CitadelAccess.open(server),200,"Citadel did not open")
            .thenRunAsync(()->{
                try{citadelArrival(server);}
                catch(Exception failure){throw new java.util.concurrent.CompletionException(failure);}
            },server);
    }

    private static void citadelArrival(MinecraftServer server)throws Exception {
        try(var f=new Fixture(server,false,false)){
            var city=server.getLevel(cn.zzydd.ricktechnology.addon.citadel.CitadelAccess.KEY);
            var home=cn.zzydd.ricktechnology.addon.citadel.CitadelAccess.HOME;
            for(int x=(home.getX()>>4)-1;x<=(home.getX()>>4)+1;x++)
                for(int z=(home.getZ()>>4)-1;z<=(home.getZ()>>4)+1;z++)city.getChunk(x,z);
            var target=new PortalGunData.Target(home.getX(),home.getY(),home.getZ(),city.dimension().location(),false);
            var result=PortalPairService.open(f.owner,f.gun,(PortalGunItem)f.gun.getItem(),target,InteractionHand.MAIN_HAND,success->{});
            f.collect();
            require(result==PortalPairService.OpenResult.OPENED&&f.pair.size()==2,"Native Citadel portal opened");
            f.stable();
            require(AddonAdvancement.CITADEL.pending(f.owner),"Opening a Citadel door is not arrival");
            cross(f.owner,f.a().level()==f.level?f.a():f.b());
            require(f.owner.level()==city&&!AddonAdvancement.CITADEL.pending(f.owner),"Real Citadel arrival awarded");
            f.owner.teleportTo(f.level,40.5,280,40.5,0,0);
            System.out.println("ADVANCEMENT_CITADEL_ARRIVAL_PASS native portal traversal");
        }
    }

    private static void cross(ServerPlayer player,PortalEntity portal) {
        at(player,portal);
        player.xo=player.getX();player.yo=player.getY();player.zo=player.getZ();
        PortalPairService.refreshTransmissionState(portal);
        require(PortalTeleportService.tryTeleport(player,portal)==PortalTeleportService.TraversalResult.TELEPORTED,"Actual native portal traversal");
    }

    private static void hot(MinecraftServer server)throws Exception{
        try(var f=new Fixture(server,true,true)){
            f.open();require(f.pair.size()==2,"Native complete pair exists");
            require(f.energyBefore-PortalGunData.energy(f.gun)==6*f.tier.defaultOpenEnergyCost(),"Real successful native energy setter charges six shots (1+5)");
            require(f.fluidBefore-PortalGunData.fluid(f.gun)==6,"Real successful native fluid setter charges six uses (1+5)");
            require(f.gun.getTag().getLong(WeaponService.BLAST_UNTIL)==server.overworld().getGameTime()+120,"Successful deployment starts full six-second deadline");
            var early=f.mob(EntityType.ZOMBIE,f.a());f.closeActive();require(early.isAlive(),"Closing before full native opening cannot kill");
            RefundService.pay(f.owner);require(PortalGunData.fluid(f.gun)==f.fluidBefore-6,"Unused/early close cannot refund weapon cost");
        }
        try(var f=new Fixture(server,true,true)){
            f.open();f.stable();
            require(f.a().getClass()==PortalEntity.class&&f.b().getClass()==PortalEntity.class,"Both endpoints keep the exact native entity type");
            require(PortalPairService.partner(f.a())==f.b()&&PortalPairService.partner(f.b())==f.a(),"Real reciprocal partners remain registered");
            PortalPairService.refreshTransmissionState(f.a());
            require(!f.a().transmissionEnabled()&&!f.b().transmissionEnabled()&&f.a().blocksEntities()&&f.b().blocksEntities(),
                "Native refresh cannot enable transmission; native rigid blocking is reused on both ends");
            var a=f.mob(EntityType.ZOMBIE,f.a());var b=f.mob(EntityType.ZOMBIE,f.b());
            require(PortalHooks.data(f.a()).getBoolean(UpgradePortals.SAFE),"Attacking gun's anti-crush metadata is true");
            f.closeActive();
            require(!a.isAlive()&&!b.isAlive(),"Active native close severs legitimate targets at both ends despite global OFF and attacking anti-crush");
            require(PortalHooks.data(f.a()).getBoolean(UpgradePortals.SAFE)&&ServerConfig.portalClosingDamageMode()==PortalClosingDamageMode.OFF,
                "Neither anti-crush metadata nor global damage mode was rewritten");
        }
        try(var f=new Fixture(server,true,true)){
            PortalGunData.setEnergy(f.gun,0,f.tier);f.open();
            require(PortalGunData.energy(f.gun)==0&&f.fluidBefore-PortalGunData.fluid(f.gun)==6*AddonConfig.settings().modules().fuelCost(),
                "Actual native deployment uses whole-bill configurable compensation (default 18), no FE");
            f.closeActive();RefundService.pay(f.owner);
            require(f.fluidBefore-PortalGunData.fluid(f.gun)==6*AddonConfig.settings().modules().fuelCost(),"Compensated deployment never refunds");
        }
        try(var f=new Fixture(server,true,true)){
            var modules=ModuleStore.load(f.gun);
            modules.get(2).enchant(UpgradeRegistry.OVERLOAD.get(),1);ModuleStore.save(f.owner,f.gun,modules);
            f.gun.getOrCreateTagElement(ModuleStore.KEY).putInt("overloadFluid",12);
            f.open();require(ModuleOverload.active(f.gun)==6&&PortalGunData.fluid(f.gun)==f.fluidBefore
                &&f.energyBefore-PortalGunData.energy(f.gun)==6*f.tier.defaultOpenEnergyCost(),
                "FE-supported weapon bill spends six overload first without pretending to be FE compensation");
            f.closeActive();RefundService.pay(f.owner);require(ModuleOverload.active(f.gun)==6,"Weapon overload is not refunded");
            System.out.println("PORTAL_WEAPON_OVERLOAD_FEE_PASS");
        }
        for(boolean liquid:new boolean[]{false,true})try(var f=new Fixture(server,true,false)){
            if(liquid)PortalGunData.setFluid(f.gun,5,f.tier);else PortalGunData.setEnergy(f.gun,5*f.tier.defaultOpenEnergyCost(),f.tier);
            int energy=PortalGunData.energy(f.gun),fluid=PortalGunData.fluid(f.gun);
            f.openAttempt();require(f.pair.isEmpty()&&PortalGunData.energy(f.gun)==energy&&PortalGunData.fluid(f.gun)==fluid,
                "Full six-shot insufficiency rejects before creation/debit");
        }
        try(var f=new Fixture(server,true,true)){
            var original=PlayerPortalTarget.target(f.owner,f.level.dimension().location());
            var point=new Vec3(54.5,280,54.5);
            f.level.setBlockAndUpdate(new BlockPos(54,279,54),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
            ServerRuntime.get(server).pings.receive(f.owner,
                new cn.zzydd.ricktechnology.addon.compat.PingWheelCompatibility.Message(point,null,1,f.level.dimension().location().hashCode()),System.nanoTime());
            f.open();
            require(f.pair.stream().allMatch(p->PortalWeaponService.trap(p)&&PortalHooks.data(p).contains("ping")),
                "Existing mark service carries trap identity to both native endpoints");
            require(f.pair.stream().anyMatch(p->Math.abs(p.getX()-point.x)<1&&Math.abs(p.getZ()-point.z)<1),
                "Native pair follows the existing remote point-placement route");
            require(PlayerPortalTarget.target(f.owner,f.level.dimension().location()).equals(original),"Remote deployment does not rewrite saved player coordinates");
        }
        System.out.println("PORTAL_WEAPON_NATIVE_PAIR_COST_BLOCKING_PASS");
    }
    private static void policies(MinecraftServer server)throws Exception{
        try(var f=new Fixture(server,true,true)){
            f.open();f.stable();
            var listed=f.mob(EntityType.ZOMBIE,f.a());UUID binding=UUID.randomUUID();
            var store=ServerRuntime.get(server).store();
            store.put(f.owner.getUUID(),new Binding(binding,listed.getUUID(),"allowed",false,
                f.level.dimension().location().toString(),2,2,true,Availability.LIVE));
            var protectedMob=f.mob(EntityType.ZOMBIE,f.b());protectedMob.setItemSlot(EquipmentSlot.MAINHAND,gun(false,true,false));
            var boss=f.mob(EntityType.WARDEN,f.b());float before=boss.getHealth();
            f.closeActive();
            require(listed.isAlive()&&!protectedMob.isAlive(),"Binding protects its incarnation. Carrying a guarded gun does not disarm a trap");
            float expected=(float)(before-boss.getMaxHealth()*AddonConfig.weapons().bossSingleDamage()*2);
            require(Math.abs(boss.getHealth()-expected)<.01,"Boss uses existing blast-center fraction, not unconditional severance maximum");
            store.remove(f.owner.getUUID(),binding);
        }
        try(var f=new Fixture(server,true,true)){
            f.open();f.stable();
            f.b().setPos(f.a().getX(),f.a().getY(),f.a().getZ());
            var boss=f.mob(EntityType.WARDEN,f.a());float before=boss.getHealth();int[] hits={0};
            Consumer<LivingHurtEvent> count=e->{if(e.getEntity()==boss)hits[0]++;};
            MinecraftForge.EVENT_BUS.addListener(count);
            try{f.closeActive();}finally{MinecraftForge.EVENT_BUS.unregister(count);}
            require(hits[0]==1&&Math.abs(boss.getHealth()-(before-boss.getMaxHealth()*AddonConfig.weapons().bossSingleDamage()*2))<.01,
                "Overlapping A/B endpoints damage the same entity only once");
        }
        for(boolean shooterVoid:new boolean[]{false,true})try(var f=new Fixture(server,true,true)){
            f.open();f.stable();phase(f.owner,!shooterVoid); // Deliberately differ from the final attack state.
            var real=f.playerAt(f.a());var phased=f.playerAt(f.b());phase(phased,true);
            var mob=f.mob(EntityType.ZOMBIE,f.a());phase(f.owner,shooterVoid);
            f.closeActive();
            require(shooterVoid?real.isAlive()&&!phased.isAlive()&&mob.isAlive():!real.isAlive()&&phased.isAlive()&&!mob.isAlive(),
                "Close-time actual phase controls isolation and void player-only target policy");
        }
        try(var f=new Fixture(server,true,true)){
            f.open();f.stable();var player=f.playerAt(f.a());server.setPvpAllowed(false);
            f.closeActive();require(player.isAlive(),"Server PvP OFF cannot be bypassed");server.setPvpAllowed(true);
        }
        try(var f=new Fixture(server,true,true)){
            f.open();f.stable();var player=f.playerAt(f.a());
            var board=f.level.getScoreboard();var team=board.addPlayerTeam("pw"+serial);team.setAllowFriendlyFire(false);
            board.addPlayerToTeam(f.owner.getScoreboardName(),team);board.addPlayerToTeam(player.getScoreboardName(),team);
            try{f.closeActive();require(player.isAlive(),"Native friendly-fire policy is retained");}
            finally{board.removePlayerTeam(team);}
        }
        try(var f=new Fixture(server,true,true)){
            f.open();f.stable();var boss=f.mob(EntityType.WARDEN,f.a());boss.setHealth(1);
            boss.setAbsorptionAmount(200);
            f.closeActive();require(boss.isAlive()&&boss.getHealth()==1&&boss.getAbsorptionAmount()>0&&boss.getAbsorptionAmount()<200,
                "Boss at low health consumes absorption normally without forced execution");
        }
        System.out.println("PORTAL_WEAPON_POLICY_PHASE_BOSS_DEDUPE_PASS");
    }
    private static void lifetime(MinecraftServer server)throws Exception{
        try(var f=new Fixture(server,true,true)){
            f.open();f.stable();var a=f.mob(EntityType.ZOMBIE,f.a());var b=f.mob(EntityType.ZOMBIE,f.b());
            boolean[] interrupted={false};
            Consumer<LivingHurtEvent> retaliation=event->{
                if(!interrupted[0]&&(event.getEntity()==a||event.getEntity()==b)){
                    interrupted[0]=true;
                    f.owner.hurt(f.level.damageSources().genericKill(),Float.MAX_VALUE);
                    require(a.isAlive()&&b.isAlive(),"Passive cleanup cannot borrow an active close or run its partner recursively");
                }
            };
            MinecraftForge.EVENT_BUS.addListener(retaliation);
            try{f.closeActive();}finally{MinecraftForge.EVENT_BUS.unregister(retaliation);}
            require(interrupted[0]&&!f.owner.isAlive()&&!a.isAlive()&&!b.isAlive(),
                "The admitted owner's native two-endpoint close still settles both eligible hits");
            System.out.println("PORTAL_WEAPON_REENTRANT_OWNER_DEATH_PASS");
        }
        try(var f=new Fixture(server,false,true)){
            f.open();f.stable();ModuleStore.setLethalEnabled(f.gun,true);ModuleStore.setWeaponMode(f.gun,3);
            var victim=f.mob(EntityType.ZOMBIE,f.a());f.closeActive();
            require(victim.isAlive()&&!PortalWeaponService.trap(f.a()),"Ordinary old pair cannot become a weapon by switching mode");
        }
        for(String reason:List.of("passive","mode","toggle","remove","owner","reload"))try(var f=new Fixture(server,true,true)){
            f.open();f.stable();var victim=f.mob(EntityType.ZOMBIE,f.a());
            switch(reason){
                case "passive" -> PortalPairService.beginClosing(f.a(),f.owner); // Non-null closer alone is NOT an attack.
                case "mode" -> {ModuleStore.setWeaponMode(f.gun,0);PortalWeaponService.modulesChanged(f.owner,f.gun);}
                case "toggle" -> {ModuleStore.setLethalEnabled(f.gun,false);PortalWeaponService.modulesChanged(f.owner,f.gun);}
                case "remove" -> {
                    var items=ModuleStore.load(f.gun);items.set(0,ItemStack.EMPTY);ModuleStore.save(f.owner,f.gun,items);
                }
                case "owner" -> PortalWeaponService.ownerLeft(f.owner);
                case "reload" -> {
                    CompoundTag saved=new CompoundTag();f.a().save(saved);f.a().discard();
                    var restored=(PortalEntity)EntityType.loadEntityRecursive(saved,f.level,e->e);
                    require(restored!=null&&f.level.addFreshEntity(restored)&&restored.phase()==PortalEntity.PHASE_CLOSING,
                        "A restored paid trap closes inertly rather than rearming");
                    f.entities.add(restored);
                }
            }
            require(victim.isAlive(),"Passive "+reason+" removal cannot attack");
            require(f.a().isRemoved()||f.a().phase()==PortalEntity.PHASE_CLOSING,"Invalid trap closes through native lifecycle");
            f.closeActive();RefundService.pay(f.owner);require(victim.isAlive()&&PortalGunData.fluid(f.gun)==f.fluidBefore-6,
                "Re-close/re-enable cannot resurrect or refund a former weapon trap");
        }
        System.out.println("PORTAL_WEAPON_PASSIVE_ORDINARY_LIFETIME_PASS");
    }
    private static void emergency(MinecraftServer server)throws Exception{
        try(var f=new Fixture(server,true,true)){
            var emergency=ServerRuntime.get(server).emergency;
            Method best=EmergencyService.class.getDeclaredMethod("bestGun",ServerPlayer.class,boolean.class);best.setAccessible(true);
            Object choice=best.invoke(null,f.owner,false);require((int)access(choice,"slot")==-1,"Only portal attack gun is excluded");
            emergency.fire(f.owner,null);
            require(f.owner.notices.equals(List.of("portal_weapon")),"Blocked emergency emits only the exact red notice reason");
            var ordinary=gun(false,false,false);f.owner.getInventory().setItem(9,ordinary);
            choice=best.invoke(null,f.owner,false);require((int)access(choice,"slot")==9,"Automatic emergency selection falls back to another gun");
            f.owner.getInventory().setItem(9,ItemStack.EMPTY);
            for(int mode=0;mode<3;mode++){
                ModuleStore.setWeaponMode(f.gun,mode);choice=best.invoke(null,f.owner,false);
                require((int)access(choice,"slot")==0,"Single/laser/blast retain original emergency eligibility");
            }
        }
        System.out.println("PORTAL_WEAPON_EMERGENCY_SCOPE_PASS");
    }
    private static CompletableFuture<Void> cold(MinecraftServer server)throws Exception{
        var f=new Fixture(server,true,true);
        // Native ModNetworking's interference lookup can warm the target first. Drive the public
        // native pair API directly to test its genuinely cold pending boundary, without altering it.
        int coordinate=Integer.getInteger("parallel.portalWeaponCold",65544);
        var target=new PortalGunData.Target(coordinate,280,coordinate,f.level.dimension().location(),false);
        PlayerPortalTarget.save(f.owner,target,PlayerPortalTarget.distance(f.owner));
        try{
            require(f.level.getChunkSource().getChunkNow(coordinate>>4,coordinate>>4)==null,"Cold fixture must really be unloaded");
            UpgradePower.withCostPolicy(()->{
                var result=PortalPairService.open(f.owner,f.gun,(PortalGunItem)f.gun.getItem(),target,InteractionHand.MAIN_HAND,success->{});
                require(result==PortalPairService.OpenResult.PREPARING,"Real cold target follows native pending creation");
            });
            // Native source tickets may managed-block and pump the completed callback before open
            // returns PREPARING. Observe the actual native outcome, not a guessed callback ordering.
            f.collect();require(f.pair.size()==1||f.pair.size()==2,"Pending owns real native source/completed pair");
            require(PortalGunData.fluid(f.gun)==f.fluidBefore-(f.pair.size()==2?6:0),
                "Only actual native completion charges, including reentrant completion during source tickets");
        }catch(Throwable failure){f.close();return CompletableFuture.failedFuture(failure);}
        var done=new CompletableFuture<Void>();
        Consumer<TickEvent.ServerTickEvent> listener=new Consumer<>(){
            int ticks;LivingEntity victim;PortalEntity endpoint;
            public void accept(TickEvent.ServerTickEvent event){
                if(event.getServer()!=server||event.phase!=TickEvent.Phase.END)return;
                try{
                    if(++ticks>1600)throw new AssertionError("Native cold weapon pair did not finish within bounded probe wait");
                    f.collect();
                    if(f.pair.size()!=2||f.pair.stream().anyMatch(p->p.phase()!=PortalEntity.PHASE_STABLE))return;
                    require(f.fluidBefore-PortalGunData.fluid(f.gun)==6,"Actual native pending completion charges exactly six");
                    require(!f.a().transmissionEnabled()&&!f.b().transmissionEnabled(),"Cold completed endpoints both stay non-transmitting");
                    if(victim==null){
                        endpoint=f.pair.stream().filter(p->Math.abs(p.getX()-coordinate)<4).findFirst().orElseThrow();
                        victim=f.mob(EntityType.ZOMBIE,endpoint);
                    }
                    // A fresh entity in a newly published remote chunk need not be visible to
                    // native area queries during its insertion tick. Wait for actual publication.
                    if(f.level.getEntity(victim.getUUID())!=victim)return;
                    at(victim,endpoint);
                    var query=f.level.getEntitiesOfClass(LivingEntity.class,endpoint.getBoundingBox().inflate(.08),e->e==victim);
                    if(query.isEmpty())return;
                    boolean eligible=WeaponDamage.canHit(f.owner,victim,VoidState.active(f.owner));
                    boolean allowed=ServerRuntime.get(server).allowedEntity(f.owner.getUUID(),victim);
                    f.closeActive();
                    require(!victim.isAlive(),"Actual cold target endpoint can attack after natural full opening"
                        +" ownerAlive="+f.owner.isAlive()+" eligible="+eligible+" listed="+allowed
                        +" invalid="+PortalHooks.data(endpoint).getBoolean(PortalWeaponService.INVALID)
                        +" stillQueryable="+f.level.getEntitiesOfClass(LivingEntity.class,endpoint.getBoundingBox().inflate(.08),e->e==victim).size());
                    System.out.println("PORTAL_WEAPON_NATIVE_COLD_PENDING_PASS ticks="+ticks);
                    MinecraftForge.EVENT_BUS.unregister(this);f.close();done.complete(null);
                }catch(Throwable failure){MinecraftForge.EVENT_BUS.unregister(this);f.close();done.completeExceptionally(failure);}
            }
        };
        MinecraftForge.EVENT_BUS.addListener(listener);return done;
    }
    private static final class Fixture implements AutoCloseable {
        final MinecraftServer server;final ServerLevel level;final ProbePlayer owner;final ItemStack gun;final PortalGunTier tier=PortalGunTier.RICK;
        final List<Entity> entities=new ArrayList<>();List<PortalEntity> pair=List.of();final int energyBefore,fluidBefore;
        Fixture(MinecraftServer server,boolean active,boolean reagent)throws Exception{
            this.server=server;level=server.overworld();
            level.getChunk(2,2);level.getChunk(3,3);
            owner=new ProbePlayer(level);roster(server).put(owner.getUUID(),owner);
            owner.moveTo(40.5,280,40.5,0,0);owner.setNoGravity(true);
            gun=gun(active,true,reagent);owner.setItemInHand(InteractionHand.MAIN_HAND,gun);
            PlayerPortalTarget.save(owner,new PortalGunData.Target(56,280,56,level.dimension().location(),false),PlayerPortalTarget.distance(owner));
            energyBefore=PortalGunData.energy(gun);fluidBefore=PortalGunData.fluid(gun);
        }
        void openAttempt(){ModNetworking.fire(new FirePortalPayload(InteractionHand.MAIN_HAND),owner);collect();}
        void open(){openAttempt();require(pair.size()==2,"Hot native deployment must create both endpoints: "+owner.messages);}
        void collect(){pair=UpgradePortals.owner(server,owner.getUUID()).stream().filter(p->p.phase()!=PortalEntity.PHASE_CLOSING).toList();}
        PortalEntity a(){return pair.get(0);}PortalEntity b(){return pair.get(1);}
        void stable(){
            for(int tick=0;tick<ServerConfig.portalOpenTicks();tick++)for(var portal:pair)portal.tickServerLifecycle();
            require(pair.stream().allMatch(p->p.phase()==PortalEntity.PHASE_STABLE),"Only real native opening lifecycle arms the pair");
        }
        <T extends Mob> T mob(EntityType<T> type,PortalEntity portal){
            T entity=type.create(level);require(entity!=null,"Actual entity constructor");entity.setNoAi(true);entity.setNoGravity(true);
            at(entity,portal);require(level.addFreshEntity(entity),"Actual world entity join");entities.add(entity);return entity;
        }
        ProbePlayer playerAt(PortalEntity portal){
            var player=new ProbePlayer(level);at(player,portal);player.setNoGravity(true);level.addNewPlayer(player);entities.add(player);return player;
        }
        void closeActive(){
            var aliveBefore=entities.stream().filter(entity->entity instanceof LivingEntity && entity.isAlive()).toList();
            ModNetworking.closePortal(new ClosePortalPayload(a().pairId(),false),owner);
            require(aliveBefore.stream().allMatch(Entity::isAlive),"Request starts the animation without an immediate strike");
            for(int tick=0;tick<=ServerConfig.portalCloseTicks() && pair.stream().anyMatch(p->!p.isRemoved());tick++)
                PortalPairService.tickPortals(server);
            require(pair.stream().allMatch(PortalEntity::isRemoved),"Native terminal lifecycle removed both endpoints");
        }
        public void close(){
            phase(owner,false);PortalWeaponService.ownerLeft(owner);PortalPairService.closeOwned(owner,null);
            for(var portal:UpgradePortals.owner(server,owner.getUUID()))portal.discard();
            for(var entity:entities){if(entity instanceof ServerPlayer player)phase(player,false);entity.discard();}
            roster(server).remove(owner.getUUID());owner.discard();
        }
    }
    private static ItemStack gun(boolean active,boolean safe,boolean reagent){
        var gun=new ItemStack(ModItems.RICK_PORTAL_GUN.get());var modules=NonNullList.withSize(ModuleStore.SLOT_COUNT,ItemStack.EMPTY);
        modules.set(0,new ItemStack(UpgradeRegistry.LETHAL.get()));
        if(safe)modules.set(1,new ItemStack(UpgradeRegistry.ANTI_CRUSH.get()));
        if(reagent)modules.set(2,new ItemStack(UpgradeRegistry.GREEN.get()));
        ContainerHelper.saveAllItems(gun.getOrCreateTagElement(ModuleStore.KEY),modules);
        ModuleStore.setWeaponMode(gun,3);ModuleStore.setLethalEnabled(gun,active);
        PortalGunData.setEnergy(gun,PortalGunTier.RICK.defaultOpenEnergyCost()*10,PortalGunTier.RICK);
        PortalGunData.setFluid(gun,100,PortalGunTier.RICK);return gun;
    }
    private static void at(Entity entity,PortalEntity portal){Vec3 center=portal.position();entity.moveTo(center.x,center.y-.8,center.z,0,0);}
    private static void phase(ServerPlayer player,boolean active){((VoidAccess)player).rtaddon$voidMode(active?VoidState.ACTIVE:VoidState.OFF);}
    @SuppressWarnings("unchecked")
    private static Map<UUID,ServerPlayer> roster(MinecraftServer server){
        try{
            for(Field field:PlayerList.class.getDeclaredFields())
                if(Map.class.isAssignableFrom(field.getType())&&field.getGenericType().getTypeName().contains("java.util.UUID")
                        &&field.getGenericType().getTypeName().contains("net.minecraft.server.level.ServerPlayer")){
                    field.setAccessible(true);return (Map<UUID,ServerPlayer>)field.get(server.getPlayerList());
                }
            throw new IllegalStateException("Actual UUID player roster not found");
        }catch(IllegalAccessException failure){throw new IllegalStateException(failure);}
    }
    private static Object access(Object object,String name)throws Exception{
        Method method=object.getClass().getDeclaredMethod(name);method.setAccessible(true);return method.invoke(object);
    }
    /** Native ServerPlayer damage/team logic; only the disposable transport is intercepted. */
    static final class ProbePlayer extends ServerPlayer {
        final List<String> notices=new ArrayList<>(),messages=new ArrayList<>();
        ProbePlayer(ServerLevel level){
            super(level.getServer(),level,new GameProfile(UUID.randomUUID(),"PortalW"+(++serial)));
            var transport=new Connection(PacketFlow.SERVERBOUND){
                @Override public void send(Packet<?> packet){
                    if(packet instanceof ClientboundCustomPayloadPacket payload&&payload.getIdentifier().toString().equals("rick_technology_addon:entity_target")){
                        var data=new FriendlyByteBuf(payload.getData().duplicate());if(data.readVarInt()==12)notices.add(data.readUtf(48));
                    }
                }
                @Override public void send(Packet<?> packet,PacketSendListener listener){send(packet);}
            };
            connection=new ServerGamePacketListenerImpl(level.getServer(),transport,this){
                @Override public void send(Packet<?> packet){transport.send(packet);}
                @Override public void send(Packet<?> packet,PacketSendListener listener){transport.send(packet);}
            };
            setGameMode(GameType.SURVIVAL);getAbilities().invulnerable=false;
        }
        @Override public void displayClientMessage(Component text,boolean actionbar){messages.add(text.getString());}
    }
    private static void require(boolean condition,String message){if(!condition)throw new AssertionError(message);}
}
