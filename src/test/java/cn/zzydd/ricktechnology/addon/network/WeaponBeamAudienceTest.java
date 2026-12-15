package cn.zzydd.ricktechnology.addon.network;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.dedicated.DedicatedPlayerList;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;
import java.util.*;
import java.util.function.Supplier;

/** Production audience selection and real PLAYER target suppliers; no socket/FML server or send. */
public final class WeaponBeamAudienceTest {
    private static final class Channel extends SimpleChannel {
        private Channel(){super(null);}
        @Override public <MSG> void send(PacketDistributor.PacketTarget target,MSG message){
            try{
                // Inspect the real target's player supplier without executing Forge's send callback,
                // whose private vanilla connection access needs full FML access transformers.
                var consumerField=target.getClass().getDeclaredField("packetConsumer");consumerField.setAccessible(true);
                Object consumer=consumerField.get(target);
                for(var field:consumer.getClass().getDeclaredFields()){
                    field.setAccessible(true);Object value=field.get(consumer);
                    if(value instanceof Supplier<?> supplier&&supplier.get() instanceof Player player){
                        player.messages.add((AddonNetwork.WeaponBeam)message);return;
                    }
                }
                throw new AssertionError("Missing concrete player target");
            }catch(ReflectiveOperationException error){throw new AssertionError(error);}
        }
    }
    private static final class Player extends ServerPlayer {
        UUID id;Vec3 point;List<AddonNetwork.WeaponBeam> messages;
        private Player(){super(null,null,null);}
        @Override public UUID getUUID(){return id;}
        @Override public Vec3 position(){return point;}
        List<AddonNetwork.WeaponBeam> inbox(){return messages;}
    }
    private static final class World extends ServerLevel {
        List<ServerPlayer> nearby;boolean forbidden;
        private World(){super(null,null,null,null,null,null,null,false,0,null,false,null);}
        @Override public List<ServerPlayer> players(){
            if(forbidden)throw new AssertionError("Unrelated worlds must not be scanned");
            return nearby;
        }
    }
    private static final class Players extends DedicatedPlayerList {
        Map<UUID,ServerPlayer> byId;
        private Players(){super(null,null,null);}
        @Override public ServerPlayer getPlayer(UUID id){return byId.get(id);}
        @Override public List<ServerPlayer> getPlayers(){throw new AssertionError("Laser routing must not enumerate all server players");}
    }
    public static void main(String[] args)throws Exception{
        SharedConstants.tryDetectVersion();Bootstrap.bootStrap();
        var uf=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");uf.setAccessible(true);var unsafe=(sun.misc.Unsafe)uf.get(null);
        var channelField=AddonNetwork.class.getDeclaredField("channel");channelField.setAccessible(true);
        Object oldChannel=channelField.get(null);
        DedicatedServer server=(DedicatedServer)unsafe.allocateInstance(DedicatedServer.class);
        Players players=(Players)unsafe.allocateInstance(Players.class);players.byId=new HashMap<>();set(MinecraftServer.class,server,"playerList",players);
        World source=(World)unsafe.allocateInstance(World.class),exit=(World)unsafe.allocateInstance(World.class),unused=(World)unsafe.allocateInstance(World.class);
        unused.forbidden=true;set(MinecraftServer.class,server,"levels",Map.of(Level.OVERWORLD,source,Level.NETHER,exit,Level.END,unused));
        Player owner=player(unsafe,server,players,1,Vec3.ZERO),sourceNear=player(unsafe,server,players,2,new Vec3(4,0,0));
        Player sourceFar=player(unsafe,server,players,3,new Vec3(1000,0,0)),exitNear=player(unsafe,server,players,4,new Vec3(100010,0,0));
        Player exitFar=player(unsafe,server,players,5,new Vec3(200000,0,0));
        source.nearby=List.of(owner,sourceNear,sourceFar);exit.nearby=List.of(exitNear,exitFar);
        var first=new AddonNetwork.BeamSegment(Level.OVERWORLD.location(),Vec3.ZERO,new Vec3(4,0,0));
        var second=new AddonNetwork.BeamSegment(Level.NETHER.location(),new Vec3(100000,0,0),new Vec3(100026,0,0));
        try{
            channelField.set(null,unsafe.allocateInstance(Channel.class));
            AddonNetwork.beam(owner,List.of(first,second),2,1);
            assert owner.inbox().size()==1&&sourceNear.inbox().size()==1&&exitNear.inbox().size()==1;
            assert sourceFar.inbox().isEmpty()&&exitFar.inbox().isEmpty();
            assert exitNear.inbox().get(0).segments().equals(List.of(first,second)):
                "Exit observers receive the complete atomic path without tracking its remote owner";
            AddonNetwork.beam(owner,List.of(first),2,0);
            assert exitNear.inbox().size()==2&&exitNear.inbox().get(1).stage()== -1:
                "The old exit observer receives a targeted stop as soon as the path moves away";
            AddonNetwork.beam(owner,List.of(),-1,0);
            assert owner.inbox().size()==3&&owner.inbox().get(2).stage()== -1;
            assert sourceNear.inbox().get(2).stage()== -1&&exitNear.inbox().size()==2;
            AddonNetwork.beam(owner,List.of(first),0,0);
            Player reconnected=player(unsafe,server,players,1,Vec3.ZERO);
            source.nearby=List.of(reconnected,sourceNear,sourceFar);
            AddonNetwork.beam(reconnected,List.of(first),1,0);
            int count=sourceNear.inbox().size();
            AddonNetwork.beam(owner,List.of(),-1,0);
            assert sourceNear.inbox().size()==count:"Old instance logout must not erase the reconnected owner's beam";
            AddonNetwork.beam(reconnected,List.of(),-1,0);
            assert sourceNear.inbox().size()==count+1&&reconnected.inbox().get(1).stage()== -1;
            channelField.set(null,null);AddonNetwork.beam(null,null,0,0);
            var stateField=AddonNetwork.class.getDeclaredField("BEAM_VIEWERS");stateField.setAccessible(true);
            assert ((Map<?,?>)stateField.get(null)).isEmpty():"Stopped sessions and missing channels leave no observer state";
        }finally{AddonNetwork.clearBeams(server);channelField.set(null,oldChannel);}
        System.out.println("PASS laser audience: source/exit near observers, no remote owner tracking requirement, no unrelated-world/all-player scan, targeted departure/stop, reconnect identity, null-channel no-op");
    }
    private static Player player(sun.misc.Unsafe unsafe,MinecraftServer server,Players players,int id,Vec3 point)throws Exception{
        Player player=(Player)unsafe.allocateInstance(Player.class);player.id=new UUID(1452,id);player.point=point;
        player.messages=new ArrayList<>();
        set(ServerPlayer.class,player,"server",server);players.byId.put(player.id,player);return player;
    }
    private static void set(Class<?> owner,Object instance,String name,Object value)throws Exception{
        var field=owner.getDeclaredField(name);field.setAccessible(true);field.set(instance,value);
    }
}
