package cn.zzydd.ricktechnology.probe.citadel;

import cn.zzydd.ricktechnology.addon.citadel.CitadelAccess;
import cn.zzydd.ricktechnology.addon.parallel.ParallelChunkState;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

public final class CitadelBoundaryProbe {
    private static final BlockPos OBSOLETE = new BlockPos(241, 200, 240);
    private static final BlockPos CONSTRUCTION = OBSOLETE.east();
    private static final BlockPos ADDED = new BlockPos(264, 204, 215);
    private static final BlockPos OUTER_WALL = new BlockPos(16, 288, -2);
    private static final BlockPos PARLIAMENT = new BlockPos(-13, 287, -15);
    private static final BlockPos SHAFT = new BlockPos(239, 200, 240);
    private static final BlockPos SHAFT_BUILD = new BlockPos(243, 200, 240);
    private static final BlockPos SHAFT_DECK = new BlockPos(241, 198, 243);
    private static final BlockPos SHAFT_CAP = new BlockPos(241, 226, 243);
    private static final List<BlockPos> REPORTED = List.of(new BlockPos(-11, 284, -14), new BlockPos(10, 280, -5),
        new BlockPos(241, 200, 239));
    private static final List<ChunkPos> CHUNKS = java.util.stream.Stream.concat(REPORTED.stream(),
        java.util.stream.Stream.of(CitadelAccess.HOME, OBSOLETE, ADDED, OUTER_WALL, PARLIAMENT, SHAFT, SHAFT_CAP))
        .map(ChunkPos::new).distinct().toList();

    private final ServerLevel city;
    private final String phase;
    private final CompletableFuture<Void> done = new CompletableFuture<>();
    private final List<Entity> entities = new ArrayList<>();
    private CitadelRuntimeProbe.ProbePlayer player;
    private int ticks;

    private CitadelBoundaryProbe(ServerLevel city, String phase) {
        this.city = city;
        this.phase = phase;
    }

    public static CompletableFuture<Void> run(MinecraftServer server, String phase) {
        return CompletableFuture.completedFuture(null).thenComposeAsync(ignored -> {
            var probe = new CitadelBoundaryProbe(server.getLevel(CitadelAccess.KEY), phase);
            MinecraftForge.EVENT_BUS.register(probe);
            for (ChunkPos chunk : CHUNKS) probe.city.setChunkForced(chunk.x, chunk.z, true);
            return probe.done.whenCompleteAsync((passed, failure) -> {
                MinecraftForge.EVENT_BUS.unregister(probe);
                probe.entities.forEach(Entity::discard);
                if (probe.player != null) probe.city.removePlayerImmediately(probe.player, Entity.RemovalReason.DISCARDED);
                for (ChunkPos chunk : CHUNKS) probe.city.setChunkForced(chunk.x, chunk.z, false);
            }, server);
        }, CompletableFuture.delayedExecutor(50, TimeUnit.MILLISECONDS, server));
    }

    @SubscribeEvent public void tick(TickEvent.LevelTickEvent event) {
        if (event.level != city || event.phase != TickEvent.Phase.END || done.isDone()) return;
        try {
            check(++ticks <= 500, "Boundary probe timed out: " + phase);
            if (!CHUNKS.stream().allMatch(chunk -> city.isPositionEntityTicking(chunk.getWorldPosition()))) return;
            switch (phase) {
                case "seed" -> seed();
                case "verify" -> verify();
                case "restart" -> restart();
                case "shell-seed" -> seedShell();
                case "shell" -> verifyShell();
                case "shell-restart" -> restartShell();
                default -> throw new AssertionError(phase);
            }
        } catch (Throwable failure) {
            done.completeExceptionally(failure);
        }
    }

    private void seed() {
        check(city.getBlockState(OBSOLETE).is(Blocks.BARRIER), "Expected the old beta3 interior wall from native generation");
        check(city.getBlockState(ADDED).isAir(), "The old beta3 should lack the new exterior plate");
        city.setBlockAndUpdate(CONSTRUCTION, Blocks.GOLD_BLOCK.defaultBlockState());
        System.out.println("CITADEL_BOUNDARY_SEED_PASS original_beta3_chunks");
        done.complete(null);
    }

