package cn.zzydd.ricktechnology.addon.parallel.structure;

import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.parallel.UniverseCatalog;
import net.minecraft.resources.ResourceLocation;

/** Shared IDs for actual theme plans, the vanilla structure registry and locate candidates. */
public enum ParallelStructureKind {
    WAR_TRENCH("war_trench",UniverseCatalog.Theme.WAR),
    WAR_ARTILLERY("war_artillery",UniverseCatalog.Theme.WAR),
    WAR_OUTPOST("war_outpost",UniverseCatalog.Theme.WAR),
    DERELICT_LABORATORY("derelict_laboratory",UniverseCatalog.Theme.DERELICT),
    DERELICT_GREENHOUSE("derelict_greenhouse",UniverseCatalog.Theme.DERELICT),
    DERELICT_ARCHIVE("derelict_archive",UniverseCatalog.Theme.DERELICT),
    GRAVE_HEDGE_CROSS("grave_hedge_cross",UniverseCatalog.Theme.WAR),
    GRAVE_STONE_BED("grave_stone_bed",UniverseCatalog.Theme.WAR),
    GRAVE_MEMORIAL("grave_memorial",UniverseCatalog.Theme.WAR);

    private final ResourceLocation id;
    private final UniverseCatalog.Theme theme;
    ParallelStructureKind(String path,UniverseCatalog.Theme theme){id=new ResourceLocation(RickTechnologyAddon.ID,path);this.theme=theme;}
    public ResourceLocation id(){return id;}
    public UniverseCatalog.Theme theme(){return theme;}
    public boolean grave(){return ordinal()>=6;}
    public static ParallelStructureKind from(ResourceLocation id){
        for(var kind:values())if(kind.id.equals(id))return kind;return null;
    }
}
