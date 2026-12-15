package cn.zzydd.ricktechnology.addon.parallel.end;

import cn.zzydd.ricktechnology.addon.parallel.UniverseCatalog.Kind;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Real Mojmap/Forge classes, not API stubs. Does not claim a running Forge server. */
public final class ParallelEndPlanTest {
    private static final UUID SOURCE = UUID.fromString("83df6829-4fe7-4dd3-8a53-aa329745cd14");
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        for (Kind kind : List.of(Kind.MIRROR, Kind.SAME_SEED_FRESH)) {
            var initial = ParallelEndPlan.normalize(kind, 42, data(false, false, List.of(8, 2, 6)), false, false);
            check(!initial.fight().dragonKilled() && !initial.fight().previouslyKilled(), "first XP branch");
            check(initial.fight().dragonUUID().isEmpty(), "source UUID never inherited");
            check(!initial.fight().needsStateScanning(), "native scan must not overwrite history");
            var killed = ParallelEndPlan.normalize(kind, 42, data(true, true, List.of(8, 2, 6)), false, false);
            check(killed.fight().dragonKilled() && killed.fight().previouslyKilled(), "no free dragon");
            var active = ParallelEndPlan.normalize(kind, 42, data(false, true, List.of(8, 2, 6)), false, false);
            check(!active.fight().dragonKilled() && active.fight().previouslyKilled(), "subsequent XP branch");
            var dying = ParallelEndPlan.normalize(kind, 42, data(false, false, List.of(8, 2, 6)), false, true);
            check(dying.fight().dragonKilled() && dying.fight().previouslyKilled(), "death normalized");
            check(dying.fight().gateways().orElseThrow().equals(List.of(8, 2)), "pop LAST remaining gateway");
            check(dying.deathGateway().orElseThrow() == 6, "exactly one pending gateway");
            check(!dying.regenerateSpikes(), "death cannot repair pillars");
            var respawning = ParallelEndPlan.normalize(kind, 42, data(true, true, List.of(8, 2)), true, false);
            check(!respawning.fight().dragonKilled() && respawning.fight().previouslyKilled(), "stable live dragon");
            check(respawning.regenerateSpikes() && !respawning.fight().isRespawning(), "no ritual replay");
            check(respawning.fight().gateways().orElseThrow().equals(List.of(8, 2)), "revival consumes no gateway");
            check(ParallelEndPlan.read(dying.write()).equals(dying), "plan persistence");
        }
        var different = ParallelEndPlan.normalize(Kind.DIFFERENT_SEED, 42,
            data(true, true, List.of()), true, true);
        check(!different.fight().previouslyKilled() && !different.fight().dragonKilled(), "different ignores source");
        check(different.fight().gateways().orElseThrow().size() == 20, "new gateway sequence");
        var exhausted = ParallelEndPlan.normalize(Kind.MIRROR, 42, data(false, true, List.of()), false, true);
        check(exhausted.deathGateway().isEmpty(), "no twenty-first gateway");
        var mirror = ParallelEndPlan.normalize(Kind.MIRROR, 42, data(true, true, List.of(1, 2)), false, false);
        check(mirror.gatewaysToPlace().isEmpty(), "removed mirror gateways stay removed");
        var fresh = ParallelEndPlan.normalize(Kind.SAME_SEED_FRESH, 42, data(true, true, List.of(1, 2)), false, false);
        check(fresh.gatewaysToPlace().size() == 18 && !fresh.gatewaysToPlace().contains(1), "fresh complement, not remaining");
        expectFailure(() -> ParallelEndPlan.normalize(Kind.MIRROR, 42, data(false, false, List.of(1, 1)), false, false));
        expectFailure(() -> ParallelEndPlan.normalize(Kind.MIRROR, 42, data(false, false, List.of(20)), false, false));
        CompoundTag corrupt = mirror.write(); corrupt.remove("Fight");
        expectFailure(() -> ParallelEndPlan.read(corrupt));
        System.out.println("PASS PARALLEL_END_PLAN_PASS");
    }
    private static EndDragonFight.Data data(boolean killed, boolean previous, List<Integer> remaining) {
        return new EndDragonFight.Data(true, killed, previous, false, Optional.of(SOURCE),
            Optional.of(new BlockPos(0, 64, 0)), Optional.of(remaining));
    }
    static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    private static void expectFailure(Runnable call) {
        try { call.run(); } catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("invalid state accepted");
    }
}
