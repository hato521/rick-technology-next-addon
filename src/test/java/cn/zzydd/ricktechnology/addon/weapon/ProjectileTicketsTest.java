package cn.zzydd.ricktechnology.addon.weapon;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Real ticket API boundary with explicit FULL/ticking fixture state; no generated-chunk or FML claim.
 * Any synchronous chunk request fails. Tier/readiness expectations are independent literal values. */
public final class ProjectileTicketsTest {
    private static sun.misc.Unsafe unsafe;
    private record Key(UUID owner,ChunkPos chunk,int distance){}
    private static final class Chunks extends ServerChunkCache {
        LevelChunk column;Set<ChunkPos> loaded;Set<Key> tickets;List<Key> additions,removals;
        private Chunks(){super(null,null,null,null,null,null,0,0,false,null,null,null);}
        @Override public LevelChunk getChunkNow(int x,int z){return loaded.contains(new ChunkPos(x,z))?column:null;}
        @Override public ChunkAccess getChunk(int x,int z,ChunkStatus status,boolean create){
            throw new AssertionError("Synchronous chunk loading is forbidden");
        }
        @Override public <T> void addRegionTicket(TicketType<T> type,ChunkPos pos,int distance,T id){
            assert distance==0||distance==2;Key key=new Key((UUID)id,pos,distance);tickets.add(key);additions.add(key);
        }
        @Override public <T> void removeRegionTicket(TicketType<T> type,ChunkPos pos,int distance,T id){
            Key key=new Key((UUID)id,pos,distance);assert tickets.remove(key):"Unowned ticket removal: "+key;removals.add(key);
        }
    }
    private static final class World extends ServerLevel {
        Chunks chunks;Set<ChunkPos> ticking;long time;
        private World(){super(null,null,null,null,null,null,null,false,0,null,false,null);}
        @Override public ServerChunkCache getChunkSource(){return chunks;}
        @Override public boolean isPositionEntityTicking(BlockPos pos){return ticking.contains(new ChunkPos(pos));}
        @Override public long getGameTime(){return time;}
    }
    public static void main(String[] args)throws Exception{
        SharedConstants.tryDetectVersion();Bootstrap.bootStrap();
        var field=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");field.setAccessible(true);unsafe=(sun.misc.Unsafe)field.get(null);
        geometry();warm();coldAndTiers();cleanup();
        System.out.println("PASS projectile tickets: <=32-block swept segment plus .5 margin, diagonal empty-corner exclusion, finite/overflow bounds; hot transit zero tickets and one destination31 lease, cold wait at most two31 endpoints plus intermediate33, FULL/ticking readiness, three-tick renewal without same-tick spam, tier upgrade/downgrade, dimension/invalid-path/removal cleanup and independent owners; no synchronous chunk loading or real generation claimed");
    }
    private static World world()throws Exception{
        var world=(World)unsafe.allocateInstance(World.class);world.time=100;world.ticking=new HashSet<>();
        world.chunks=(Chunks)unsafe.allocateInstance(Chunks.class);world.chunks.column=(LevelChunk)unsafe.allocateInstance(LevelChunk.class);
        world.chunks.loaded=new HashSet<>();world.chunks.tickets=new HashSet<>();world.chunks.additions=new ArrayList<>();world.chunks.removals=new ArrayList<>();
        return world;
    }
    private static Map<ChunkPos,Integer> own(World world,UUID owner){
        Map<ChunkPos,Integer> result=new HashMap<>();
        for(Key key:world.chunks.tickets)if(key.owner().equals(owner))assert result.put(key.chunk(),key.distance())==null:"Duplicate tiers";
        return result;
    }
    private static void geometry(){
        assert ProjectileTickets.footprint(new Vec3(15,64,15),new Vec3(15,64,15)).equals(Set.of(new ChunkPos(0,0)));
        assert ProjectileTickets.footprint(new Vec3(16,64,16),new Vec3(16,64,16)).equals(Set.of(
            new ChunkPos(0,0),new ChunkPos(0,1),new ChunkPos(1,0),new ChunkPos(1,1)));
        assert ProjectileTickets.footprint(new Vec3(-1,64,-1),new Vec3(-1,64,-1)).equals(Set.of(new ChunkPos(-1,-1)));
        var diagonal=ProjectileTickets.footprint(new Vec3(15.75,64,15.75),new Vec3(38,64,38));
        assert diagonal.size()==7&&!diagonal.contains(new ChunkPos(0,2))&&!diagonal.contains(new ChunkPos(2,0));
        assert diagonal.equals(ProjectileTickets.footprint(new Vec3(38,64,38),new Vec3(15.75,64,15.75)));
        for(Vec3 invalid:List.of(new Vec3(Double.NaN,0,0),new Vec3(0,Double.POSITIVE_INFINITY,0),new Vec3(0,0,Double.NEGATIVE_INFINITY),new Vec3(33,0,0)))
            assert ProjectileTickets.footprint(Vec3.ZERO,invalid).isEmpty();
        assert ProjectileTickets.footprint(new Vec3(1e30,64,0),new Vec3(1e30,64,0)).isEmpty();
        for(int x=-32;x<=32;x++)for(int z=-32;z<=32;z++){
            Vec3 from=new Vec3(x+.25,64,z+.25),to=from.add(19,0,0);
            var chunks=ProjectileTickets.footprint(from,to);assert chunks.size()<=6;
            assert chunks.contains(new ChunkPos(BlockPos.containing(from)))&&chunks.contains(new ChunkPos(BlockPos.containing(to)));
        }
    }
    private static void warm()throws Exception{
        World world=world();UUID owner=UUID.randomUUID();var tickets=new ProjectileTickets(owner);
        Vec3 start=new Vec3(15.75,64,8),end=new Vec3(34.75,64,8);
        world.chunks.loaded.addAll(Set.of(new ChunkPos(0,0),new ChunkPos(1,0),new ChunkPos(2,0)));
        world.ticking.addAll(world.chunks.loaded);
        assert tickets.prepare(world,start,end);
        assert own(world,owner).equals(Map.of(new ChunkPos(2,0),2)):"Only the destination needs ownership in a hot path";
        for(int i=0;i<20;i++)assert tickets.prepare(world,start,end);
        world.time=102;assert tickets.prepare(world,start,end);assert world.chunks.additions.size()==1;
        world.time=103;assert tickets.prepare(world,start,end);assert world.chunks.additions.size()==2:"Renew before the five-tick timeout";
        world.time=104;assert tickets.prepare(world,start,end);assert world.chunks.additions.size()==2;
        tickets.release();tickets.release();assert world.chunks.tickets.isEmpty();
    }
    private static void coldAndTiers()throws Exception{
        World world=world();UUID owner=UUID.randomUUID();var tickets=new ProjectileTickets(owner);
        Vec3 start=new Vec3(15.75,64,8),end=new Vec3(34.75,64,8);
        assert !tickets.prepare(world,start,end);
        assert own(world,owner).equals(Map.of(new ChunkPos(0,0),2,new ChunkPos(1,0),0,new ChunkPos(2,0),2));
        world.chunks.loaded.addAll(Set.of(new ChunkPos(0,0),new ChunkPos(1,0),new ChunkPos(2,0)));
        assert !tickets.prepare(world,start,end):"FULL alone cannot promise the entity will continue ticking";
        world.ticking.add(new ChunkPos(0,0));assert !tickets.prepare(world,start,end);
        world.ticking.add(new ChunkPos(2,0));assert tickets.prepare(world,start,end);
        assert own(world,owner).equals(Map.of(new ChunkPos(0,0),0,new ChunkPos(1,0),0,new ChunkPos(2,0),2)):
            "Ready travel retains one31 destination and downgrades its own previous waiting source";
        assert !tickets.prepare(world,end,new Vec3(27,64,8));
        assert own(world,owner).equals(Map.of(new ChunkPos(1,0),2,new ChunkPos(2,0),2)):
            "Former intermediate33 upgrades to destination31; columns outside the new segment release immediately";
        world.ticking.add(new ChunkPos(1,0));assert tickets.prepare(world,end,new Vec3(27,64,8));
        assert own(world,owner).equals(Map.of(new ChunkPos(1,0),2,new ChunkPos(2,0),0));
        // An externally hot start must also get an owned31 while the destination is still cold.
        tickets.release();world.chunks.loaded.clear();world.chunks.loaded.add(new ChunkPos(0,0));
        world.ticking.clear();world.ticking.add(new ChunkPos(0,0));
        assert !tickets.prepare(world,start,end)&&own(world,owner).get(new ChunkPos(0,0))==2;
        tickets.release();assert world.chunks.tickets.isEmpty();
    }
    private static void cleanup()throws Exception{
        World first=world(),second=world();UUID a=UUID.randomUUID(),b=UUID.randomUUID();
        var one=new ProjectileTickets(a);var two=new ProjectileTickets(b);Vec3 point=new Vec3(8,64,8);
        first.chunks.loaded.add(new ChunkPos(0,0));first.ticking.add(new ChunkPos(0,0));
        assert one.prepare(first,point,point)&&two.prepare(first,point,point);
        one.release();assert own(first,a).isEmpty()&&own(first,b).equals(Map.of(new ChunkPos(0,0),2));
        assert !two.prepare(second,point,point)&&first.chunks.tickets.isEmpty();
        assert own(second,b).equals(Map.of(new ChunkPos(0,0),2));
        assert !two.prepare(second,point,point.add(33,0,0))&&second.chunks.tickets.isEmpty();
    }
}
