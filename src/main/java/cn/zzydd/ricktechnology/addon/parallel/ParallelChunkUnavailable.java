package cn.zzydd.ricktechnology.addon.parallel;

import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

/** A failed addon terrain request, not a generic exception suppression policy. */
public final class ParallelChunkUnavailable extends RuntimeException implements ChunkHolder.ChunkLoadingFailure {
    private final ServerLevel level;
    private final ChunkPos position;
    private final String rejection;
    public ParallelChunkUnavailable(ServerLevel level,ChunkPos pos,Throwable cause) {
        this(level,pos,cause,null);
    }
    private ParallelChunkUnavailable(ServerLevel level,ChunkPos pos,Throwable cause,String rejection) {
        super("Parallel chunk unavailable: "+pos,cause);this.level=level;this.position=pos;this.rejection=rejection;
    }
    /** Only the Optional-NBT and synchronous required-read APIs need an exception to unwind.
     * ChunkMap scheduling immediately converts this back to a non-exceptional denied result. */
    public static ParallelChunkUnavailable rejected(ServerLevel level,ChunkPos pos,String reason) {
        return new ParallelChunkUnavailable(level,pos,new IllegalStateException(reason),reason);
    }
    public ServerLevel level(){return level;}
    public ChunkPos position(){return position;}
    public boolean expected(){return rejection!=null;}
    public String rejection(){return rejection;}
    public static ParallelChunkUnavailable find(Throwable thrown,ServerLevel level) {
        var seen=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Throwable,Boolean>());
        for(Throwable cause=thrown;cause!=null&&seen.add(cause);cause=cause.getCause()) {
            if(cause instanceof ParallelChunkUnavailable failed&&failed.level==level)return failed;
        }
        return null;
    }
}
