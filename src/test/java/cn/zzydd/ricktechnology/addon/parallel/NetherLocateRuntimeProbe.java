package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.parallel.nether.NetherRuinKind;
import cn.zzydd.ricktechnology.addon.parallel.structure.ParallelStructureCandidates;
import net.minecraft.commands.CommandSource;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** Real /locate on untouched natural terrain. No flat fixtures, injected starts or boosted settings. */
public final class NetherLocateRuntimeProbe {
    private NetherLocateRuntimeProbe() {}
    public static CompletableFuture<Void> run(MinecraftServer server) {
        var runtime = UniverseRuntime.get(server);
        var results = new ArrayList<String>();
        CompletableFuture<Void> chain = CompletableFuture.completedFuture(null);
        for (var theme : List.of(UniverseCatalog.Theme.WAR, UniverseCatalog.Theme.DERELICT)) {
            chain = chain.thenComposeAsync(ignored -> {
                String resume=System.getProperty("parallel.locate"+(theme==UniverseCatalog.Theme.WAR?"War":"Derelict"));
                var entry = resume==null?runtime.catalog().create(UUID.randomUUID(), UniverseCatalog.Kind.SAME_SEED_FRESH,
                    server.overworld().getSeed(), theme, 100):runtime.catalog().get(UUID.fromString(resume));
                if(entry==null||entry.theme()!=theme)throw new IllegalArgumentException("Wrong saved locate universe");
                if(!entry.locked())runtime.catalog().manage(entry.id(), entry.revision(), "LOCK");
                return runtime.prepare(entry.id(), UniverseDimension.NETHER, new ChunkPos(0, 0))
                    .thenComposeAsync(level -> {
                        var player = new net.minecraftforge.common.util.FakePlayer(level,
                            new com.mojang.authlib.GameProfile(UUID.randomUUID(), "NetherLocate"));
                        player.moveTo(0, 110, 0, 0, 0);
                        player.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
                        player.setNoGravity(true);
                        level.addNewPlayer(player); // Keep the real target resident between command callbacks.
                        CompletableFuture<Void> queries = CompletableFuture.completedFuture(null);
                        for (var kind : NetherRuinKind.values()) {
                            if (kind.theme() != theme) continue;
                            queries = queries.thenComposeAsync(nothing ->
                                query(server,level,entry,kind,results,new BlockPos(0,70,0)).thenComposeAsync(found ->
                                    found?CompletableFuture.completedFuture(null):
                                    query(server,level,entry,kind,results,new BlockPos(16384,70,0)).thenApply(second->null),server),server);
                        }
                        return queries.whenCompleteAsync((nothing, error) ->
                            level.removePlayerImmediately(player, net.minecraft.world.entity.Entity.RemovalReason.DISCARDED), server);
                    }, server);
            }, server);
        }
        return chain.thenRunAsync(() -> {
            System.out.println("NETHER_LOCATE_NATURAL_RESULTS " + results);
            for(var kind:NetherRuinKind.values())if(results.stream().noneMatch(s -> s.startsWith(kind.id()+" FOUND ")))
                throw new AssertionError("Not all four natural /locate kinds found a structure (two bounded origins each)");
            System.out.println("NETHER_LOCATE_FOUR_NATURAL_PASS");
        }, server);
    }
    private static CompletableFuture<Boolean> query(MinecraftServer server, ServerLevel level, UniverseCatalog.Entry entry,
                                                 NetherRuinKind kind, List<String> results,BlockPos origin) {
        var capture = new Capture();
        String command = "locate structure " + kind.id();
        if(origin.getX()!=0)command="execute positioned "+origin.getX()+" "+origin.getY()+" "+origin.getZ()+" run "+command;
        int candidates = ParallelStructureCandidates.nearby(entry, UniverseDimension.NETHER, origin, Set.of(kind.id())).size();
        System.out.println("NETHER_LOCATE_COMMAND /" + command + " dimension=" + level.dimension().location()
            + " theme=" + entry.theme() + " chance=" + entry.traits().generation().netherRuinAttemptChance()
            + " foundation=" + entry.traits().generation().netherRuinFoundationDepth()
            + " candidates=" + candidates);
        try {
            server.getCommands().getDispatcher().execute(command, server.createCommandSourceStack()
                .withSource(capture).withLevel(level).withPosition(new Vec3(0, 70, 0)));
        } catch (Exception failure) { return CompletableFuture.failedFuture(failure); }
        return capture.result.orTimeout(330, TimeUnit.SECONDS).thenApplyAsync(message -> {
            results.add(kind.id() + " " + message+" origin="+origin);
            System.out.println("NETHER_LOCATE_RESULT " + kind.id() + " " + message+" origin="+origin);
            return message.startsWith("FOUND ");
        }, server);
    }
    private static final class Capture implements CommandSource {
        final CompletableFuture<String> result = new CompletableFuture<>();
        public boolean acceptsSuccess() { return true; }
        public boolean acceptsFailure() { return true; }
        public boolean shouldInformAdmins() { return false; }
        public void sendSystemMessage(Component message) {
            for (Component sibling : message.getSiblings()) sendSystemMessage(sibling);
            if (!(message.getContents() instanceof TranslatableContents text)) return;
            if (text.getKey().equals("commands.locate.structure.success")) {
                var coordinates = (Component)text.getArgs()[1];
                result.complete("FOUND " + coordinates.getStyle().getClickEvent().getValue());
            } else if (text.getKey().startsWith("message.rick_technology_addon.locate.")
                    && !text.getKey().endsWith(".searching")) result.complete("NOT_FOUND " + text.getKey());
        }
    }
}
