package cn.zzydd.ricktechnology.addon.server;

import cn.zzydd.mcmod.rick_technology.item.gun.*;
import cn.zzydd.mcmod.rick_technology.portal.PortalPairService.OpenResult;
import cn.zzydd.ricktechnology.addon.core.SelectionBook;
import cn.zzydd.ricktechnology.addon.portal.PingPlacement;
import cn.zzydd.ricktechnology.addon.upgrade.*;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/** Real resource policy, callback wrapper and notice hook. Only player/network delivery is captured;
 * no running server, Forge dispatch or visual client rendering is claimed by this fixture.
 */
public final class PingFeedbackTest {
    private static final String NATIVE_FAILURE="message.rick_technology.portal_failed";
    private static final String ADDON_UNSAFE="message.rick_technology_addon.ping_unsafe_block";
    public static final class PlayerFixture extends ServerPlayer {
        List<Component> messages;
        private PlayerFixture(){super(null,null,null);}
        @Override public UUID getUUID(){return new UUID(0,136);}
        @Override public void displayClientMessage(Component message,boolean actionbar) {
            assert actionbar;
            messages.add(message);
        }
    }
    private record Fixture(PlayerFixture player,SelectionService.Shot shot,Map<UUID,ServerPlayer> online,
                           ThreadLocal<SelectionService.Shot> active,SelectionBook<?> book) {}
    private PingFeedbackTest() {}

    public static void verify(ItemStack gun)throws Exception {
        PortalGunTier tier=((PortalGunItem)gun.getItem()).tier();
        int cost=UpgradePower.configuredFluidCost();
        PortalGunData.setEnergy(gun,0,tier);
        PortalGunData.setFluid(gun,cost,tier);
        var before=gun.getTag().copy();
        assert UpgradePower.canPayForShot(gun):"Exactly enough fuel must allow compensation";
        assert before.equals(gun.getTag()):"Affordability is read-only";
        // Ordinary/native FE, compensation, and insufficient resources share one effective policy.
        PortalGunData.setFluid(gun,cost-1,tier);
        assert !UpgradePower.canPayForShot(gun);
        PortalGunData.setEnergy(gun,tier.defaultOpenEnergyCost(),tier);
        PortalGunData.setFluid(gun,1,tier);assert UpgradePower.canPayForShot(gun);
        PortalGunData.setFluid(gun,0,tier);assert !UpgradePower.canPayForShot(gun);
        PortalGunData.setEnergy(gun,0,tier);
        // Overload-only compensation must also produce the precise addon refusal.
        gun.getOrCreateTagElement(ModuleStore.KEY).putInt("overloadFluid",cost);
        assert UpgradePower.canPayForShot(gun);
        for(boolean async:new boolean[]{false,true}) {
            outcome(gun,async,"addon");
            outcome(gun,async,"native");
            outcome(gun,async,"superseded");
            outcome(gun,async,"offline");
            outcome(gun,async,"callback_throws");
        }
        outcome(gun,true,"resource_lost");
        gun.getOrCreateTagElement(ModuleStore.KEY).putInt("overloadFluid",cost);
        outcome(gun,true,"module_removed");
        System.out.println("PASS ping compensated feedback: tier="+tier+" cost="+cost
            +" exact/insufficient/overload-only resources, native/explicit-addon sync+async reasons,"
            +" stale/offline/resource-loss/module-removal suppression, callback exceptions and scope cleanup");
    }

    private static void outcome(ItemStack gun,boolean delayed,String scenario)throws Exception {
        Fixture f=fixture(gun);
        var nativeCallback=new AtomicReference<Consumer<Boolean>>();
        RuntimeException expected=new RuntimeException("original callback failure");
        int[] callbackCalls={0};
        f.active().set(f.shot());
        try {
            SelectionService.open(gun,ok->{
                callbackCalls[0]++;
                assert !ok&&!f.shot().failureNotified;
                sendThroughHook(f.player(),NATIVE_FAILURE);
                if(scenario.equals("callback_throws"))throw expected;
            },cb->{
                nativeCallback.set(cb);
                if(!scenario.equals("native"))SelectionService.pingCreationBlocked(gun,"unsafe_block");
                return delayed?OpenResult.PREPARING:OpenResult.FAILED;
            });
            if(scenario.equals("superseded"))f.book().override(f.shot().token.key());
            if(scenario.equals("offline"))f.online().clear();
            if(scenario.equals("resource_lost"))gun.getOrCreateTagElement(ModuleStore.KEY).putInt("overloadFluid",0);
            if(scenario.equals("module_removed"))gun.getOrCreateTagElement(ModuleStore.KEY).remove("Items");
            if(delayed)f.active().remove();
            // Native resource and interference notices are never intercepted, even with a veto pending.
            for(String key:List.of("energy_low","fluid_empty","interference_blocked"))
                assert !SelectionService.suppressNativeFailure(f.player(),Component.translatable("message.rick_technology."+key),true);
            assert !SelectionService.suppressNativeFailure(f.player(),Component.translatable(NATIVE_FAILURE),false);
            if(delayed) {
                try {nativeCallback.get().accept(false);assert !scenario.equals("callback_throws");}
                catch(RuntimeException error){assert scenario.equals("callback_throws")&&error==expected;}
                assert callbackCalls[0]==1;
            } else {
                sendThroughHook(f.player(),NATIVE_FAILURE);
                finish(f.shot());
            }
            boolean addon=scenario.equals("addon")||scenario.equals("callback_throws");
            assert f.player().messages.size()==1:f.player().messages;
            Component message=f.player().messages.get(0);
            assert message.getContents() instanceof TranslatableContents;
            assert ((TranslatableContents)message.getContents()).getKey().equals(addon?ADDON_UNSAFE:NATIVE_FAILURE):message;
            assert f.shot().failureNotified==addon;
            if(addon)assert Objects.equals(message.getStyle().getColor(),net.minecraft.network.chat.TextColor.fromLegacyFormat(ChatFormatting.RED));
            finish(f.shot());assert f.player().messages.size()==1:"Feedback must be emitted once";
            assert callbackScope().get()==null:"Callback scope must never leak, even on exceptions";
            assert asyncMap().isEmpty();
        } finally {f.active().remove();asyncMap().clear();}
    }

