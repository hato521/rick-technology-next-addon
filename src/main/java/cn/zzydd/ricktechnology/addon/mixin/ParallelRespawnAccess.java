package cn.zzydd.ricktechnology.addon.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Only UniverseRespawns installs the active view; normal binding still goes through the native setter. */
@Mixin(value = ServerPlayer.class, remap = false)
public interface ParallelRespawnAccess {
    @Accessor("f_8935_") void rtaddon$respawnDimension(ResourceKey<Level> value);
    @Accessor("f_8936_") void rtaddon$respawnPosition(BlockPos value);
    @Accessor("f_8938_") void rtaddon$respawnAngle(float value);
    @Accessor("f_8937_") void rtaddon$respawnForced(boolean value);
    @Accessor("f_8928_") boolean rtaddon$seenCredits();
    @Accessor("f_8928_") void rtaddon$seenCredits(boolean value);
    @Accessor("f_8927_") void rtaddon$changingDimension(boolean value);
}
