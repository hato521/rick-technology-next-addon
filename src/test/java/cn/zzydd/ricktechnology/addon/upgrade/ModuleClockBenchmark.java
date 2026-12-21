package cn.zzydd.ricktechnology.addon.upgrade;

import cn.zzydd.mcmod.rick_technology.item.gun.*;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.config.*;
import net.minecraft.SharedConstants;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.*;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import java.lang.management.*;
import java.lang.reflect.*;
import java.util.*;

/** Optional microbenchmark, run against each release's real transformed inventory overlay.
 * Measures the calling thread only. Fixture player/server provide identity and tick count;
 * there is no world, rendering, networking, FML startup or claim about modpack CPU usage.
 */
public final class ModuleClockBenchmark {
    private static sun.misc.Unsafe unsafe;
    private static long tickOffset;
    private static Field current;
    private static Constructor<ModuleOptions> dynamic;
    private static PortalGunItem gunItem;
    private static Item module;
    private static volatile long sink;
    private static final ThreadMXBean CPU=ManagementFactory.getThreadMXBean();

    public static final class PlayerFixture extends ServerPlayer {
        Inventory inventory;
        MidpointRandom rng;
        UUID identity;
        private PlayerFixture(){super(null,null,null);}
        @Override public Inventory getInventory(){return inventory;}
        @Override public RandomSource getRandom(){return rng;}
        @Override public Level level(){return null;}
        @Override public UUID getUUID(){return identity;}
    }
    private static final class MidpointRandom extends net.minecraft.world.level.levelgen.LegacyRandomSource {
        long calls;
        MidpointRandom(){super(1);}
        @Override public int nextInt(int bound){calls++;return bound/2;}
    }
    private record Case(String name,int guns,boolean changingPeriod,int changeKind){}
    private static final class Fixture {
        final Object server;
        final PlayerFixture[] players;
        final ItemStack[] guns;
        int tick;
        Fixture(Case scenario)throws Exception {
            ModuleClock.clear();publish(scenario.changingPeriod);
            server=unsafe.allocateInstance(DedicatedServer.class);
            players=new PlayerFixture[(scenario.guns+36)/37];guns=new ItemStack[scenario.guns];
            var serverField=ServerPlayer.class.getDeclaredField("server");serverField.setAccessible(true);
            for(int p=0;p<players.length;p++){
                var player=(PlayerFixture)unsafe.allocateInstance(PlayerFixture.class);
                player.inventory=new Inventory(player);player.rng=new MidpointRandom();player.identity=new UUID(0,p+1);
                serverField.set(player,server);players[p]=player;
            }
            for(int g=0;g<guns.length;g++){
                ItemStack gun=new ItemStack(gunItem);guns[g]=gun;
                PortalGunData.setFluid(gun,scenario.changeKind==0?150:75,PortalGunTier.EVIL_MORTY);
                var contents=NonNullList.withSize(ModuleStore.SLOT_COUNT,ItemStack.EMPTY);
                contents.set(0,new ItemStack(module));ModuleStore.writeContents(gun,contents);
                players[g/37].inventory.setItem(g%37==36?40:g%37,gun);
            }
            run(1,scenario.changeKind); // Exclude first registration and migration from timing.
            for(var player:players)assert player.rng.calls>0:"real transformed callback must schedule a job";
        }
        void run(int ticks,int changeKind){
            for(int n=0;n<ticks;n++){
                unsafe.putInt(server,tickOffset,++tick);
                if(changeKind!=0&&tick%200==0){
                    int fluid=(tick/200&1)==0?75:changeKind==1?76:150;
                    for(var gun:guns)PortalGunData.setFluid(gun,fluid,PortalGunTier.EVIL_MORTY);
                }
                for(var player:players)player.inventory.tick();
                ModuleClock.serverTick((MinecraftServer)server);
            }
        }
        long observed(){
            long result=0;for(var player:players)result+=player.rng.calls;
            for(var gun:guns)result+=PortalGunData.fluid(gun);
            return result;
        }
    }
    public static void main(String[] args)throws Exception {
        if(!CPU.isCurrentThreadCpuTimeSupported())throw new IllegalStateException("Current thread CPU time unavailable");
        CPU.setThreadCpuTimeEnabled(true);
        SharedConstants.tryDetectVersion();Bootstrap.bootStrap();cn.zzydd.mcmod.rick_technology.Diagnostics.setDebug(false);
        var config=com.electronwill.nightconfig.core.CommentedConfig.inMemory();
        cn.zzydd.mcmod.rick_technology.config.ServerConfig.SPEC.correct(config);
        cn.zzydd.mcmod.rick_technology.config.ServerConfig.SPEC.setConfig(config);
        assert PortalGunTier.EVIL_MORTY.defaultFuelCapacity()==150:"same reservoir capacity required";
        var access=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");access.setAccessible(true);unsafe=(sun.misc.Unsafe)access.get(null);
        tickOffset=unsafe.objectFieldOffset(MinecraftServer.class.getDeclaredField("tickCount"));
        current=AddonConfig.class.getDeclaredField("current");current.setAccessible(true);
        try{dynamic=ModuleOptions.class.getConstructor(double.class,double.class,int.class,int.class,double.class,boolean.class);}
        catch(NoSuchMethodException legacy){dynamic=null;}
        assert Arrays.stream(ItemStack.class.getDeclaredMethods()).anyMatch(m->m.getName().contains("rtaddon$moduleTick"));
        assert ItemStack.class.getMethod("onInventoryTick",Level.class,net.minecraft.world.entity.player.Player.class,int.class,int.class)
            .getDeclaringClass().getName().equals("net.minecraftforge.common.extensions.IForgeItemStack");
        var registry=(MappedRegistry<Item>)BuiltInRegistries.ITEM;
        var frozen=MappedRegistry.class.getDeclaredField("frozen");frozen.setAccessible(true);
        var holders=MappedRegistry.class.getDeclaredField("unregisteredIntrusiveHolders");holders.setAccessible(true);
        frozen.setBoolean(registry,false);holders.set(registry,new IdentityHashMap<>());
        try{
            gunItem=Registry.register(registry,new ResourceLocation("rtaddon_benchmark:gun"),new PortalGunItem(PortalGunTier.EVIL_MORTY,new Item.Properties()));
            module=Registry.register(registry,new ResourceLocation(UpgradeKind.YELLOW_REAGENT.id()),new UpgradeItem(UpgradeKind.YELLOW_REAGENT));
        }finally{registry.freeze();}
        int scale=args.length>1?Integer.parseInt(args[1]):1;
        var scenarios=new ArrayList<Case>();
        for(int count:new int[]{1,37,370}){
            scenarios.add(new Case("fixed-stable",count,false,0));
            scenarios.add(new Case("dynamic-stable",count,true,0));
        }
        scenarios.add(new Case("fixed-low-frequency-change",37,false,2));
        scenarios.add(new Case("dynamic-same-bucket",37,true,1));
        scenarios.add(new Case("dynamic-cross-bucket",37,true,2));
        System.out.println("BENCH_ENV,"+args[0]+",java="+System.getProperty("java.version")+",dynamic="+(dynamic!=null)+",capacity=150,amount=0,changeEveryTicks=200");
        // Fixed workloads in both releases, warmed separately for every scenario.
        for(Case scenario:scenarios){
            int ticks=(scenario.guns==1?1000000:scenario.guns==37?100000:10000)*scale;
            var fixture=new Fixture(scenario);
            fixture.run(ticks/2,scenario.changeKind);
            long start=CPU.getCurrentThreadCpuTime();fixture.run(ticks,scenario.changeKind);long elapsed=CPU.getCurrentThreadCpuTime()-start;
            sink=fixture.observed();
            System.out.printf(Locale.ROOT,"BENCH,%s,%s,%d,%d,%d,%.3f,%.3f,%d%n",args[0],scenario.name,scenario.guns,ticks,elapsed,
                (double)elapsed/ticks,(double)elapsed/ticks/scenario.guns,sink);
            ModuleClock.clear();
        }
    }
    private static void publish(boolean changing)throws Exception {
        ModuleOptions options=changing&&dynamic!=null?dynamic.newInstance(1.0,10.0,0,0,1.0,false):new ModuleOptions(10,0,0,1,false);
        var defaults=AddonConfigFile.DEFAULTS;
        current.set(null,new AddonConfigFile.Settings(false,256,15,20,Set.of(),defaults.emergencyChunkLoading(),3,Set.of(),5,15,options));
    }
}
