package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** No owner entity exists in this fixture: all visible segments are supplied by the server packet. */
public final class BeamVisualCacheTest {
    public static void main(String[] args){
        ResourceLocation overworld=new ResourceLocation("minecraft","overworld"),nether=new ResourceLocation("minecraft","the_nether");
        var first=new AddonNetwork.BeamSegment(overworld,Vec3.ZERO,new Vec3(4,0,0));
        var second=new AddonNetwork.BeamSegment(nether,new Vec3(1000,64,0),new Vec3(1000,64,6));
        var third=new AddonNetwork.BeamSegment(overworld,new Vec3(-1000,64,0),new Vec3(-1020,64,0));
        UUID owner=new UUID(0,1452);BeamVisualCache cache=new BeamVisualCache();Object world=new Object();cache.world(world);
        assert cache.receive(new AddonNetwork.WeaponBeam(owner,List.of(first,second,third),3,3),overworld,100);
        var beam=cache.frame(100).iterator().next();
        assert beam.segments().equals(List.of(first,third))&&beam.stage()==3:"Keep every same-world segment, without a portal-gap line";
        assert beam.visualStart(first).equals(first.start())&&beam.visualStart(third).equals(third.start()):
            "Server muzzle and every portal exit remain exact; no old eye offset is applied twice";
        cache.receive(new AddonNetwork.WeaponBeam(owner,List.of(first),1,0),overworld,101);
        assert cache.frame(101).size()==1&&cache.frame(101).iterator().next().segments().equals(List.of(first)):
            "An update must atomically replace the previous entire path";
        assert cache.frame(105).size()==1&&cache.frame(106).isEmpty():"A lost stop expires after four unchanged client ticks";
        cache.receive(new AddonNetwork.WeaponBeam(owner,List.of(second),0,0),nether,110);
        assert cache.frame(110).iterator().next().segments().equals(List.of(second)):
            "Cross-dimension viewers need no loaded shooter entity";
        assert cache.frame(110).iterator().next().visualStart(second).equals(second.start());
        cache.receive(new AddonNetwork.WeaponBeam(owner,List.of(first,second,third),0,0),nether,110);
        assert cache.frame(110).iterator().next().visualStart(second).equals(second.start()):
            "A filtered first local segment must not gain the remote shooter's muzzle offset";
        cache.receive(new AddonNetwork.WeaponBeam(owner,List.of(),-1,0),nether,110);assert cache.frame(110).isEmpty();
        cache.receive(new AddonNetwork.WeaponBeam(owner,List.of(first),0,0),overworld,120);
        cache.receive(new AddonNetwork.WeaponBeam(owner,List.of(second),0,0),overworld,120);
        assert cache.frame(120).isEmpty():"A replacement with no local-world segments clears the old path";
        for(int i=0;i<256;i++)assert cache.receive(new AddonNetwork.WeaponBeam(new UUID(5,i),List.of(first),0,0),overworld,200);
        assert !cache.receive(new AddonNetwork.WeaponBeam(owner,List.of(first),0,0),overworld,200);
        assert cache.receive(new AddonNetwork.WeaponBeam(new UUID(5,0),List.of(third),1,0),overworld,200):"Existing owners can replace at capacity";
        assert cache.receive(new AddonNetwork.WeaponBeam(owner,List.of(first),0,0),overworld,205):"Stale entries cannot block fresh owners";
        assert !cache.world(world)&&cache.frame(205).size()==1;
        assert cache.world(new Object())&&cache.frame(205).isEmpty();
        cache.receive(new AddonNetwork.WeaponBeam(owner,List.of(first),0,0),overworld,206);
        assert cache.world(null)&&cache.frame(206).isEmpty();
        System.out.println("PASS laser visual cache: owner-independent cross-world segments, atomic replacement and re-entry, stop, four-tick timeout, 256-owner bound, world/disconnect cleanup");
    }
}
