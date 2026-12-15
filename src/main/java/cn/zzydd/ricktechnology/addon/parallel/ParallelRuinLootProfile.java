package cn.zzydd.ricktechnology.addon.parallel;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import java.util.List;
import static cn.zzydd.ricktechnology.addon.parallel.ParallelRuinLootProfile.Reward.*;

/** Linked: ParallelRuinLoot and theme/ParallelRuinPiece. Immutable candidate data only.
 * Stable IDs travel with SupplySite into block-entity ForgeData; missing IDs mean LEGACY.
 * Slot counts, the shared rare gate, world generation and return decay live elsewhere. */
public enum ParallelRuinLootProfile {
    // Exact beta4 order, weights and ranges preserve unopened old containers' random stream.
    LEGACY("legacy",List.of(
        s(Items.ARROW,4,8,32),s(Items.BREAD,3,2,8),s(Items.TORCH,3,8,24),s(Items.IRON_NUGGET,3,8,32),
        s(Items.FLINT,2,3,16),s(Items.STRING,3,4,24),s(Items.GUNPOWDER,3,3,16),s(Items.ROTTEN_FLESH,4,8,45),
        s(Items.BONE,4,6,32),s(Items.BONE_MEAL,3,8,45),s(Items.GLASS_BOTTLE,2,3,12),s(Items.GLOWSTONE_DUST,2,3,12),
        s(Items.CLAY_BALL,3,6,24),s(Items.ENDER_PEARL,1,1,3),s(Items.AMETHYST_SHARD,2,3,12),s(Items.WARPED_FUNGUS,1,1,4),
        s(Items.COAL,3,4,16),s(Items.COPPER_INGOT,2,3,12),s(Items.PAPER,2,4,16),s(Items.LEATHER,2,2,8),
        s(Items.REDSTONE,2,4,16),s(Items.WHEAT,2,6,24)),
        List.of(r(IRON,4,3,12),r(DIAMOND,3,1,3),r(AETHER,3,2,8),r(SUB_AETHER,2,1,4),
            r(SUPER_AETHER,1,1,2),r(OVERLOAD_BOOK,1,1,1),r(DISC,2,1,1))),

    WAR_TRENCH("war_trench",List.of(
        s(Items.ARROW,10,8,24),s(Items.BREAD,8,2,7),s(Items.COAL,7,3,10),s(Items.IRON_NUGGET,7,6,24),
        s(Items.IRON_INGOT,3,1,3),s(Items.GUNPOWDER,2,2,6),s(Items.TORCH,5,6,18),s(Items.FLINT,3,3,10),
        s(Items.STRING,3,3,10),s(Items.BONE,2,2,8),s(Items.REDSTONE,1,2,5),
        s(Items.TNT,1,2,4),s(Items.RABBIT,1,1,5)),
        List.of(r(IRON,24,3,8),r(DIAMOND,2,1,2),r(AETHER,1,1,3),r(SUB_AETHER,1,1,2),
            r(SUPER_AETHER,1,1,1),r(OVERLOAD_BOOK,1,1,1),r(DISC,1,1,1),
            r(EXPERIENCE_BOTTLE,1,3,8),r(EMERALD,1,2,6))),

    WAR_ARTILLERY("war_artillery",List.of(
        s(Items.IRON_INGOT,10,2,6),s(Items.GUNPOWDER,10,4,14),s(Items.REDSTONE,8,4,14),s(Items.COAL,8,4,14),
        s(Items.IRON_NUGGET,4,8,24),s(Items.COPPER_INGOT,4,3,10),s(Items.FLINT,3,3,10),
        s(Items.ARROW,2,4,12),s(Items.BREAD,2,2,5),s(Items.TORCH,2,4,12),
        s(Items.TNT,1,2,4),s(Items.BLAZE_ROD,1,1,5)),
        List.of(r(IRON,5,4,12),r(DIAMOND,3,1,3),r(AETHER,6,2,8),r(SUB_AETHER,3,1,4),
            r(SUPER_AETHER,2,1,2),r(OVERLOAD_BOOK,1,1,1),r(DISC,1,1,1),
            r(EXPERIENCE_BOTTLE,1,3,8),r(LAPIS,1,5,10),r(FIRE_RESISTANCE,1,1,1))),

