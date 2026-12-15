package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.parallel.end.ParallelEndAccess;
import cn.zzydd.ricktechnology.addon.parallel.end.ParallelEndService;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingExperienceDropEvent;
import net.minecraftforge.event.level.ChunkDataEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static cn.zzydd.ricktechnology.addon.parallel.ParallelEndProbeSupport.*;

/**
 * Register run(server) in the separate ParallelProbeMod. All helpers stay in the parallel root package
 * because prepare_parallel_probe.py copies only that package. Requires -Dparallel.endDisposable=true.
 * Run twice on the SAME disposable save with -Dparallel.endId=batch (optional endPhase=initial/restart).
 * First run exercises real target bootstrap/death/save; second verifies persisted UUID/history/terrain
 * in a different JVM. INITIAL_PASS is NOT restart evidence. Never use a player's game save.
 */
public final class ParallelEndRuntimeProbe {
    private static final UUID PROCESS = UUID.randomUUID();
    private static final BlockPos EDIT = new BlockPos(12, 90, 12);
    private ParallelEndRuntimeProbe() {}

    public static CompletableFuture<Void> run(MinecraftServer server) {
        try {
            WorldMountAdapter.requireServerThread(server);
            require(Boolean.getBoolean("parallel.endDisposable"),
                "explicit disposable-save opt-in required: -Dparallel.endDisposable=true");
            require(server.getPlayerList().getPlayerCount() == 0, "no real players may be connected");
            return new Suite(server).run();
        } catch (Throwable error) { return CompletableFuture.failedFuture(error); }
    }

    private enum Scenario {
        FIRST(UniverseCatalog.Kind.SAME_SEED_FRESH, false, 12000),
        LATER(UniverseCatalog.Kind.SAME_SEED_FRESH, true, 500),
        DIFFERENT_NO_LOOT(UniverseCatalog.Kind.DIFFERENT_SEED, false, 0),
        LIVE_RESTART(UniverseCatalog.Kind.SAME_SEED_FRESH, true, -1);
        final UniverseCatalog.Kind kind;
        final boolean previous;
        final int xp;
        Scenario(UniverseCatalog.Kind kind, boolean previous, int xp) {
            this.kind = kind; this.previous = previous; this.xp = xp;
        }
    }

    private static final class Suite {
        final MinecraftServer server;
        final UniverseRuntime runtime;
        final Path marker;
        final CompoundTag checkpoint;
        final boolean restart;
        final Source source;
        Scenario current;
        UUID id, sourceUUID;
        CompoundTag record, hostBefore;
        ServerLevel end;
        Tickets tickets;
        FakePlayer player;
        Witness witness;

        Suite(MinecraftServer server) throws Exception {
            this.server = server;
            runtime = UniverseRuntime.get(server);
            String batch = System.getProperty("parallel.endId", "beta6-end");
            require(batch.matches("[a-zA-Z0-9_-]{1,64}"), "invalid parallel.endId");
            marker = server.getWorldPath(LevelResource.ROOT).resolve(batch + "-end.dat");
            restart = Files.isRegularFile(marker);
            String phase = System.getProperty("parallel.endPhase", "auto");
            require(phase.equals("auto") || phase.equals(restart ? "restart" : "initial"),
                "endPhase/save mismatch: existing completed marker=" + restart);
            checkpoint = restart ? read(marker) : new CompoundTag();
            if (restart) {
                require(checkpoint.getInt("Schema") == 1 && checkpoint.getBoolean("Complete"), "complete initial checkpoint");
                require(checkpoint.hasUUID("Process") && !checkpoint.getUUID("Process").equals(PROCESS),
                    "restart must use a different JVM, not a second call in one suite");
            } else {
                checkpoint.putInt("Schema", 1);
                checkpoint.putUUID("Process", PROCESS);
            }
            source = new Source(server);
        }

