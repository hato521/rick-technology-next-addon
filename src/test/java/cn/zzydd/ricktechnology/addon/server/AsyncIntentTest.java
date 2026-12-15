package cn.zzydd.ricktechnology.addon.server;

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
        var asyncField=SelectionService.class.getDeclaredField("ASYNC");asyncField.setAccessible(true);
        var async=(Map<ItemStack,SelectionService.Shot>)asyncField.get(null);
        ItemStack gun=new ItemStack(Items.STICK);player.inventory.items.set(0,gun);
        var dimension=new ResourceLocation("minecraft:overworld");
        var baseline=PlayerPortalTarget.target(player,dimension);
        PlayerPortalTarget.save(player,baseline,PlayerPortalTarget.distance(player));
        var live=new PortalGunData.Target(100,80,-100,dimension,false);
        var pendingClass=Class.forName(SelectionService.class.getName()+"$Pending");
        var pendingCtor=pendingClass.getDeclaredConstructors()[0];pendingCtor.setAccessible(true);
        Object pending=pendingCtor.newInstance(null,null,gun,baseline,PlayerPortalTarget.hasTarget(player),
            PlayerPortalTarget.distance(player),100L,142L,null);
        var token=book.begin(new SelectionBook.Key(player.getUUID(),0),142,pending);
        var shotCtor=SelectionService.Shot.class.getDeclaredConstructors()[0];shotCtor.setAccessible(true);
        var shot=(SelectionService.Shot)shotCtor.newInstance(service,token,pending,player,live);
        var owns=PortalPairService.class.getDeclaredMethod("ownsExactStack",ServerPlayer.class,ItemStack.class);
        owns.setAccessible(true);
        var prefire=SelectionService.class.getDeclaredMethod("sameGunAndPanel",ServerPlayer.class,SelectionBook.Token.class,pendingClass);
        prefire.setAccessible(true);
        async.put(gun,shot);
        try {
            assert (boolean)owns.invoke(null,player,gun);
            assert (boolean)prefire.invoke(service,player,token,pending);
            player.inventory.selected=1;
            assert !(boolean)prefire.invoke(service,player,token,pending):"Before firing, the selected hand must still match";
            assert (boolean)owns.invoke(null,player,gun):"Native async accepts a hotbar switch";
            assert SelectionService.asyncValidationTarget(gun,baseline).equals(live);
            player.inventory.items.set(0,ItemStack.EMPTY);player.inventory.offhand.set(0,gun);
            assert (boolean)owns.invoke(null,player,gun);
            assert SelectionService.asyncValidationTarget(gun,baseline).equals(live);
            player.inventory.offhand.set(0,gun.copy());
            assert !(boolean)owns.invoke(null,player,gun):"Copy/replacement must fail native identity ownership";
            player.inventory.offhand.set(0,gun);
            online.clear();assert SelectionService.asyncValidationTarget(gun,baseline)==null;
            online.put(player.getUUID(),player);
            
            PlayerPortalTarget.save(player,live,PlayerPortalTarget.distance(player));
            assert SelectionService.asyncValidationTarget(gun,baseline)==null:"Changed panel invalidates the shot";
            PlayerPortalTarget.save(player,baseline,PlayerPortalTarget.distance(player));
            assert SelectionService.asyncValidationTarget(gun,baseline).equals(live);
            book.override(token.key());
            assert SelectionService.asyncValidationTarget(gun,baseline)==null:"Identical-coordinate new intent still invalidates generation";
        } finally {async.remove(gun);ServerRuntime.stop(server);}
        System.out.println("PASS async intent: actual native identity ownership accepts hotbar/offhand moves and rejects copies; prefire still requires hand; continuation rejects panel changes, offline players and newer intents");
    }
    private static void set(Class<?> type,Object object,String name,Object value)throws Exception {
        var field=type.getDeclaredField(name);field.setAccessible(true);field.set(object,value);
    }
}
