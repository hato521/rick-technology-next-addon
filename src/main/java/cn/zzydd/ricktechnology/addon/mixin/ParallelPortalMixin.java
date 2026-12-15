package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.*;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.datafixers.util.Either;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import java.util.concurrent.CompletableFuture;

/** 【本体】仅在门实体时钟遇到平行世界的已知地形故障时转交 ParallelRecovery。 */
@Mixin(targets="cn.zzydd.mcmod.rick_technology.portal.PortalPairService",remap=false)
public abstract class ParallelPortalMixin {
    /** Core portal lifecycle runs outside ServerLevel.tick; handle only our typed terrain failure. */
    @WrapOperation(method="tickPortals",at=@At(value="INVOKE",target="Lcn/zzydd/mcmod/rick_technology/portal/PortalEntity;tickServerLifecycle()V"),remap=false)
    private static void rtaddon$portalTick(cn.zzydd.mcmod.rick_technology.portal.PortalEntity portal,Operation<Void> original) {
        try{original.call(portal);}
        catch(RuntimeException failure) {
            for(Throwable cause=failure;cause!=null;cause=cause.getCause()) {
                if(cause instanceof ParallelChunkUnavailable unavailable&&ParallelRecovery.handles(unavailable.level(),failure))return;
                if(cause.getCause()==cause)break;
            }
            throw failure;
        }
    }
}