        CompletableFuture<Void> run() {
            CompletableFuture<Void> chain = source.load();
            for (Scenario scenario : Scenario.values())
                chain = chain.thenComposeAsync(ignored -> scenario(scenario), server);
            if (!restart) chain = chain.thenComposeAsync(ignored ->
                ParallelEndProbeFaults.city(server, source, marker.resolveSibling(marker.getFileName() + "-fixtures")), server);
            chain = chain.thenRunAsync(() -> {
                try {
                    checkpoint.putBoolean("Complete", true);
                    if (!restart) write(marker, checkpoint);
                    server.overworld().getDataStorage().save();
                    System.out.println(restart ? "BETA6_END_RESTART_PASS" : "BETA6_END_INITIAL_PASS restart-required=true");
                } catch (Exception error) { throw new java.util.concurrent.CompletionException(error); }
            }, server);
            return chain.orTimeout(25, TimeUnit.MINUTES).whenCompleteAsync((ignored, failure) -> {
                try { cleanup(); }
                finally { source.close(); }
            }, server);
        }

        CompletableFuture<Void> scenario(Scenario scenario) {
            try {
                current = scenario;
                // Different-seed must ignore a previously-killed, inactive source.
                sourceUUID = source.install(scenario.kind == UniverseCatalog.Kind.DIFFERENT_SEED || scenario.previous,
                    scenario.kind != UniverseCatalog.Kind.DIFFERENT_SEED);
                hostBefore = fight(server.getWorldData().endDragonFightData());
                if (restart) {
                    record = checkpoint.getCompound(scenario.name());
                    require(record.hasUUID("Universe"), "checkpoint case " + scenario);
                    id = record.getUUID("Universe");
                    require(runtime.catalog().get(id) != null, "catalog restored " + scenario);
                    // Deliberately opposite history after a process restart: it must not replace the local fight.
                    source.install(!scenario.previous, false);
                    hostBefore = fight(server.getWorldData().endDragonFightData());
                } else {
                    UUID owner = UUID.randomUUID();
                    var entry = runtime.catalog().discover(owner,
                        new ResourceLocation("rick_technology_addon", "probe/end/" + owner), scenario.kind,
                        server.overworld().getSeed() + (scenario.kind == UniverseCatalog.Kind.DIFFERENT_SEED ? 918273L : 0),
                        UniverseCatalog.Theme.PRISTINE, new ChunkPos(0, 0), 100);
                    require(runtime.catalog().manage(entry.id(), entry.revision(), "LOCK"), "lock probe universe");
                    id = entry.id();
                    record = new CompoundTag();
                    record.putUUID("Universe", id);
                }
                witness = new Witness(id, sourceUUID, runtime.storage().dimension(id, UniverseDimension.END), restart);
                MinecraftForge.EVENT_BUS.register(witness);
                System.out.println("BETA6_END_BEGIN " + scenario + " restart=" + restart + " universe=" + id);
                // A genuine three-child runtime group, not mock ServerLevels or a substitute target manager.
                var loads = Arrays.stream(UniverseDimension.values())
                    .map(child -> runtime.prepare(id, child, new ChunkPos(0, 0))).toList();
                return CompletableFuture.allOf(loads.toArray(CompletableFuture[]::new))
                    .thenComposeAsync(ignored -> admitted(), server)
                    .thenComposeAsync(ignored -> observeDragon(), server)
                    .thenComposeAsync(ignored -> verifyAndSave(), server)
                    // verifyAndSave removes the player and releases probe tickets. Let every child
                    // drain the same work guarded by production close, including queued portal/respawn work.
                    .thenComposeAsync(ignored -> until(server, "close drained End group", 1200,
                        () -> runtime.levels(id).stream().noneMatch(level ->
                            !level.players().isEmpty() || MirrorChunkPipeline.busy(level)
                                || ParallelEndAdmission.busy(level) || ParallelEndService.busy(level)
                                || UniversePortals.busy(level))), server)
                    .thenRunAsync(() -> {
                        try {
                            WorldMountAdapter.close(server, id);
                            // Match runtime sleep/drain: unwritten admission halos become releasable
                            // at the next disk sample, not permanent reservations across probe cases.
                            runtime.storage().closed(id);
                            require(runtime.levels(id).isEmpty(), "all three children closed");
                            require(fight(server.getWorldData().endDragonFightData()).equals(hostBefore), "group close polluted host data");
                            System.out.println("BETA6_END_CHECK " + current + " save-close");
                        } catch (Exception error) { throw new java.util.concurrent.CompletionException(error); }
                        finally { cleanup(); }
                    }, server);
            } catch (Throwable error) { return CompletableFuture.failedFuture(error); }
        }