    private void verify() {
        if (player == null) {
            if (!(applied(OBSOLETE) && applied(ADDED) && applied(SHAFT_CAP, "citadel_shell_v1"))) return;
            check(city.getBlockState(OBSOLETE).isAir(), "Legacy internal barrier survived");
            check(city.getBlockState(ADDED).is(Blocks.BARRIER), "Missing exterior barrier");
            check(city.getBlockState(CONSTRUCTION).is(Blocks.GOLD_BLOCK), "Existing construction was overwritten");
            for (BlockPos inside : REPORTED) {
                check(city.getBlockState(inside).isAir(), "Original air was filled at " + inside);
                addItem(inside);
            }
            check(city.getBlockState(REPORTED.get(0).above(5)).is(Blocks.CYAN_STAINED_GLASS), "Original roof glass lost");
            check(city.getBlockState(SHAFT_CAP).is(Blocks.CYAN_STAINED_GLASS), "Industrial cap missing");
            addItem(OUTER_WALL);
            addItem(OUTER_WALL.above(3));
            var pig = EntityType.PIG.create(city);
            pig.setNoAi(true);
            pig.setNoGravity(true);
            pig.setPos(Vec3.atBottomCenterOf(OUTER_WALL.above(3)));
            check(city.addFreshEntity(pig), "Could not add test pig");
            entities.add(pig);
            player = new CitadelRuntimeProbe.ProbePlayer(city);
            player.setNoGravity(true);
            player.setPos(Vec3.atBottomCenterOf(OUTER_WALL.above(3)));
            city.addNewPlayer(player);
            return;
        }
        for (int i = 0; i < REPORTED.size(); i++) check(near(entities.get(i), REPORTED.get(i)), "Recalled an interior entity");
        check(near(entities.get(3), OUTER_WALL), "Recalled an entity in the outermost barrier");
        if (!(near(entities.get(4), CitadelAccess.HOME) && near(entities.get(5), CitadelAccess.HOME)
            && near(player, CitadelAccess.HOME))) return;
        city.setBlockAndUpdate(ADDED, Blocks.DIAMOND_BLOCK.defaultBlockState());
        System.out.println("CITADEL_BOUNDARY_PASS original_glass stale_chunk_repair construction_preserved player_mob_item_recall");
        done.complete(null);
    }

    private void restart() {
        check(applied(OBSOLETE) && applied(ADDED), "Chunk repair stamps did not survive restart");
        check(city.getBlockState(OBSOLETE).isAir() && city.getBlockState(ADDED).is(Blocks.DIAMOND_BLOCK)
            && city.getBlockState(CONSTRUCTION).is(Blocks.GOLD_BLOCK), "Reopened world did not preserve fixed layout and edits");
        System.out.println("CITADEL_BOUNDARY_RESTART_PASS same_world_chunk_stamps no_repeated_repair");
        done.complete(null);
    }

    private boolean applied(BlockPos cell) {
        return applied(cell, "citadel_boundary_v1");
    }

    private boolean applied(BlockPos cell, String stamp) {
        var chunk = city.getChunkSource().getChunkNow(cell.getX() >> 4, cell.getZ() >> 4);
        return chunk != null && ParallelChunkState.state(chunk).getBoolean(stamp);
    }

    private void seedShell() {
        check(city.getBlockState(PARLIAMENT).isAir() && city.getBlockState(SHAFT_CAP).isAir()
            && city.getBlockState(SHAFT_DECK).isAir(), "Expected old openings in real chunks");
        check(city.getBlockState(SHAFT).is(Blocks.CYAN_STAINED_GLASS)
            && city.getBlockState(SHAFT_BUILD).is(Blocks.CYAN_STAINED_GLASS), "Expected original glass shaft");
        check(applied(SHAFT) && applied(PARLIAMENT), "Fixture must already have the old boundary stamp");
        city.setBlockAndUpdate(SHAFT_BUILD, Blocks.GOLD_BLOCK.defaultBlockState());
        System.out.println("CITADEL_SHELL_SEED_PASS prior_beta3_with_boundary_stamp");
        done.complete(null);
    }

    private void verifyShell() {
        if (!(applied(PARLIAMENT, "citadel_shell_v1") && applied(SHAFT, "citadel_shell_v1")
            && applied(SHAFT_CAP, "citadel_shell_v1"))) return;
        check(city.getBlockState(PARLIAMENT).is(Blocks.CYAN_STAINED_GLASS), "Parliament gap not filled");
        check(city.getBlockState(SHAFT).isAir(), "Old shaft wall was not removed");
        check(city.getBlockState(SHAFT_BUILD).is(Blocks.GOLD_BLOCK), "Unrelated construction was overwritten");
        check(city.getBlockState(SHAFT_DECK).is(Blocks.SMOOTH_STONE), "Deck not rebuilt");
        check(city.getBlockState(SHAFT_CAP).is(Blocks.CYAN_STAINED_GLASS)
            && city.getBlockState(SHAFT_CAP.above()).is(Blocks.BARRIER)
            && city.getBlockState(SHAFT_CAP.above(2)).isAir(), "Cap or outer barrier is incomplete");
        System.out.println("CITADEL_SHELL_PATCH_PASS old_stamp roof_deck_cap_barrier construction_preserved");
        done.complete(null);
    }

    private void restartShell() {
        check(applied(PARLIAMENT, "citadel_shell_v1") && applied(SHAFT, "citadel_shell_v1")
            && applied(SHAFT_CAP, "citadel_shell_v1"), "New shell repair stamps did not survive restart");
        verifyShell();
        System.out.println("CITADEL_SHELL_RESTART_PASS state_and_chunk_stamps_persist");
    }

    private void addItem(BlockPos pos) {
        Vec3 center = Vec3.atBottomCenterOf(pos).add(0, .3, 0);
        var item = new ItemEntity(city, center.x, center.y, center.z, new ItemStack(Items.STICK), 0, 0, 0);
        item.setNoGravity(true);
        check(city.addFreshEntity(item), "Could not add test item");
        entities.add(item);
    }

    private static boolean near(Entity entity, BlockPos pos) {
        return entity.position().distanceToSqr(Vec3.atBottomCenterOf(pos)) < 1;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