    WAR_OUTPOST("war_outpost",List.of(
        s(Items.ARROW,8,8,28),s(Items.BREAD,7,3,8),s(Items.COOKED_BEEF,3,2,5),s(Items.IRON_INGOT,5,2,5),
        s(Items.COAL,7,4,12),s(Items.IRON_NUGGET,4,8,24),s(Items.REDSTONE,3,3,8),s(Items.GUNPOWDER,2,2,7),
        s(Items.TORCH,4,6,18),s(Items.STRING,3,3,12),s(Items.LEATHER,2,2,6),
        s(Items.WHEAT,2,1,5),s(Items.POTATO,2,1,5),s(Items.BEEF,1,1,5),s(Items.PORKCHOP,1,1,5),
        s(Items.CHICKEN,1,1,5),s(Items.MUTTON,1,1,5),s(Items.RABBIT,1,1,5),s(Items.COD,1,1,5),s(Items.SALMON,1,1,5)),
        List.of(r(IRON,10,3,10),r(DIAMOND,3,1,3),r(AETHER,2,2,6),r(SUB_AETHER,1,1,3),
            r(SUPER_AETHER,1,1,1),r(OVERLOAD_BOOK,1,1,1),r(DISC,1,1,1),
            r(EXPERIENCE_BOTTLE,1,3,8),r(EMERALD,2,2,6),r(GOLDEN_APPLE,1,1,1))),

    DERELICT_LABORATORY("derelict_laboratory",List.of(
        s(Items.REDSTONE,10,4,14),s(Items.AMETHYST_SHARD,9,3,10),s(Items.GLASS_BOTTLE,8,3,10),
        s(Items.GLOWSTONE_DUST,4,3,9),s(Items.CLAY_BALL,4,4,14),s(Items.ENDER_PEARL,2,1,2),
        s(Items.WARPED_FUNGUS,2,1,3),s(Items.PAPER,4,4,12),s(Items.BOOK,2,1,3),
        s(Items.COPPER_INGOT,3,3,9),s(Items.IRON_INGOT,2,1,4),s(Items.BREAD,2,2,5),
        s(Items.NETHER_WART,2,2,6),s(Items.MAGMA_CREAM,1,1,3),s(Items.BLAZE_ROD,1,1,5),
        s(Items.SPIDER_EYE,2,1,3),s(Items.FERMENTED_SPIDER_EYE,1,1,2)),
        List.of(r(IRON,3,3,10),r(DIAMOND,3,1,3),r(AETHER,7,2,8),r(SUB_AETHER,4,1,4),
            r(SUPER_AETHER,2,1,2),r(OVERLOAD_BOOK,1,1,1),r(DISC,1,1,1),
            r(EXPERIENCE_BOTTLE,2,3,8),r(LAPIS,2,5,10),r(WITHER_ROSE,1,1,1),r(FIRE_RESISTANCE,1,1,1))),

    DERELICT_GREENHOUSE("derelict_greenhouse",List.of(
        s(Items.BREAD,7,2,7),s(Items.CARROT,6,3,10),s(Items.POTATO,6,1,5),s(Items.BONE_MEAL,9,6,24),
        s(Items.WHEAT_SEEDS,7,4,16),s(Items.PUMPKIN_SEEDS,3,2,8),s(Items.MELON_SEEDS,3,2,8),
        s(Items.BROWN_MUSHROOM,5,2,8),s(Items.RED_MUSHROOM,5,2,8),s(Items.WHEAT,5,1,5),
        s(Items.SUGAR_CANE,3,3,10),s(Items.GLASS_BOTTLE,2,2,6),s(Items.WARPED_FUNGUS,2,1,3),
        s(Items.BEETROOT,2,1,5),s(Items.COCOA_BEANS,1,1,3),s(Items.SWEET_BERRIES,2,2,6)),
        List.of(r(IRON,24,2,6),r(DIAMOND,2,1,1),r(AETHER,1,1,2),r(SUB_AETHER,1,1,1),
            r(SUPER_AETHER,1,1,1),r(OVERLOAD_BOOK,1,1,1),r(DISC,1,1,1),
            r(EMERALD,2,2,6),r(EXPERIENCE_BOTTLE,1,3,8),r(WITHER_ROSE,1,1,1),r(GOLDEN_APPLE,1,1,1))),