        CompletableFuture<Void> admitted() {
            try {
                require(runtime.levels(id).size() == 3, "three bound real children");
                end = runtime.level(id, UniverseDimension.END);
                var prepared = ParallelEndService.prepared(end);
                require(ParallelEndService.bound(end) && end.getDragonFight() != null, "owned End manager installed");
                require(end.getDragonFight() != source.level.getDragonFight(), "manager identity isolated");
                require(!end.dimension().equals(Level.END), "never impersonate native End key");
                require((Object)end instanceof ParallelEndAccess.Level, "live level Mixin bridge");
                require((Object)end.getDragonFight() instanceof ParallelEndAccess.Fight, "live fight Mixin bridge");
                require(ParallelEndService.ready(end).isDone() && !ParallelEndService.ready(end).isCompletedExceptionally(),
                    "runtime admission waited for arena initialization");
                require(!end.getDragonFight().saveData().needsStateScanning(), "no legacy target rescan");
                require(runtime.level(id, UniverseDimension.OVERWORLD).getDragonFight() == null
                    && runtime.level(id, UniverseDimension.NETHER).getDragonFight() == null, "no manager on siblings");
                require(new HashSet<>(runtime.levels(id).stream().map(ServerLevel::getLevelData).toList()).size() == 3,
                    "three independent level data objects");
                require(prepared.endRoot().equals(runtime.storage().dimension(id, UniverseDimension.END).toAbsolutePath().normalize()),
                    "local fight path belongs to correct child");
                CompoundTag local = read(local(prepared));
                require(local.getBoolean("ArenaComplete") && !local.contains("ArenaMutationPending"), "committed arena state");
                witness.verify();
                if (!restart) {
                    require(witness.flushes > 0, "target terrain serialized with durable pending intent before commit");
                    require(end.getDragonFight().hasPreviouslyKilledDragon() == current.previous, "inherited first/later flag");
                    require(!end.getDragonFight().saveData().dragonKilled(), "active initial fight");
                    require(end.getDragonFight().getDragonUUID() == null && end.getDragons().isEmpty(),
                        "no dragon before first admitted participant");
                    require(xp(end) == 0, "bootstrap must not synthesize XP");
                    record.put("Plan", prepared.plan().write());
                    record.putLong("SourceTick", prepared.sourceTick());
                } else {
                    require(prepared.plan().write().equals(record.getCompound("Plan")), "plan persisted across source change/restart");
                    require(fight(end.getDragonFight().saveData()).equals(record.getCompound("Fight")), "local fight restored exactly");
                }
                require(fight(server.getWorldData().endDragonFightData()).equals(hostBefore), "prepare polluted host WorldData");
                tickets = new Tickets(end);
                CompletableFuture<Void> durable = restart ? CompletableFuture.completedFuture(null)
                    : ParallelEndProbeFaults.durable(end);
                return durable.thenComposeAsync(ignored -> tickets.load(ParallelEndService.arenaChunks()), server);
            } catch (Throwable error) { return CompletableFuture.failedFuture(error); }
        }

