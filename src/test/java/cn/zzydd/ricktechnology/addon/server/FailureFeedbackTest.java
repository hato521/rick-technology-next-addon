package cn.zzydd.ricktechnology.addon.server;
import cn.zzydd.mcmod.rick_technology.portal.PortalPairService;
import cn.zzydd.ricktechnology.addon.core.FireOutcome;
import cn.zzydd.ricktechnology.addon.upgrade.ModuleStore;
import cn.zzydd.ricktechnology.addon.weapon.WeaponMode;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import java.util.UUID;
import java.util.function.Consumer;

/** Actual async scope, resource routing and precise-message preservation; no audio device or socket. */
public final class FailureFeedbackTest {
    private static final class Player extends ServerPlayer {
        Cooldowns cooldowns;
        private Player(){super(null,null,null);}
        @Override public UUID getUUID(){return new UUID(0,17);}
        @Override public net.minecraft.world.item.ItemCooldowns getCooldowns(){return cooldowns;}
    }
    private static final class Cooldowns extends net.minecraft.world.item.ItemCooldowns implements cn.zzydd.ricktechnology.addon.compat.CooldownAccess {
        boolean btc;
        public void rtaddon$markBtc(net.minecraft.world.item.Item item){btc=true;}
        public boolean rtaddon$isBtc(net.minecraft.world.item.Item item){return btc;}
    }
    private static final class Server extends net.minecraft.server.dedicated.DedicatedServer {
        Players players;
        private Server(){super(null,null,null,null,null,null,null,null);}
        @Override public net.minecraft.server.dedicated.DedicatedPlayerList getPlayerList(){return players;}
    }
    private static final class Players extends net.minecraft.server.dedicated.DedicatedPlayerList {
        int lookups;
        private Players(){super(null,null,null);}
        @Override public ServerPlayer getPlayer(UUID id){lookups++;return null;}
    }
    public static void main(String[] args)throws Exception {
        SharedConstants.tryDetectVersion();Bootstrap.bootStrap();
        var f=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");f.setAccessible(true);var unsafe=(sun.misc.Unsafe)f.get(null);
        Player player=(Player)unsafe.allocateInstance(Player.class);
        player.cooldowns=new Cooldowns();
        replayRepeatedInput(player);
        replayPingWithoutStoredTarget(player);
        verifyEmergencyHeatPriority();
        Component generic=Component.translatable("message.rick_technology.portal_failed");
        var callback=new java.util.concurrent.atomic.AtomicReference<Consumer<Boolean>>();
        FailureFeedback.fire(player,ItemStack.EMPTY,()->{
            var result=FailureFeedback.open(ItemStack.EMPTY,success->{
                assert !success&&FailureFeedback.suppressNativeFailure(player,generic,true);
                assert !FailureFeedback.suppressNativeFailure(player,Component.literal("unrelated"),true);
                assert !FailureFeedback.suppressNativeFailure(player,generic,false);
            },wrapped->{callback.set(wrapped);return PortalPairService.OpenResult.PREPARING;});
            assert result==PortalPairService.OpenResult.PREPARING;
        });
        assert !FailureFeedback.suppressNativeFailure(player,generic,true);
        FailureFeedback.overheated(player,ItemStack.EMPTY);callback.get().accept(false);
        assert !FailureFeedback.suppressNativeFailure(player,generic,true):"callback scope must always restore";
        var pending=FailureFeedback.class.getDeclaredField("PENDING");pending.setAccessible(true);
        assert ((java.util.Map<?,?>)pending.get(null)).isEmpty();
        resourceRouting(player,unsafe);
        System.out.println("PASS failure feedback: OPENED/cooldown and PREPARING/busy input replay, real async success/failure, overheat rejection, precise heat message, pending cleanup/scope restoration, lethal-module portal resource checks through ACTIVE/PENDING/direct routes, exact weapon-fluid feedback without FE, insufficient resources do not enter the shared feedback window");
    }

