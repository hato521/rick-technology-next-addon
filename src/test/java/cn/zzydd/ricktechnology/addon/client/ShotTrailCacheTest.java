package cn.zzydd.ricktechnology.addon.client;

/** Simulated render frames, independent of game ticks and projectile entity lifetime. */
public final class ShotTrailCacheTest {
    public static void main(String[] args){
        ShotTrailCache<Integer> cache=new ShotTrailCache<>();
        Object world=new Object();
        cache.world(world);
        assert cache.add(17,0);
        long delayedFrame=15_000_000_000L;
        var first=cache.frame(delayedFrame);
        assert first.size()==1&&first.get(0).value()==17:"Immediate-hit trace must survive until a frame is submitted";
        assert cache.frame(delayedFrame+1_000_000_000L).size()==1:"Failed or skipped rendering must not consume the first frame";
        cache.rendered(first,delayedFrame);
        assert cache.frame(delayedFrame+59_999_999L).size()==1:"Trace remains briefly visible after the first frame";
        cache.rendered(cache.frame(delayedFrame+20_000_000L),delayedFrame+20_000_000L);
        assert cache.frame(delayedFrame+60_000_000L).isEmpty():"Later frames must not extend the first-render lifetime";

        cache.add(18,0);
        var slowFrame=cache.frame(delayedFrame);
        cache.rendered(slowFrame,delayedFrame);
        assert cache.frame(delayedFrame+500_000_000L).isEmpty():"Low FPS still gets the submitted frame before expiry";
        for(int i=0;i<512;i++)assert cache.add(i,delayedFrame);
        assert !cache.add(999,delayedFrame):"Cache cannot grow without a rendered frame";
        var full=cache.frame(Long.MAX_VALUE/2);
        assert full.size()==512&&full.get(0).value()==0&&full.get(511).value()==511:
            "Overflow must not evict accepted but unrendered segments";
        cache.rendered(full,delayedFrame);
        assert cache.add(999,delayedFrame+60_000_000L):"Expired rendered slots become reusable on packet arrival";
        assert !cache.world(world)&&cache.frame(delayedFrame+60_000_000L).size()==1;
        assert cache.world(new Object())&&cache.frame(0).isEmpty():"World replacement clears old dimension geometry";
        cache.add(1,0);assert cache.world(null)&&cache.frame(0).isEmpty():"Disconnect clears pending geometry";
        System.out.println("PASS single-shot trace lifetime: delayed/missed first frame, 60ms after submitted frame, low FPS, fixed lifetime, 512-segment bound, overflow preserves pending segments, world/disconnect cleanup");
    }
}
