package cn.zzydd.ricktechnology.addon.citadel.recovery;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import net.minecraft.world.level.chunk.storage.IOWorker;
import net.minecraft.world.ticks.LevelChunkTicks;

import java.util.BitSet;
import java.util.concurrent.CompletableFuture;

final class RecoveryBlocks {
    private enum Step { CLEAR_TICKS, STRUCTURE, FLUIDS, UPDATES, VERIFY, SAVE, DONE }

    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;
    private static final Direction[] DIRECTIONS = Direction.values();

    private final CitadelRecovery owner;
    private final ServerLevel city;
    private final RecoveryData data;
    private final LevelChunk chunk;
    private final ChunkPos chunkPos;
    private final CitadelRecovery.Template template;
    private final BitSet cells;
    private final BitSet late;
    private final BitSet changed = new BitSet();
    private final BitSet fluid = new BitSet();
    private final BlockPos.MutableBlockPos position = new BlockPos.MutableBlockPos();
    private final int minY;
    private final int limit;
    private Step step = Step.CLEAR_TICKS;
    private int cursor;
    private long settlingUntil;
    private boolean ticksChanged;
    private CompletableFuture<Void> save;

    RecoveryBlocks(CitadelRecovery owner, ServerLevel city, RecoveryData data, LevelChunk chunk,
                   CitadelRecovery.Template template, BitSet cells, BitSet late) {
        this.owner = owner;
        this.city = city;
        this.data = data;
        this.chunk = chunk;
        chunkPos = chunk.getPos();
        this.template = template;
        this.cells = cells;
        this.late = late;
        minY = city.getMinBuildHeight();
        limit = city.getHeight() * 256;
        if (cells != null && cells.length() > limit) throw new IllegalStateException("Bad recovery cell in " + chunkPos);
    }

    String stage() { return step == Step.SAVE ? "save" : "repair"; }

    boolean tick(RecoveryWork.Budget budget) {
        while (budget.available()) {
            switch (step) {
                case CLEAR_TICKS -> {
                    clearTicks();
                    next(Step.STRUCTURE);
                    budget.spend(128);
                }
                case STRUCTURE -> structure(budget);
                case FLUIDS -> {
                    int index = fluid.nextSetBit(cursor);
                    if (index < 0) { next(Step.UPDATES); continue; }
                    cursor = index + 1;
                    BlockPos pos = place(index);
                    write(pos, target(index));
                    budget.spend(32);
                }
                case UPDATES -> {
                    int index = changed.nextSetBit(cursor);
                    if (index < 0) {
                        next(Step.VERIFY);
                        settlingUntil = city.getGameTime() + (fluid.isEmpty() ? 2 : 8);
                        continue;
                    }
                    if (!neighborsLoaded()) return false;
                    cursor = index + 1;
                    BlockPos pos = place(index);
                    city.updateNeighborsAt(pos, chunk.getBlockState(pos).getBlock());
                    if (fluid.get(index) || nearFluid(pos)) {
                        scheduleFluid(pos);
                        for (Direction direction : DIRECTIONS) scheduleFluid(pos.relative(direction));
                    }
                    budget.spend(32);
                }
                case VERIFY -> {
                    if (!changed.isEmpty() && (city.getGameTime() < settlingUntil || city.getLightEngine().hasLightWork())) return false;
                    int index = changed.nextSetBit(cursor);
                    if (index < 0) { next(Step.SAVE); continue; }
                    cursor = index + 1;
                    BlockPos pos = place(index);
                    if (!late.get(index) && (chunk.getBlockState(pos) != target(index) || chunk.getBlockEntities().containsKey(pos))) {
                        throw new IllegalStateException("Citadel template verification failed at " + pos);
                    }
                    budget.spend(1);
                }
                case SAVE -> {
                    if (changed.isEmpty() && !ticksChanged) { next(Step.DONE); continue; }
                    if (save == null) {
                        if (!(city.getChunkSource().chunkScanner() instanceof IOWorker storage)) {
                            throw new IllegalStateException("Citadel world lacks its native region worker");
                        }
                        save = storage.store(chunkPos, ChunkSerializer.write(city, chunk))
                            .thenCompose(ignored -> storage.synchronize(true));
                        budget.spend(1024);
                        return false;
                    }
                    if (!save.isDone()) return false;
                    save.join();
                    next(Step.DONE);
                }
                case DONE -> { return true; }
            }
        }
        return step == Step.DONE;
    }