    private static void resourceRouting(Player player,sun.misc.Unsafe unsafe)throws Exception{
        var config=com.electronwill.nightconfig.core.CommentedConfig.inMemory();
        cn.zzydd.mcmod.rick_technology.config.ServerConfig.SPEC.correct(config);
        cn.zzydd.mcmod.rick_technology.config.ServerConfig.SPEC.setConfig(config);
        var registry=(net.minecraft.core.MappedRegistry<net.minecraft.world.item.Item>)net.minecraft.core.registries.BuiltInRegistries.ITEM;
        var frozen=net.minecraft.core.MappedRegistry.class.getDeclaredField("frozen");frozen.setAccessible(true);
        var holders=net.minecraft.core.MappedRegistry.class.getDeclaredField("unregisteredIntrusiveHolders");holders.setAccessible(true);
        frozen.setBoolean(registry,false);holders.set(registry,new java.util.IdentityHashMap<>());
        net.minecraft.world.item.Item gunItem,module;
        try{
            gunItem=net.minecraft.core.Registry.register(registry,new net.minecraft.resources.ResourceLocation("rtaddon_test:failure_gun"),
                new cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem(cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier.RICK,new net.minecraft.world.item.Item.Properties()));
            var kind=cn.zzydd.ricktechnology.addon.upgrade.UpgradeKind.LETHAL;
            module=net.minecraft.core.Registry.register(registry,new net.minecraft.resources.ResourceLocation(kind.id()),
                new cn.zzydd.ricktechnology.addon.upgrade.UpgradeItem(kind));
        }finally{registry.freeze();}
        var gun=new ItemStack(gunItem);
        var contents=net.minecraft.core.NonNullList.withSize(cn.zzydd.ricktechnology.addon.upgrade.ModuleStore.SLOT_COUNT,ItemStack.EMPTY);
        contents.set(0,new ItemStack(module));
        net.minecraft.world.ContainerHelper.saveAllItems(gun.getOrCreateTagElement(cn.zzydd.ricktechnology.addon.upgrade.ModuleStore.KEY),contents,true);
        assert cn.zzydd.ricktechnology.addon.upgrade.ModuleStore.lethalActive(gun);
        var server=(Server)unsafe.allocateInstance(Server.class);server.players=(Players)unsafe.allocateInstance(Players.class);
        var serverField=ServerPlayer.class.getDeclaredField("server");serverField.setAccessible(true);serverField.set(player,server);
        var feedback=FailureFeedback.class.getDeclaredField("FEEDBACK");feedback.setAccessible(true);
        int initialWindows=((java.util.Map<?,?>)feedback.get(null)).size();
        var tier=cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier.RICK;
        for(boolean noEnergy:new boolean[]{true,false}){
            cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData.setEnergy(gun,noEnergy?0:tier.defaultOpenEnergyCost(),tier);
            cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData.setFluid(gun,noEnergy?1:0,tier);
            int before=server.players.lookups;
            FailureFeedback.sound(player,gun,"emergency_no_point");
            FailureFeedback.fire(player,gun,()->{});
            var callback=new java.util.concurrent.atomic.AtomicReference<Consumer<Boolean>>();
            FailureFeedback.fire(player,gun,()->FailureFeedback.open(gun,success->{},wrapped->{
                callback.set(wrapped);return PortalPairService.OpenResult.PREPARING;
            }));
            FailureFeedback.overheated(player,gun);callback.get().accept(false);
            assert server.players.lookups==before:"A lethal module cannot bypass native portal energy/fluid checks in direct, ACTIVE or PENDING feedback";
            assert ((java.util.Map<?,?>)feedback.get(null)).size()==initialWindows:"Insufficient resources never start the shared sound/smoke window";
        }
        cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData.setEnergy(gun,0,tier);
        cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData.setFluid(gun,1,tier);
        int before=server.players.lookups;
        FailureFeedback.weaponSound(player,gun,"overheated",1);
        assert server.players.lookups==before+1:"A real weapon failure with enough fluid passes its resource gate even at zero FE";
        ModuleStore.setWeaponMode(gun,WeaponMode.BLAST.id());
        FailureFeedback.weaponSound(player,gun,"btc_cooldown",5);
        assert server.players.lookups==before+1:"One unit cannot fund a five-unit blast feedback edge";
        cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData.setFluid(gun,0,tier);
        gun.getOrCreateTagElement(cn.zzydd.ricktechnology.addon.upgrade.ModuleStore.KEY)
            .putLong("fluidCreditUnits",935);
        ModuleStore.setWeaponMode(gun,WeaponMode.SINGLE.id());
        FailureFeedback.weaponSound(player,gun,"overheated",1);
        assert server.players.lookups==before+1:"A single shot requires whole stock even when there is fractional credit";
        ModuleStore.setWeaponMode(gun,WeaponMode.LASER.id());
        FailureFeedback.weaponSound(player,gun,"overheated",.0935);
        assert server.players.lookups==before+2:"Fractional laser credit counts despite zero whole fluid and FE";
        FailureFeedback.weaponSound(player,gun,"overheated",.0936);
        assert server.players.lookups==before+2:"A fractional shortfall stays silent";
        assert ((java.util.Map<?,?>)feedback.get(null)).size()==initialWindows:"Offline accepted-resource fixtures never emit or acquire a window";
        var pending=FailureFeedback.class.getDeclaredField("PENDING");pending.setAccessible(true);
        assert ((java.util.Map<?,?>)pending.get(null)).isEmpty();
    }

