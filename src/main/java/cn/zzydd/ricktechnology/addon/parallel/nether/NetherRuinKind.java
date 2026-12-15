package cn.zzydd.ricktechnology.addon.parallel.nether;

import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.config.MultiverseOptions;
import cn.zzydd.ricktechnology.addon.parallel.ParallelRuinLootProfile;
import cn.zzydd.ricktechnology.addon.parallel.UniverseCatalog;
import net.minecraft.resources.ResourceLocation;

/** Independent IDs: appending Nether ruins must not change the old nine-kind ordinal contract. */
public enum NetherRuinKind {
    ARTILLERY("nether_artillery","WAR_ARTILLERY",UniverseCatalog.Theme.WAR,ParallelRuinLootProfile.NETHER_ARTILLERY),
    SUPPLY_BRIDGE("nether_supply_bridge","WAR_BRIDGE",UniverseCatalog.Theme.WAR,ParallelRuinLootProfile.NETHER_SUPPLY_BRIDGE),
    ENERGY_STATION("nether_energy_station","DERELICT_ENERGY",UniverseCatalog.Theme.DERELICT,ParallelRuinLootProfile.NETHER_ENERGY_STATION),
    FUNGAL_LAB("nether_fungal_lab","DERELICT_LABORATORY",UniverseCatalog.Theme.DERELICT,ParallelRuinLootProfile.NETHER_FUNGAL_LAB);
    private final ResourceLocation id;
    private final String weightKey;
    private final UniverseCatalog.Theme theme;
    private final ParallelRuinLootProfile profile;
    NetherRuinKind(String id,String weightKey,UniverseCatalog.Theme theme,ParallelRuinLootProfile profile) {
        this.id=new ResourceLocation(RickTechnologyAddon.ID,id);this.weightKey=weightKey;this.theme=theme;this.profile=profile;
    }
    public ResourceLocation id(){return id;}
    public UniverseCatalog.Theme theme(){return theme;}
    public ParallelRuinLootProfile profile(){return profile;}
    public double weight(MultiverseOptions options){return options.netherRuinWeight(weightKey);}
    public int width(MultiverseOptions o){return switch(this){
        case ARTILLERY->o.netherArtilleryWidth();case SUPPLY_BRIDGE->o.netherBridgeWidth();
        case ENERGY_STATION->o.netherEnergyWidth();case FUNGAL_LAB->o.netherLaboratoryWidth();};}
    public int depth(MultiverseOptions o){return switch(this){
        case ARTILLERY->o.netherArtilleryLength();case SUPPLY_BRIDGE->o.netherBridgeLength();
        case ENERGY_STATION->o.netherEnergyLength();case FUNGAL_LAB->o.netherLaboratoryLength();};}
    public int height(MultiverseOptions o){return switch(this){
        case ARTILLERY->o.netherArtilleryHeight();case SUPPLY_BRIDGE->o.netherBridgeHeight();
        case ENERGY_STATION->o.netherEnergyHeight();case FUNGAL_LAB->o.netherLaboratoryHeight();};}
    public static NetherRuinKind from(ResourceLocation id){
        for(var kind:values())if(kind.id.equals(id))return kind;return null;
    }
}
