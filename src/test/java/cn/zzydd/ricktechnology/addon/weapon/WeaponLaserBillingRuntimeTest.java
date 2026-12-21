package cn.zzydd.ricktechnology.addon.weapon;

import cn.zzydd.mcmod.rick_technology.item.gun.*;
import cn.zzydd.ricktechnology.addon.config.*;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import cn.zzydd.mcmod.rick_technology.api.PortalFluidBilling;
import cn.zzydd.ricktechnology.addon.upgrade.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;

/** Executes production WeaponService control flow, WeaponPressure and transformed PortalFluidBilling.
 * A child loader redirects ONLY aim/trace, target hurt/boss answers and network/sound sinks.
 * It never replaces billing, stage advancement, lifecycle gates or the immutable config read.
 * World collision, Forge hurt protection, packets and complete FML are tested separately.
 */
public final class WeaponLaserBillingRuntimeTest {
    private static final String SERVICE=WeaponService.class.getName();
    private static final String SELF=WeaponLaserBillingRuntimeTest.class.getName().replace('.','/');
    private static sun.misc.Unsafe unsafe;
    private static Method input,tick,stop,logout;
    private static Field current,active;
    private static Fixture running;
    private static long ids=900;

    public static final class World extends ServerLevel {
        long time;
        private World(){super(null,null,null,null,null,null,null,false,0,null,false,null);}
        @Override public long getGameTime(){return time;}
    }
    public static final class Player extends ServerPlayer {
        ItemStack held;ItemCooldowns cooldowns;Inventory inventory;UUID identity;int notices;
        private Player(){super(null,null,null);}
        @Override public boolean isAlive(){return true;}
        @Override public boolean isSpectator(){return false;}
        @Override public UUID getUUID(){return identity;}
        @Override public ItemStack getItemInHand(InteractionHand hand){return hand==InteractionHand.MAIN_HAND?held:ItemStack.EMPTY;}
        @Override public ItemCooldowns getCooldowns(){return cooldowns;}
        @Override public Inventory getInventory(){return inventory;}
        @Override public void displayClientMessage(Component message,boolean actionbar){notices++;}
    }
    private static final class Fixture implements AutoCloseable {
        final Player player;final World world;final MinecraftServer server;final ItemStack gun;
        final LivingEntity first,second,third,fourth;
        boolean[] outcomes={true};boolean bossTarget;int hitIndex,traces,visual=-1,visualHits,failedSounds;double tracedBalance;
        final List<Double> damage=new ArrayList<>(),attenuation=new ArrayList<>();
        final List<Boolean> ignoreArmor=new ArrayList<>();
        Runnable afterTrace;
        Fixture(ItemStack template,int fluid)throws Exception {
            player=(Player)unsafe.allocateInstance(Player.class);player.identity=new UUID(0,++ids);
            player.cooldowns=new ItemCooldowns();world=(World)unsafe.allocateInstance(World.class);world.time=100;
            server=(DedicatedServer)unsafe.allocateInstance(DedicatedServer.class);
            set(MinecraftServer.class,server,"levels",Map.of(Level.OVERWORLD,world));
            set(ServerPlayer.class,player,"server",server);
            gun=template.copy();ModuleStore.setWeaponMode(gun,1);player.held=gun;
            player.inventory=new Inventory(player);player.inventory.setItem(0,gun);
            PortalGunData.setFluid(gun,fluid,((PortalGunItem)gun.getItem()).tier());
            first=(LivingEntity)unsafe.allocateInstance(Cow.class);second=(LivingEntity)unsafe.allocateInstance(Cow.class);
            third=(LivingEntity)unsafe.allocateInstance(Cow.class);fourth=(LivingEntity)unsafe.allocateInstance(Cow.class);
            running=this;
        }
        void start()throws Exception {resetTick();input.invoke(null,player,true,0);}
        void next()throws Exception {world.time++;resetTick();tick.invoke(null,server);}
        void resetTick(){hitIndex=0;damage.clear();attenuation.clear();ignoreArmor.clear();running=this;}
        int stage()throws Exception {
            Object session=((Map<?,?>)active.get(null)).get(player.getUUID());
            if(session==null)return -1;
            Field pressure=session.getClass().getDeclaredField("pressure");pressure.setAccessible(true);
            return ((WeaponPressure)pressure.get(session)).stage();
        }
        @Override public void close()throws Exception {logout.invoke(null,player);running=null;}
    }