    /** Replays the log's OPENED -> immediate cooldown packet and PREPARING -> busy packet sequences. */
    private static void replayRepeatedInput(Player player)throws Exception {
        FireOutcome[] first={null},repeat={null};
        FailureFeedback.fire(player,ItemStack.EMPTY,()->{
            first[0]=currentOutcome();
            FailureFeedback.open(ItemStack.EMPTY,success->{},callback->PortalPairService.OpenResult.OPENED);
        });
        FailureFeedback.fire(player,ItemStack.EMPTY,()->{
            repeat[0]=currentOutcome();
            nativeGuard(true,"native_cooldown");
        });
        assert !claimed(first[0]):"The accepted portal itself is silent";
        assert !claimed(repeat[0]):"A repeated input during the successful portal's white cooldown must stay silent";
        for(boolean succeeds:new boolean[]{true,false}) {
            var callback=new java.util.concurrent.atomic.AtomicReference<Consumer<Boolean>>();
            FailureFeedback.fire(player,ItemStack.EMPTY,()->{
                first[0]=currentOutcome();
                FailureFeedback.open(ItemStack.EMPTY,success->{},wrapped->{
                    callback.set(wrapped);return PortalPairService.OpenResult.PREPARING;
                });
            });
            FailureFeedback.fire(player,ItemStack.EMPTY,()->{
                repeat[0]=currentOutcome();nativeGuard(true,"native_preparing");
            });
            assert !claimed(repeat[0])&&first[0].pending():"Busy repeat must not fail or consume the pending shot";
            callback.get().accept(succeeds);
            assert claimed(first[0])!=succeeds:"Original async success is silent; its real failure still sounds";
            assert !first[0].takeFailure():"Callback failure may only be claimed once";
        }
        FailureFeedback.fire(player,ItemStack.EMPTY,()->{
            first[0]=currentOutcome();assert !nativeGuard(false,"native_cooldown");
        });
        assert claimed(first[0]):"A false debounce check must not mute a later real rejection";
        FailureFeedback.fire(player,ItemStack.EMPTY,()->{
            first[0]=currentOutcome();FailureFeedback.overheated(player,ItemStack.EMPTY);
        });
        assert claimed(first[0])&&first[0].heatFailure():"Aftermath penalty rejection keeps its sound";
    }
    private static boolean nativeGuard(boolean blocked,String reason) {
        return FailureFeedback.nativeGuard(blocked,reason);
    }
    private static void replayPingWithoutStoredTarget(Player player)throws Exception {
        FireOutcome[] shot={null};
        player.cooldowns.addCooldown(ItemStack.EMPTY.getItem(),10);
        FailureFeedback.fire(player,ItemStack.EMPTY,()->{
            shot[0]=currentOutcome();assert !FailureFeedback.targetGate(false);
        });
        assert !claimed(shot[0]):"A consumed Ping with no stored coordinate still has silent white refresh";
        player.cooldowns.btc=true;
        FailureFeedback.fire(player,ItemStack.EMPTY,()->{
            shot[0]=currentOutcome();assert !FailureFeedback.targetGate(false);
        });
        assert claimed(shot[0]):"Missing target must not hide a BTC penalty behind white-refresh semantics";
        player.cooldowns.btc=false;player.cooldowns.removeCooldown(ItemStack.EMPTY.getItem());
        var states=PortalPairService.class.getDeclaredField("STATES");states.setAccessible(true);
        @SuppressWarnings("unchecked") var map=(java.util.Map<Object,Object>)states.get(null);
        Class<?> stateType=Class.forName(PortalPairService.class.getName()+"$RuntimeState");
        var ctor=stateType.getDeclaredConstructor();ctor.setAccessible(true);Object state=ctor.newInstance();
        var pending=stateType.getDeclaredField("pendingOpenByOwner");pending.setAccessible(true);
        @SuppressWarnings("unchecked") var owners=(java.util.Map<UUID,Object>)pending.get(state);owners.put(player.getUUID(),null);
        Object previous=map.put(player.server,state);
        try {
            assert PortalPairService.isPreparing(player):"Use the real base preparation predicate";
            FailureFeedback.fire(player,ItemStack.EMPTY,()->{
                shot[0]=currentOutcome();assert !FailureFeedback.targetGate(false);
            });
            assert !claimed(shot[0]):"Consumed Ping duplicate must remain silent while native preparation is active";
        } finally {if(previous==null)map.remove(player.server);else map.put(player.server,previous);}
        FailureFeedback.fire(player,ItemStack.EMPTY,()->{
            shot[0]=currentOutcome();assert !FailureFeedback.targetGate(false);
        });
        assert claimed(shot[0]):"A genuinely missing target without refresh/preparation must still reject";
    }
    private static FireOutcome currentOutcome() {
        try {
            var active=FailureFeedback.class.getDeclaredField("ACTIVE");active.setAccessible(true);
            Object attempt=((ThreadLocal<?>)active.get(null)).get();
            var outcome=attempt.getClass().getDeclaredMethod("outcome");outcome.setAccessible(true);
            return (FireOutcome)outcome.invoke(attempt);
        } catch(ReflectiveOperationException error){throw new AssertionError(error);}
    }
    private static boolean claimed(FireOutcome outcome)throws Exception {
        var claimed=FireOutcome.class.getDeclaredField("claimed");claimed.setAccessible(true);
        return claimed.getBoolean(outcome);
    }
    private static void verifyEmergencyHeatPriority()throws Exception {
        var node=new org.objectweb.asm.tree.ClassNode();
        try(var input=EmergencyService.class.getResourceAsStream("EmergencyService.class")) {
            assert input!=null;new org.objectweb.asm.ClassReader(input).accept(node,0);
        }
        var prepare=node.methods.stream().filter(method->method.name.equals("prepare")).findFirst().orElseThrow();
        int heat=-1,cooldown=-1,busy=-1;
        for(int i=0;i<prepare.instructions.size();i++) {
            if(!(prepare.instructions.get(i) instanceof org.objectweb.asm.tree.MethodInsnNode call))continue;
            if(call.name.equals("rejectFire"))heat=i;
            if(call.name.equals("isOnCooldown"))cooldown=i;
            if(call.name.equals("isPreparing"))busy=i;
        }
        assert heat>=0&&cooldown>heat:"Emergency heat veto must precede the silent item cooldown";
        assert busy<0:"Only the native emergency admission can supersede an existing preparation";
    }
}
