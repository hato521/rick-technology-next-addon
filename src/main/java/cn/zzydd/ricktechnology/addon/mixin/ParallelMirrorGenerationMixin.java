package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.ParallelChunkState;
import cn.zzydd.ricktechnology.addon.parallel.WorldMountAdapter;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.chunk.ChunkStatus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Linked: MirrorSourceCapture/ParallelChunkState. An absent source neighbor may generate
 * fresh terrain, but its feature pass must not rewrite an already-copied FULL source chunk.
 * Uses only the native generation region's existing chunk list and an immutable provenance
 * flag; no live-level sampling, ticket, lookup future or source-world access is introduced.
 * Addon macro/resource writes use their own explicit initialization boundary and are unaffected. */
@Mixin(value=WorldGenRegion.class,remap=false)
public abstract class ParallelMirrorGenerationMixin {
    @Inject(method="m_180807_",at=@At("RETURN"),cancellable=true,remap=false)
    private void rtaddon$preserveFrozenNeighbor(BlockPos pos,CallbackInfoReturnable<Boolean> cir) {
        if(!cir.getReturnValueZ())return;
        var region=(WorldGenRegion)(Object)this;
        if(!WorldMountAdapter.owns(region.getLevel()))return;
        int x=pos.getX()>>4,z=pos.getZ()>>4;
        if(region.getCenter().x==x&&region.getCenter().z==z)return;
        var target=region.getChunk(x,z,ChunkStatus.EMPTY,false);
        if(target!=null&&target.getStatus()==ChunkStatus.FULL&&ParallelChunkState.access(target).rtaddon$mirroredTerrain())
            cir.setReturnValue(false);
    }
}
