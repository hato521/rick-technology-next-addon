package cn.zzydd.ricktechnology.addon.parallel;

import java.util.*;

/** Pending peaks settle after a write or retirement of never-started, unheld dependency estimates.
 * Both require a fresh disk sample and matching generation; active work is never retired by absence alone. */
public final class DiskReservations {
    public record Chunk(UUID universe,UniverseDimension dimension,long position) {}
    private final Map<Chunk,Long> pending=new HashMap<>();
    private final Set<Chunk> written=new HashSet<>();
    private final Set<Chunk> started=new HashSet<>();
    private long revision;
    public int size(){return pending.size();}
    public boolean needsWrite(UUID universe,long position){return needsWrite(universe,UniverseDimension.OVERWORLD,position);}
    public boolean needsWrite(UUID universe,UniverseDimension dimension,long position){
        Chunk key=new Chunk(universe,dimension,position);return pending.containsKey(key)&&!written.contains(key);
    }
    public int additional(UUID universe,Collection<Long> positions){return additional(universe,UniverseDimension.OVERWORLD,positions);}
    public int additional(UUID universe,UniverseDimension dimension,Collection<Long> positions) {
        int count=0;for(long pos:new HashSet<>(positions))if(!pending.containsKey(new Chunk(universe,dimension,pos)))count++;
        return count;
    }
    public void reserve(UUID universe,Collection<Long> positions){reserve(universe,UniverseDimension.OVERWORLD,positions);}
    public void reserve(UUID universe,UniverseDimension dimension,Collection<Long> positions) {
        for(long pos:positions) {
            Chunk key=new Chunk(universe,dimension,pos);
            if(!pending.containsKey(key))pending.put(key,++revision);
        }
    }
    /** Actual resumed work invalidates an older in-flight snapshot for this position. */
    public void renew(UUID universe,long pos){renew(universe,UniverseDimension.OVERWORLD,pos);}
    public void renew(UUID universe,UniverseDimension dimension,long pos){
        Chunk key=new Chunk(universe,dimension,pos);
        if(pending.containsKey(key)){written.remove(key);started.add(key);pending.put(key,++revision);}
    }
    public long token(UUID universe,long pos){return token(universe,UniverseDimension.OVERWORLD,pos);}
    public long token(UUID universe,UniverseDimension dimension,long pos){return pending.getOrDefault(new Chunk(universe,dimension,pos),0L);}
    public void written(UUID universe,long pos,long token){written(universe,UniverseDimension.OVERWORLD,pos,token);}
    public void written(UUID universe,UniverseDimension dimension,long pos,long token){
        Chunk key=new Chunk(universe,dimension,pos);
        if(token!=0&&Objects.equals(pending.get(key),token))written.add(key);
    }
    public void written(UUID universe,long pos){written(universe,UniverseDimension.OVERWORLD,pos);}
    public void written(UUID universe,UniverseDimension dimension,long pos){Chunk key=new Chunk(universe,dimension,pos);if(pending.containsKey(key))written.add(key);}
    public void closed(UUID universe){for(Chunk key:pending.keySet())if(key.universe().equals(universe))written.add(key);}
    /** The native dependency square can include positions that never receive a holder/read.
     * Retiring only these unused estimates prevents disconnected searches accumulating phantom GiB. */
    public int retireUnused(UUID universe,UniverseDimension dimension,java.util.function.LongPredicate hasHolder) {
        int count=0;
        for(Chunk key:pending.keySet())if(key.universe().equals(universe)&&key.dimension()==dimension
                &&!started.contains(key)&&!hasHolder.test(key.position())&&written.add(key))count++;
        return count;
    }
    public Map<Chunk,Long> sampleBoundary() {
        Map<Chunk,Long> result=new HashMap<>();for(Chunk key:written)result.put(key,pending.get(key));return Map.copyOf(result);
    }
    public void sampled(Map<Chunk,Long> completed) {
        completed.forEach((key,version)->{if(pending.remove(key,version)){written.remove(key);started.remove(key);}});
    }
}
