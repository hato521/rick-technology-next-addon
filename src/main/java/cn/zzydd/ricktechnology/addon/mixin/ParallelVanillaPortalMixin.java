package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.WorldMountAdapter;
import cn.zzydd.ricktechnology.addon.parallel.UniversePortals;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 【主附属】末地门使用同宇宙身份，原版下界门不再被取消。 */
@Mixin(value=EndPortalBlock.class,remap=false)
public abstract class ParallelVanillaPortalMixin {
    @Inject(method="m_7892_",at=@At("HEAD"),cancellable=true,remap=false)
    private void rtaddon$nativePortal(BlockState state,Level level,BlockPos pos,Entity entity,CallbackInfo ci) {
        if(WorldMountAdapter.id(level)==null)return;
        ci.cancel();
        if(level.isClientSide||!entity.canChangeDimensions())return;
        if(net.minecraft.world.phys.shapes.Shapes.joinIsNotEmpty(
                net.minecraft.world.phys.shapes.Shapes.create(entity.getBoundingBox().move(-pos.getX(),-pos.getY(),-pos.getZ())),
                state.getShape(level,pos),net.minecraft.world.phys.shapes.BooleanOp.AND))
            UniversePortals.end(entity,pos);
    }
}
