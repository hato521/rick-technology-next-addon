package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.parallel.end.ParallelEndService;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Bounded target-only arena preparation. No getChunk/join or source tickets.
 * Linked: UniverseRuntime.prepare completes only after this barrier; UniverseEvents owns ticking. */
public final class ParallelEndAdmission {
    private static final TicketType<ChunkPos> TICKET=TicketType.create("rtaddon_end_arena",
        Comparator.comparingLong(ChunkPos::toLong));
    private static final Map<ServerLevel,Job> JOBS=new IdentityHashMap<>();
    private static final class Job {
        final ServerLevel level;
        final List<ChunkPos> positions=ParallelEndService.arenaChunks();
        final Set<ChunkPos> held=new LinkedHashSet<>();
        final ArrayDeque<ChunkPos> pending=new ArrayDeque<>();
        final CompletableFuture<Void> result=new CompletableFuture<>();
        CompletableFuture<Void> refresh;
        boolean retried;
        int next,ticks;
        Job(ServerLevel level){this.level=level;}
    }
    private ParallelEndAdmission(){}
    public static CompletableFuture<Void> prepare(ServerLevel level) {
        WorldMountAdapter.requireServerThread(level.getServer());
        if(ParallelEndService.ready(level).isDone())return ParallelEndService.ready(level);
        Job job=JOBS.computeIfAbsent(level,Job::new);
        return job.result;
    }
    public static boolean busy(ServerLevel level){return JOBS.containsKey(level);}
    public static void tick(MinecraftServer server) {
        int admissions=2;
        for(Job job:List.copyOf(JOBS.values())) {
            if(job.level.getServer()!=server)continue;
            try {
                if(++job.ticks>6000)throw new IllegalStateException("End arena preparation timed out");
                if(job.refresh!=null) {
                    if(!job.refresh.isDone())continue;
                    job.refresh.join(); // completed-only; propagates a real I/O failure without blocking
                    job.refresh=null;
                }
                while(admissions>0&&job.pending.size()<8&&job.next<job.positions.size()) {
                    ChunkPos pos=job.positions.get(job.next);
                    if(!UniverseRuntime.reserveChunks(job.level,List.of(pos))) {
                        if(job.retried)throw ParallelChunkUnavailable.rejected(job.level,pos,UniverseRuntime.admissionFailure(job.level));
                        // Closed siblings/universes and already-written proto chunks may still
                        // carry conservative peak reservations until a fresh disk sample.
                        // Reuse the normal one-retry pressure-save path, not a larger disk budget.
                        job.retried=true;
                        job.refresh=UniverseRuntime.refreshDiskAdmission(job.level,
                            ((ParallelChunkOwner)job.level.getChunkSource().chunkMap).rtaddon$chunkExecutor());
                        break;
                    }
                    job.retried=false;
                    job.level.getChunkSource().addRegionTicket(TICKET,pos,0,pos);
                    job.held.add(pos);job.pending.add(pos);job.next++;admissions--;
                }
                int checks=Math.min(8,job.pending.size());
                for(int i=0;i<checks;i++) {
                    ChunkPos pos=job.pending.removeFirst();
                    if(job.level.getChunkSource().getChunkNow(pos.x,pos.z)==null)job.pending.addLast(pos);
                }
                if(job.next==job.positions.size()&&job.pending.isEmpty()&&ParallelEndService.initializeArena(job.level))
                    finish(job,null);
            } catch(Throwable failure){finish(job,failure);}
        }
    }
    private static void finish(Job job,Throwable failure) {
        JOBS.remove(job.level);
        for(ChunkPos pos:job.held)job.level.getChunkSource().removeRegionTicket(TICKET,pos,0,pos);
        job.held.clear();
        if(failure==null) {
            Diagnostics.info("PARALLEL_END_ADMISSION_READY","dimension",job.level.dimension().location(),"ticks",job.ticks);
            job.result.complete(null);
        } else {
            Diagnostics.error("PARALLEL_END_ADMISSION_FAILED",failure,"dimension",job.level.dimension().location());
            job.result.completeExceptionally(failure);
        }
    }
    public static void cancel(ServerLevel level) {
        Job job=JOBS.get(level);if(job!=null)finish(job,new IllegalStateException("End preparation canceled"));
    }
    public static void stopping(MinecraftServer server) {
        for(Job job:List.copyOf(JOBS.values()))if(job.level.getServer()==server)
            finish(job,new IllegalStateException("Server stopping"));
    }
}
