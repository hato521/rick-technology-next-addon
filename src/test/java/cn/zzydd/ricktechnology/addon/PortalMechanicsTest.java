package cn.zzydd.ricktechnology.addon;

import cn.zzydd.ricktechnology.addon.core.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** Behavioral boundaries independent of Minecraft: ascending search, cancellation, overflow and gun ranking. */
public final class PortalMechanicsTest {
    public static void main(String[] args) {
        var time=new AtomicLong(30_000_000_000L);
        var tick=new AtomicInteger(600);
        class Probe implements HeightSearch.Probe {
            int open=Integer.MAX_VALUE, floor=Integer.MAX_VALUE;
            boolean missing,expire,advance;
            public boolean possible(int y) {return y>=open;}
            public boolean missing(){return missing;}
            public HeightSearch.Fit check(int y) {
                if(expire)time.addAndGet(13_000_000);
                if(advance)tick.addAndGet(20);
                return y==floor?HeightSearch.Fit.SUPPORTED:y==open?HeightSearch.Fit.OPEN:HeightSearch.Fit.BLOCKED;
            }
            HeightSearch.Result run(int y,int max){return HeightSearch.search(y,max,256,15,20,this,tick::get,time::get);}
        }
        var probe=new Probe();
        assert probe.run(60,319).rejected()&&probe.run(60,319).samples()==257;
        for(int i=0;i<=256;i++){
            probe.open=i+60;
            assert probe.run(60,319).y()==i+60;
        }
        probe.open=60;probe.floor=61;
        assert probe.run(60,319).y()==60;
        probe.open=62;probe.floor=64;
        assert probe.run(60,319).y()==64;
        probe.floor=65;
        assert probe.run(60,319).y()==62;
        probe.missing=true;
        assert probe.run(60,319).reason().equals("chunk_not_ready");
        probe.missing=false;
        probe.open=0;probe.floor=0;
        assert probe.run(60,319).reason().equals("attempt_limit");
        probe.expire=true;
        assert probe.run(60,319).reason().equals("deadline");
        probe.expire=false;probe.advance=true;
        assert probe.run(60,319).reason().equals("deadline");
        probe.advance=false;
        assert probe.run(Integer.MAX_VALUE-2,Integer.MAX_VALUE).samples()==3;
        assert probe.run(319,319).rejected();
        assert probe.run(320,319).reason().equals("coordinate_limit");
        for(int nativeTicks=1;nativeTicks<=200;nativeTicks++)for(int configured=1;configured<=5;configured++) {
            int chosen=OpeningTicks.select(nativeTicks,configured);
            assert chosen==(configured<nativeTicks?configured:0);
            assert OpeningTicks.effective(nativeTicks,chosen)==Math.min(nativeTicks,configured);
            assert OpeningTicks.effective(nativeTicks,0)==nativeTicks;
        }
        assert OpeningTicks.effective(1,5)==1; // A later native reduction is never slowed down.
        for(int corrupt:new int[]{-1,0,6,200,Integer.MAX_VALUE})assert OpeningTicks.effective(14,corrupt)==14;
        assert new GunPriority(true,0,0,1500).compareTo(new GunPriority(false,500000,100,500))<0;
        assert new GunPriority(true,1499,2,1500).compareTo(new GunPriority(false,500,1,500))<0;
        assert new GunPriority(true,1500,0,1500).compareTo(new GunPriority(false,500,1,500))<0;
        assert new GunPriority(true,1500,1,1500).compareTo(new GunPriority(false,500000,100,500))>0;
        assert !new GunPriority(false,500000,100,500).eligible(true);
        assert new GunPriority(true,0,0,1500).eligible(true);
        assert new GunPriority(true,15000,10,1500).compareTo(new GunPriority(true,1000000,1,1500))>0;
        assert new GunPriority(true,15000,10,1500).compareTo(new GunPriority(true,15000,10,1500))==0;
        assert new GunPriority(true,Integer.MAX_VALUE,Integer.MAX_VALUE,0).remainingShots()==Integer.MAX_VALUE;
        System.out.println("PASS portal mechanics: ordered 0..256, nearby support, incomplete vs blocked, limits, stable resource ranking");
        System.out.println("PASS emergency opening policy: 1..200 native versus 1..5 emergency, strictly shorter only, native reload can only shorten, invalid stored overrides delegate");
    }
}
