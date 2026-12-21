package cn.zzydd.ricktechnology.addon.server;

import cn.zzydd.mcmod.rick_technology.api.PortalFire;
import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle.Requested;
import cn.zzydd.ricktechnology.addon.portal.NativePortalEvents;
import net.minecraft.world.InteractionHand;
import cn.zzydd.mcmod.rick_technology.item.gun.*;
import cn.zzydd.ricktechnology.addon.core.SelectionBook;
import cn.zzydd.ricktechnology.addon.portal.PingPlacement;
import cn.zzydd.ricktechnology.addon.upgrade.*;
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
import java.util.*;

/** Real resource policy and request-local failure handling. Only player/network delivery is captured;
 * no running server, Forge dispatch or visual client rendering is claimed by this fixture.
 */
public final class PingFeedbackTest {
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
                           SelectionBook<?> book) {}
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
        for(String scenario:List.of("addon","native","superseded","offline","foreign","resource_lost"))
            outcome(gun,scenario);
        gun.getOrCreateTagElement(ModuleStore.KEY).putInt("overloadFluid",cost);
        outcome(gun,"module_removed");
        System.out.println("PASS ping compensated feedback: tier="+tier+" cost="+cost
            +" exact/insufficient/overload-only resources, native/explicit-addon reasons,"
            +" stale/offline/foreign/resource-loss/module-removal and one notification per request");
    }

    private static void outcome(ItemStack gun,String scenario)throws Exception {
        Fixture f=fixture(gun);
        var shot=f.shot();
        if(!scenario.equals("native")) {
            SelectionService.pingCreationBlocked(shot,"unsafe_block");
            SelectionService.pingCreationBlocked(shot,"failed"); // First precise cause survives.
        }
        if(scenario.equals("superseded"))f.book().override(shot.token.key());
        if(scenario.equals("offline"))f.online().clear();
        if(scenario.equals("resource_lost"))gun.getOrCreateTagElement(ModuleStore.KEY).putInt("overloadFluid",0);
        if(scenario.equals("module_removed"))gun.getOrCreateTagElement(ModuleStore.KEY).remove("Items");
        Object source=scenario.equals("foreign")?new Object():shot;
        var intent=new PortalFire.Intent(f.player(),gun,null);
        intent.offer(PortalFire.Kind.EXPLICIT,shot.pending.sequence(),shot.liveTarget,source);
        var route=new PortalFire.Route(intent,InteractionHand.MAIN_HAND);
        var request=new Requested(f.player(),gun,(PortalGunItem)gun.getItem(),intent.target(),route.hand,false,null,route,true);
        for (var reason:List.of(PortalFire.Reason.CANCELLED,PortalFire.Reason.STALE,PortalFire.Reason.NO_POWER,
                PortalFire.Reason.NO_FLUID,PortalFire.Reason.INTERFERENCE,PortalFire.Reason.PREPARATION_FAILED)) {
            var ignored=new PortalFire.Result(f.player(),gun,route.hand,request,reason,false);
            NativePortalEvents.result(ignored);
            assert !ignored.genericFailureSuppressed() && f.player().messages.isEmpty():reason;
        }
        var denied=new PortalFire.Result(f.player(),gun,route.hand,request,PortalFire.Reason.DENIED,false);
        NativePortalEvents.result(denied);
        boolean suppress=denied.genericFailureSuppressed();
        boolean addon=scenario.equals("addon");
        assert suppress==(addon||scenario.equals("superseded")||scenario.equals("offline")):scenario;
        assert f.player().messages.size()==(addon?1:0):scenario;
        if(addon) {
            Component message=f.player().messages.get(0);
            assert message.getContents() instanceof TranslatableContents text && text.getKey().equals(ADDON_UNSAFE):message;
            assert Objects.equals(message.getStyle().getColor(),net.minecraft.network.chat.TextColor.fromLegacyFormat(ChatFormatting.RED));
            var repeated=new PortalFire.Result(f.player(),gun,route.hand,request,PortalFire.Reason.FAILED,false);
            NativePortalEvents.result(repeated);
            assert repeated.genericFailureSuppressed() && f.player().messages.size()==1:"Feedback must be emitted once";
        }
    }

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
        var mark=new PingService.Mark(dimension,null,new PingPlacement.Seed(Vec3.ZERO,Vec3.ZERO,Direction.UP),136,PortalFire.nextSequence());
        var value=new SelectionService.Pending(null,null,gun,target,true,1,100L,136L,mark.sequence(),mark);
        var token=new SelectionBook.Token(new SelectionBook.Key(player.getUUID(),0),0,0);
        var shot=new SelectionService.Shot(service,token,value,player,target);
        return new Fixture(player,shot,online,book);
    }
    private static Object get(Class<?> type,Object object,String name)throws Exception {
        var field=type.getDeclaredField(name);field.setAccessible(true);return field.get(object);
    }
    private static void set(Class<?> type,Object object,String name,Object value)throws Exception {
        var field=type.getDeclaredField(name);field.setAccessible(true);field.set(object,value);
    }

}
