/** 联动：PortalBullet 的当前实际飞行段；本体 nearbyPortals 只查已加载门索引，不扩大此处加载范围。 */
package cn.zzydd.ricktechnology.addon.weapon;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Nonpersistent, expiring tickets for the swept segment only; no synchronous getChunk/create/join.
 * Region distance 0 is FULL (33), distance 2 is ENTITY_TICKING (31). Only endpoints need 31.
 * The destination keeps our own 31 lease even if already hot, so another loader cannot strand
 * the projectile after it moves. Cold waits also retain the starting column at 31. Other hot
 * columns need no new ticket; leases renew every three ticks rather than every prepare call.
 */
final class ProjectileTickets {
    private static final TicketType<UUID> TICKET=TicketType.create("rtaddon_projectile",Comparator.comparing(UUID::toString),5);
    private static final int FULL=0,TICKING=2,RENEW_TICKS=3;
    private static final double MARGIN=.5,MAX_STEP_SQUARED=32*32;
    private record Lease(int distance,long renewed){}
    private final UUID owner;
    private ServerLevel level;
    private final Map<ChunkPos,Lease> held=new HashMap<>();
    ProjectileTickets(UUID owner){this.owner=owner;}
    boolean prepare(ServerLevel nextLevel,Vec3 start,Vec3 end){
        if(level!=nextLevel){release();level=nextLevel;}
        Set<ChunkPos> needed=footprint(start,end);
        if(needed.isEmpty()){release();return false;}
        var source=level.getChunkSource();long now=level.getGameTime();
        BlockPos startBlock=BlockPos.containing(start),endBlock=BlockPos.containing(end);
        ChunkPos first=new ChunkPos(startBlock),last=new ChunkPos(endBlock);
        boolean startTicking=level.isPositionEntityTicking(startBlock);
        boolean endTicking=first.equals(last)?startTicking:level.isPositionEntityTicking(endBlock);
        boolean ready=startTicking&&endTicking;
        Map<ChunkPos,Boolean> loaded=new HashMap<>();
        for(ChunkPos chunk:needed){
            boolean full=source.getChunkNow(chunk.x,chunk.z)!=null;loaded.put(chunk,full);ready&=full;
        }
        for(var iterator=held.entrySet().iterator();iterator.hasNext();){
            var entry=iterator.next();if(needed.contains(entry.getKey()))continue;
            source.removeRegionTicket(TICKET,entry.getKey(),entry.getValue().distance(),owner);iterator.remove();
        }
        for(ChunkPos chunk:needed){
            Lease old=held.get(chunk);int distance=-1;
            if(chunk.equals(last)||!ready&&chunk.equals(first))distance=TICKING;
            else if(old!=null||!loaded.get(chunk))distance=FULL;
            if(distance<0)continue;
            if(old==null||old.distance()!=distance){
                // Add before removing the previous tier: never leave an avoidable ownership gap.
                source.addRegionTicket(TICKET,chunk,distance,owner);
                if(old!=null)source.removeRegionTicket(TICKET,chunk,old.distance(),owner);
                held.put(chunk,new Lease(distance,now));
            }else if(now<old.renewed()||now-old.renewed()>=RENEW_TICKS){
                source.addRegionTicket(TICKET,chunk,distance,owner);held.put(chunk,new Lease(distance,now));
            }
        }
        return ready;
    }
    static Set<ChunkPos> footprint(Vec3 start,Vec3 end){
        if(!finite(start)||!finite(end)||start.distanceToSqr(end)>MAX_STEP_SQUARED)return Set.of();
        double lowX=Math.min(start.x,end.x)-MARGIN,highX=Math.max(start.x,end.x)+MARGIN;
        double lowZ=Math.min(start.z,end.z)-MARGIN,highZ=Math.max(start.z,end.z)+MARGIN;
        if(lowX<Integer.MIN_VALUE||lowZ<Integer.MIN_VALUE||highX>Integer.MAX_VALUE||highZ>Integer.MAX_VALUE)return Set.of();
        int minX=(int)Math.floor(lowX/16),maxX=(int)Math.floor(highX/16);
        int minZ=(int)Math.floor(lowZ/16),maxZ=(int)Math.floor(highZ/16);
        if((long)maxX-minX>3||(long)maxZ-minZ>3)return Set.of();
        Set<ChunkPos> chunks=new HashSet<>();
        for(int x=minX;x<=maxX;x++)for(int z=minZ;z<=maxZ;z++){
            if(intersects(start,end,x*16.0-MARGIN,(x+1)*16.0+MARGIN,z*16.0-MARGIN,(z+1)*16.0+MARGIN))
                chunks.add(new ChunkPos(x,z));
        }
        return chunks;
    }
    /** Slab intersection removes empty diagonal corners from the <=16 candidate columns. */
    private static boolean intersects(Vec3 start,Vec3 end,double minX,double maxX,double minZ,double maxZ){
        double first=0,last=1,dx=end.x-start.x,dz=end.z-start.z;
        if(dx==0){if(start.x<minX||start.x>maxX)return false;}
        else{
            double a=(minX-start.x)/dx,b=(maxX-start.x)/dx;
            first=Math.max(first,Math.min(a,b));last=Math.min(last,Math.max(a,b));if(first>last)return false;
        }
        if(dz==0)return start.z>=minZ&&start.z<=maxZ;
        double a=(minZ-start.z)/dz,b=(maxZ-start.z)/dz;
        return Math.max(first,Math.min(a,b))<=Math.min(last,Math.max(a,b));
    }
    private static boolean finite(Vec3 value){return Double.isFinite(value.x)&&Double.isFinite(value.y)&&Double.isFinite(value.z);}
    void release(){
        if(level!=null)for(var entry:held.entrySet())
            level.getChunkSource().removeRegionTicket(TICKET,entry.getKey(),entry.getValue().distance(),owner);
        held.clear();level=null;
    }
}
