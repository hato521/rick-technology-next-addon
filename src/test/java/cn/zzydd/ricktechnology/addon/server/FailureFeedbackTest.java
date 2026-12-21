package cn.zzydd.ricktechnology.addon.server;

import cn.zzydd.mcmod.rick_technology.api.PortalFire;
import cn.zzydd.mcmod.rick_technology.api.PortalFire.Reason;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import cn.zzydd.ricktechnology.addon.compat.CooldownAccess;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import cn.zzydd.ricktechnology.addon.upgrade.ModuleStore;
import cn.zzydd.ricktechnology.addon.weapon.PortalWeaponService;
import cn.zzydd.ricktechnology.addon.weapon.WeaponMode;
import net.minecraft.SharedConstants;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedPlayerList;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemCooldowns;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;
import java.util.*;

/** Production result listener, inventory sync and packet selection without a live world or socket. */
public final class FailureFeedbackTest {
    private static final List<Object> sent = new ArrayList<>();
    private static final class Player extends ServerPlayer {
        Cooldowns cooldowns;
        int cooldownReads;
        Inventory inventory;
        private Player(){super(null,null,null);}
        @Override public UUID getUUID(){return new UUID(0,17);}
        @Override public ItemCooldowns getCooldowns(){cooldownReads++;return cooldowns;}
        @Override public ServerLevel serverLevel(){return server.overworld();}
        @Override public Inventory getInventory(){return inventory;}
        @Override public ItemStack getItemInHand(InteractionHand hand){
            return hand==InteractionHand.OFF_HAND?getOffhandItem():inventory.getSelected();
        }
        @Override public ItemStack getOffhandItem(){return inventory.getItem(40);}
    }
    private static final class Cooldowns extends ItemCooldowns implements CooldownAccess {
        boolean btc;
        public void rtaddon$markBtc(Item item){btc=true;}
        public boolean rtaddon$isBtc(Item item){return btc && isOnCooldown(item);}
    }
    private static final class Server extends DedicatedServer {
        Players players;
        private Server(){super(null,null,null,null,null,null,null,null);}
        @Override public DedicatedPlayerList getPlayerList(){return players;}
    }
    private static final class Players extends DedicatedPlayerList {
        int lookups;
        Player online;
        private Players(){super(null,null,null);}
        @Override public ServerPlayer getPlayer(UUID id){lookups++;return online;}
    }
    private static final class World extends ServerLevel {
        long now;
        Player player;
        private World(){super(null,null,null,null,null,null,null,false,0,null,false,null);}
        @Override public long getGameTime(){return now;}
        @Override public net.minecraft.resources.ResourceKey<Level> dimension(){return Level.OVERWORLD;}
        @Override public List<ServerPlayer> players(){return List.of(player);}
    }
    private static final class Connection extends ServerGamePacketListenerImpl {
        private Connection(){super(null,null,null);}
        @Override public void send(Packet<?> packet){sent.add(packet);}
    }
    private static final class Channel extends SimpleChannel {
        private Channel(){super(null);}
        @Override public <MSG> void send(PacketDistributor.PacketTarget target,MSG message){sent.add(message);}
    }