        CompletableFuture<Void> observeDragon() {
            try {
                if (restart) require(end.getBlockState(EDIT).is(Blocks.DIAMOND_BLOCK), "local terrain edit survives restart");
                player = new FakePlayer(end, new GameProfile(UUID.randomUUID(), "EndProbe"));
                player.moveTo(0, 90, 0, 0, 0);
                player.setGameMode(GameType.CREATIVE);
                end.addNewPlayer(player);
                if (restart && current != Scenario.LIVE_RESTART) {
                    return ticks(server, 50).thenRunAsync(() -> {
                        witness.verify();
                        require(end.getDragons().isEmpty(), "already killed local fight must not auto-spawn on revisit");
                        require(end.getDragonFight().saveData().dragonKilled(), "dead local fight stays dead");
                    }, server);
                }
                return until(server, "one real local full-health dragon " + current, 1600, () -> {
                    witness.verify();
                    UUID dragonId = end.getDragonFight().getDragonUUID();
                    if (dragonId == null || !(end.getEntity(dragonId) instanceof EnderDragon dragon)) return false;
                    // Reloaded vanilla dragons acquire their manager on their first aiStep, not deserialization.
                    if (restart && dragon.getDragonFight() == null) return false;
                    require(end.getDragons().size() == 1, "exactly one local dragon");
                    require(dragon.getDragonFight() == end.getDragonFight(), "dragon uses this target's manager");
                    require(dragon.getHealth() == dragon.getMaxHealth(), "full-health local dragon, not source Health=7");
                    require(!dragon.getUUID().equals(sourceUUID), "new local identity");
                    if (restart) require(dragon.getUUID().equals(record.getUUID("LiveDragon")), "live UUID stable after JVM restart");
                    else {
                        require(witness.dragonJoins == 1, "one creation event after admission");
                        record.putUUID("LiveDragon", dragon.getUUID());
                    }
                    return true;
                });
            } catch (Throwable error) { return CompletableFuture.failedFuture(error); }
        }

        CompletableFuture<Void> verifyAndSave() {
            try {
                witness.verify();
                if (!restart && current.xp >= 0) death();
                removePlayer();
                CompoundTag before = fight(end.getDragonFight().saveData());
                var prepared = ParallelEndService.prepared(end);
                source.install(!current.previous, false);
                hostBefore = fight(server.getWorldData().endDragonFightData());
                return ParallelEndService.prepare(server, id, prepared.kind(), prepared.seed(), prepared.endRoot())
                    .thenAcceptAsync(again -> {
                        try {
                            require(again.plan().write().equals(record.getCompound("Plan")), "retry never resamples changed source");
                            require(again.sourceTick() == record.getLong("SourceTick"), "original sample tick retained");
                            require(fight(end.getDragonFight().saveData()).equals(before), "source edit never replaces local fight");
                            if (!restart && current == Scenario.FIRST) ParallelEndProbeFaults.pending(end);
                            if (!restart) {
                                end.setBlock(EDIT, Blocks.DIAMOND_BLOCK.defaultBlockState(), 3);
                                record.put("Fight", fight(end.getDragonFight().saveData()));
                                checkpoint.put(current.name(), record.copy());
                            }
                            // Invokes the ACTUAL ServerLevel.save -> WorldData redirect, not just service.save().
                            for (ServerLevel child : runtime.levels(id)) child.save(null, true, false);
                            require(fight(server.getWorldData().endDragonFightData()).equals(hostBefore), "vanilla save polluted host data");
                            require(read(local(prepared)).getCompound("Fight").equals(fight(end.getDragonFight().saveData())),
                                "actual local fight file equals live manager");
                            witness.verify();
                            tickets.close();
                        } catch (Exception error) { throw new java.util.concurrent.CompletionException(error); }
                    }, server);
            } catch (Throwable error) { return CompletableFuture.failedFuture(error); }
        }

