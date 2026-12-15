/** 【主附属】物理方块容器来源随原生NBT保存，不更改库存。 */
package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.ContainerProvenance;
import cn.zzydd.ricktechnology.addon.parallel.ContainerProvenanceAccess;
import cn.zzydd.ricktechnology.addon.parallel.ParallelRuinLoot;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value=BlockEntity.class,remap=false)
public abstract class ContainerProvenanceMixin implements ContainerProvenanceAccess {
    @Unique private byte rtaddon$origin;
    public byte rtaddon$containerOrigin(){return rtaddon$origin;}
    public void rtaddon$containerOrigin(byte value){rtaddon$origin=value;}
    @Inject(method="m_142466_",at=@At("HEAD"),remap=false)
    private void rtaddon$readOrigin(CompoundTag data,CallbackInfo ci){
        rtaddon$origin=data.getByte(ContainerProvenance.KEY);ParallelRuinLoot.restoreLegacy(data);
    }
    @Inject(method="m_187482_",at=@At("RETURN"),remap=false)
    private void rtaddon$saveOrigin(CallbackInfoReturnable<CompoundTag> ci){
        if(rtaddon$origin!=0)ci.getReturnValue().putByte(ContainerProvenance.KEY,rtaddon$origin);
    }
    @Inject(method="m_155241_",at=@At("RETURN"),remap=false)
    private static void rtaddon$restoreOrigin(BlockPos pos,BlockState state,CompoundTag data,CallbackInfoReturnable<BlockEntity> ci){
        if(ci.getReturnValue() instanceof ContainerProvenanceAccess access)access.rtaddon$containerOrigin(data.getByte(ContainerProvenance.KEY));
    }
}
