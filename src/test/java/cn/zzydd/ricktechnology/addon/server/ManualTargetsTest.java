package cn.zzydd.ricktechnology.addon.server;

import cn.zzydd.mcmod.rick_technology.api.PortalFire;
import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle.Requested;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.ricktechnology.addon.core.Availability;
import cn.zzydd.ricktechnology.addon.core.SelectionBook;
import cn.zzydd.ricktechnology.addon.portal.PortalHooks;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedPlayerList;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import java.util.*;

/** Real runtime snapshot/permission methods and real SavedData round trip; supplied online-list fixture,
 * not a launched multiplayer server. An unbound online player must never become a target or permission.
 */
public final class ManualTargetsTest {
    public static final class Player extends ServerPlayer {
        UUID identity;
        private Player(){super(null,null,null);}
        @Override public UUID getUUID(){return identity;}
        @Override public boolean isAlive(){return true;}
    }
    public static void verify()throws Exception {
        var field=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");field.setAccessible(true);
        var unsafe=(sun.misc.Unsafe)field.get(null);
        var server=(DedicatedServer)unsafe.allocateInstance(DedicatedServer.class);
        var players=(DedicatedPlayerList)unsafe.allocateInstance(DedicatedPlayerList.class);
        var owner=(Player)unsafe.allocateInstance(Player.class);owner.identity=UUID.randomUUID();
        var stranger=(Player)unsafe.allocateInstance(Player.class);stranger.identity=UUID.randomUUID();
        set(PlayerList.class,players,"players",List.of(owner,stranger));
        set(PlayerList.class,players,"playersByUUID",Map.of(owner.getUUID(),owner,stranger.getUUID(),stranger));
        set(MinecraftServer.class,server,"playerList",players);
        set(MinecraftServer.class,server,"levels",Map.of());
        var runtime=ServerRuntime.get(server);var store=new BindingStore(()->256);
        set(ServerRuntime.class,runtime,"bindingStore",store);
        try {
            assert runtime.snapshotRows(owner.getUUID()).isEmpty():"online players must not be auto-listed";
            assert runtime.emergencyAllowed(owner).equals(Set.of(owner.getUUID())):"unbound online player cannot pass emergency whitelist";
            UUID bound=UUID.randomUUID();
            assert store.put(owner.getUUID(),new Binding(bound,bound,"Remember me",true,"minecraft:overworld",0,0,true,Availability.OFFLINE));
            store=BindingStore.load(store.save(new CompoundTag()),()->256);
            set(ServerRuntime.class,runtime,"bindingStore",store);
            var rows=runtime.snapshotRows(owner.getUUID());
            assert rows.size()==1&&rows.get(0).bound()&&rows.get(0).player();
            assert rows.get(0).id().equals(bound)&&rows.get(0).availability()==Availability.OFFLINE;
            assert runtime.emergencyAllowed(owner).equals(Set.of(owner.getUUID(),bound));
            verifyWinner(runtime,owner,bound);
            assert store.remove(owner.getUUID(),bound);
            assert runtime.snapshotRows(owner.getUUID()).isEmpty();
            assert runtime.emergencyAllowed(owner).equals(Set.of(owner.getUUID()));
        }finally{ServerRuntime.stop(server);}
        System.out.println("PASS manual targets: online players absent without binding; manual player survives SavedData reload/offline; emergency whitelist matches manual list; explicit unbind removes permission");
    }
    private static void verifyWinner(ServerRuntime runtime,Player owner,UUID bound) {
        ItemStack gun=new ItemStack(Items.STICK);
        var target=new PortalGunData.Target(8,80,8,net.minecraft.world.level.Level.OVERWORLD.location(),false);
        long seq=PortalFire.nextSequence();
        var pending=new SelectionService.Pending(bound,bound,gun,target,true,1,100L,1L,seq,null);
        var token=new SelectionBook.Token(new SelectionBook.Key(owner.getUUID(),0),0,0);
        var shot=new SelectionService.Shot(runtime.selections,token,pending,owner,target);
        shot.boundEntity=bound;
        var intent=new PortalFire.Intent(owner,gun,target);
        intent.offer(PortalFire.Kind.EXPLICIT,seq,target,shot);
        var hand=InteractionHand.MAIN_HAND;
        var first=new Requested(owner,gun,null,target,hand,false,null,new PortalFire.Route(intent,hand),true);
        assert bound.equals(SelectionService.selected(first,target).boundEntity());
        assert bound.equals(PortalHooks.opening(first,target).boundEntity);
        intent.offer(PortalFire.Kind.EXPLICIT,PortalFire.nextSequence(),target); // Even the exact same object.
        var next=new Requested(owner,gun,null,target,hand,false,null,new PortalFire.Route(intent,hand),true);
        assert !next.panel && next.source==null && SelectionService.selected(next,target)==null;
        assert PortalHooks.opening(next,target).boundEntity==null:"A new offer must not protect the previous entity";
        assert SelectionService.selected(first,target).isEntity() && !SelectionService.selected(first,target).isPing();
    }
    private static void set(Class<?> type,Object target,String name,Object value)throws Exception {
        var field=type.getDeclaredField(name);field.setAccessible(true);field.set(target,value);
    }
}
