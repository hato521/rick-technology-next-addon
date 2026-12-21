package cn.zzydd.ricktechnology.addon.phase;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.phys.*;
import java.nio.file.*;

/** Real voxel shapes with loaded-only terrain fixtures; does not claim a live Forge world. */
public final class VoidGeometryTest {
    private static final class World extends ServerLevel {
        Cache cache;WorldBorder border;
        private World(){super(null,null,null,null,null,null,null,false,0,null,false,null);}
        @Override public ServerChunkCache getChunkSource(){return cache;}
        @Override public int getMinBuildHeight(){return -64;}
        @Override public int getHeight(){return 384;}
        @Override public WorldBorder getWorldBorder(){return border;}
    }
    private static final class Cache extends ServerChunkCache {
        Column column;boolean missing;int lookups;
        private Cache(){super(null,null,null,null,null,null,0,0,false,null,null,null);}
        @Override public LevelChunk getChunkNow(int x,int z){lookups++;return missing?null:column;}
        @Override public ChunkAccess getChunk(int x,int z,ChunkStatus status,boolean create){throw new AssertionError("Void must never load/generate terrain");}
    }
    private static final class Column extends LevelChunk {
        int reads,wallMin,wallMax;
        boolean water,floor,magma;
        private Column(){super(null,null);}
        @Override public BlockState getBlockState(BlockPos p){
            reads++;
            if(magma)return (p.getY()==69?Blocks.MAGMA_BLOCK:Blocks.AIR).defaultBlockState();
            if(floor)return (p.getY()<70?Blocks.STONE:Blocks.AIR).defaultBlockState();
            if(water)return Blocks.WATER.defaultBlockState();
            return (p.getX()>=wallMin&&p.getX()<=wallMax?Blocks.STONE:Blocks.AIR).defaultBlockState();
        }
    }
    private static final class Player extends ServerPlayer {
        private Player(){super(null,null,null);}
        World world; Vec3 origin, target;
        @Override public ServerLevel serverLevel(){return world;}
        @Override public Vec3 position(){return origin;}
        @Override public void teleportTo(ServerLevel level,double x,double y,double z,float yaw,float pitch){
            assert level==world && target==null;
            target=new Vec3(x,y,z);
        }
        @Override public boolean onClimbable(){return false;}
        @Override public EntityDimensions getDimensions(Pose p){return EntityDimensions.scalable(.6f,1.8f);}
    }
    public static void verify()throws Exception {
        var field=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");field.setAccessible(true);
        var unsafe=(sun.misc.Unsafe)field.get(null);
        World world=(World)unsafe.allocateInstance(World.class);
        world.cache=(Cache)unsafe.allocateInstance(Cache.class);world.cache.column=(Column)unsafe.allocateInstance(Column.class);
        world.border=new WorldBorder();world.cache.column.wallMin=0;world.cache.column.wallMax=8;
        Player p=(Player)unsafe.allocateInstance(Player.class);
        Vec3 origin=new Vec3(4.5,70,.5);
        p.setBoundingBox(p.getDimensions(Pose.STANDING).makeBoundingBox(origin));
        VoidGeometry view=new VoidGeometry(world);
        assert view.inside(p)&&!view.clear(p,origin);
        assert view.clear(p,new Vec3(-.5,70,.5));
        world.cache.column.water=true;world.cache.lookups=0;world.cache.column.reads=0;
        assert !view.inside(p);
        assert world.cache.lookups==world.cache.column.reads:"Each body cell reuses one loaded chunk lookup";
        assert !view.clear(p,origin);world.cache.column.water=false;
        world.cache.missing=true;assert view.inside(p)&&!view.clear(p,origin);world.cache.missing=false;
        assert !view.clear(p,new Vec3(-.5,-70,.5));
        p.world=world;p.origin=origin;
        assert VoidExit.relocate(p,8,null) && p.target.equals(new Vec3(9.5,70,.5)):"stable +X tie";
        p.origin=p.target;p.target=null;
        assert !VoidExit.relocate(p,8,null) && p.target==null:"already clear, even in midair";
        p.origin=origin;
        var air=new Vec3(-.3125,70,.5);
        assert VoidExit.relocate(p,8,new VoidExit.Anchor(world,air)) && p.target.equals(air);
        p.target=null;
        var other=(World)unsafe.allocateInstance(World.class);
        assert VoidExit.relocate(p,8,new VoidExit.Anchor(other,air)) && p.target.x==9.5;
        p.target=null;
        world.cache.column.magma=true;
        assert !view.clear(p,origin) && view.clear(p,origin.add(0,1,0));
        world.cache.column.magma=false;
        world.cache.column.wallMax=100;p.origin=new Vec3(50.5,70,.5);world.cache.column.reads=0;
        assert !VoidExit.relocate(p,30,null) && p.target==null;
        assert world.cache.column.reads==181:"origin plus 180 blocked axis points";
        world.cache.column.floor=true;
        AABB box=p.getDimensions(Pose.STANDING).makeBoundingBox(new Vec3(.5,70,.5));
        assert view.downward(p,box,-.1)==0;
        assert view.downward(p,box,1.2)==1.2; // preserves enhanced jumps through ceilings
        assert Math.abs(view.downward(p,box.move(0,1,0),-1.5)+1)<1e-6;
        assert view.downward(p,box.move(0,2,0),-.5)==-.5;
        world.cache.column.floor=false;
        assert !VoidExit.relocate(p,8,new VoidExit.Anchor(world,air)) && p.target==null:"far anchor cannot bypass depth";
        // An extreme finite movement used to overflow the int-volume check. These must terminate
        // before traversing terrain; normal body cells also reuse one chunk lookup per state.
        world.cache.column.water=true;
        for(AABB extreme:new AABB[]{new AABB(-Double.MAX_VALUE,70,0,Double.MAX_VALUE,72,1),
                new AABB(Double.MAX_VALUE,70,Double.MAX_VALUE,Double.MAX_VALUE,72,Double.MAX_VALUE),
                new AABB(0,-Double.MAX_VALUE,0,1,Double.MAX_VALUE,1),
                new AABB(Integer.MAX_VALUE,70,0,(double)Integer.MAX_VALUE+1,72,1)}){
            p.setBoundingBox(extreme);world.cache.column.reads=0;
            assert view.inside(p)&&world.cache.column.reads==0:"Reject unbounded/wrapping bodies before world reads";
        }
        world.cache.column.reads=0;
        assert view.downward(p,box,-Double.MAX_VALUE)==0;
        assert world.cache.column.reads<=4:"Only the ordinary feet query may run before rejecting the enormous sweep";
        var nativeType=net.minecraft.server.network.ServerGamePacketListenerImpl.class;
        var horizontal=nativeType.getDeclaredMethod("clampHorizontal",double.class);
        var vertical=nativeType.getDeclaredMethod("clampVertical",double.class);
        horizontal.setAccessible(true);vertical.setAccessible(true);
        for(double coordinate:new double[]{-Double.MAX_VALUE,-Double.POSITIVE_INFINITY,-31_000_000,0,71.25,31_000_000,Double.MAX_VALUE,Double.POSITIVE_INFINITY}){
            assert (double)horizontal.invoke(null,coordinate)==Math.max(-30_000_000,Math.min(30_000_000,coordinate));
            assert (double)vertical.invoke(null,coordinate)==Math.max(-20_000_000,Math.min(20_000_000,coordinate));
        }
        String result="PASS void geometry: retained solid floor, original upward velocity, capped falling, no far-anchor escape; real AABB/voxel overlap, air/water/unknown/out-of-height distinctions, single-call exit, stable ties, same-world retrace and foot hazards; extreme finite coordinates/int-loop wrap/volume overflow rejected within read budget; actual native horizontal/vertical clamps verified, no loading API";
        Files.writeString(Path.of("build/test-void-geometry.result.txt"),result+"\n");System.out.println(result);
    }
}
