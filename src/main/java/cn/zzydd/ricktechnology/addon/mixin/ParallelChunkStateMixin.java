package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.ParallelChunkState;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(value=ChunkAccess.class,remap=false)
public abstract class ParallelChunkStateMixin implements ParallelChunkState {
    @Unique private CompoundTag rtaddon$parallelState=new CompoundTag();
    @Unique private volatile boolean rtaddon$mirroredTerrain;
    public CompoundTag rtaddon$parallelState(){return rtaddon$parallelState;}
    public void rtaddon$parallelState(CompoundTag state){
        rtaddon$parallelState=state;rtaddon$mirroredTerrain=state.getBoolean("mirrored");
    }
    public boolean rtaddon$mirroredTerrain(){return rtaddon$mirroredTerrain;}
}
