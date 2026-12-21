package cn.zzydd.ricktechnology.addon.weapon;

import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.config.AddonConfigFile;
import cn.zzydd.ricktechnology.addon.server.BindingStore;
import cn.zzydd.ricktechnology.addon.server.ServerRuntime;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.CombatTracker;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.WalkAnimationState;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.Vec3;
import net.minecraft.resources.ResourceLocation;
import java.lang.reflect.Constructor;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** Runs actual transformed native hurt/knockback/actuallyHurt; world/sound/stat edges are isolated fixtures. */
public final class WeaponDamageRuntimeTest {
    public static final class Creature extends ArmorStand {
        float health,absorption;
        private Creature(){super(null,0,0,0);}
        @Override public boolean isInvulnerableTo(DamageSource source){return false;}
        @Override protected float getDamageAfterArmorAbsorb(DamageSource source,float amount){return amount;}
        @Override protected float getDamageAfterMagicAbsorb(DamageSource source,float amount){return amount;}
        @Override public float getAbsorptionAmount(){return absorption;}
        @Override public void setAbsorptionAmount(float value){absorption=Math.max(0,value);}
        @Override public float getHealth(){return health;}
        @Override public void setHealth(float value){health=value;}
        @Override public CombatTracker getCombatTracker(){return TRACKER;}
        @Override public void gameEvent(GameEvent event){}
        public void damage(DamageSource source,float amount){super.actuallyHurt(source,amount);}
    }
    public static class Human extends ServerPlayer {
        float health,absorption;
        protected Human(){super(null,null,null);}
        @Override public boolean isInvulnerableTo(DamageSource source){return false;}
        @Override protected float getDamageAfterArmorAbsorb(DamageSource source,float amount){return amount;}
        @Override protected float getDamageAfterMagicAbsorb(DamageSource source,float amount){return amount;}
        @Override public float getAbsorptionAmount(){return absorption;}
        @Override public void setAbsorptionAmount(float value){absorption=Math.max(0,value);}
        @Override public float getHealth(){return health;}
        @Override public void setHealth(float value){health=value;}
        @Override public CombatTracker getCombatTracker(){return TRACKER;}
        @Override public void gameEvent(GameEvent event){}
        @Override public void causeFoodExhaustion(float value){}
        @Override public void awardStat(ResourceLocation statistic,int value){}
        public void damage(DamageSource source,float amount){super.actuallyHurt(source,amount);}
    }
    private static final class World extends ServerLevel {
        private World(){super(null,null,null,null,null,null,null,false,0,null,false,null);}
        @Override public long getGameTime(){return 1;}
        @Override public void broadcastDamageEvent(Entity entity,DamageSource source){}
    }
    /** No hurt or knockback override: the actual transformed native methods perform the test. */
    private static final class KnockbackTarget extends LivingEntity {
        float health,absorption;World world;boolean nativeMitigation;
        int armor;double toughness;List<ItemStack> gear=List.of();net.minecraft.world.effect.MobEffectInstance resistance;
        private KnockbackTarget(){super(null,null);}
        @Override public Level level(){return world;}
        @Override public boolean isInvulnerableTo(DamageSource source){return false;}
        @Override public boolean isSleeping(){return false;}
        @Override public boolean isDamageSourceBlocked(DamageSource source){return false;}
        @Override protected void playHurtSound(DamageSource source){}
        @Override protected float getDamageAfterArmorAbsorb(DamageSource source,float amount){return nativeMitigation?super.getDamageAfterArmorAbsorb(source,amount):amount;}
        @Override protected float getDamageAfterMagicAbsorb(DamageSource source,float amount){return nativeMitigation?super.getDamageAfterMagicAbsorb(source,amount):amount;}
        @Override protected void hurtArmor(DamageSource source,float amount){}
        @Override public int getArmorValue(){return armor;}
        @Override public double getAttributeValue(Attribute attribute){return attribute==net.minecraft.world.entity.ai.attributes.Attributes.ARMOR_TOUGHNESS?toughness:0;}
        @Override public boolean hasEffect(net.minecraft.world.effect.MobEffect effect){return effect==net.minecraft.world.effect.MobEffects.DAMAGE_RESISTANCE&&resistance!=null;}
        @Override public net.minecraft.world.effect.MobEffectInstance getEffect(net.minecraft.world.effect.MobEffect effect){return hasEffect(effect)?resistance:null;}
        @Override public float getAbsorptionAmount(){return absorption;}
        @Override public void setAbsorptionAmount(float value){absorption=Math.max(0,value);}
        @Override public float getHealth(){return health;}
        @Override public void setHealth(float value){health=value;}
        @Override public CombatTracker getCombatTracker(){return TRACKER;}
        @Override public void gameEvent(GameEvent event){}
        @Override public Iterable<ItemStack> getArmorSlots(){return gear;}
        @Override public ItemStack getItemBySlot(EquipmentSlot slot){return ItemStack.EMPTY;}
        @Override public void setItemSlot(EquipmentSlot slot,ItemStack item){}
        @Override public HumanoidArm getMainArm(){return HumanoidArm.RIGHT;}
        public void damage(DamageSource source,float amount){super.actuallyHurt(source,amount);}
    }
    private static final CombatTracker TRACKER=new CombatTracker(null){@Override public void recordDamage(DamageSource source,float amount){}};
    public static void main(String[] args)throws Exception{
        SharedConstants.tryDetectVersion();Bootstrap.bootStrap();
        for(Class<?> type:new Class<?>[]{LivingEntity.class,net.minecraft.world.entity.player.Player.class})
            assert Arrays.stream(type.getDeclaredMethods()).anyMatch(m->m.getName().contains("rtaddon$ignoreAbsorption")):"Requires actual transformed native class "+type;
        var field=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");field.setAccessible(true);var unsafe=(sun.misc.Unsafe)field.get(null);
        Creature creature=(Creature)unsafe.allocateInstance(Creature.class);Human human=(Human)unsafe.allocateInstance(Human.class);
        DamageSource source=new DamageSource(Holder.direct(new DamageType("weapon_test",0)));
        DamageSource unrelated=new DamageSource(Holder.direct(new DamageType("unrelated_test",0)));
        var current=WeaponDamage.class.getDeclaredField("CURRENT");current.setAccessible(true);
        @SuppressWarnings("unchecked") ThreadLocal<Object> scope=(ThreadLocal<Object>)current.get(null);
        Constructor<?> context=Class.forName(WeaponDamage.class.getName()+"$HitContext").getDeclaredConstructors()[0];context.setAccessible(true);
        for(LivingEntity target:new LivingEntity[]{creature,human}){
            reset(target);damage(target,source,6);
            assert target.getHealth()==100&&target.getAbsorptionAmount()==14:"Ordinary native damage consumes absorption";
            reset(target);Object hit=context(context,target,source,true,false,false,false);scope.set(hit);
            try{
                damage(target,source,6);damage(target,source,6);
                assert target.getHealth()==100&&target.getAbsorptionAmount()==8:"Ordinary weapon damage consumes absorption first";
                assert WeaponDamage.allowsVoidDamage(target,source)&&!WeaponDamage.allowsVoidDamage(target,unrelated);
                damage(target,unrelated,6);
                assert target.getHealth()==100&&target.getAbsorptionAmount()==2:"Nested unrelated damage must use native absorption";
                damage(target,source,6);
                assert target.getHealth()==96&&target.getAbsorptionAmount()==0:"Only damage exceeding absorption reaches health";
                assert !WeaponDamage.bypassAbsorption(target==creature?human:creature,source):"Other targets remain native";
            }finally{scope.remove();}
            reset(target);scope.set(context(context,target,source,true,false,true,false));
            try{
                damage(target,source,6);assert target.getHealth()==94&&target.getAbsorptionAmount()==20:"Execution alone bypasses and preserves absorption";
                damage(target,unrelated,6);assert target.getHealth()==94&&target.getAbsorptionAmount()==14:"Unrelated source stays native inside execution";
                assert !WeaponDamage.bypassAbsorption(target==creature?human:creature,source);
            }finally{scope.remove();}
            assert !WeaponDamage.bypassAbsorption(target,source)&&!WeaponDamage.allowsVoidDamage(target,source);
        }
        verifyKnockback(unsafe,scope,context);
        verifyMitigation(unsafe,scope,context);
        WeaponPolicyTest.verify(unsafe);
        verifyBlast(unsafe);
        System.out.println("PASS transformed native weapon damage: LivingEntity and Player ordinary actuallyHurt consumes absorption before health, execution alone bypasses and preserves absorption for exact target+source; unrelated damage remains native, same-phase exception scoped and cleared; repeated laser native hurt preserves existing motion while single/blast, unrelated sources and other targets retain native knockback");
    }
    /** Only world enumeration and the final hurt edge are fixtures; blast, config, bands and execution run as shipped. */
    private static final class BlastWorld extends ServerLevel {
        BlastServer server;net.minecraft.core.RegistryAccess registries;BlastTarget target;
        private BlastWorld(){super(null,null,null,null,null,null,null,false,0,null,false,null);}
        @Override public net.minecraft.server.MinecraftServer getServer(){return server;}
        @Override public net.minecraft.core.RegistryAccess registryAccess(){return registries;}
        @Override public <T extends Entity> List<T> getEntitiesOfClass(Class<T> type,net.minecraft.world.phys.AABB box,java.util.function.Predicate<? super T> predicate){
            T candidate=type.cast(target);return predicate.test(candidate)?List.of(candidate):List.of();
        }
    }
    private static final class BlastServer extends net.minecraft.server.dedicated.DedicatedServer {
        BlastRoster roster;
        private BlastServer(){super(null,null,null,null,null,null,null,null);}
        @Override public boolean isPvpAllowed(){return true;}
        @Override public net.minecraft.server.dedicated.DedicatedPlayerList getPlayerList(){return roster;}
    }
    private static final class BlastRoster extends net.minecraft.server.dedicated.DedicatedPlayerList {
        BlastTarget owner;
        private BlastRoster(){super(null,null,null);}
        @Override public ServerPlayer getPlayer(UUID id){return owner.id.equals(id)?owner:null;}
    }
    private static final class BlastTarget extends Human {
        UUID id;BlastWorld world;net.minecraft.world.entity.player.Inventory inventory;boolean boss;
        int hits;float amount;DamageSource source;boolean execute,bypassMitigation,laser;
        private BlastTarget(){super();}
        @Override public UUID getUUID(){return id;}
        @Override public Level level(){return world;}
        @Override public ServerLevel serverLevel(){return world;}
        @Override public boolean isSpectator(){return false;}
        @Override public boolean canHarmPlayer(net.minecraft.world.entity.player.Player other){return true;}
        @Override public net.minecraft.world.entity.player.Inventory getInventory(){return inventory;}
        @Override public net.minecraft.world.entity.EntityType<?> getType(){return boss?net.minecraft.world.entity.EntityType.WITHER:net.minecraft.world.entity.EntityType.PLAYER;}
        @Override public double getAttributeValue(Attribute attribute){return attribute==net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH?100:0;}
        @Override public boolean hurt(DamageSource value,float damage){
            assert WeaponDamage.suppressKnockback(this,value)==laser;
            assert invulnerableTime==0:"Blast temporarily bypasses existing hurt cooldown";
            hits++;amount=damage;source=value;execute=WeaponDamage.bypassAbsorption(this,value);
            bypassMitigation=WeaponDamage.mitigationTag(this,value,net.minecraft.tags.DamageTypeTags.BYPASSES_ARMOR,true);
            if(laser)damage(value,damage);
            return true;
        }
    }
    private static void verifyBlast(sun.misc.Unsafe unsafe)throws Exception{
        BlastServer server=(BlastServer)unsafe.allocateInstance(BlastServer.class);
        BlastWorld world=(BlastWorld)unsafe.allocateInstance(BlastWorld.class);world.server=server;
        BlastTarget owner=blastTarget(unsafe,world,1),target=blastTarget(unsafe,world,2);world.target=target;
        BlastRoster roster=(BlastRoster)unsafe.allocateInstance(BlastRoster.class);roster.owner=owner;server.roster=roster;
        var store=ServerRuntime.class.getDeclaredField("bindingStore");store.setAccessible(true);store.set(ServerRuntime.get(server),new BindingStore());
        var damage=new net.minecraft.core.MappedRegistry<DamageType>(net.minecraft.core.registries.Registries.DAMAGE_TYPE,com.mojang.serialization.Lifecycle.stable());
        net.minecraft.core.Registry.register(damage,cn.zzydd.mcmod.rick_technology.portal.ModDamageTypes.PORTAL_SEVERANCE,new DamageType("portal_severance",0));
        net.minecraft.core.Registry.register(damage,WeaponDamage.WEAPON,new DamageType("rick_technology_addon.portal_weapon",0));
        damage.freeze();world.registries=new net.minecraft.core.RegistryAccess.ImmutableRegistryAccess(List.of(damage));
        var current=AddonConfig.class.getDeclaredField("current");current.setAccessible(true);Object previous=current.get(null);
        var config=Files.createTempFile("rtaddon-blast-", ".toml");
        try{
            // The fixture presents PLAYER for legacy PvP and WITHER for the ID-list boss branch.
            // Last three entries check both sides of the former boss execution thresholds.
            double[][] cases={{.30,.4,60,30,24,24,12,12,7.2,3.6},{.25,.4,50,25,20,20,10,10,6,3},
                {.40,.4,80,40,32,32,16,16,9.6,4.8},{.80,.4,160,80,40,40,20,20,12,6},
                {.30,.6,60,30,36,36,18,18,10.8,5.4},{.05,0,10,5,20,20,10,10,6,3}};
            for(double[] values:cases){
                Files.writeString(config,"singleShotDamage = "+values[0]+"\nbossDamageMultiplier = "+values[1]+"\n");
                var loaded=AddonConfigFile.read(config);assert loaded.failure()==null&&loaded.invalidKeys().isEmpty();current.set(null,loaded.settings());
                for(boolean boss:new boolean[]{false,true}){
                    target.boss=boss;
                    float[] amounts=boss?new float[]{(float)values[4],(float)values[5],(float)values[6]}:
                        new float[]{Float.MAX_VALUE,(float)values[2],(float)values[3]};
                    // Inclusive inner/middle/outer boundaries, plus the first point beyond each boundary.
                    double[] distances={2,Math.nextUp(2.0),3.5,Math.nextUp(3.5),5,Math.nextUp(5.0)};
                    int[] bands={0,1,1,2,2,-1};
                    for(int i=0;i<distances.length;i++){
                        blastCheck(world,owner,target,distances[i],100,bands[i]<0?0:1,bands[i]<0?0:amounts[bands[i]]);
                        if(bands[i]>=0)assert !target.execute&&!target.bypassMitigation:"A full-health hit uses the configured mitigation policy";
                    }
                    double[] thresholds=boss?new double[]{values[7],values[8],values[9]}:
                        new double[]{values[0]*100,values[0]*60,values[0]*30};
                    for(int band=boss?0:1;band<3;band++){
                        float threshold=(float)thresholds[band];double distance=new double[]{1,3,4}[band];
                        float low=boss?amounts[band]:Float.MAX_VALUE;
                        blastCheck(world,owner,target,distance,Math.nextDown(threshold),1,low);
                        assert target.execute==!boss&&target.bypassMitigation==!boss:"Only the player retains this execution threshold";
                        blastCheck(world,owner,target,distance,Math.nextUp(threshold),1,amounts[band]);
                        assert !target.execute&&!target.bypassMitigation:"The pre-hit execution threshold is distinct from ordinary damage";
                        if(thresholds[band]==threshold)blastCheck(world,owner,target,distance,threshold,1,low);
                    }
                }
            }
            target.boss=false;
            for(boolean ignore:new boolean[]{false,true}){
                Files.writeString(config,"weaponIgnoreArmor = "+ignore+"\n");current.set(null,AddonConfigFile.read(config).settings());
                target.health=100;assert WeaponDamage.single(world,owner.id,target,false);
                assert target.amount==30&&!target.execute&&target.bypassMitigation==ignore:"Single carries its mitigation snapshot";
                blastCheck(world,owner,target,4,100,1,30);
                assert !target.execute&&target.bypassMitigation==ignore:"Blast carries its mitigation snapshot";
                target.health=8;assert WeaponDamage.single(world,owner.id,target,false);
                assert target.amount==Float.MAX_VALUE&&target.execute&&target.bypassMitigation:"Single execution ignores armor option";
                blastCheck(world,owner,target,4,8,1,Float.MAX_VALUE);
                assert target.execute&&target.bypassMitigation:"Blast execution ignores armor option";
                target.laser=true;target.health=100;
                assert WeaponDamage.laserHit(owner,world,target,false,.02,.2,ignore);
                assert target.amount==2&&!target.execute&&target.bypassMitigation==ignore:"Laser carries its supplied tick snapshot";
                target.health=8;assert WeaponDamage.laserHit(owner,world,target,false,.02,.2,ignore);
                assert target.amount==Float.MAX_VALUE&&target.execute&&target.bypassMitigation:"Laser execution ignores armor option";
                target.laser=false;
            }
        }finally{current.set(null,previous);Files.deleteIfExists(config);ServerRuntime.stop(server);}
        System.out.println("PASS blast routing, six parsed configurations, boss clamps and finite 2/2/1 bands, PvP execution thresholds, inclusive radii, source, absorption scope and invulnerability restoration");
    }
    private static BlastTarget blastTarget(sun.misc.Unsafe unsafe,BlastWorld world,long id)throws Exception{
        BlastTarget target=(BlastTarget)unsafe.allocateInstance(BlastTarget.class);target.id=new UUID(0,id);target.world=world;
        target.inventory=new net.minecraft.world.entity.player.Inventory(target);target.health=100;return target;
    }
    private static void blastCheck(BlastWorld world,BlastTarget owner,BlastTarget target,double distance,float health,int hits,float amount){
        target.health=health;target.hits=0;target.amount=0;target.invulnerableTime=17;
        target.setBoundingBox(new net.minecraft.world.phys.AABB(distance,-1,-1,distance+1,1,1));
        WeaponDamage.blast(world,owner.id,Vec3.ZERO,false);
        assert target.hits==hits:"Blast band hit count at "+distance;
        assert Math.abs(target.amount-amount)<=1e-5:"Blast amount "+target.amount+" expected "+amount+", boss="+target.boss+", health="+health+", distance="+distance;
        assert target.invulnerableTime==17:"Previous invulnerability must be restored";
        if(hits>0)assert target.source.getEntity()==owner&&!WeaponDamage.bypassAbsorption(target,target.source):"Original owner and finally-cleared hit scope";
    }
    private static Object context(Constructor<?> constructor,LivingEntity target,DamageSource source,boolean phase,boolean laser,boolean execute,boolean ignoreArmor)throws Exception{
        return constructor.newInstance(target,source,phase,laser,execute,ignoreArmor);
    }
    private static void verifyMitigation(sun.misc.Unsafe unsafe,ThreadLocal<Object> scope,Constructor<?> context)throws Exception{
        KnockbackTarget target=knockbackTarget(unsafe,(World)unsafe.allocateInstance(World.class));target.nativeMitigation=true;
        var registry=new net.minecraft.core.MappedRegistry<DamageType>(net.minecraft.core.registries.Registries.DAMAGE_TYPE,com.mojang.serialization.Lifecycle.stable());
        var key=cn.zzydd.mcmod.rick_technology.portal.ModDamageTypes.PORTAL_SEVERANCE;
        net.minecraft.core.Registry.register(registry,key,new DamageType("portal_severance",0));registry.freeze();
        var holder=registry.getHolderOrThrow(key);
        java.util.Map<net.minecraft.tags.TagKey<DamageType>,List<Holder<DamageType>>> tags=new java.util.HashMap<>();
        for(var tag:List.of(net.minecraft.tags.DamageTypeTags.BYPASSES_ARMOR,net.minecraft.tags.DamageTypeTags.BYPASSES_EFFECTS,
                net.minecraft.tags.DamageTypeTags.BYPASSES_ENCHANTMENTS,net.minecraft.tags.DamageTypeTags.BYPASSES_RESISTANCE,
                net.minecraft.tags.DamageTypeTags.BYPASSES_INVULNERABILITY,net.minecraft.tags.DamageTypeTags.BYPASSES_SHIELD))tags.put(tag,List.of(holder));
        registry.bindTags(tags);
        DamageSource source=new cn.zzydd.mcmod.rick_technology.portal.PortalSeveranceDamageSource(holder,null);
        DamageSource unrelated=new DamageSource(Holder.direct(new DamageType("ordinary_test",0)));
        ItemStack protection=new ItemStack(net.minecraft.world.item.Items.DIAMOND_CHESTPLATE);
        protection.enchant(net.minecraft.world.item.enchantment.Enchantments.ALL_DAMAGE_PROTECTION,4);
        ItemStack projectile=new ItemStack(net.minecraft.world.item.Items.DIAMOND_LEGGINGS);
        projectile.enchant(net.minecraft.world.item.enchantment.Enchantments.PROJECTILE_PROTECTION,4);
        // Worked native outcomes from incoming 10: armor/toughness, Resistance I, Protection IV, Projectile Protection IV.
        for(int variant=0;variant<6;variant++){
            target.armor=variant<2||variant==5?20:0;target.toughness=variant==1||variant==5?8:0;
            target.resistance=variant==2||variant==5?new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.DAMAGE_RESISTANCE,100,0):null;
            target.gear=variant==3?List.of(protection):variant==4?List.of(projectile):variant==5?List.of(protection,projectile):List.of();
            float expected=new float[]{4,3,8,8.4F,6.8F,1.248F}[variant];
            for(boolean ignore:new boolean[]{false,true}){
                target.health=100;target.absorption=0;scope.set(context(context,target,source,false,false,false,ignore));
                try{
                    target.damage(source,10);
                    assert near(target.health,100-(ignore?10:expected)):"Native mitigation variant="+variant+", ignore="+ignore+", health="+target.health;
                    assert source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_INVULNERABILITY)&&source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_SHIELD):
                        "The real source keeps its preexisting invulnerability/shield policy";
                    assert !source.is(net.minecraft.tags.DamageTypeTags.IS_PROJECTILE):"Projectile classification exists only in the enchantment argument view";
                }finally{scope.remove();}
            }
        }
        // Resistance V yields native hurt=true even though health and absorption do not change.
        target.health=100;target.absorption=20;target.invulnerableTime=0;
        var previousResistance=target.resistance;
        target.resistance=new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.DAMAGE_RESISTANCE,100,4);
        scope.set(context(context,target,source,false,true,false,false));
        try{
            assert target.hurt(source,.25F):"Native hurt may accept a fully mitigated fractional attack";
            assert target.health==100&&target.absorption==20:"Resistance V leaves actual damage at zero without a forced minimum";
        }finally{scope.remove();target.resistance=previousResistance;}
        // The combined armor setup remains active: reduced normal damage consumes absorption, true still consumes absorption.
        for(boolean ignore:new boolean[]{false,true}){
            reset(target);scope.set(context(context,target,source,false,true,false,ignore));
            try{target.damage(source,10);assert target.health==100&&near(target.absorption,ignore?10:18.752F);}
            finally{scope.remove();}
            reset(target);scope.set(context(context,target,source,true,true,true,ignore));
            try{
                target.damage(source,10);assert target.health==90&&target.absorption==20:"Execution ignores mitigation and absorption in either configuration";
                target.absorption=0;target.damage(unrelated,10);
                assert near(target.health,87.984F):"Nested unrelated damage still follows its own native armor/effect/enchantment rules";
            }finally{scope.remove();}
        }
        target.health=100;target.absorption=0;target.damage(source,10);
        assert target.health==90:"Original portal severance outside the weapon scope retains every original bypass";
        KnockbackTarget other=knockbackTarget(unsafe,target.world);other.nativeMitigation=true;other.armor=20;other.toughness=8;
        other.gear=List.of(protection);other.absorption=0;
        scope.set(context(context,target,source,false,false,false,false));
        try{other.damage(source,10);assert other.health==90:"Same source hitting another target is outside the exact weapon scope";}
        finally{scope.remove();}
        System.out.println("PASS transformed native weapon mitigation: armor 20, toughness 8, Resistance I, Protection IV, Projectile Protection IV and combined reduction; false uses vanilla reductions, true bypasses them, both consume absorption; execution bypasses both; native severance, unrelated/nested hits, other targets and real-source shield/invulnerability flags unchanged");
    }
    private static boolean near(float actual,float expected){return Math.abs(actual-expected)<1e-4;}
    private static void verifyKnockback(sun.misc.Unsafe unsafe,ThreadLocal<Object> scope,Constructor<?> context)throws Exception{
        World world=(World)unsafe.allocateInstance(World.class);
        KnockbackTarget target=knockbackTarget(unsafe,world),other=knockbackTarget(unsafe,world);
        Creature attacker=(Creature)unsafe.allocateInstance(Creature.class);
        var position=Entity.class.getDeclaredField("position");position.setAccessible(true);position.set(attacker,new Vec3(5,0,0));
        DamageSource source=new DamageSource(Holder.direct(new DamageType("laser_test",0)),attacker);
        DamageSource unrelated=new DamageSource(Holder.direct(new DamageType("ordinary_test",0)),attacker);
        Vec3 initial=new Vec3(.12,.07,-.05);
        target.setDeltaMovement(initial);scope.set(context(context,target,source,false,false,false,false));
        try{assert target.hurt(source,6);assert !target.getDeltaMovement().equals(initial):"Single/blast must retain native knockback";}
        finally{scope.remove();}
        reset(target);target.setDeltaMovement(initial);scope.set(context(context,target,source,false,true,false,false));
        try{
            for(int tick=0;tick<3;tick++){
                target.invulnerableTime=0;assert target.hurt(source,6);
                assert target.getDeltaMovement().equals(initial):"Laser must not add knockback or erase existing movement";
            }
            assert target.getHealth()==100&&target.getAbsorptionAmount()==2:"Laser damage consumes absorption without adding knockback";
            target.invulnerableTime=0;assert target.hurt(unrelated,6);
            assert !target.getDeltaMovement().equals(initial):"Nested unrelated damage must retain native knockback";
            assert target.getHealth()==96&&target.getAbsorptionAmount()==0:"Unrelated damage still consumes remaining absorption";
            other.setDeltaMovement(initial);assert other.hurt(source,6);
            assert !other.getDeltaMovement().equals(initial):"Other targets retain native knockback inside a laser scope";
        }finally{scope.remove();}
        target.setDeltaMovement(initial);target.invulnerableTime=0;assert target.hurt(source,6);
        assert !target.getDeltaMovement().equals(initial):"Cleared laser scope must not suppress later knockback";
    }
    private static KnockbackTarget knockbackTarget(sun.misc.Unsafe unsafe,World world)throws Exception{
        KnockbackTarget target=(KnockbackTarget)unsafe.allocateInstance(KnockbackTarget.class);target.world=world;target.gear=List.of();
        var position=Entity.class.getDeclaredField("position");position.setAccessible(true);position.set(target,Vec3.ZERO);
        var walk=LivingEntity.class.getDeclaredField("walkAnimation");walk.setAccessible(true);walk.set(target,new WalkAnimationState());
        reset(target);return target;
    }
    private static void reset(LivingEntity target){target.setHealth(100);target.setAbsorptionAmount(20);}
    private static void damage(LivingEntity target,DamageSource source,float amount){if(target instanceof Creature c)c.damage(source,amount);else ((Human)target).damage(source,amount);}
}