    private static void sendThroughHook(PlayerFixture player,String key) {
        try {
            Method hook=Class.forName("cn.zzydd.ricktechnology.addon.mixin.ModNetworkingMixin")
                .getDeclaredMethod("rtaddon$creationFailureMessage",ServerPlayer.class,Component.class,boolean.class,Operation.class);
            hook.setAccessible(true);
            Operation<Void> original=args->{((ServerPlayer)args[0]).displayClientMessage((Component)args[1],(Boolean)args[2]);return null;};
            hook.invoke(null,player,Component.translatable(key),true,original);
        } catch(ReflectiveOperationException error){throw new AssertionError(error);}
    }
    private static void finish(SelectionService.Shot shot)throws Exception {
        Method method=SelectionService.class.getDeclaredMethod("finishShot",SelectionService.Shot.class);
        method.setAccessible(true);method.invoke(null,shot);
    }
    @SuppressWarnings("unchecked")
    private static Fixture fixture(ItemStack gun)throws Exception {
        var uf=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");uf.setAccessible(true);
        var unsafe=(sun.misc.Unsafe)uf.get(null);
        var player=(PlayerFixture)unsafe.allocateInstance(PlayerFixture.class);player.messages=new ArrayList<>();
        var server=(DedicatedServer)unsafe.allocateInstance(DedicatedServer.class);
        var players=(DedicatedPlayerList)unsafe.allocateInstance(DedicatedPlayerList.class);
        Map<UUID,ServerPlayer> online=new HashMap<>();online.put(player.getUUID(),player);
        set(PlayerList.class,players,"playersByUUID",online);
        set(MinecraftServer.class,server,"playerList",players);
        set(ServerPlayer.class,player,"server",server);
        var service=new SelectionService(null);
        var book=(SelectionBook<?>)get(SelectionService.class,service,"book");
        var dimension=new ResourceLocation("minecraft:overworld");
        var target=new PortalGunData.Target(0,64,0,dimension,false);
        var mark=new PingService.Mark(dimension,null,new PingPlacement.Seed(Vec3.ZERO,Vec3.ZERO,Direction.UP),136);
        var pending=Class.forName(SelectionService.class.getName()+"$Pending").getDeclaredConstructors()[0];
        pending.setAccessible(true);
        Object value=pending.newInstance(null,null,gun,target,true,1,100L,136L,mark);
        var ctor=SelectionService.Shot.class.getDeclaredConstructors()[0];ctor.setAccessible(true);
        var token=new SelectionBook.Token(new SelectionBook.Key(player.getUUID(),0),0,0);
        var shot=(SelectionService.Shot)ctor.newInstance(service,token,value,player,target);
        return new Fixture(player,shot,online,(ThreadLocal<SelectionService.Shot>)get(SelectionService.class,null,"ACTIVE"),book);
    }
    private static Object get(Class<?> type,Object object,String name)throws Exception {
        var field=type.getDeclaredField(name);field.setAccessible(true);return field.get(object);
    }
    private static void set(Class<?> type,Object object,String name,Object value)throws Exception {
        var field=type.getDeclaredField(name);field.setAccessible(true);field.set(object,value);
    }
    private static ThreadLocal<?> callbackScope()throws Exception {return (ThreadLocal<?>)get(SelectionService.class,null,"CALLBACK");}
    private static Map<?,?> asyncMap()throws Exception {return (Map<?,?>)get(SelectionService.class,null,"ASYNC");}
}
