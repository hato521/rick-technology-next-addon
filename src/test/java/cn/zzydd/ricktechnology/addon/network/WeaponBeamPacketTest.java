package cn.zzydd.ricktechnology.addon.network;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Full atomic portal path roundtrips through the real byte buffer; portal gaps are not range. */
public final class WeaponBeamPacketTest {
    public static void main(String[] args){
        ResourceLocation overworld=new ResourceLocation("minecraft","overworld"),nether=new ResourceLocation("minecraft","the_nether");
        UUID owner=new UUID(4,1452);
        var before=new AddonNetwork.BeamSegment(overworld,new Vec3(0,64,0),new Vec3(4,64,0));
        var beyond=new AddonNetwork.BeamSegment(nether,new Vec3(100000,40,0),new Vec3(100000,40,6));
        var back=new AddonNetwork.BeamSegment(overworld,new Vec3(-100000,70,0),new Vec3(-100020,70,0));
        List<AddonNetwork.BeamSegment> input=new ArrayList<>(List.of(before,beyond,back));
        var packet=new AddonNetwork.WeaponBeam(owner,input,6,3);input.clear();
        assert packet.segments().size()==3&&packet.segments().stream().mapToDouble(AddonNetwork.BeamSegment::length).sum()==30;
        FriendlyByteBuf buffer=new FriendlyByteBuf(Unpooled.buffer());
        try{
            packet.write(buffer);new AddonNetwork.WeaponBeam(owner,List.of(),-1,0).write(buffer);
            assert AddonNetwork.WeaponBeam.read(buffer).equals(packet);
            var stopped=AddonNetwork.WeaponBeam.read(buffer);
            assert stopped.owner().equals(owner)&&stopped.stage()== -1&&stopped.segments().isEmpty()&&buffer.readableBytes()==0;
            buffer.clear();buffer.writeUUID(owner);buffer.writeByte(0);buffer.writeByte(0);buffer.writeVarInt(10);
            reject(()->AddonNetwork.WeaponBeam.read(buffer));
            buffer.clear();buffer.writeUUID(owner);buffer.writeByte(0);buffer.writeByte(0);buffer.writeVarInt(1);
            buffer.writeResourceLocation(overworld);buffer.writeDouble(Double.NaN);buffer.writeDouble(0);buffer.writeDouble(0);
            buffer.writeDouble(1);buffer.writeDouble(0);buffer.writeDouble(0);
            reject(()->AddonNetwork.WeaponBeam.read(buffer));
        }finally{buffer.release();}
        reject(()->new AddonNetwork.WeaponBeam(owner,Collections.nCopies(10,before),0,0));
        reject(()->new AddonNetwork.WeaponBeam(owner,List.of(back,back),0,0));
        reject(()->new AddonNetwork.WeaponBeam(owner,List.of(before),7,0));
        reject(()->new AddonNetwork.WeaponBeam(owner,List.of(before),0,4));
        reject(()->new AddonNetwork.WeaponBeam(owner,List.of(before),-1,0));
        reject(()->new AddonNetwork.BeamSegment(overworld,Vec3.ZERO,new Vec3(31,0,0)));
        reject(()->new AddonNetwork.BeamSegment(overworld,Vec3.ZERO,new Vec3(Double.POSITIVE_INFINITY,0,0)));
        assert new AddonNetwork.WeaponBeam(owner,Collections.nCopies(9,new AddonNetwork.BeamSegment(overworld,Vec3.ZERO,new Vec3(1,0,0))),0,0).segments().size()==9;
        var entranceTen=new AddonNetwork.BeamSegment(overworld,Vec3.ZERO,new Vec3(10,0,0));
        var exitTwenty=new AddonNetwork.BeamSegment(nether,new Vec3(100000,0,0),new Vec3(100020,0,0));
        assert new AddonNetwork.WeaponBeam(owner,List.of(entranceTen,exitTwenty),0,0).segments()
            .stream().mapToDouble(AddonNetwork.BeamSegment::length).sum()==30:"Ten blocks before a portal leaves twenty after it";
        reject(()->new AddonNetwork.WeaponBeam(owner,List.of(entranceTen,
            new AddonNetwork.BeamSegment(nether,new Vec3(100000,0,0),new Vec3(100021,0,0))),0,0));
        assert before.near(new Vec3(4,64,96))&&!before.near(new Vec3(400,64,0));
        System.out.println("PASS laser portal packet: real codec, UUID owner, atomic same-world re-entry, dimension endpoints, gap-free 30-block budget, nine-segment bound, three-target roundtrip and four-target rejection, strict stop/stage/hit/finite validation");
    }
    private static void reject(Runnable action){
        try{action.run();throw new AssertionError("Invalid beam accepted");}catch(IllegalArgumentException expected){}
    }
}
