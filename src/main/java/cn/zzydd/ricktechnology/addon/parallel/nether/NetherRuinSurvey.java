package cn.zzydd.ricktechnology.addon.parallel.nether;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.ChunkPos;
import java.util.BitSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;

/** Durable whole-footprint preflight. No slice may place until every sample is known.
 * A missing/failed read is not a terrain rejection. Samples and the single final decision
 * survive retry/restart; a different load order cannot pick different Y or loot ordinals. */
public final class NetherRuinSurvey {
    public record Decision(NetherRuinPlanner.Site site,int floorY){
        public boolean accepted(){return floorY>=NetherRuinPlanner.MIN_FLOOR;}
    }
    private final NetherRuinPlanner.Site site;
    private final Map<Long,BitSet> samples=new LinkedHashMap<>();
    private Integer committedFloor;
    private ChunkPos committedChunk;
    public NetherRuinSurvey(NetherRuinPlanner.Site site){
        this.site=site;
        if(site.chunks().size()>NetherRuinPlanner.MAX_CHUNKS)throw new IllegalArgumentException("Oversized ruin survey");
    }
    public NetherRuinPlanner.Site site(){return site;}
    public boolean sampled(ChunkPos pos){return samples.containsKey(pos.toLong());}
    public boolean ready(){return committedFloor!=null||samples.size()==site.chunks().size();}
    public boolean submit(ChunkPos pos,BitSet possible){
        if(!site.intersects(pos)||possible.length()>NetherRuinPlanner.ROOF_LIMIT)
            throw new IllegalArgumentException("Invalid ruin sample");
        if(sampled(pos))return false; // first immutable terrain wins, never re-read/re-roll
        var copy=(BitSet)possible.clone();copy.clear(0,NetherRuinPlanner.MIN_FLOOR);
        samples.put(pos.toLong(),copy);return true;
    }
    /** Recovery if a completed target chunk reached disk before SavedData. Its same-chunk
     * placement marker proves the earlier whole-footprint decision. Never survey the
     * already placed structure as if it were untouched terrain, or reroll its floor. */
    public void committed(ChunkPos chunk,int floorY){
        if(!site.intersects(chunk)||floorY<NetherRuinPlanner.MIN_FLOOR
                ||floorY+site.height()-4>NetherRuinPlanner.ROOF_LIMIT)
            throw new IllegalArgumentException("Invalid committed ruin proof");
        if(ready()&&decision().floorY()!=floorY)throw new IllegalStateException("Committed ruin conflicts with saved decision");
        committedFloor=floorY;committedChunk=chunk;
    }
    public Decision decision(){
        if(!ready())throw new IllegalStateException("Nether ruin footprint not fully surveyed");
        if(committedFloor!=null)return new Decision(site,committedFloor);
        var available=new BitSet(NetherRuinPlanner.ROOF_LIMIT);
        available.set(NetherRuinPlanner.MIN_FLOOR,NetherRuinPlanner.ROOF_LIMIT-site.height()+5);
        for(var sample:samples.values())available.and(sample);
        if(available.isEmpty())return new Decision(site,-1);
        // Longer legs accommodate relief; they are not a reason to raise a flat site's deck by 24 blocks.
        // Preserve the complete historical selection range for stored four-block foundations.
        int choices=site.foundationDepth()==4?available.cardinality():Math.min(4,available.cardinality());
        int index=new Random(site.seed()^0x464C4F4F524C564CL).nextInt(choices);
        int y=available.nextSetBit(0);
        while(index-->0)y=available.nextSetBit(y+1);
        return new Decision(site,y);
    }
    public CompoundTag save(){
        var tag=new CompoundTag();tag.put("site",site.save());
        var rows=new ListTag();
        samples.forEach((pos,mask)->{
            var row=new CompoundTag();row.putLong("chunk",pos);row.putLongArray("floors",mask.toLongArray());rows.add(row);
        });
        tag.put("samples",rows);
        if(committedFloor!=null){tag.putInt("committed_floor",committedFloor);tag.putLong("committed_chunk",committedChunk.toLong());}
        if(ready()){tag.putBoolean("ready",true);tag.putInt("floor",decision().floorY());}
        return tag;
    }
    public static NetherRuinSurvey load(CompoundTag tag){
        var survey=new NetherRuinSurvey(NetherRuinPlanner.Site.load(tag.getCompound("site")));
        var rows=tag.getList("samples",Tag.TAG_COMPOUND);
        if(rows.size()>NetherRuinPlanner.MAX_CHUNKS)throw new IllegalArgumentException("Oversized saved ruin survey");
        for(int i=0;i<rows.size();i++){
            var row=rows.getCompound(i);long[] words=row.getLongArray("floors");
            if(words.length>2||!survey.submit(new ChunkPos(row.getLong("chunk")),BitSet.valueOf(words)))
                throw new IllegalArgumentException("Invalid saved ruin sample");
        }
        if(tag.contains("committed_floor",Tag.TAG_INT))
            survey.committed(new ChunkPos(tag.getLong("committed_chunk")),tag.getInt("committed_floor"));
        if(tag.getBoolean("ready")&&(!survey.ready()||survey.decision().floorY()!=tag.getInt("floor")))
            throw new IllegalArgumentException("Inconsistent saved ruin decision");
        return survey;
    }
}