    public static void verify(ItemStack template)throws Exception {
        Field uf=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");uf.setAccessible(true);unsafe=(sun.misc.Unsafe)uf.get(null);
        current=AddonConfig.class.getDeclaredField("current");current.setAccessible(true);Object previous=current.get(null);
        Class<?> service=new ServiceLoader().loadClass(SERVICE);
        input=service.getMethod("input",ServerPlayer.class,boolean.class,int.class);
        tick=service.getMethod("tick",MinecraftServer.class);stop=service.getMethod("stop",ServerPlayer.class);
        logout=service.getMethod("logout",ServerPlayer.class);
        active=service.getDeclaredField("ACTIVE");active.setAccessible(true);
        try {
            defaultTiming(template);linkedDamage(template);piercingAndDecay(template);releasedDecay(template);releasedRemainder(template);
            releasedInvalidation(template);highStageAndReload(template);insufficient(template);
        } finally {current.set(null,previous);running=null;}
        System.out.println("PASS production weapon laser billing flow: real advance/laser/PortalFluidBilling/pressure; old-stage twentieth-hit payment, next-tick fee, same-tick dedupe, three-target 100/50/25% attenuation, fourth-target cutoff, one charge/progress, released idle/resumed-miss twenty-tick decay, retained fractional layers, beam stage sync, no idle charge or fuel lease, hard invalidation reset, 100 stages with visual cap, policy reload before payment, one snapshot per tick, 500 ticks without live NBT writes, atomic insufficient shared-account rejection; aim/trace/hurt answers and network/sound are fixture boundaries, not FML/modpack gameplay");
    }
    private static void releasedDecay(ItemStack template)throws Exception {
        policy("");
        try(Fixture f=new Fixture(template,50)) {
            f.start();for(int hit=1;hit<40;hit++)f.next();assert f.stage()==2;
            double released=balance(f.gun);int traces=f.traces;
            input.invoke(null,f.player,false,0);
            assert f.stage()==2&&f.visual==-1&&PortalFluidBilling.account(f.gun)==null:"Release clears beam/billing while keeping earned pressure";
            for(int idle=0;idle<19;idle++)f.next();
            assert f.stage()==2&&f.traces==traces;near(balance(f.gun),released);
            f.outcomes=new boolean[0];f.world.time++;f.start();
            assert f.stage()==1&&f.visual==1:"Nineteen idle ticks plus a resumed miss complete the same decay second";
            near(released-balance(f.gun),.064064);
            double paid=balance(f.gun);traces=f.traces;
            for(int packet=0;packet<20;packet++){
                input.invoke(null,f.player,false,0);input.invoke(null,f.player,true,0);
            }
            assert f.stage()==1&&f.traces==traces;near(balance(f.gun),paid);
            for(int miss=0;miss<19;miss++)f.next();assert f.stage()==1&&f.visual==1;
            f.next();assert f.stage()==0&&f.visual==0:"Repeated release/start cannot reset the no-hit clock";
            near(paid-balance(f.gun),20*.061952);
        }
    }
    private static void releasedRemainder(ItemStack template)throws Exception {
        policy("");
        try(Fixture f=new Fixture(template,50)) {
            f.start();for(int hit=1;hit<30;hit++)f.next();
            input.invoke(null,f.player,false,0);double released=balance(f.gun);
            for(int idle=0;idle<20;idle++)f.next();assert f.stage()==0;
            for(int idle=0;idle<19;idle++)f.next();assert f.stage()==0:"Ten-hit remainder survives until the second empty second";
            f.next();assert f.stage()==-1:"Pressure session expires after the final fractional layer decays";
            near(balance(f.gun),released);assert PortalFluidBilling.account(f.gun)==null;
            f.world.time++;f.start();for(int hit=1;hit<19;hit++)f.next();assert f.stage()==0;
            f.next();assert f.stage()==1:"Expired partial hits cannot fund the next session";
        }
        try(Fixture f=new Fixture(template,50)) {
            f.start();for(int hit=1;hit<30;hit++)f.next();input.invoke(null,f.player,false,0);
            for(int idle=0;idle<20;idle++)f.next();assert f.stage()==0;
            f.world.time++;f.start();near(f.damage.get(0),.018);assert f.stage()==0&&f.visual==0;
            for(int hit=1;hit<9;hit++)f.next();assert f.stage()==0;
            f.next();assert f.stage()==1&&f.visual==1:"Retained ten hits need ten new effective ticks, with visuals matching completed layers";
        }
    }
    private static void releasedInvalidation(ItemStack template)throws Exception {
        policy("laserHitsPerStage = 1\n");
        try(Fixture f=new Fixture(template,50)) {
            f.start();assert f.stage()==1;
            var phase=PortalFluidBilling.begin(f.gun);input.invoke(null,f.player,false,0);
            assert PortalFluidBilling.account(f.gun)==phase;
            stop.invoke(null,f.player);assert f.stage()==-1&&PortalFluidBilling.account(f.gun)==phase:
                "Hard stop clears released pressure without finishing another feature's fuel lease";
            PortalFluidBilling.finish(f.gun);
            f.world.time++;f.start();input.invoke(null,f.player,false,0);
            ModuleStore.setWeaponMode(f.gun,0);f.next();assert f.stage()==-1:"Mode switch invalidates cooling pressure";
            ModuleStore.setWeaponMode(f.gun,1);f.world.time++;f.start();input.invoke(null,f.player,false,0);
            ModuleStore.setLethalEnabled(f.gun,false);f.next();assert f.stage()==-1:"Disabled lethal module cannot retain pressure";
        }
    }
    private static void defaultTiming(ItemStack template)throws Exception {
        policy("");
        try(Fixture f=new Fixture(template,50)) {
            double initial=balance(f.gun);f.start();
            for(int hit=1;hit<=20;hit++) {
                if(hit>1)f.next();
                near(balance(f.gun),initial-hit*.05984);near(f.tracedBalance,initial-hit*.05984);
                near(f.damage.get(0),.018);near(f.attenuation.get(0),1);
                assert f.stage()==(hit==20?1:0):"Only the twentieth accepted tick earns the first layer";
            }
            int traces=f.traces;double paid=balance(f.gun);
            input.invoke(null,f.player,true,0);tick.invoke(null,f.server);
            assert f.traces==traces;near(balance(f.gun),paid);
            f.next();near(paid-balance(f.gun),.061952);near(f.damage.get(0),.0189);near(f.attenuation.get(0),1);
            double beforeStop=balance(f.gun);stop.invoke(null,f.player);
            assert PortalFluidBilling.account(f.gun)==null;near(balance(f.gun),beforeStop);
            f.world.time++;f.start();assert f.stage()==0;near(beforeStop-balance(f.gun),.05984);
        }
    }
    private static void piercingAndDecay(ItemStack template)throws Exception {
        policy("");
        try(Fixture f=new Fixture(template,50)) {
            f.outcomes=new boolean[]{true,true,true,true};double initial=balance(f.gun);f.start();
            for(int hit=1;hit<=20;hit++) {
                if(hit>1)f.next();
                near(balance(f.gun),initial-hit*.05984);
                assert f.damage.size()==3&&f.visualHits==3:"All three targets are processed and the fourth is excluded";
                near(f.damage.get(0),.018);near(f.damage.get(1),.009);near(f.damage.get(2),.0045);
                near(f.attenuation.get(0),1);near(f.attenuation.get(1),.5);near(f.attenuation.get(2),.25);
                assert f.stage()==(hit==20?1:0):"Three candidates cannot multiply layer progress";
            }
            f.outcomes=new boolean[]{false,false,true};f.next();near(f.damage.get(1),.00945);near(f.damage.get(2),.004725);assert f.stage()==1;
            double beforeMiss=balance(f.gun);f.outcomes=new boolean[0];
            for(int missed=1;missed<=20;missed++) {
                f.next();near(beforeMiss-balance(f.gun),missed*.061952);
                assert f.stage()==(missed==20?0:1):"The decay tick still pays the pre-decay stage";
            }
            double afterDecay=balance(f.gun);f.next();near(afterDecay-balance(f.gun),.05984);
            f.outcomes=new boolean[]{false,false,false};
            for(int rejected=0;rejected<40;rejected++)f.next();
            assert f.stage()==0:"Rejected hurt answers never count as effective hits";
        }
    }
    private static void linkedDamage(ItemStack template)throws Exception {
        policy("singleShotDamage = 0.4\nlaserDamage = 0.2\n");
        try(Fixture f=new Fixture(template,10)) {
            f.start();near(f.damage.get(0),.027);near(f.attenuation.get(0),1);
            assert !f.ignoreArmor.get(0):"Default armor policy reaches the actual laser call";
            policy("singleShotDamage = 0.4\nlaserDamage = 0.2\nweaponIgnoreArmor = true\n");
            f.next();near(f.damage.get(0),.027);near(f.attenuation.get(0),1);assert f.ignoreArmor.get(0);
            f.bossTarget=true;f.next();near(f.damage.get(0),.0054);near(f.attenuation.get(0),1);
        }
    }
    private static void highStageAndReload(ItemStack template)throws Exception {
        policy("singleShotFluidCost = 0.1\nlaserHitsPerStage = 1\nlaserMaxStage = 100\n");
        try(Fixture f=new Fixture(template,50)) {
            double initial=balance(f.gun);CompoundTag untouched=f.gun.getTag().copy();f.start();
            for(int hit=1;hit<=500;hit++) {
                if(hit>1)f.next();
                assert f.stage()==Math.min(hit,100)&&f.visual==Math.min(hit,6);
                assert f.gun.getTag().equals(untouched):"Sustained laser must not mutate live sync NBT";
                if(hit%17==0) {
                    ItemStack saved=ItemStack.of(f.player.inventory.save(new ListTag()).getCompound(0));near(balance(saved),balance(f.gun));
                    assert PortalFluidBilling.account(saved)==null&&f.gun.getTag().equals(untouched);
                }
            }
            near(initial-balance(f.gun),12.48544);
            policy("singleShotFluidCost = 0.1\nlaserHitsPerStage = 1\nlaserMaxStage = 3\n");
            double before=balance(f.gun);f.next();near(before-balance(f.gun),.0066176);near(f.damage.get(0),.0207);
            assert f.stage()==3&&f.visual==3:"Lower cap applies before this tick's fee and damage";
            policy("singleShotFluidCost = 0.1\nlaserHitsPerStage = 20\nlaserMaxStage = 0\n");
            before=balance(f.gun);for(int hit=0;hit<25;hit++)f.next();
            near(before-balance(f.gun),25*.005984);assert f.stage()==0;
            policy("singleShotFluidCost = 0.1\nlaserHitsPerStage = 20\nlaserMaxStage = 3\n");
            for(int hit=1;hit<=20;hit++){f.next();assert f.stage()==(hit==20?1:0):"Disabled layers cannot bank progress";}
            // Publication during tracing must not split a tick's already-captured policy.
            f.afterTrace=()->{
                try{policy("singleShotFluidCost = 0.2\nlaserDamage = 0.1\nlaserHitsPerStage = 20\nlaserMaxStage = 3\nweaponIgnoreArmor = true\n");}
                catch(Exception error){throw new RuntimeException(error);}
            };
            before=balance(f.gun);f.next();near(before-balance(f.gun),.0061952);near(f.damage.get(0),.0189);assert !f.ignoreArmor.get(0);
            before=balance(f.gun);f.next();near(before-balance(f.gun),.0123904);near(f.damage.get(0),.0099);assert f.ignoreArmor.get(0);
        }
    }
    private static void insufficient(ItemStack template)throws Exception {
        policy("");
        try(Fixture f=new Fixture(template,0)) {
            f.gun.getOrCreateTagElement(ModuleStore.KEY).putLong("fluidCreditUnits",500);
            f.gun.getOrCreateTagElement(ModuleStore.KEY).putDouble("fluidCreditSubunit",.25);
            ItemStack other=template.copy();PortalGunData.setFluid(other,7,((PortalGunItem)other.getItem()).tier());
            var otherAccount=PortalFluidBilling.begin(other);var phase=PortalFluidBilling.begin(f.gun);
            CompoundTag untouched=f.gun.getTag().copy();double before=balance(f.gun),otherBefore=balance(other);
            try {
                f.start();assert f.stage()==-1&&f.traces==0&&f.player.notices==1&&f.failedSounds==0;
                assert PortalFluidBilling.account(f.gun)==phase&&PortalFluidBilling.account(other)==otherAccount;
                near(balance(f.gun),before);near(balance(other),otherBefore);
                assert PortalFluidBilling.meter(f.gun).remainder()==500&&PortalFluidBilling.meter(f.gun).fractionalUnit()==.25;
                assert f.gun.getTag().equals(untouched):"Failed weapon charge cannot commit another feature's lease";
            } finally {PortalFluidBilling.finish(f.gun);PortalFluidBilling.finish(other);}
        }
    }
    private static double balance(ItemStack gun) {
        var meter=PortalFluidBilling.meter(gun);
        return ModuleOverload.available(gun)+(meter.remainder()+meter.fractionalUnit())/10000.0;
    }
    private static void policy(String text)throws Exception {
        Path path=Files.createTempFile("rtaddon-laser-billing-",".toml");
        try {Files.writeString(path,text);var result=AddonConfigFile.read(path);assert result.failure()==null;current.set(null,result.settings());}
        finally {Files.deleteIfExists(path);}
    }
    private static void set(Class<?> owner,Object target,String name,Object value)throws Exception {
        Field field=owner.getDeclaredField(name);field.setAccessible(true);field.set(target,value);
    }
    private static void near(double actual,double expected){assert Math.abs(actual-expected)<1e-9:actual+" != "+expected;}