    private void structure(RecoveryWork.Budget budget) {
        int index = cells == null ? cursor : cells.nextSetBit(cursor);
        if (index < 0 || index >= limit) { next(Step.FLUIDS); return; }
        if (cells == null && (index & 4095) == 0 && chunk.getSection(index >>> 12).hasOnlyAir()
            && !template.hasSection((minY + (index >>> 8)) >> 4)) {
            cursor += 4096;
            budget.spend(1);
            return;
        }
        cursor = index + 1;
        BlockPos pos = place(index);
        BlockState actual = chunk.getBlockState(pos);
        BlockState expected = target(index);
        boolean hasEntity = chunk.getBlockEntities().containsKey(pos);
        if (actual == expected && !hasEntity) { budget.spend(1); return; }
        changed.set(index);
        data.changed = true;
        data.setDirty();
        if (!expected.getFluidState().isEmpty()) {
            fluid.set(index);
            if (expected.hasProperty(BlockStateProperties.WATERLOGGED)) {
                write(pos, expected.setValue(BlockStateProperties.WATERLOGGED, false));
            } else if (expected.getBlock() instanceof LiquidBlock) {
                write(pos, Blocks.AIR.defaultBlockState());
            } else write(pos, expected);
        } else {
            if (!actual.getFluidState().isEmpty()) fluid.set(index);
            write(pos, expected);
        }
        budget.spend(32);
    }

    private BlockPos place(int index) {
        return position.set(chunkPos.getMinBlockX() + (index & 15), minY + (index >>> 8),
            chunkPos.getMinBlockZ() + ((index >>> 4) & 15));
    }

    private BlockState target(int index) { return template.state(index & 15, minY + (index >>> 8), (index >>> 4) & 15); }

    private void write(BlockPos pos, BlockState expected) {
        BlockState actual = chunk.getBlockState(pos);
        if (actual.hasBlockEntity() || chunk.getBlockEntities().containsKey(pos)) {
            chunk.removeBlockEntity(pos);
            chunk.setUnsaved(true);
        }
        if (actual != expected) owner.replace(city, pos, actual, expected, FLAGS);
    }

    private void clearTicks() {
        if (chunk.getBlockTicks() instanceof LevelChunkTicks<?> blocks) {
            int count = blocks.count();
            blocks.removeIf(scheduled -> affected(scheduled.pos()));
            ticksChanged |= count != blocks.count();
        }
        if (chunk.getFluidTicks() instanceof LevelChunkTicks<?> fluids) {
            int count = fluids.count();
            fluids.removeIf(scheduled -> affected(scheduled.pos()));
            ticksChanged |= count != fluids.count();
        }
        if (ticksChanged) chunk.setUnsaved(true);
    }

    private boolean affected(BlockPos pos) {
        if (cells == null) return true;
        int index = CitadelRecovery.cell(city, pos);
        return cells.get(index) || index >= 256 && cells.get(index - 256) || cells.get(index + 256)
            || (index & 15) != 0 && cells.get(index - 1) || (index & 15) != 15 && cells.get(index + 1)
            || ((index >>> 4) & 15) != 0 && cells.get(index - 16) || ((index >>> 4) & 15) != 15 && cells.get(index + 16);
    }

    private boolean neighborsLoaded() {
        for (int deltaX = -1; deltaX <= 1; deltaX++) {
            for (int deltaZ = -1; deltaZ <= 1; deltaZ++) {
                if (city.getChunkSource().getChunkNow(chunkPos.x + deltaX, chunkPos.z + deltaZ) == null) return false;
            }
        }
        return true;
    }

    private boolean nearFluid(BlockPos pos) {
        for (Direction direction : DIRECTIONS) {
            if (!city.getFluidState(pos.relative(direction)).isEmpty()) return true;
        }
        return false;
    }

    private void scheduleFluid(BlockPos pos) {
        var existing = city.getFluidState(pos);
        if (!existing.isEmpty()) city.scheduleTick(pos, existing.getType(), existing.getType().getTickDelay(city));
    }

    private void next(Step next) {
        step = next;
        cursor = 0;
    }
}
