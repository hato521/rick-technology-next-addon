package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.ChunkPos;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Collections;

/** Linked: MirrorChunkPipeline, ParallelTickMixin, ParallelPlayerTickMixin, UniverseRuntime.
 * Only an explicitly failed addon chunk puts its world here. Normal ticks allocate nothing. */
public final class ParallelRecovery {
    private static final Map<ServerLevel,ParallelChunkUnavailable> FAILED=new IdentityHashMap<>();
    private static final Set<ServerLevel> RECOVERING=Collections.newSetFromMap(new IdentityHashMap<>());
    private ParallelRecovery() {}
    public static ParallelChunkUnavailable failure(ServerLevel level){return FAILED.get(level);}
    public static boolean recovering(ServerLevel level){return RECOVERING.contains(level);}
    public static ParallelChunkUnavailable fail(ServerLevel level,ChunkPos pos,Throwable cause) {
        var typed=ParallelChunkUnavailable.find(cause,level);
        if(typed!=null&&typed.expected())return typed;
        var known=FAILED.get(level);if(known!=null)return known;
        var failure=new ParallelChunkUnavailable(level,pos,cause);FAILED.put(level,failure);
        // Future-only failures may never reach a world/entity tick. Start recovery at detection,
        // not after an unrelated synchronous read happens to throw the same cause.
        RECOVERING.add(level);
        Diagnostics.error("PARALLEL_CHUNK_RECOVERY",cause,"universe",WorldMountAdapter.id(level),"chunk",pos);
        return failure;
    }
    public static boolean handles(ServerLevel level,Throwable thrown) {
        if(!WorldMountAdapter.owns(level))return false;
        var failure=ParallelChunkUnavailable.find(thrown,level);
        if(failure==null)return false;
        if(failure.expected())return true;
        fail(level,failure.position(),failure);
        RECOVERING.add(level);return true;
    }
    public static void returnPlayer(ServerPlayer player) {
        if(!recovering(player.serverLevel()))return;
        // A forced recovery must not penalize the player for a preparation/storage failure.
        ExpeditionService.abandon(player);UniverseTravel.forget(player);player.stopRiding();player.setOnGround(false);
        if(!NativeReturnPoints.returnNow(player)) {
            // Direct command/mod entry may have no addon departure point. Give it a usable
            // native exit instead of retaining the player in a world whose tick was stopped.
            var nativeLevel=player.server.overworld();var spawn=nativeLevel.getSharedSpawnPos();
            player.teleportTo(nativeLevel,spawn.getX()+.5,spawn.getY(),spawn.getZ()+.5,0,0);
        }
        player.displayClientMessage(Component.translatable("message.rick_technology_addon.parallel_recovery"),true);
    }
    public static void tick(MinecraftServer server) {
        if(RECOVERING.isEmpty())return;
        for(var level:List.copyOf(RECOVERING)) {
            if(level.getServer()!=server)continue;
            for(var player:List.copyOf(level.players()))returnPlayer(player);
            UniverseRuntime.get(server).recover(level);
        }
    }
    public static void detach(ServerLevel level){FAILED.remove(level);RECOVERING.remove(level);}
}