    public static void main(String[] args)throws Exception {
        SharedConstants.tryDetectVersion();Bootstrap.bootStrap();
        var f=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");f.setAccessible(true);var unsafe=(sun.misc.Unsafe)f.get(null);
        Player player=(Player)unsafe.allocateInstance(Player.class);
        player.cooldowns=new Cooldowns();
        player.inventory=new Inventory(player);
        player.inventory.selected=5;
        player.connection=(Connection)unsafe.allocateInstance(Connection.class);
        Server server=(Server)unsafe.allocateInstance(Server.class);
        server.players=(Players)unsafe.allocateInstance(Players.class);
        World world=(World)unsafe.allocateInstance(World.class);
        world.player=player;
        set(MinecraftServer.class,server,"levels",Map.of(Level.OVERWORLD,world));
        set(ServerPlayer.class,player,"server",server);
        set(Entity.class,player,"position",Vec3.ZERO);
        verifyEmergencyHeatPriority();
        // The unit runtime has no Forge class transformers. Check subscriber metadata and dispatch directly.
        var subscriber=new org.objectweb.asm.tree.ClassNode();
        try (var in=FailureFeedback.class.getResourceAsStream("FailureFeedback.class")) {
            new org.objectweb.asm.ClassReader(in).accept(subscriber,org.objectweb.asm.ClassReader.SKIP_CODE);
        }
        assert subscriber.visibleAnnotations.stream().anyMatch(a->a.desc.equals("Lnet/minecraftforge/fml/common/Mod$EventBusSubscriber;")
                && a.values.stream().anyMatch(value->value instanceof String[] e && e[1].equals("FORGE")));
        assert FailureFeedback.class.getMethod("result",PortalFire.Result.class).isAnnotationPresent(SubscribeEvent.class);
        var channel=AddonNetwork.class.getDeclaredField("channel");channel.setAccessible(true);
        Object previous=channel.get(null);
        channel.set(null,unsafe.allocateInstance(Channel.class));
        try {
            var items=registerItems();
            resourceRouting(player,server,items);
            server.players.online=player;
            replayResults(player,server,world,items);
            FailureFeedback.logout(new PlayerEvent.PlayerLoggedOutEvent(player));
            assert windows().isEmpty():"Logout must release the feedback window";
            FailureFeedback.sound(player,player.getOffhandItem(),"emergency_no_point");
            assert windows().size()==1;
        } finally {
            FailureFeedback.stopped(new ServerStoppedEvent(server));
            channel.set(null,previous);
        }
        assert windows().isEmpty():"Server stop must release the feedback window";
        System.out.println("PASS failure feedback: production listener and captured PortalFailure packets, hand/identity order, white refresh/busy, authoritative missing target, BTC, cancellation, stale and handled replies, overheat, portal and weapon resource gates, logout and stop cleanup");
    }

    private static void set(Class<?> type,Object instance,String name,Object value)throws Exception {
        var field=type.getDeclaredField(name);field.setAccessible(true);field.set(instance,value);
    }

    private static Map<?,?> windows()throws Exception {
        var feedback=FailureFeedback.class.getDeclaredField("FEEDBACK");feedback.setAccessible(true);
        return (Map<?,?>)feedback.get(null);
    }

    private record Items(Item green,Item yellow,Item blue,Item lethal){}
    private static Items registerItems()throws Exception {
        var config=com.electronwill.nightconfig.core.CommentedConfig.inMemory();
        cn.zzydd.mcmod.rick_technology.config.ServerConfig.SPEC.correct(config);
        cn.zzydd.mcmod.rick_technology.config.ServerConfig.SPEC.setConfig(config);
        var registry=(net.minecraft.core.MappedRegistry<net.minecraft.world.item.Item>)net.minecraft.core.registries.BuiltInRegistries.ITEM;
        var frozen=net.minecraft.core.MappedRegistry.class.getDeclaredField("frozen");frozen.setAccessible(true);
        var holders=net.minecraft.core.MappedRegistry.class.getDeclaredField("unregisteredIntrusiveHolders");holders.setAccessible(true);
        frozen.setBoolean(registry,false);holders.set(registry,new java.util.IdentityHashMap<>());
        try {
            var kind=cn.zzydd.ricktechnology.addon.upgrade.UpgradeKind.LETHAL;
            var module=net.minecraft.core.Registry.register(registry,new net.minecraft.resources.ResourceLocation(kind.id()),
                new cn.zzydd.ricktechnology.addon.upgrade.UpgradeItem(kind));
            return new Items(gun(PortalGunTier.RICK),gun(PortalGunTier.EVIL_MORTY),gun(PortalGunTier.PROTOTYPE),module);
        } finally {registry.freeze();}
    }
    private static Item gun(PortalGunTier tier){
        return net.minecraft.core.Registry.register(net.minecraft.core.registries.BuiltInRegistries.ITEM,
            new net.minecraft.resources.ResourceLocation("rtaddon_test:feedback_"+tier.name().toLowerCase(Locale.ROOT)),
            new PortalGunItem(tier,new Item.Properties()));
    }

