package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.end.ParallelEndAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.dimension.end.DragonRespawnAnimation;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Linked: ParallelEndService/ParallelEndArena. No override of vanilla combat/XP. */
@Mixin(value = EndDragonFight.class, remap = false)
public interface ParallelEndFightMixin extends ParallelEndAccess.Fight {
    @Accessor(value = "f_64073_", remap = false)
    DragonRespawnAnimation rtaddon$endRespawnStage();
    @Invoker(value = "m_64093_", remap = false)
    void rtaddon$endPortal(boolean open);
    @Invoker(value = "m_64089_", remap = false)
    void rtaddon$endGateway(BlockPos position);
}
