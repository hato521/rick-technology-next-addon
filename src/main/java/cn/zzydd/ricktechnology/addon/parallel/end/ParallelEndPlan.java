package cn.zzydd.ricktechnology.addon.parallel.end;

import cn.zzydd.ricktechnology.addon.parallel.UniverseCatalog.Kind;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;

/** Immutable first-prepare policy. No XP, kill callbacks, entity cloning or source mutation. */
public record ParallelEndPlan(Kind kind, EndDragonFight.Data fight, boolean regenerateSpikes,
                              Optional<Integer> deathGateway) {
    public ParallelEndPlan {
        var remaining = fight.gateways().orElseThrow(() -> new IllegalArgumentException("Missing gateway sequence"));
        validateGateways(remaining);
        fight = new EndDragonFight.Data(fight.needsStateScanning(), fight.dragonKilled(), fight.previouslyKilled(),
            fight.isRespawning(), fight.dragonUUID(), fight.exitPortalLocation(), Optional.of(List.copyOf(remaining)));
        deathGateway.ifPresent(index -> {
            if (index < 0 || index >= 20 || remaining.contains(index))
                throw new IllegalArgumentException("Invalid normalized death gateway");
        });
    }

    public static ParallelEndPlan normalize(Kind kind, long seed, EndDragonFight.Data source,
                                            boolean ritual, boolean dying) {
        if (kind == Kind.DIFFERENT_SEED) {
            source = EndDragonFight.Data.DEFAULT;
            ritual = false;
            dying = false;
        }
        var remaining = new ArrayList<>(source.gateways().orElseGet(() -> initialGateways(seed)));
        validateGateways(remaining);
        Optional<Integer> death = Optional.empty();
        // A dying dragon is already a completed kill in the target, never an XP/egg payout.
        if (dying && !remaining.isEmpty()) death = Optional.of(remaining.remove(remaining.size() - 1));
        boolean killed = dying || (!ritual && source.dragonKilled());
        boolean previous = dying || ritual || source.previouslyKilled();
        var fight = new EndDragonFight.Data(false, killed, previous, false, Optional.empty(),
            source.exitPortalLocation(), Optional.of(remaining));
        return new ParallelEndPlan(kind, fight, ritual && !dying, death);
    }

    /** Vanilla 1.20.1 uses Util.shuffle + RandomSource, not java.util.Collections.shuffle. */
    public static List<Integer> initialGateways(long seed) {
        ObjectArrayList<Integer> values = new ObjectArrayList<>();
        for (int i = 0; i < 20; i++) values.add(i);
        Util.shuffle(values, RandomSource.create(seed));
        return List.copyOf(values);
    }

    public List<Integer> gatewaysToPlace() {
        if (kind == Kind.MIRROR) return deathGateway.map(List::of).orElseGet(List::of);
        List<Integer> placed = new ArrayList<>();
        for (int i = 0; i < 20; i++) if (!fight.gateways().orElseThrow().contains(i)) placed.add(i);
        return List.copyOf(placed);
    }

    public static BlockPos gatewayPosition(int index) {
        if (index < 0 || index >= 20) throw new IllegalArgumentException("Gateway out of range");
        double angle = 2 * (-Math.PI + (Math.PI / 20) * index);
        return new BlockPos((int)Math.floor(96 * Math.cos(angle)), 75, (int)Math.floor(96 * Math.sin(angle)));
    }

    public CompoundTag write() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Schema", 1);
        tag.putString("Kind", kind.name());
        tag.put("Fight", encode(fight));
        tag.putBoolean("RegenerateSpikes", regenerateSpikes);
        deathGateway.ifPresent(value -> tag.putInt("DeathGateway", value));
        return tag;
    }

    public static ParallelEndPlan read(CompoundTag tag) {
        if (tag.getInt("Schema") != 1 || !tag.contains("Fight", Tag.TAG_COMPOUND))
            throw new IllegalArgumentException("Invalid End initialization plan");
        return new ParallelEndPlan(Kind.valueOf(tag.getString("Kind")), decode(tag.getCompound("Fight")),
            tag.getBoolean("RegenerateSpikes"),
            tag.contains("DeathGateway", Tag.TAG_INT) ? Optional.of(tag.getInt("DeathGateway")) : Optional.empty());
    }

    public static Tag encode(EndDragonFight.Data data) {
        CompoundTag tag = (CompoundTag)EndDragonFight.Data.CODEC.encodeStart(NbtOps.INSTANCE, data).getOrThrow(false,
            message -> { throw new IllegalArgumentException(message); });
        tag.putBoolean("NeedsStateScanning", data.needsStateScanning());
        tag.putBoolean("DragonKilled", data.dragonKilled());
        tag.putBoolean("PreviouslyKilled", data.previouslyKilled());
        tag.putBoolean("IsRespawning", data.isRespawning());
        return tag;
    }

    public static EndDragonFight.Data decode(CompoundTag tag) {
        // The vanilla codec has lenient defaults. Our files must not silently become a fresh fight.
        for (String key : List.of("NeedsStateScanning", "DragonKilled", "PreviouslyKilled", "IsRespawning"))
            if (!tag.contains(key, Tag.TAG_BYTE)) throw new IllegalArgumentException("Missing End field " + key);
        var result = EndDragonFight.Data.CODEC.parse(NbtOps.INSTANCE, tag).getOrThrow(false,
            message -> { throw new IllegalArgumentException(message); });
        result.gateways().ifPresent(ParallelEndPlan::validateGateways);
        return result;
    }

    private static void validateGateways(List<Integer> values) {
        if (values.size() > 20 || new HashSet<>(values).size() != values.size()
                || values.stream().anyMatch(value -> value == null || value < 0 || value >= 20))
            throw new IllegalArgumentException("Invalid remaining gateway sequence");
    }
}