    private static void resourceRouting(Player player,Server server,Items items)throws Exception {
        var gun=new ItemStack(items.green());
        var contents=net.minecraft.core.NonNullList.withSize(ModuleStore.SLOT_COUNT,ItemStack.EMPTY);
        contents.set(0,new ItemStack(items.lethal()));
        net.minecraft.world.ContainerHelper.saveAllItems(gun.getOrCreateTagElement(ModuleStore.KEY),contents,true);
        assert ModuleStore.lethalActive(gun);
        var tier=PortalGunTier.RICK;
        for(boolean noEnergy:new boolean[]{true,false}){
            PortalGunData.setEnergy(gun,noEnergy?0:tier.defaultOpenEnergyCost(),tier);
            PortalGunData.setFluid(gun,noEnergy?1:0,tier);
            int before=server.players.lookups;
            FailureFeedback.sound(player,gun,"emergency_no_point");
            FailureFeedback.overheated(player,gun);
            result(player,gun,Reason.FAILED,false);
            result(player,gun,Reason.PREPARATION_FAILED,false);
            assert server.players.lookups==before:"A lethal module cannot exempt an actual portal from energy or fluid cost";
            assert windows().isEmpty() && sent.isEmpty();
        }
        // An ordinary shot would be affordable in both near-misses. The trap requires the complete bill.
        ModuleStore.setWeaponMode(gun,WeaponMode.PORTAL.id());
        assert PortalWeaponService.mode(gun);
        int uses=PortalWeaponService.OPEN_USES;
        int energy=uses*tier.defaultOpenEnergyCost();
        int prior=server.players.lookups;
        PortalGunData.setEnergy(gun,energy,tier);
        PortalGunData.setFluid(gun,uses-1,tier);
        result(player,gun,Reason.DENIED,false);
        PortalGunData.setEnergy(gun,energy-1,tier);
        PortalGunData.setFluid(gun,uses,tier);
        result(player,gun,Reason.FAILED,false);
        assert server.players.lookups==prior:"One unit of missing fluid or FE must keep a trap rejection silent";
        PortalGunData.setEnergy(gun,energy,tier);
        result(player,gun,Reason.DENIED,false);
        assert server.players.lookups==prior+1:"The exact trap bill may reach the online check";
        assert PortalGunData.energy(gun)==energy && PortalGunData.fluid(gun)==uses:"Feedback cannot debit the gun";
        ModuleStore.setWeaponMode(gun,WeaponMode.SINGLE.id());
        PortalGunData.setEnergy(gun,0,tier);
        PortalGunData.setFluid(gun,1,tier);
        int before=server.players.lookups;
        FailureFeedback.weaponSound(player,gun,"overheated",1);
        assert server.players.lookups==before+1:"A real weapon failure with enough fluid passes its resource gate even at zero FE";
        ModuleStore.setWeaponMode(gun,WeaponMode.BLAST.id());
        FailureFeedback.weaponSound(player,gun,"btc_cooldown",5);
        assert server.players.lookups==before+1:"One unit cannot fund a five-unit blast feedback edge";
        PortalGunData.setFluid(gun,0,tier);
        gun.getOrCreateTagElement(ModuleStore.KEY)
            .putLong("fluidCreditUnits",935);
        ModuleStore.setWeaponMode(gun,WeaponMode.SINGLE.id());
        FailureFeedback.weaponSound(player,gun,"overheated",1);
        assert server.players.lookups==before+1:"A single shot requires whole stock even when there is fractional credit";
        ModuleStore.setWeaponMode(gun,WeaponMode.LASER.id());
        FailureFeedback.weaponSound(player,gun,"overheated",.0935);
        assert server.players.lookups==before+2:"Fractional laser credit counts despite zero whole fluid and FE";
        FailureFeedback.weaponSound(player,gun,"overheated",.0936);
        assert server.players.lookups==before+2:"A fractional shortfall stays silent";
        assert windows().isEmpty() && sent.isEmpty():"No offline window or packet";
    }

    private static void result(Player player,ItemStack gun,Reason reason,boolean handled){
        var hand=gun==player.getOffhandItem()?InteractionHand.OFF_HAND:InteractionHand.MAIN_HAND;
        deliver(new PortalFire.Result(player,gun,hand,null,reason,handled));
    }
    private static void deliver(PortalFire.Result result){
        FailureFeedback.result(result);
    }

    private static ItemStack funded(Item item) {
        var gun=new ItemStack(item);
        var tier=((PortalGunItem)item).tier();
        PortalGunData.setEnergy(gun,tier.defaultOpenEnergyCost(),tier);
        PortalGunData.setFluid(gun,1,tier);
        return gun;
    }

