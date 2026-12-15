package cn.zzydd.ricktechnology.addon.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.common.util.ITeleporter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(value = Entity.class, remap = false)
public interface ParallelPortalEntityAccess {
    @Accessor("f_19819_") BlockPos rtaddon$portalEntrance();
    /** Forge-only overload, verified against the actual 47.4.27 Entity binary rather than a compile stub. */
    @Invoker(value = "changeDimension", remap = false)
    Entity rtaddon$changeDimension(ServerLevel target, ITeleporter teleporter);
}
