package cn.zzydd.ricktechnology.addon.network;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import java.util.UUID;

public final class WeaponFeedbackPacketTest {
    public static void main(String[] args){
        var owner=new UUID(123,456);var world=new ResourceLocation("minecraft:the_nether");
        var point=new Vec3(30000000.125,64.35,-1000.875);
        var b=new FriendlyByteBuf(Unpooled.buffer());
        try{
            for(int mode=0;mode<3;mode++)for(int hand=0;hand<2;hand++){
                var shot=new AddonNetwork.WeaponFired(owner,world,point,mode,hand,hand==1);
                shot.write(b);assert AddonNetwork.WeaponFired.read(b).equals(shot);assert b.readableBytes()==0;b.clear();
            }
            var impact=new AddonNetwork.WeaponImpact(world,point);
            impact.write(b);assert AddonNetwork.WeaponImpact.read(b).equals(impact)&&b.readableBytes()==0;
            for(int mode:new int[]{-1,3})reject(()->new AddonNetwork.WeaponFired(owner,world,point,mode,0,false));
            reject(()->new AddonNetwork.WeaponFired(owner,world,point,0,2,false));
            reject(()->new AddonNetwork.WeaponImpact(world,new Vec3(Double.NaN,0,0)));
            reject(()->new AddonNetwork.WeaponFired(owner,world,new Vec3(0,Double.POSITIVE_INFINITY,0),0,0,false));
            b.clear();b.writeUUID(owner);b.writeResourceLocation(world);
            b.writeDouble(0);b.writeDouble(0);b.writeDouble(0);b.writeByte(255);b.writeByte(0);b.writeBoolean(false);
            reject(()->AddonNetwork.WeaponFired.read(b));
        }finally{b.release();}
        System.out.println("PASS weapon cosmetic packets: real codec retains owner/dimension/double muzzle/mode/hand/color, explosion point without terrain or damage payload, rejects nonfinite and invalid mode/hand");
    }
    private static void reject(Runnable action){try{action.run();throw new AssertionError("Invalid feedback accepted");}catch(IllegalArgumentException expected){}}
}
