package cn.zzydd.ricktechnology.addon.parallel.structure;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.parallel.MirrorChunkPipeline;
import cn.zzydd.ricktechnology.addon.parallel.ParallelRecovery;
import cn.zzydd.ricktechnology.addon.parallel.UniverseDimension;
import com.mojang.datafixers.util.Pair;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.ResourceOrTagKeyArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.commands.LocateCommand;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.Structure;
import java.time.Duration;
import java.util.*;

/** Vanilla command adapter for structures placed at the mirror FULL publication barrier.
 * At most one candidate request starts per server tick; none block the server thread.
 * Loaded starts, not predicted coordinates, decide whether the command succeeds. */
public final class ParallelLocate {
    public static final int MAX_CHECKS=128,MAX_JOBS=8;
    private static final long TIMEOUT_NANOS=Duration.ofMinutes(5).toNanos();
    private static final TicketType<UUID> TICKET=TicketType.create("rick_addon_structure_locate",Comparator.comparing(UUID::toString));
    private static final Map<MinecraftServer,LinkedHashMap<String,Job>> JOBS=new IdentityHashMap<>();
    private ParallelLocate(){}
    public static boolean start(CommandSourceStack source,ResourceOrTagKeyArgument.Result<Structure> argument){
        var registry=source.getLevel().registryAccess().registryOrThrow(Registries.STRUCTURE);
        var selected=registry.holders().filter(argument).toList();
        if(selected.isEmpty()||selected.stream().anyMatch(h->!ParallelStructureCandidates.known(h.key().location())))return false;
        var entry=MirrorChunkPipeline.entry(source.getLevel());
        if(entry==null){failure(source,"world");return true;}
        var child=UniverseDimension.of(source.getLevel());
        var holders=new LinkedHashMap<ResourceLocation,Holder<Structure>>();
        for(var holder:selected){
            var id=holder.key().location();
            if(ParallelStructureCandidates.matches(id,child,entry.theme()))holders.put(id,holder);
        }
        if(holders.isEmpty()){failure(source,"theme");return true;}
        var jobs=JOBS.computeIfAbsent(source.getServer(),ignored->new LinkedHashMap<>());
        String key=source.getEntity() instanceof ServerPlayer player?player.getUUID().toString():source.getTextName()+source.getLevel().dimension().location()+source.getPosition();
        if(!jobs.containsKey(key)&&jobs.size()>=MAX_JOBS){failure(source,"busy");return true;}
        var origin=BlockPos.containing(source.getPosition());
        var job=new Job(source,argument,origin,holders,ParallelStructureCandidates.nearby(entry,child,origin,holders.keySet()));
        var previous=jobs.put(key,job);if(previous!=null)release(previous);
        source.sendSuccess(()->Component.translatable("message.rick_technology_addon.locate.searching"),false);
        Diagnostics.debug("PARALLEL_LOCATE_BEGIN","universe",entry.id(),"target",argument.asPrintable());
        return true;
    }
    public static boolean busy(ServerLevel level){
        var jobs=JOBS.get(level.getServer());return jobs!=null&&jobs.values().stream().anyMatch(j->j.source.getLevel()==level);
    }
    public static void clear(MinecraftServer server){var jobs=JOBS.remove(server);if(jobs!=null)jobs.values().forEach(ParallelLocate::release);}
    public static void tick(MinecraftServer server){
        var jobs=JOBS.get(server);if(jobs==null)return;
        boolean requested=false;
        // Sending a result can immediately dispatch another command through a command source.
        // Retire this exact job before notification; new/replacement jobs wait for the next tick.
        for(var row:new ArrayList<>(jobs.entrySet())){
            var job=row.getValue();if(jobs.get(row.getKey())!=job)continue;
            var level=job.source.getLevel();
            if(job.source.getEntity() instanceof ServerPlayer player&&server.getPlayerList().getPlayer(player.getUUID())!=player){jobs.remove(row.getKey(),job);release(job);continue;}
            if(server.getLevel(level.dimension())!=level||!MirrorChunkPipeline.attached(level)){jobs.remove(row.getKey(),job);release(job);failure(job.source,"cancelled");continue;}
            if(job.error==null)job.error=ParallelRecovery.failure(level);
            if(job.error!=null){
                jobs.remove(row.getKey(),job);release(job);
                var denied=cn.zzydd.ricktechnology.addon.parallel.ParallelChunkUnavailable.find(job.error,level);
                if(denied!=null&&denied.expected())Diagnostics.debug("PARALLEL_LOCATE_DENIED","target",job.argument.asPrintable(),"reason",denied.rejection());
                else Diagnostics.error("PARALLEL_LOCATE_FAILED",job.error,"target",job.argument.asPrintable());
                failure(job.source,"failed");continue;
            }
            if(job.current!=null){
                var pos=job.current.chunk();LevelChunk full=level.getChunkSource().getChunkNow(pos.x,pos.z);
                if(full!=null){
                    var holder=job.holders.get(job.current.id());var start=full.getStartForStructure(holder.value());
                    if(start!=null&&start.isValid()&&!start.getPieces().isEmpty())
                        job.result=Pair.of(start.getPieces().get(0).getLocatorPosition(),holder);
                    release(job);
                } else try {
                    cn.zzydd.ricktechnology.addon.parallel.ParallelChunkOwner.checkFullFailure(level,pos);
                } catch(RuntimeException error) { release(job); job.error=error; continue; }
            }
            if(job.result!=null){
                jobs.remove(row.getKey(),job);
                LocateCommand.showLocateResult(job.source,job.argument,job.origin,job.result,"commands.locate.structure.success",true,Duration.ofNanos(System.nanoTime()-job.started));
                Diagnostics.debug("PARALLEL_LOCATE_FOUND","target",job.argument.asPrintable(),"pos",job.result.getFirst(),"checked",job.checked);
                continue;
            }
            if(System.nanoTime()-job.started>TIMEOUT_NANOS||job.current==null&&(job.checked>=MAX_CHECKS||job.next>=job.candidates.size())){
                jobs.remove(row.getKey(),job);release(job);failure(job.source,"not_found");Diagnostics.debug("PARALLEL_LOCATE_EXHAUSTED","target",job.argument.asPrintable(),"checked",job.checked);continue;
            }
            if(requested||job.current!=null)continue;
            requested=true;job.checked++;
            job.current=job.candidates.get(job.next++);var pos=job.current.chunk();
            try{
                // getChunkFuture itself managed-blocks in 1.20.1 on the server thread.
                // A distance-zero ticket asks vanilla for FULL, without entity/block ticking.
                level.getChunkSource().addRegionTicket(TICKET,pos,0,job.ticket);
            }catch(RuntimeException error){release(job);job.error=error;}
        }
        if(jobs.isEmpty())JOBS.remove(server,jobs);
    }
    private static void release(Job job){
        if(job.current==null)return;
        var level=job.source.getLevel();
        if(level.getServer().getLevel(level.dimension())==level)
            level.getChunkSource().removeRegionTicket(TICKET,job.current.chunk(),0,job.ticket);
        job.current=null;
    }
    private static void failure(CommandSourceStack source,String reason){source.sendFailure(Component.translatable("message.rick_technology_addon.locate."+reason));}
    private static final class Job {
        final CommandSourceStack source;
        final ResourceOrTagKeyArgument.Result<Structure> argument;
        final BlockPos origin;
        final Map<ResourceLocation,Holder<Structure>> holders;
        final List<ParallelStructureCandidates.Target> candidates;
        final long started=System.nanoTime();
        final UUID ticket=UUID.randomUUID();
        int next,checked;Throwable error;
        ParallelStructureCandidates.Target current;
        Pair<BlockPos,? extends Holder<?>> result;
        Job(CommandSourceStack source,ResourceOrTagKeyArgument.Result<Structure> argument,BlockPos origin,
                Map<ResourceLocation,Holder<Structure>> holders,List<ParallelStructureCandidates.Target> candidates){
            this.source=source;this.argument=argument;this.origin=origin;this.holders=holders;this.candidates=candidates;
        }
    }
}