    DERELICT_ARCHIVE("derelict_archive",List.of(
        s(Items.BOOK,10,1,4),s(Items.PAPER,12,4,16),s(Items.LEATHER,8,2,7),s(Items.REDSTONE,4,3,9),
        s(Items.GLASS_BOTTLE,3,2,6),s(Items.AMETHYST_SHARD,3,2,6),s(Items.STRING,3,2,8),
        s(Items.BREAD,3,2,5),s(Items.TORCH,3,4,12),s(Items.FEATHER,3,2,8),s(Items.COMPASS,1,1,1)),
        List.of(r(IRON,3,3,8),r(DIAMOND,2,1,2),r(AETHER,2,2,5),r(SUB_AETHER,1,1,3),
            r(SUPER_AETHER,1,1,1),r(OVERLOAD_BOOK,4,1,1),r(ENCHANTED_BOOK,4,1,1),r(DISC,4,1,1),
            r(EXPERIENCE_BOTTLE,3,3,8),r(EMERALD,1,2,6),r(LAPIS,2,5,10))),

    // Keep the common 23-27 occupied-slot contract, with small stacks and very low high-value weights.
    WAR_GRAVE("war_grave",List.of(
        s(Items.BONE,12,1,3),s(Items.ROTTEN_FLESH,8,1,3),s(Items.IRON_NUGGET,6,1,3),
        s(Items.COAL,5,1,2),s(Items.IRON_INGOT,1,1,1),s(Items.STRING,4,1,2),s(Items.FLINT,3,1,2)),
        List.of(r(IRON,94,1,2),r(DIAMOND,1,1,1),r(AETHER,1,1,1),r(SUB_AETHER,1,1,1),
            r(SUPER_AETHER,1,1,1),r(OVERLOAD_BOOK,1,1,1),r(DISC,1,1,1),r(WITHER_ROSE,1,1,1))),

