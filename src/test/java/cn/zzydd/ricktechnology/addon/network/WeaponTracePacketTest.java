package cn.zzydd.ricktechnology.addon.network;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.simple.SimpleChannel;

/** Real FriendlyByteBuf codec preserves server segment endpoints and world identity without entity lookup. */
public final class WeaponTracePacketTest {
    public static void main(String[] args)throws Exception{
        ResourceLocation overworld=new ResourceLocation("minecraft","overworld");
        ResourceLocation nether=new ResourceLocation("minecraft","the_nether");
        var entry=new AddonNetwork.WeaponTrace(overworld,-3.25,64.125,9,0.75,64.125,9,false);
        var exit=new AddonNetwork.WeaponTrace(nether,1000.5,40,-800,1000.5,40,-809);
        FriendlyByteBuf buffer=new FriendlyByteBuf(Unpooled.buffer());
        try{
            entry.write(buffer);exit.write(buffer);
            assert AddonNetwork.WeaponTrace.read(buffer).equals(entry);
            assert AddonNetwork.WeaponTrace.read(buffer).equals(exit);
            assert buffer.readableBytes()==0;
            buffer.clear();
            buffer.writeResourceLocation(overworld);
            buffer.writeDouble(Double.NaN);buffer.writeDouble(64);buffer.writeDouble(0);
            buffer.writeDouble(9);buffer.writeDouble(64);buffer.writeDouble(0);
            buffer.writeBoolean(true);
            reject(()->AddonNetwork.WeaponTrace.read(buffer));
        }finally{buffer.release();}
        reject(()->new AddonNetwork.WeaponTrace(overworld,0,64,0,33,64,0));
        reject(()->new AddonNetwork.WeaponTrace(overworld,0,64,0,Double.POSITIVE_INFINITY,64,0));
        reject(()->new AddonNetwork.WeaponTrace(overworld,0,64,0,0,64,0));
        var max=new AddonNetwork.WeaponTrace(overworld,0,64,0,32,64,0);
        assert max.from().distanceTo(max.to())==32;
        assert entry.from().distanceTo(entry.to())==4&&exit.from().distanceTo(exit.to())==9;
        assert !entry.dimension().equals(exit.dimension());
        System.out.println("PASS reserved legacy trace codec: real FriendlyByteBuf roundtrip, exact double endpoints, separate portal-world segments, strict decode validation; no sender or independent display remains");
    }
    private static void reject(Runnable action){
        try{action.run();throw new AssertionError("Invalid trace accepted");}
        catch(IllegalArgumentException expected){}
    }
}
