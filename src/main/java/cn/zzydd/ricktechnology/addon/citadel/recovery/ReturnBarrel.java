package cn.zzydd.ricktechnology.addon.citadel.recovery;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.citadel.trade.PassagePrices;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

import java.lang.ref.WeakReference;

/** One shared fare per successful structural reset. No player action or packet can request a move. */
final class ReturnBarrel {
    private ReturnLedger active;
    private ReturnMove job;
    private WeakReference<LevelChunk> seen = new WeakReference<>(null);
    private double multiplier;
    private boolean full, requested;
    private long retryAt;

    void pause() {
        if (job != null) {
            job.close();
            job = null;
            active = null;
            requested = true;
        }
    }

    void repaired(boolean reset) {
        seen.clear();
        if (reset) {
            active = null;
            requested = true;
        }
        retryAt = 0;
    }

    private static LevelChunk loaded(ServerLevel city, BlockPos pos) {
        return city.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
    }

    void tick(CitadelRecovery owner, ServerLevel city, RecoveryData data) {
        long now = city.getGameTime();
        if (job == null && now < retryAt) return;
        if (job == null && !requested && now % 10 != 0) return;
        try {
            if (job == null) {
                if (active == null && !requested && city.players().isEmpty()
                    && city.getChunkSource().getChunkNow(ReturnLedger.DIRECTORY.x, ReturnLedger.DIRECTORY.z) == null) return;
                if (active != null) {
                    var chunk = loaded(city, active.site().barrel());
                    double price = AddonConfig.citadel().tradePriceMultiplier();
                    if (!requested && multiplier == price && (chunk == null || seen.get() == chunk)) return;
                    if (chunk != null && ReturnPlacement.complete(chunk, active)) {
                        maintain(chunk, active);
                        return;
                    }
                }
                job = new ReturnMove(city);
            }
            if (!job.tick(owner, data)) return;
            active = job.result();
            requested = false;
            if (job.retry()) retryAt = now + 200;
            if (active != null) {
                if (active.placed() < data.barrelReset) {
                    // A restart may resume a previous transfer before the next reset. Finish that
                    // delivery exactly once, then move for the newer epoch without funding here.
                    job.close();
                    job = null;
                    repaired(true);
                    return;
                }
                if (active.placed() > data.barrelReset) {
                    // Region I/O completed before the global recovery save in a previous process.
                    data.barrelReset = active.placed();
                    data.setDirty();
                }
                var chunk = loaded(city, active.site().barrel());
                if (chunk != null) {
                    if (!job.retry() && ReturnPlacement.complete(chunk, active)) maintain(chunk, active);
                    else {
                        multiplier = AddonConfig.citadel().tradePriceMultiplier();
                        seen = new WeakReference<>(chunk);
                    }
                }
            }
            job.close();
            job = null;
        } catch (RuntimeException problem) {
            pause();
            requested = false;
            retryAt = now + 1200;
            Diagnostics.error("CITADEL_RETURN_BARREL_FAILED", problem);
        }
    }

    private void maintain(LevelChunk chunk, ReturnLedger record) {
        var barrel = ReturnPlacement.owned(chunk, record);
        if (barrel == null) return;
        multiplier = AddonConfig.citadel().tradePriceMultiplier();
        var result = ReturnPlacement.fund(chunk, record, barrel, PassagePrices.worstIron());
        full = result == null;
        if (!full) active = result;
        seen = new WeakReference<>(chunk);
    }

    boolean lidChanged(ServerLevel city, BlockPos pos, BlockState before, BlockState after) {
        if (!before.is(Blocks.BARREL) || !after.is(Blocks.BARREL) || before.cycle(BarrelBlock.OPEN) != after) return false;
        var chunk = loaded(city, pos);
        if (chunk == null || !ReturnPlacement.protectedOverlay(chunk, pos, after)) return false;
        if (full && !after.getValue(BarrelBlock.OPEN)) seen.clear();
        return true;
    }
}