    // Handoff 6.3/6.4. The structure-level scrap reward is deliberately absent from both pools.
    NETHER_ARTILLERY("nether_artillery",List.of(
        s(Items.QUARTZ,8,5,9),s(Items.GOLD_NUGGET,6,6,18),s(Items.IRON_NUGGET,10,6,18),
        s(Items.COAL,6,2,6),s(Items.REDSTONE,12,3,10),s(Items.GUNPOWDER,12,2,6),
        s(Items.ARROW,6,4,12),s(Items.OBSIDIAN,4,1,3),s(Items.GLOWSTONE_DUST,3,2,6),
        s(Items.TNT,3,2,4),s(Items.BLAZE_ROD,2,1,5),s(Items.MAGMA_CREAM,1,1,3),s(Items.FIRE_CHARGE,2,1,3)),
        List.of(r(GOLD,24,2,5),r(CRYING_OBSIDIAN,10,1,2),r(DIAMOND,6,1,2),r(AETHER,8,1,3),
            r(SUB_AETHER,3,1,2),r(SUPER_AETHER,1,1,1),r(OVERLOAD_BOOK,2,1,1),r(ENCHANTED_BOOK,1,1,1),r(DISC,1,1,1),
            r(EXPERIENCE_BOTTLE,1,3,8),r(LAPIS,1,5,10),r(FIRE_RESISTANCE,2,1,1))),
    NETHER_SUPPLY_BRIDGE("nether_supply_bridge",List.of(
        s(Items.QUARTZ,6,5,9),s(Items.GOLD_NUGGET,10,6,18),s(Items.IRON_NUGGET,6,6,18),
        s(Items.COAL,6,2,6),s(Items.REDSTONE,4,3,10),s(Items.GUNPOWDER,4,2,6),
        s(Items.ARROW,10,4,12),s(Items.OBSIDIAN,3,1,3),s(Items.GLOWSTONE_DUST,3,2,6),
        s(Items.BAKED_POTATO,8,2,5),s(Items.WHEAT,1,1,5),s(Items.POTATO,1,1,5),
        s(Items.BEEF,1,1,5),s(Items.PORKCHOP,1,1,5),s(Items.CHICKEN,1,1,5),s(Items.MUTTON,1,1,5),s(Items.RABBIT,1,1,5),
        s(Items.COD,1,1,5),s(Items.SALMON,1,1,5),s(Items.NETHER_WART,1,2,6),s(Items.MAGMA_CREAM,1,1,3),
        s(Items.BLAZE_ROD,1,1,5),s(Items.TNT,1,2,4)),
        List.of(r(GOLD,28,2,5),r(CRYING_OBSIDIAN,6,1,2),r(DIAMOND,6,1,2),r(AETHER,4,1,3),
            r(SUB_AETHER,2,1,2),r(SUPER_AETHER,1,1,1),r(OVERLOAD_BOOK,1,1,1),r(ENCHANTED_BOOK,1,1,1),r(DISC,2,1,1),
            r(EMERALD,2,2,6),r(EXPERIENCE_BOTTLE,1,3,8),r(FIRE_RESISTANCE,2,1,1),r(GOLDEN_APPLE,1,1,1))),
    NETHER_ENERGY_STATION("nether_energy_station",List.of(
        s(Items.QUARTZ,12,5,9),s(Items.GOLD_NUGGET,6,6,18),s(Items.IRON_NUGGET,4,6,18),
        s(Items.COAL,4,2,6),s(Items.REDSTONE,10,3,10),s(Items.OBSIDIAN,5,1,3),
        s(Items.GLOWSTONE_DUST,8,2,6),s(Items.MAGMA_CREAM,6,1,3),s(Items.GLASS_BOTTLE,5,2,6),
        s(Items.NETHER_WART,1,2,6),s(Items.BLAZE_ROD,2,1,5),s(Items.FIRE_CHARGE,2,1,3),s(Items.TNT,1,2,4)),
        List.of(r(GOLD,18,2,5),r(CRYING_OBSIDIAN,14,1,2),r(DIAMOND,6,1,2),r(AETHER,12,1,3),
            r(SUB_AETHER,5,1,2),r(SUPER_AETHER,2,1,1),r(OVERLOAD_BOOK,2,1,1),r(ENCHANTED_BOOK,2,1,1),r(DISC,1,1,1),
            r(EXPERIENCE_BOTTLE,1,3,8),r(LAPIS,2,5,10),r(FIRE_RESISTANCE,3,1,1))),
    NETHER_FUNGAL_LAB("nether_fungal_lab",List.of(
        s(Items.QUARTZ,6,5,9),s(Items.GOLD_NUGGET,3,6,18),s(Items.IRON_NUGGET,2,6,18),
        s(Items.COAL,2,2,6),s(Items.REDSTONE,8,3,10),s(Items.OBSIDIAN,2,1,3),
        s(Items.GLOWSTONE_DUST,8,2,6),s(Items.MAGMA_CREAM,2,1,3),s(Items.GLASS_BOTTLE,10,2,6),
        s(Items.BONE_MEAL,6,3,8),s(Items.WARPED_FUNGUS,8,1,3),s(Items.CRIMSON_FUNGUS,8,1,3),
        s(Items.NETHER_WART,2,2,6),s(Items.PAPER,8,2,6),
        s(Items.BLAZE_ROD,1,1,5),s(Items.SPIDER_EYE,2,1,3),s(Items.FERMENTED_SPIDER_EYE,1,1,2)),
        List.of(r(GOLD,12,2,5),r(CRYING_OBSIDIAN,6,1,2),r(DIAMOND,6,1,2),r(AETHER,10,1,3),
            r(SUB_AETHER,4,1,2),r(SUPER_AETHER,2,1,1),r(OVERLOAD_BOOK,4,1,1),r(ENCHANTED_BOOK,8,1,1),r(DISC,2,1,1),
            r(EXPERIENCE_BOTTLE,2,3,8),r(LAPIS,2,5,10),r(EMERALD,1,2,6),r(WITHER_ROSE,1,1,1),r(FIRE_RESISTANCE,2,1,1)));

    public enum Reward {
        IRON,DIAMOND,AETHER,SUB_AETHER,SUPER_AETHER,OVERLOAD_BOOK,ENCHANTED_BOOK,DISC,GOLD,CRYING_OBSIDIAN,
        EXPERIENCE_BOTTLE,EMERALD,LAPIS,WITHER_ROSE,FIRE_RESISTANCE,GOLDEN_APPLE
    }
    public record Supply(Item item,int weight,int min,int max){}
    public record RareSupply(Reward reward,int weight,int min,int max){}
    private final String id;
    private final List<Supply> common;
    private final List<RareSupply> rare;
    ParallelRuinLootProfile(String id,List<Supply> common,List<RareSupply> rare){
        this.id=id;this.common=List.copyOf(common);this.rare=List.copyOf(rare);
    }
    public String id(){return id;}
    public List<Supply> common(){return common;}
    public List<RareSupply> rare(){return rare;}
    public boolean nether(){return ordinal()>=NETHER_ARTILLERY.ordinal();}
    public static ParallelRuinLootProfile fromId(String id){
        for(var profile:values())if(profile.id.equals(id))return profile;
        return LEGACY;
    }
    private static Supply s(Item item,int weight,int min,int max){return new Supply(item,weight,min,max);}
    private static RareSupply r(Reward reward,int weight,int min,int max){return new RareSupply(reward,weight,min,max);}
}
