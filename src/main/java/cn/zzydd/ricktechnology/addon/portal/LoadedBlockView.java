/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 反向引用（改接口/语义时同步核对）：
 * {@code portal/EmergencyFall.java}、{@code portal/PingPlacement.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.portal;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import java.util.HashMap;
import java.util.Map;

/** One bounded server-thread lookup. Never requests a chunk or retains a world after the call. */
public abstract class LoadedBlockView implements BlockGetter {
    private final Map<BlockPos,BlockState> states;
    private final int limit;
    int reads;boolean missing;
    protected LoadedBlockView(int limit){this(limit,true);}
    // Height search caches collision layers itself. Do not build a second, unbounded-by-height
    // position map for this path. Ping, emergency and bound destinations keep their snapshots.
    LoadedBlockView(int limit,boolean snapshot) {
        this.limit=limit;
        states=snapshot?new HashMap<>():null;
    }
    protected abstract BlockState readKnown(BlockPos position);
    final BlockState stateIfKnown(BlockPos position) {
        if(++reads>limit)throw new ReadLimit();
        if(states!=null&&states.containsKey(position))return states.get(position);
        BlockState state=isOutsideBuildHeight(position)?Blocks.VOID_AIR.defaultBlockState():readKnown(position);
        if(state==null)missing=true;
        if(states!=null)states.put(position.immutable(),state);
        return state;
    }
    @Override public BlockState getBlockState(BlockPos position) {
        BlockState state=stateIfKnown(position);return state==null?Blocks.BARRIER.defaultBlockState():state;
    }
    @Override public FluidState getFluidState(BlockPos position){return getBlockState(position).getFluidState();}
    @Override public BlockEntity getBlockEntity(BlockPos position){return null;}
    static BlockState known(ServerLevel level,BlockPos position) {
        var chunk=level.getChunkSource().getChunkNow(position.getX()>>4,position.getZ()>>4);
        return chunk==null?null:chunk.getBlockState(position);
    }
    static BlockEntity knownEntity(ServerLevel level,BlockPos position) {
        var chunk=level.getChunkSource().getChunkNow(position.getX()>>4,position.getZ()>>4);
        return chunk==null?null:chunk.getBlockEntities().get(position);
    }
    public static LoadedBlockView loaded(ServerLevel level,int limit) {
        return new LoadedBlockView(limit) {
            @Override protected BlockState readKnown(BlockPos pos){return known(level,pos);}
            @Override public int getHeight(){return level.getHeight();}
            @Override public int getMinBuildHeight(){return level.getMinBuildHeight();}
            @Override public BlockEntity getBlockEntity(BlockPos pos){return knownEntity(level,pos);}
        };
    }
    static final class ReadLimit extends RuntimeException {
        ReadLimit(){super(null,null,false,false);}
    }
}