        void death() {
            EnderDragon dragon = (EnderDragon)end.getEntity(Objects.requireNonNull(end.getDragonFight().getDragonUUID()));
            require(dragon != null, "real target dragon for death");
            require(xp(end) == 0, "no XP before native death");
            boolean loot = end.getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT);
            int originalEvents = witness.experience, originalCalls = witness.experienceCalls;
            List<Integer> gateways = List.copyOf(end.getDragonFight().saveData().gateways().orElseThrow());
            try {
                end.getGameRules().getRule(GameRules.RULE_DOMOBLOOT).set(current.xp != 0, server);
                // Controlled lethal fixture input. Do NOT call kill()/setDragonKilled()/award or manufacture XP.
                // Real LivingEntity.tick executes all 200 native death ticks and Forge XP hooks in one server turn.
                dragon.setHealth(0);
                for (int i = 0; i < 205 && !dragon.isRemoved(); i++) dragon.tick();
                require(dragon.isRemoved() && dragon.dragonDeathTime == 200, "full native death animation completed");
                require(xp(end) == current.xp, "native XP total expected=" + current.xp + " actual=" + xp(end));
                require(witness.experience - originalEvents == current.xp, "Forge XP event original total");
                require(witness.experienceCalls - originalCalls == (current.xp == 0 ? 0 : 11), "native Forge XP pulse count");
                EndDragonFight.Data after = end.getDragonFight().saveData();
                require(after.dragonKilled() && after.previouslyKilled(), "vanilla completion updates history");
                require(after.gateways().orElseThrow().equals(gateways.subList(0, gateways.size() - 1)),
                    "exactly one native gateway candidate consumed by actual death");
                System.out.println("BETA6_END_CHECK " + current + " vanilla-death-xp=" + current.xp);
                for (Entity entity : entities(end))
                    if (entity instanceof net.minecraft.world.entity.ExperienceOrb) entity.discard();
            } finally { end.getGameRules().getRule(GameRules.RULE_DOMOBLOOT).set(loot, server); }
        }

        void removePlayer() {
            if (player != null) {
                ((ServerLevel)player.level()).removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
                player = null;
            }
        }
        void cleanup() {
            removePlayer();
            if (tickets != null) { tickets.close(); tickets = null; }
            if (witness != null) { MinecraftForge.EVENT_BUS.unregister(witness); witness = null; }
        }
    }

    /** Observe production effects, never source-code strings or a replacement target fight. */
    public static final class Witness {
        final UUID id, sourceUUID;
        final Path state;
        final boolean restart;
        int flushes, dragonJoins, experience, experienceCalls;
        Throwable failure;
        Witness(UUID id, UUID sourceUUID, Path root, boolean restart) {
            this.id = id; this.sourceUUID = sourceUUID; this.restart = restart;
            state = root.resolve("parallel-end/local-fight.dat");
        }
        boolean target(Level level) {
            return level instanceof ServerLevel serverLevel && id.equals(WorldMountAdapter.id(serverLevel))
                && UniverseDimension.of(serverLevel) == UniverseDimension.END;
        }
        @SubscribeEvent public void save(ChunkDataEvent.Save event) {
            if (!(event.getLevel() instanceof ServerLevel level) || !target(level) || !Files.isRegularFile(state)) return;
            try {
                CompoundTag tag = read(state);
                if (tag.contains("ArenaMutationPending")) {
                    require(!tag.getBoolean("ArenaComplete"), "no completion before terrain flush");
                    flushes++;
                }
            } catch (Throwable error) { failure = error; }
        }
        @SubscribeEvent public void join(EntityJoinLevelEvent event) {
            if (!target(event.getLevel()) || !(event.getEntity() instanceof EnderDragon dragon)) return;
            try {
                ServerLevel level = (ServerLevel)event.getLevel();
                require(ParallelEndService.bound(level), "dragon before manager binding");
                if (!restart) {
                    require(ParallelEndService.ready(level).isDone() && !ParallelEndService.ready(level).isCompletedExceptionally(),
                        "dragon created before arena/entities admission completed");
                    require(dragon.getHealth() == dragon.getMaxHealth(), "new dragon not full health");
                    require(!dragon.getUUID().equals(sourceUUID), "source UUID cloned");
                }
                dragonJoins++;
                // Freeze movement AFTER observing the native spawn; does not replace creation or death behavior.
                dragon.setNoAi(true);
            } catch (Throwable error) { failure = error; }
        }
        @SubscribeEvent(priority = EventPriority.LOWEST) public void experience(LivingExperienceDropEvent event) {
            if (event.getEntity() instanceof EnderDragon && target(event.getEntity().level())) {
                experience += event.getOriginalExperience();
                experienceCalls++;
                if (event.isCanceled() || event.getDroppedExperience() != event.getOriginalExperience())
                    failure = new AssertionError("BETA6_END XP event altered by another listener; use isolated fixture server");
            }
        }
        void verify() {
            if (failure != null) throw new AssertionError("BETA6_END production event invariant", failure);
        }
    }
}
