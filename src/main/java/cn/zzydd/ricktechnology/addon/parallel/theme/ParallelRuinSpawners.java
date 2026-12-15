package cn.zzydd.ricktechnology.addon.parallel.theme;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.common.extensions.IForgeEntity;
import java.util.UUID;

/** Linked: ParallelThemeTerrain plans locations; ParallelChunkRules installs these local fixtures.
 * Vanilla spawner data owns timing and entity persistence; these events only affect its marked guards.
 * No ticking task, neighbouring chunk lookup or changes to ordinary spawners/mobs. */
@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID)
public final class ParallelRuinSpawners {
    private static final String GUARD="rtaddonRuinGuard";
    private static final UUID HEALTH=UUID.fromString("4c5eaac3-d6b6-4ef0-a66f-e0115b209df5");
    private static final UUID ATTACK=UUID.fromString("7b90572c-cf8a-44ec-8c8e-156753c012ef");
    private ParallelRuinSpawners(){}

    public static SpawnerBlockEntity create(ParallelThemeScan scan,BlockPos pos,long seed){
        var biome=scan.chunk().getNoiseBiome(pos.getX()>>2,pos.getY()>>2,pos.getZ()>>2);
        RandomSource random=RandomSource.create(seed);
        EntityType<?> type=switch(random.nextInt(3)){
            case 0 -> EntityType.ZOMBIE;
            case 1 -> EntityType.SPIDER;
            default -> EntityType.CREEPER;
        };
        if(biome.is(Biomes.DESERT)&&random.nextBoolean())type=EntityType.HUSK;
        else if((biome.is(Biomes.SWAMP)||biome.is(Biomes.MANGROVE_SWAMP))&&random.nextBoolean())type=EntityType.SLIME;
        var entity=new CompoundTag();entity.putString("id",BuiltInRegistries.ENTITY_TYPE.getKey(type).toString());
        var marker=new CompoundTag();marker.putBoolean(GUARD,true);entity.put("ForgeData",marker);
        if(type==EntityType.SLIME)entity.putInt("Size",1); // medium slime: native size is 2
        var spawnData=new CompoundTag();spawnData.put("entity",entity);
        // Ruins can be open to the sky. Native spawn placement/collision and nearby-entity caps remain.
        var rules=new CompoundTag();rules.put("block_light_limit",lightRange());rules.put("sky_light_limit",lightRange());
        spawnData.put("custom_spawn_rules",rules);
        var data=new CompoundTag();data.put("SpawnData",spawnData);
        var potential=new CompoundTag();potential.putInt("weight",1);potential.put("data",spawnData.copy());
        var potentials=new ListTag();potentials.add(potential);data.put("SpawnPotentials",potentials);
        data.putShort("Delay",(short)40);data.putShort("MinSpawnDelay",(short)200);data.putShort("MaxSpawnDelay",(short)800);
        data.putShort("SpawnCount",(short)2);data.putShort("MaxNearbyEntities",(short)6);
        data.putShort("RequiredPlayerRange",(short)16);data.putShort("SpawnRange",(short)4);
        var spawner=new SpawnerBlockEntity(pos,Blocks.SPAWNER.defaultBlockState());
        spawner.load(data);
        return spawner;
    }
    private static CompoundTag lightRange(){
        var result=new CompoundTag();result.putInt("min_inclusive",0);result.putInt("max_inclusive",15);return result;
    }
    /** Slime restores size while loading NBT. Apply after that native work, once per spawned guard. */
    @SubscribeEvent public static void spawned(EntityJoinLevelEvent event){
        if(event.getLevel().isClientSide()||!(event.getEntity() instanceof Mob mob)||!((IForgeEntity)mob).getPersistentData().getBoolean(GUARD))return;
        var health=mob.getAttribute(Attributes.MAX_HEALTH);
        if(health==null||health.getModifier(HEALTH)!=null)return;
        health.addPermanentModifier(new AttributeModifier(HEALTH,"Parallel ruin health",2,AttributeModifier.Operation.MULTIPLY_TOTAL));
        var attack=mob.getAttribute(Attributes.ATTACK_DAMAGE);
        if(attack!=null)attack.addPermanentModifier(new AttributeModifier(ATTACK,"Parallel ruin attack",.5,AttributeModifier.Operation.MULTIPLY_TOTAL));
        mob.setHealth(mob.getMaxHealth());
        Diagnostics.debug("UNIVERSE_RUIN_GUARD","type",BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()),"health",mob.getMaxHealth());
    }
    /** Creepers use explosion damage rather than ATTACK_DAMAGE. Keep native radius/block destruction. */
    @SubscribeEvent public static void creeperDamage(LivingHurtEvent event){
        if(event.getSource().is(net.minecraft.tags.DamageTypeTags.IS_EXPLOSION)
                &&event.getSource().getDirectEntity() instanceof Creeper creeper&&((IForgeEntity)creeper).getPersistentData().getBoolean(GUARD))
            event.setAmount(event.getAmount()*1.5F);
    }
}
