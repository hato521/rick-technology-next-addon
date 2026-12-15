package cn.zzydd.ricktechnology.addon.network;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.phys.Vec3;
import java.util.UUID;

public final class FailureSmokePacketTest {
    public static void main(String[] args){
        net.minecraft.SharedConstants.tryDetectVersion();net.minecraft.server.Bootstrap.bootStrap();
        UUID owner=new UUID(3,7),gun=new UUID(11,19);var world=new ResourceLocation("minecraft:the_end");
        Vec3 point=new Vec3(123.25,64.375,-30000000.125);
        var buffer=new FriendlyByteBuf(Unpooled.buffer());
        try{
            for(int hand=0;hand<=1;hand++)for(boolean yellow:new boolean[]{true,false}){
                var packet=new AddonNetwork.PortalFailure(owner,gun,world,point,hand,yellow);
                packet.write(buffer);assert AddonNetwork.PortalFailure.read(buffer).equals(packet)&&buffer.readableBytes()==0;buffer.clear();
            }
            rejects(()->new AddonNetwork.PortalFailure(owner,gun,world,point,-1,false));
            rejects(()->new AddonNetwork.PortalFailure(owner,gun,world,point,2,false));
            rejects(()->new AddonNetwork.PortalFailure(owner,gun,world,new Vec3(Double.NaN,0,0),0,false));
            rejects(()->new AddonNetwork.PortalFailure(owner,gun,world,new Vec3(0,Double.POSITIVE_INFINITY,0),0,false));
            buffer.writeUUID(owner);buffer.writeUUID(gun);buffer.writeResourceLocation(world);
            buffer.writeDouble(point.x);buffer.writeDouble(point.y);buffer.writeDouble(point.z);buffer.writeByte(2);buffer.writeBoolean(false);
            rejects(()->AddonNetwork.PortalFailure.read(buffer));
            var sound=SoundEvent.createVariableRangeEvent(new ResourceLocation("rick_technology_addon:portal_failure"));
            assert sound.getRange(1)==16:"Original failure event at volume 1 reaches sixteen blocks";
        }finally{buffer.release();}
        System.out.println("PASS failure feedback wire: real codec preserves owner/gun/dimension/double sound position/hand/color, invalid hands/nonfinite points rejected, native volume-1 sound range is 16 blocks");
    }
    private static void rejects(Runnable action){try{action.run();throw new AssertionError("Invalid failure hand accepted");}catch(IllegalArgumentException expected){}}
}
