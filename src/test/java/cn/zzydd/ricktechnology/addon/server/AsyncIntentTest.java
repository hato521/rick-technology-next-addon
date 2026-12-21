package cn.zzydd.ricktechnology.addon.server;

import cn.zzydd.mcmod.rick_technology.api.PortalFire;
import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle.Requested;
import cn.zzydd.mcmod.rick_technology.waypoint.PlayerPortalTarget;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.config.ServerConfig;
import cn.zzydd.mcmod.rick_technology.portal.PortalPairService;
import cn.zzydd.ricktechnology.addon.core.SelectionBook;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import java.util.*;

/** Calls native 1.20.1 identity ownership and addon continuation policy. The fixture only supplies
 * inventory/online state; no claim of a live chunk-preparation or networking integration test.
 */
public final class AsyncIntentTest {
    public static final class Player extends ServerPlayer {
        Inventory inventory;
        private Player(){super(null,null,null);}
        @Override public Inventory getInventory(){return inventory;}
        @Override public UUID getUUID(){return new UUID(0,142);}
        @Override public ItemStack getItemInHand(InteractionHand hand){
            return hand==InteractionHand.MAIN_HAND?inventory.getSelected():inventory.offhand.get(0);
        }
    }
    @SuppressWarnings("unchecked")
    public static void verify()throws Exception {
        var config=com.electronwill.nightconfig.core.CommentedConfig.inMemory();
        ServerConfig.SPEC.correct(config);ServerConfig.SPEC.setConfig(config);
        var field=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");field.setAccessible(true);
        var unsafe=(sun.misc.Unsafe)field.get(null);
        var player=(Player)unsafe.allocateInstance(Player.class);player.inventory=new Inventory(player);
        var server=(DedicatedServer)unsafe.allocateInstance(DedicatedServer.class);
        var players=(DedicatedPlayerList)unsafe.allocateInstance(DedicatedPlayerList.class);
        Map<UUID,ServerPlayer> online=new HashMap<>();online.put(player.getUUID(),player);
        set(PlayerList.class,players,"playersByUUID",online);
        set(MinecraftServer.class,server,"playerList",players);
        set(ServerPlayer.class,player,"server",server);
        var runtime=ServerRuntime.get(server);var service=runtime.selections;
        var bookField=SelectionService.class.getDeclaredField("book");bookField.setAccessible(true);
        var book=(SelectionBook<Object>)bookField.get(service);
        ItemStack gun=new ItemStack(Items.STICK);player.inventory.items.set(0,gun);
        var dimension=new ResourceLocation("minecraft:overworld");
        var baseline=PlayerPortalTarget.target(player,dimension);
        PlayerPortalTarget.save(player,baseline,PlayerPortalTarget.distance(player));
        var live=new PortalGunData.Target(100,80,-100,dimension,false);
        long sequence=service.beginChoice(player,"entity_selection");
        var pending=new SelectionService.Pending(UUID.randomUUID(),UUID.randomUUID(),gun,baseline,
            PlayerPortalTarget.hasTarget(player),PlayerPortalTarget.distance(player),100L,142L,sequence,null);
        var token=book.begin(new SelectionBook.Key(player.getUUID(),0),142,pending);
        var shot=new SelectionService.Shot(service,token,pending,player,live);
        shot.boundEntity=pending.entityId();
        var intent=new PortalFire.Intent(player,gun,baseline);
        intent.offer(PortalFire.Kind.EXPLICIT,sequence,live,shot);
        var route=new PortalFire.Route(intent,InteractionHand.MAIN_HAND);
        assert route.source==shot && !route.panel : "Selection must be newer than the native cancellation";
        var request=new Requested(player,gun,null,live,route.hand,false,null,route,true);
        var replaced=new Requested(player,gun,null,live,route.hand,false,null,route,false);
        assert SelectionService.selected(request,live)==shot;
        assert SelectionService.selected(request,baseline)==null;
        assert SelectionService.selected(replaced,live)==null && !replaced.panel;
        assert SelectionService.asyncValidationTarget(request,null)==null : "Do not revive a previous veto";
        assert SelectionService.asyncValidationTarget(replaced,baseline)==baseline : "No stack-based takeover";
        var owns=PortalPairService.class.getDeclaredMethod("ownsExactStack",ServerPlayer.class,ItemStack.class);
        owns.setAccessible(true);
        var prefire=SelectionService.class.getDeclaredMethod("sameGunAndPanel",ServerPlayer.class,SelectionBook.Token.class,SelectionService.Pending.class);
        prefire.setAccessible(true);
        try {
            assert (boolean)owns.invoke(null,player,gun);
            assert (boolean)prefire.invoke(service,player,token,pending);
            player.inventory.selected=1;
            assert !(boolean)prefire.invoke(service,player,token,pending):"Before firing, the selected hand must still match";
            assert (boolean)owns.invoke(null,player,gun):"Native async accepts a hotbar switch";
            assert SelectionService.asyncValidationTarget(request,baseline).equals(live);
            player.inventory.items.set(0,ItemStack.EMPTY);player.inventory.offhand.set(0,gun);
            assert (boolean)owns.invoke(null,player,gun);
            assert SelectionService.asyncValidationTarget(request,baseline).equals(live);
            player.inventory.offhand.set(0,gun.copy());
            assert !(boolean)owns.invoke(null,player,gun):"Copy/replacement must fail native identity ownership";
            player.inventory.offhand.set(0,gun);
            online.clear();assert SelectionService.asyncValidationTarget(request,baseline)==null;
            online.put(player.getUUID(),player);
            
            PlayerPortalTarget.save(player,live,PlayerPortalTarget.distance(player));
            assert SelectionService.asyncValidationTarget(request,baseline)==null:"Changed panel invalidates the shot";
            PlayerPortalTarget.save(player,baseline,PlayerPortalTarget.distance(player));
            assert SelectionService.asyncValidationTarget(request,baseline).equals(live);
            book.take(token.key()); // Already consumed; a same-address panel confirmation still supersedes this shot.
            PortalFire.supersede(player);
            service.panelCommitted(player,InteractionHand.OFF_HAND);
            assert !route.current();
            assert SelectionService.asyncValidationTarget(request,baseline)==null:"Identical-coordinate new intent still invalidates generation";
            assert SelectionService.suppressNativeFailure(request.source):"An obsolete list shot must remain silent";
            var retry=new PortalFire.Intent(player,gun,baseline);
            retry.offer(PortalFire.Kind.EXPLICIT,sequence,live,shot);
            assert retry.target()==baseline && new PortalFire.Route(retry,route.hand).panel : "Late resolution must not count as a new choice";
            assert PlayerPortalTarget.saved(player,gun).equals(baseline);
        } finally {ServerRuntime.stop(server);}
        System.out.println("PASS async intent: actual native identity ownership accepts hotbar/offhand moves and rejects copies; prefire still requires hand; continuation rejects panel changes, offline players and newer intents");
    }
    private static void set(Class<?> type,Object object,String name,Object value)throws Exception {
        var field=type.getDeclaredField(name);field.setAccessible(true);field.set(object,value);
    }
}
