package cn.zzydd.ricktechnology.addon.parallel.nether;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.HashMap;
import java.util.Map;

/** Stored in the owning parallel Nether's independent data storage, never the host overworld.
 * A decision is geometric evidence, not a StructureStart: only committed slices register starts. */
public final class NetherRuinLedger extends SavedData {
    private final Map<Long,NetherRuinSurvey> sites=new HashMap<>();
    public static NetherRuinLedger get(ServerLevel level){
        return level.getDataStorage().computeIfAbsent(NetherRuinLedger::load,NetherRuinLedger::new,
            "rick_technology_addon_nether_ruins");
    }
    public NetherRuinSurvey survey(NetherRuinPlanner.Site candidate){
        long key=ChunkPos.asLong(candidate.regionX(),candidate.regionZ());
        var survey=sites.get(key);
        if(survey!=null){
            if(!survey.site().equals(candidate))throw new IllegalStateException("Nether ruin snapshot changed for existing region");
            return survey;
        }
        survey=new NetherRuinSurvey(candidate);sites.put(key,survey);setDirty();return survey;
    }
    public NetherRuinSurvey existing(NetherRuinPlanner.Site candidate){
        return sites.get(ChunkPos.asLong(candidate.regionX(),candidate.regionZ()));
    }
    @Override public CompoundTag save(CompoundTag tag){
        tag.putInt("schema",1);var rows=new ListTag();
        sites.values().forEach(survey->rows.add(survey.save()));tag.put("sites",rows);return tag;
    }
    public static NetherRuinLedger load(CompoundTag tag){
        if(tag.getInt("schema")!=1)throw new IllegalArgumentException("Unsupported Nether ruin ledger schema");
        var ledger=new NetherRuinLedger();var rows=tag.getList("sites",Tag.TAG_COMPOUND);
        for(int i=0;i<rows.size();i++){
            var survey=NetherRuinSurvey.load(rows.getCompound(i));var site=survey.site();
            if(ledger.sites.putIfAbsent(ChunkPos.asLong(site.regionX(),site.regionZ()),survey)!=null)
                throw new IllegalArgumentException("Duplicate Nether ruin region");
        }
        return ledger;
    }
}
