package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Linked to WeaponVisuals/AddonNetwork: atomically replaces a shooter's full path in this world. */
final class BeamVisualCache {
    record Beam(List<AddonNetwork.BeamSegment> segments,int stage,long tick){
        Vec3 visualStart(AddonNetwork.BeamSegment segment){
            // WeaponService/LaserPath now supply the real muzzle. Applying beta2's eye offset
            // again would detach the beam from the gun and alter the displayed segment length.
            return segment.start();
        }
    }
    private final Map<UUID,Beam> beams=new HashMap<>();
    private Object world;
    boolean world(Object current){
        if(world==current)return false;
        beams.clear();world=current;return true;
    }
    boolean receive(AddonNetwork.WeaponBeam packet,ResourceLocation dimension,long tick){
        expire(tick);
        List<AddonNetwork.BeamSegment> segments=packet.segments().stream().filter(s->s.dimension().equals(dimension)).toList();
        if(packet.stage()<0||segments.isEmpty()){beams.remove(packet.owner());return true;}
        if(beams.size()>=256&&!beams.containsKey(packet.owner()))return false;
        beams.put(packet.owner(),new Beam(segments,packet.stage(),tick));return true;
    }
    Collection<Beam> frame(long tick){expire(tick);return List.copyOf(beams.values());}
    private void expire(long tick){beams.values().removeIf(beam->tick-beam.tick()>4);}
}