    private static void replayResults(Player player,Server server,World world,Items items)throws Exception {
        ItemStack green=funded(items.green()),yellow=funded(items.yellow()),blue=funded(items.blue());
        player.inventory.setItem(5,green);
        player.inventory.setItem(40,yellow);
        for (Reason reason : Reason.values()) result(player,green,reason,true);
        for (Reason silent : List.of(Reason.OPENED,Reason.BUSY,Reason.CANCELLED,Reason.STALE,Reason.NO_POWER,
                Reason.NO_FLUID,Reason.OVERLOAD)) result(player,green,silent,false);
        result(player,blue,Reason.DENIED,false);
        assert windows().isEmpty() && sent.isEmpty():"No silent terminal may claim an effect or identity slot";

        result(player,green,Reason.INTERFERENCE,false);
        assertFirst(player,green,5,false);
        world.now=19;
        result(player,yellow,Reason.FAILED,false);
        assert sent.isEmpty() && !yellow.getTag().hasUUID(RefundService.GUN_ID) : "Both hands share one non-extending window";
        world.now=20;
        result(player,yellow,Reason.PREPARATION_FAILED,false);
        assertFirst(player,yellow,40,true);

        world.now=40;
        int reads=player.cooldownReads;
        // The base also classifies repeats after a one-shot ping as COOLDOWN or BUSY.
        player.cooldowns.addCooldown(green.getItem(),10);
        result(player,green,Reason.BUSY,false);
        result(player,green,Reason.COOLDOWN,true);
        assert player.cooldownReads==reads && sent.isEmpty();
        result(player,green,Reason.COOLDOWN,false);
        assert player.cooldownReads==reads+1 && sent.isEmpty():"Ordinary refresh must remain silent";
        player.cooldowns.btc=true;
        result(player,green,Reason.COOLDOWN,false);
        assert player.cooldownReads==reads+2;
        assertRepeat(green);
        player.cooldowns.btc=false;
        player.cooldowns.removeCooldown(green.getItem());
        world.now=60;
        result(player,green,Reason.NO_TARGET,false);
        assert player.cooldownReads==reads+2:"NO_TARGET is authoritative, no cooldown lookup";
        assertRepeat(green);
        world.now=80;
        result(player,green,Reason.EXTERNAL_REQUIRES_YELLOW,false);
        assertRepeat(green);

        world.now=100;
        FailureFeedback.overheated(player,green);
        assertRepeat(green);
        world.now=120;
        result(player,green,Reason.DENIED,true);
        result(player,green,Reason.FAILED,true);
        result(player,green,Reason.CANCELLED,false);
        result(player,green,Reason.STALE,false);
        assert sent.isEmpty():"Old callbacks cannot replay a handled rejection, even after the 20-tick window";
        result(player,green,Reason.FAILED,false);
        assertRepeat(green);
        world.now=140;
        server.players.online=null;
        result(player,yellow,Reason.FAILED,false);
        assert sent.isEmpty();
        server.players.online=player;
        FailureFeedback.sound(player,yellow,"TARGET_UNLOADED_AT_FIRE");
        assertRepeat(yellow);

        world.now=160;
        var unsafePing=new PortalFire.Result(player,green,InteractionHand.MAIN_HAND,null,Reason.DENIED,false);
        unsafePing.suppressGenericFailure();
        deliver(unsafePing);
        assert unsafePing.genericFailureSuppressed():"The specific ping notice must still win";
        assertRepeat(green);

        world.now=180;
        PortalGunData.setFluid(yellow,0,PortalGunTier.EVIL_MORTY);
        boolean admission=FailureFeedback.universeFailure(player,yellow,"PREPARATION_FAILED");
        assert admission:"A universe admission veto has its own policy";
        assertRepeat(yellow);
        world.now=200;
        PortalGunData.setFluid(yellow,1,PortalGunTier.EVIL_MORTY);
        result(player,yellow,Reason.PREPARATION_FAILED,true);
        assert sent.isEmpty():"Handled universe refusal cannot replay after a refill";
    }

    private static void assertFirst(Player player,ItemStack gun,int slot,boolean yellow){
        assert sent.size()==2 : sent;
        var sync=(ClientboundContainerSetSlotPacket)sent.get(0);
        assert sync.getContainerId()==-2 && sync.getSlot()==slot;
        var failure=(AddonNetwork.PortalFailure)sent.get(1);
        assert failure.owner().equals(player.getUUID()) && failure.hand()==(slot==40?1:0) && failure.yellow()==yellow;
        assert sync.getItem().getTag().getUUID(RefundService.GUN_ID).equals(failure.gun());
        assert gun.getTag().getUUID(RefundService.GUN_ID).equals(failure.gun());
        sent.clear();
    }
    private static void assertRepeat(ItemStack gun){
        assert sent.size()==1 && sent.get(0) instanceof AddonNetwork.PortalFailure failure
            && gun.getTag().getUUID(RefundService.GUN_ID).equals(failure.gun()) : sent;
        sent.clear();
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
