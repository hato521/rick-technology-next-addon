package cn.zzydd.ricktechnology.addon.parallel.structure;

import cn.zzydd.ricktechnology.addon.parallel.UniverseCatalog;
import cn.zzydd.ricktechnology.addon.parallel.UniverseDimension;
import cn.zzydd.ricktechnology.addon.parallel.nether.NetherRuinKind;
import cn.zzydd.ricktechnology.addon.parallel.nether.NetherRuinPlanner;
import cn.zzydd.ricktechnology.addon.parallel.theme.*;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import java.util.*;

/** Pure candidate enumeration. No world/chunk access and no claim that terrain accepts a site. */
public final class ParallelStructureCandidates {
    public static final int REGION_RADIUS=64;
    public record Candidate(ChunkPos chunk,ParallelStructureKind kind){}
    public record Target(ChunkPos chunk,ResourceLocation id){}
    private ParallelStructureCandidates(){}
    public static List<Candidate> nearby(UniverseCatalog.Entry entry,BlockPos origin,Set<ParallelStructureKind> kinds){
        var found=new HashSet<Candidate>();
        int cx=Math.floorDiv(origin.getX(),64),cz=Math.floorDiv(origin.getZ(),64);
        for(int rz=cz-REGION_RADIUS;rz<=cz+REGION_RADIUS;rz++)for(int rx=cx-REGION_RADIUS;rx<=cx+REGION_RADIUS;rx++){
            var building=ParallelRuinTerrain.site(entry.id(),entry.theme(),rx,rz);
            if(building!=null)add(found,kinds,building.x(),building.z(),ParallelStructureKind.values()[1+building.kind().ordinal()]);
            if(entry.theme()!=UniverseCatalog.Theme.WAR)continue;
            var war=ParallelThemeTerrain.warSite(entry.id(),rx,rz);
            if(war!=null&&ParallelRuinTerrain.warVariant(war)==0&&kinds.contains(ParallelStructureKind.WAR_TRENCH))
                for(int u=war.firstU();u<=war.lastU();u++)add(found,kinds,war.x(u,-11),war.z(u,-11),ParallelStructureKind.WAR_TRENCH);
            var grave=ParallelThemeTerrain.graveSite(entry.id(),rx,rz);
            if(grave!=null)add(found,kinds,grave.x(),grave.z(),ParallelStructureKind.values()[6+ParallelGraves.style(grave)]);
        }
        var result=new ArrayList<>(found);
        result.sort(Comparator.comparingLong((Candidate c)->distance(c.chunk(),origin))
            .thenComparingInt(c->c.chunk().x).thenComparingInt(c->c.chunk().z).thenComparing(Candidate::kind));
        return List.copyOf(result);
    }
    /** Dimension-aware adapter retains the old overworld candidate stream exactly.
     * Nether uses its creation snapshot and one structural roll per region, never one
     * 25% roll for every kind. End has no addon ruins. */
    public static List<Target> nearby(UniverseCatalog.Entry entry,UniverseDimension child,BlockPos origin,Set<ResourceLocation> ids){
        if(child==UniverseDimension.OVERWORLD){
            var kinds=EnumSet.noneOf(ParallelStructureKind.class);
            for(var id:ids){var kind=ParallelStructureKind.from(id);if(kind!=null)kinds.add(kind);}
            if(kinds.isEmpty())return List.of();
            return nearby(entry,origin,kinds).stream().map(c->new Target(c.chunk(),c.kind().id())).toList();
        }
        if(child!=UniverseDimension.NETHER||entry.traits().isLegacy())return List.of();
        int size=entry.traits().generation().netherRuinRegionSize();
        int cx=Math.floorDiv(origin.getX(),size),cz=Math.floorDiv(origin.getZ(),size);
        // Large underground footprints often fail terrain preflight. A 4K window supplied
        // only about ten candidates of one kind, far below the command's 128-check budget.
        int radius=Math.max(1,Math.min(REGION_RADIUS,(16384+size-1)/size));
        var found=new ArrayList<Target>();
        for(int rz=cz-radius;rz<=cz+radius;rz++)for(int rx=cx-radius;rx<=cx+radius;rx++){
            var site=NetherRuinPlanner.site(entry,rx,rz);
            if(site!=null&&ids.contains(site.kind().id()))found.add(new Target(site.anchor(),site.kind().id()));
        }
        found.sort(Comparator.comparingLong((Target c)->distance(c.chunk(),origin))
            .thenComparingInt(c->c.chunk().x).thenComparingInt(c->c.chunk().z).thenComparing(c->c.id().toString()));
        return List.copyOf(found.subList(0,Math.min(ParallelLocate.MAX_CHECKS,found.size())));
    }
    public static boolean known(ResourceLocation id){return ParallelStructureKind.from(id)!=null||NetherRuinKind.from(id)!=null;}
    public static boolean matches(ResourceLocation id,UniverseDimension child,UniverseCatalog.Theme theme){
        if(child==UniverseDimension.NETHER){var kind=NetherRuinKind.from(id);return kind!=null&&kind.theme()==theme;}
        if(child==UniverseDimension.OVERWORLD){var kind=ParallelStructureKind.from(id);return kind!=null&&kind.theme()==theme;}
        return false;
    }
    private static void add(Set<Candidate> found,Set<ParallelStructureKind> kinds,int x,int z,ParallelStructureKind kind){
        if(kinds.contains(kind)&&Math.abs((long)x)<29999984&&Math.abs((long)z)<29999984)
            found.add(new Candidate(new ChunkPos(x>>4,z>>4),kind));
    }
    private static long distance(ChunkPos p,BlockPos origin){
        long x=(long)p.getMiddleBlockX()-origin.getX(),z=(long)p.getMiddleBlockZ()-origin.getZ();return x*x+z*z;
    }
}
