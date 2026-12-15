package cn.zzydd.ricktechnology.addon.holiday.halloween;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import java.util.UUID;

/** Boundary checks independent of the trial clock and live server. */
public final class VisitTest {
    public static void main(String[] args) {
        int wins=0;
        for(int n=0;n<100;n++) {
            assert VisitHistory.selected(-1,0,n);
            assert !VisitHistory.selected(900,12899,n);
            assert !VisitHistory.selected(900,1,n);
            if(VisitHistory.selected(900,12900,n))wins++;
        }
        assert wins==15;
        var owner=UUID.randomUUID();
        for(var act:VisitFrame.Act.values()){
            var bytes=new FriendlyByteBuf(Unpooled.buffer());
            try{
                var pose=new VisitFrame(17,new ResourceLocation("minecraft","the_nether"),owner,
                    new Vec3(-44.5,73,96.25),-181.5f,42,-30,13.7f,.8f,true,false,135,240,act);
                pose.write(bytes);
                assert VisitFrame.read(bytes).equals(pose)&&bytes.readableBytes()==0:act;
            }finally{bytes.release();}
        }
        System.out.println("PASS Halloween visitor: guaranteed first encounter, 12000 tick minimum, 15 of 100 later rolls, complete pose codecs");
    }
}
