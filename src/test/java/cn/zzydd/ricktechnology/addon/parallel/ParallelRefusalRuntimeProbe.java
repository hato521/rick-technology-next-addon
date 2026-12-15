package cn.zzydd.ricktechnology.addon.parallel;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkStatus;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Actual ChunkMap scheduling in a disposable Forge server. The supplied beta5 report is the
 * original red evidence; this verifies the corrected denial contract without another mod installed. */
public final class ParallelRefusalRuntimeProbe {
    private ParallelRefusalRuntimeProbe(){}
    public static CompletableFuture<Void> run(MinecraftServer server) {
        UniverseRuntime runtime=UniverseRuntime.get(server);
        UUID owner=UUID.randomUUID();
        var entry=runtime.catalog().discover(owner,new ResourceLocation("rick_technology_addon","probe/refusal/"+owner),
            UniverseCatalog.Kind.SAME_SEED_FRESH,server.overworld().getSeed(),UniverseCatalog.Theme.PRISTINE,
            new ChunkPos(0,0),1000);
        return runtime.prepare(entry.id(),new ChunkPos(0,0)).thenComposeAsync(level->{
            runtime.catalog().state(entry.id(),UniverseCatalog.State.DRAINING);
            // Probe-only native request: it exercises the actual status dependencies, not a policy mock.
            var request=level.getChunkSource().getChunkFuture(23,-31,ChunkStatus.FULL,true);
            return request.thenAcceptAsync(result->{
                if(result.right().isEmpty())throw new AssertionError("Unavailable universe returned a usable chunk");
                if(ParallelRecovery.recovering(level)||ParallelRecovery.failure(level)!=null)
                    throw new AssertionError("Expected denial was escalated to broken-world recovery");
                if(request.isCompletedExceptionally())throw new AssertionError("Denied native future remained exceptional");
                if(result.right().get().toString().contains("UNIVERSE_NOT_AVAILABLE")
                        ||result.right().get().toString().contains("Unloaded")) {
                    runtime.catalog().state(entry.id(),UniverseCatalog.State.READY);
                    server.overworld().getChunkSource().pollTask();
                    System.out.println("BETA6_UNAVAILABLE_ADMISSION_FORGE_PASS result="+result.right().get());
                } else throw new AssertionError("Unexpected denial result "+result);
            },server);
        },server);
    }
}
