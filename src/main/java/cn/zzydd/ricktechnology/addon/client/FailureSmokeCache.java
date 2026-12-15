package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.core.FailureWindow;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Client-only ownership cache shared by FailureSmoke's receive and held-item render entry points. */
public final class FailureSmokeCache {
    public static final int CAPACITY=128;
    public record Burst(UUID owner,UUID gun,int hand,boolean yellow,long started){}
    private final Map<UUID,Burst> byGun=new HashMap<>();
    private Object world;
    public boolean world(Object next){
        if(world==next)return false;
        world=next;byGun.clear();return true;
    }
    public void tick(long now){byGun.values().removeIf(burst->now<burst.started()||now-burst.started()>=FailureWindow.TICKS);}
    public boolean add(UUID owner,UUID gun,int hand,boolean yellow,long now){
        tick(now);
        if(world==null)return false;
        // The reliable ordered S2C channel carries only server-authorized edges. Arrival jitter may
        // put valid server ticks 100/120 at local ticks 100/119; never impose a second client gate.
        byGun.values().removeIf(burst->burst.owner().equals(owner));
        if(byGun.size()>=CAPACITY)return false;
        byGun.put(gun,new Burst(owner,gun,hand,yellow,now));return true;
    }
    public Burst get(UUID gun,long now){
        Burst burst=byGun.get(gun);
        return burst!=null&&now>=burst.started()&&now-burst.started()<FailureWindow.TICKS?burst:null;
    }
    public int size(){return byGun.size();}
}