    // Environment adapters called from the unchanged service call sites in the child loader.
    public static MuzzleAim.Shot aim(ServerPlayer player,InteractionHand hand,double range){return new MuzzleAim.Shot(Vec3.ZERO,new Vec3(1,0,0),new Vec3(30,0,0),false,false);}
    public static LaserPath.Result trace(ServerPlayer player,MuzzleAim.Shot aim,double range) {
        Fixture f=running;f.traces++;f.tracedBalance=balance(f.gun);
        List<LaserPath.Hit> hits=new ArrayList<>();
        if(f.outcomes.length>0)hits.add(new LaserPath.Hit(f.world,f.first,1));
        if(f.outcomes.length>1)hits.add(new LaserPath.Hit(f.world,f.second,2));
        if(f.outcomes.length>2)hits.add(new LaserPath.Hit(f.world,f.third,3));
        if(f.outcomes.length>3)hits.add(new LaserPath.Hit(f.world,f.fourth,4));
        if(f.afterTrace!=null){Runnable action=f.afterTrace;f.afterTrace=null;action.run();}
        return new LaserPath.Result(List.of(),hits,2);
    }
    // Stop at the damage boundary. Record the effective stage, attenuation and exact option
    // snapshot passed by the service. Real mitigation and execution run in WeaponDamageRuntimeTest.
    public static boolean laserHit(ServerPlayer player,ServerLevel level,LivingEntity target,boolean phase,int stage,double attenuation,WeaponOptions options) {
        Fixture f=running;
        f.ignoreArmor.add(options.weaponIgnoreArmor());
        f.attenuation.add(attenuation);
        double rate=f.bossTarget?options.bossLaserDamageForStage(stage):options.laserDamageForStage(stage);
        f.damage.add(rate/options.singleIntervalTicks()*.90*attenuation);
        return f.outcomes[f.hitIndex++];
    }
    public static void beam(ServerPlayer player,List<AddonNetwork.BeamSegment> segments,int stage,int hits){if(running!=null){running.visual=stage;running.visualHits=hits;}}
    public static void weaponFiring(ServerPlayer player,boolean firing){}
    public static void weaponFired(ServerPlayer player,Vec3 muzzle,int mode,int hand,boolean yellow){}
    public static void weaponSound(ServerPlayer player,ItemStack gun,String reason,double cost){running.failedSounds++;}

