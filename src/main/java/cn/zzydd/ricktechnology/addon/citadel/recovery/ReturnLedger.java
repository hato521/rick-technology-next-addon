package cn.zzydd.ricktechnology.addon.citadel.recovery;

import cn.zzydd.ricktechnology.addon.citadel.map.ReturnSites;
import cn.zzydd.ricktechnology.addon.citadel.map.ReturnSites.Site;
import cn.zzydd.ricktechnology.addon.parallel.ParallelChunkState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.UUID;

/**
 * ParallelChunkSerializerMixin persists these records in the same NBT as the blocks.
 * The original plaza chunk is the one directory. It points to either a live barrel chunk
 * or the source chunk holding a move in progress. No scan of the forty sites on login.
 * The position, not its list index, identifies a site across catalog reordering.
 */
record ReturnLedger(Site site, UUID id, long placed, long reset, int funded, CompoundTag cargo, BlockPos previous) {
    private static final BlockPos POST = new BlockPos(7, 199, 43);
    static final ChunkPos DIRECTORY = new ChunkPos(POST);
    private static final String INDEX = "citadel_return_source_v2";
    static final String KEY = "citadel_return_barrel_v2";
    // LEGACY_RETURN_BARREL_V1: the original stamp chose a side of the plaza lamp.
    static final String OLD = "citadel_return_barrel_v1";
    private static final Direction[] SIDES = {Direction.SOUTH, Direction.WEST, Direction.EAST, Direction.NORTH};

    boolean legacy() { return site.barrel().equals(POST.relative(site.facing())); }
    boolean moving() { return cargo != null; }

    static ChunkPos source(LevelChunk directory) {
        var state = ParallelChunkState.state(directory);
        if (!state.contains(INDEX)) {
            if (state.contains(KEY)) throw invalid();
            return DIRECTORY;
        }
        if (!state.contains(INDEX, Tag.TAG_LONG)) throw invalid();
        var pos = new ChunkPos(state.getLong(INDEX));
        if (!pos.equals(DIRECTORY) && ReturnSites.all().stream().noneMatch(s -> pos.toLong() == ChunkPos.asLong(s.barrel()))) {
            throw invalid();
        }
        return pos;
    }

    static void point(LevelChunk directory, LevelChunk source) {
        ParallelChunkState.state(directory).putLong(INDEX, source.getPos().toLong());
        directory.setUnsaved(true);
    }

    static ReturnLedger read(LevelChunk chunk) {
        var state = ParallelChunkState.state(chunk);
        if (!state.contains(KEY)) {
            if (!chunk.getPos().equals(DIRECTORY) || state.contains(INDEX)) throw invalid();
            if (!state.contains(OLD)) return null;
            var tag = state.getCompound(OLD);
            validate(tag);
            int side = tag.getInt("side");
            if (!tag.contains("side", Tag.TAG_INT) || side < 0 || side >= SIDES.length) throw invalid();
            Site site = new Site(0, POST.relative(SIDES[side]), SIDES[side]);
            return new ReturnLedger(site, tag.getUUID("id"), tag.getLong("reset"), tag.getLong("reset"),
                tag.getInt("funded"), null, null);
        }
        var tag = state.getCompound(KEY);
        validate(tag);
        if (!tag.contains("site", Tag.TAG_LONG) || !tag.contains("placed", Tag.TAG_LONG)
            || tag.getLong("placed") < tag.getLong("reset") || state.contains(OLD)) throw invalid();
        var site = lookup(tag.getLong("site"));
        CompoundTag cargo = null;
        BlockPos previous = null;
        if (tag.contains("cargo")) {
            if (!tag.contains("cargo", Tag.TAG_COMPOUND)) throw invalid();
            cargo = tag.getCompound("cargo");
            if (tag.contains("previous")) {
                if (!tag.contains("previous", Tag.TAG_LONG)) throw invalid();
                previous = lookup(tag.getLong("previous")).barrel();
            }
        } else if (ChunkPos.asLong(site.barrel()) != chunk.getPos().toLong()) throw invalid();
        return new ReturnLedger(site, tag.getUUID("id"), tag.getLong("placed"), tag.getLong("reset"),
            tag.getInt("funded"), cargo, previous);
    }

    private static Site lookup(long pos) {
        for (Site site : ReturnSites.all()) if (site.barrel().asLong() == pos) return site;
        throw invalid();
    }

    private static void validate(CompoundTag tag) {
        if (!tag.hasUUID("id") || !tag.contains("reset", Tag.TAG_LONG) || tag.getLong("reset") < 0
            || !tag.contains("funded", Tag.TAG_INT) || tag.getInt("funded") < 0) throw invalid();
    }

    private static IllegalStateException invalid() {
        return new IllegalStateException("Invalid Citadel return barrel record");
    }

    static ReturnLedger transfer(ReturnLedger from, Site destination, long epoch, CompoundTag contents) {
        return new ReturnLedger(destination, UUID.randomUUID(), epoch, from == null ? epoch : from.reset,
            from == null ? 0 : from.funded, contents, from == null || from.legacy() ? null :
                from.moving() ? from.previous : from.site.barrel());
    }

    ReturnLedger delivered() { return new ReturnLedger(site, id, placed, reset, funded, null, null); }

    ReturnLedger credit(int amount) { return new ReturnLedger(site, id, placed, placed, amount, null, null); }

    void write(LevelChunk chunk) {
        var tag = new CompoundTag();
        tag.putLong("site", site.barrel().asLong());
        tag.putUUID("id", id);
        tag.putLong("placed", placed);
        tag.putLong("reset", reset);
        tag.putInt("funded", funded);
        if (moving()) {
            tag.put("cargo", cargo);
            if (previous != null) tag.putLong("previous", previous.asLong());
        }
        var state = ParallelChunkState.state(chunk);
        state.remove(OLD);
        state.put(KEY, tag);
        chunk.setUnsaved(true);
    }
}
