/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 反向引用（改接口/语义时同步核对）：
 * {@code phase/VoidExit.java}、{@code phase/VoidMotion.java}、{@code phase/VoidPhase.java}
 * {@code mixin/VoidPlayerMixin.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.phase;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.*;
import net.minecraft.world.phys.shapes.*;

/** Small loaded-only shape queries. Does not shrink the real hitbox or cause chunk generation. */
public final class VoidGeometry implements BlockGetter {
    private final net.minecraft.world.level.Level level;
    private final BlockPos.MutableBlockPos cursor=new BlockPos.MutableBlockPos();
    public VoidGeometry(net.minecraft.world.level.Level level){this.level=level;}
    private net.minecraft.world.level.chunk.LevelChunk chunk(int x,int z){
        if(level instanceof ServerLevel server)return server.getChunkSource().getChunkNow(x,z);
        return (net.minecraft.world.level.chunk.LevelChunk)level.getChunkSource().getChunk(x,z,net.minecraft.world.level.chunk.ChunkStatus.FULL,false);
    }
    /** Keep real floor collision even while the upper body intersects a wall. No entity collisions. */
    public double downward(net.minecraft.world.entity.player.Player p,net.minecraft.world.phys.AABB box,double dy){
        if(dy>=0)return dy;
        // A ladder is usable in either direction; it never grants downward travel through solid ground.
        AABB feet=new AABB(box.minX+1e-5,box.minY-.001,box.minZ+1e-5,box.maxX-1e-5,box.minY,box.maxZ-1e-5);
        if(!p.onClimbable()&&overlaps(feet,false))return 0;
        AABB sweep=box.expandTowards(0,dy,0);
        int minX=(int)Math.floor(sweep.minX),maxX=(int)Math.floor(sweep.maxX);
        int minY=(int)Math.floor(sweep.minY),maxY=(int)Math.floor(box.minY);
        int minZ=(int)Math.floor(sweep.minZ),maxZ=(int)Math.floor(sweep.maxZ);
        if(!bounded(minX,minY,minZ,maxX,maxY,maxZ,128))return 0;
        for(int x=minX;x<=maxX;x++)for(int y=minY;y<=maxY;y++)for(int z=minZ;z<=maxZ;z++){
            cursor.set(x,y,z);
            VoxelShape shape=getBlockState(cursor).getCollisionShape(this,cursor,CollisionContext.empty());
            if(!shape.isEmpty())dy=shape.move(x,y,z).collide(net.minecraft.core.Direction.Axis.Y,box,dy);
        }
        return dy;
    }
    @Override public int getHeight(){return level.getHeight();}
    @Override public int getMinBuildHeight(){return level.getMinBuildHeight();}
    @Override public BlockState getBlockState(BlockPos pos){
        if(isOutsideBuildHeight(pos))return Blocks.VOID_AIR.defaultBlockState();
        var chunk=chunk(pos.getX()>>4,pos.getZ()>>4);
        return chunk==null?Blocks.BARRIER.defaultBlockState():chunk.getBlockState(pos);
    }
    @Override public FluidState getFluidState(BlockPos pos){return getBlockState(pos).getFluidState();}
    @Override public BlockEntity getBlockEntity(BlockPos pos){
        var chunk=chunk(pos.getX()>>4,pos.getZ()>>4);
        return chunk==null?null:chunk.getBlockEntities().get(pos);
    }
    public boolean inside(net.minecraft.world.entity.player.Player player){return overlaps(player.getBoundingBox().deflate(1e-5),false);}
    /** Only while a heat event is latched. Reuse the loaded-only geometry budget, including feet on magma. */
    boolean touchesHeat(ServerPlayer player){
        AABB box=player.getBoundingBox().deflate(1e-5);
        int x0=(int)Math.floor(box.minX), y0=(int)Math.floor(box.minY-.08), z0=(int)Math.floor(box.minZ);
        int x1=(int)Math.floor(box.maxX), y1=(int)Math.floor(box.maxY), z1=(int)Math.floor(box.maxZ);
        if(!bounded(x0,y0,z0,x1,y1,z1,64))return true;
        for(int x=x0;x<=x1;x++)for(int z=z0;z<=z1;z++){
            var loaded=chunk(x>>4,z>>4);
            if(loaded==null)return true;
            for(int y=y0;y<=y1;y++){
                BlockState state=loaded.getBlockState(cursor.set(x,y,z));
                if(state.is(BlockTags.FIRE)||state.is(Blocks.MAGMA_BLOCK)
                        ||net.minecraft.world.level.block.CampfireBlock.isLitCampfire(state))return true;
            }
        }
        return false;
    }
    public boolean insideAt(net.minecraft.world.entity.player.Player p,Vec3 at){return overlaps(p.getBoundingBox().move(at.subtract(p.position())).deflate(1e-5),false);}
    public boolean clear(net.minecraft.world.entity.player.Player player,Vec3 at,boolean floor){
        AABB box=player.getDimensions(Pose.STANDING).makeBoundingBox(at).deflate(1e-5);
        if(box.minY<getMinBuildHeight()||box.maxY>level.getMaxBuildHeight()||!level.getWorldBorder().isWithinBounds(box))return false;
        if(overlaps(box,true))return false;
        return !floor||overlaps(box.move(0,-0.08,0),false);
    }
    private boolean overlaps(AABB box,boolean unsafeMaterials){
        int minX=(int)Math.floor(box.minX),minY=(int)Math.floor(box.minY),minZ=(int)Math.floor(box.minZ);
        int maxX=(int)Math.floor(box.maxX),maxY=(int)Math.floor(box.maxY),maxZ=(int)Math.floor(box.maxZ);
        if(!bounded(minX,minY,minZ,maxX,maxY,maxZ,64))return true;
        VoxelShape body=Shapes.create(box);
        for(int x=minX;x<=maxX;x++)for(int y=minY;y<=maxY;y++)for(int z=minZ;z<=maxZ;z++) {
            cursor.set(x,y,z);
            boolean outside=isOutsideBuildHeight(cursor);
            var loaded=outside?null:chunk(x>>4,z>>4);
            if(!outside&&loaded==null)return true;
            // Reuse the already checked native chunk: the previous getBlockState(cursor) call
            // repeated this same getChunkNow lookup for every body cell.
            BlockState state=outside?Blocks.VOID_AIR.defaultBlockState():loaded.getBlockState(cursor);
            if(unsafeMaterials&&(!state.getFluidState().isEmpty()||hazard(state)))return true;
            VoxelShape shape=state.getCollisionShape(this,cursor,CollisionContext.empty());
            if(!shape.isEmpty()&&Shapes.joinIsNotEmpty(shape.move(x,y,z),body,BooleanOp.AND))return true;
        }
        if(unsafeMaterials) {
            cursor.set((box.minX+box.maxX)/2,box.minY-0.08,(box.minZ+box.maxZ)/2);
            if(hazard(getBlockState(cursor)))return true;
        }
        return false;
    }
    private static boolean bounded(int minX,int minY,int minZ,int maxX,int maxY,int maxZ,int budget){
        long x=(long)maxX-minX+1,y=(long)maxY-minY+1,z=(long)maxZ-minZ+1;
        // Limit each factor before multiplication; also stop the inclusive int loops wrapping.
        return maxX<Integer.MAX_VALUE&&maxY<Integer.MAX_VALUE&&maxZ<Integer.MAX_VALUE
            &&x>0&&y>0&&z>0&&x<=budget&&y<=budget&&z<=budget&&x*y*z<=budget;
    }
    private static boolean hazard(BlockState s){
        return s.is(BlockTags.FIRE)||s.is(Blocks.CACTUS)||s.is(Blocks.MAGMA_BLOCK)||s.is(Blocks.POWDER_SNOW)
            ||s.is(Blocks.SWEET_BERRY_BUSH)||s.is(Blocks.WITHER_ROSE);
    }
}