    private static final class ServiceLoader extends ClassLoader {
        ServiceLoader(){super(WeaponLaserBillingRuntimeTest.class.getClassLoader());}
        @Override protected Class<?> loadClass(String name,boolean resolve)throws ClassNotFoundException {
            if(!name.equals(SERVICE)&&!name.startsWith(SERVICE+"$"))return super.loadClass(name,resolve);
            synchronized(getClassLoadingLock(name)) {
                Class<?> type=findLoadedClass(name);
                if(type==null)try(var in=getParent().getResourceAsStream(name.replace('.','/')+".class")) {
                    if(in==null)throw new ClassNotFoundException(name);
                    byte[] bytes=in.readAllBytes();
                    if(name.equals(SERVICE))bytes=environmentOnly(bytes);
                    type=defineClass(name,bytes,0,bytes.length);
                }catch(java.io.IOException error){throw new ClassNotFoundException(name,error);}
                if(resolve)resolveClass(type);return type;
            }
        }
        private byte[] environmentOnly(byte[] original) {
            Map<String,Set<String>> sinks=Map.of(
                "cn/zzydd/ricktechnology/addon/weapon/MuzzleAim",Set.of("aim"),
                "cn/zzydd/ricktechnology/addon/weapon/LaserPath",Set.of("trace"),
                "cn/zzydd/ricktechnology/addon/weapon/WeaponDamage",Set.of("laserHit"),
                "cn/zzydd/ricktechnology/addon/network/AddonNetwork",Set.of("beam","weaponFiring","weaponFired"),
                "cn/zzydd/ricktechnology/addon/server/FailureFeedback",Set.of("weaponSound"));
            ClassNode node=new ClassNode();new ClassReader(original).accept(node,0);
            int replaced=0;
            for(MethodNode method:node.methods)for(AbstractInsnNode instruction:method.instructions)
                if(instruction instanceof MethodInsnNode call&&call.getOpcode()==Opcodes.INVOKESTATIC
                        &&sinks.getOrDefault(call.owner,Set.of()).contains(call.name)){call.owner=SELF;replaced++;}
            assert replaced==8:"Unexpected service environment surface: "+replaced;
            ClassWriter writer=new ClassWriter(0);node.accept(writer);return writer.toByteArray();
        }
    }
}
