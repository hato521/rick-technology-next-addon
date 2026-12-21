/** 【主附属】普通关门由本体结算。对生物的有限武器伤害不借用切割的无敌绕过标签。
 * 伤害域仅由本类建立，WeaponAbsorptionMixin/WeaponPlayerAbsorptionMixin、WeaponKnockbackMixin 与 VoidState 读取。
 * 联动：PortalBullet、WeaponProjectiles、WeaponService、PortalWeaponService、LaserPath、config/WeaponOptions、server/BindingStore。
 */
package cn.zzydd.ricktechnology.addon.weapon;

import cn.zzydd.mcmod.rick_technology.portal.ModDamageTypes;
import cn.zzydd.mcmod.rick_technology.portal.PortalSeveranceDamageSource;
import cn.zzydd.ricktechnology.addon.compat.EntityIdentity;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.config.WeaponOptions;
import cn.zzydd.ricktechnology.addon.phase.VoidState;
import cn.zzydd.ricktechnology.addon.server.ServerRuntime;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.EnderDragonPart;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.util.UUID;
import java.util.WeakHashMap;

/** Shared server-side combat policy. The actual player or resident retains damage ownership. */
public final class WeaponDamage {
    // Keep only the key. EntityType.is reads the current holder tags even after a server data-pack reload.
    private static final TagKey<EntityType<?>> BOSSES=TagKey.create(Registries.ENTITY_TYPE,new ResourceLocation("forge","bosses"));
    static final ResourceKey<DamageType> WEAPON=ResourceKey.create(Registries.DAMAGE_TYPE,
        new ResourceLocation("rick_technology_addon","portal_weapon"));
    // Server thread, scoped to portal attacks. Weak entity keys also release removed targets.
    private static final WeakHashMap<LivingEntity,Integer> PORTAL_HIT_TICKS=new WeakHashMap<>();
    private record HitContext(LivingEntity target,DamageSource source,boolean voidPhase,boolean laser,boolean execute,boolean ignoreArmor) {}
    private static final ThreadLocal<HitContext> CURRENT=new ThreadLocal<>();
    private WeaponDamage(){}

    public static LivingEntity living(Entity entity){
        return entity instanceof EnderDragonPart part?part.parentMob:entity instanceof LivingEntity target?target:null;
    }
    public static boolean boss(LivingEntity target){
        return boss(target,AddonConfig.weapons());
    }
    /** WeaponService and blast use the same reload snapshot for target classification and amounts. */
    static boolean boss(LivingEntity target,WeaponOptions options){
        var type=target.getType();
        return options.bossEntityIds().contains(BuiltInRegistries.ENTITY_TYPE.getKey(type).toString())
            ||options.weaponUseBossTag()&&type.is(BOSSES);
    }

    // Classify exactly once per candidate. The resident's reduced rate against players is an
    // independent rule: it must not inherit changes to blast centres or executions against bosses.
    private enum Kind {
        MOB, BOSS, PLAYER, RESIDENT_PLAYER;
        boolean player(){return this==PLAYER||this==RESIDENT_PLAYER;}
        boolean reduced(){return this==BOSS||this==RESIDENT_PLAYER;}
        double single(WeaponOptions options){return reduced()?options.bossSingleDamage():options.singleDamage();}
    }
    private static Kind kind(LivingEntity target,WeaponOptions options,boolean resident){
        if(resident&&target instanceof Player)return Kind.RESIDENT_PLAYER;
        if(boss(target,options))return Kind.BOSS;
        return target instanceof Player?Kind.PLAYER:Kind.MOB;
    }
    public static boolean canHit(ServerPlayer shooter,Entity candidate,boolean shooterVoid){
        return shooter!=null&&canHit(shooter.serverLevel(),shooter.getUUID(),candidate,shooterVoid);
    }
    static boolean canHit(ServerLevel level,UUID shooter,Entity candidate,boolean shooterVoid){
        LivingEntity target=living(candidate);
        if(shooter==null||target==null||!target.isAlive()||target.isRemoved()||target.isSpectator()
                ||shooter.equals(target.getUUID())||target.level()!=level||VoidState.active(target)!=shooterVoid)return false;
        if(shooterVoid&&!(target instanceof Player)&&!(target instanceof VoidState.PhasedMob))return false;
        if(target instanceof Player player){
            if(!level.getServer().isPvpAllowed())return false;
            ServerPlayer owner=level.getServer().getPlayerList().getPlayer(shooter);
            // A departed shooter has no live team/friendly-fire authority; keep players protected.
            if(owner==null||!owner.canHarmPlayer(player))return false;
        }
        // UpgradePortals owns ordinary closing protection. A carried gun grants no combat immunity.
        var store=ServerRuntime.get(level.getServer()).store();
        return store.get(shooter,EntityIdentity.existing(target))==null;
    }

    public static boolean hit(ServerPlayer shooter,LivingEntity target,boolean shooterVoid,double damageFraction,double executeFraction){
        return shooter!=null&&hit(shooter.serverLevel(),shooter.getUUID(),target,shooterVoid,damageFraction,executeFraction);
    }
    /** Explicit fraction overloads retain their existing meaning for players. */
    public static boolean laserHit(ServerPlayer shooter,LivingEntity target,boolean shooterVoid,double damageFraction,double executeFraction){
        return shooter!=null&&laserHit(shooter,shooter.serverLevel(),target,shooterVoid,damageFraction,executeFraction);
    }
    /** LaserPath's destination world supplies the damage registry; the original shooter retains ownership/permissions. */
    public static boolean laserHit(ServerPlayer shooter,ServerLevel level,LivingEntity target,boolean shooterVoid,double damageFraction,double executeFraction){
        return laserHit(shooter,level,target,shooterVoid,damageFraction,executeFraction,AddonConfig.weapons().weaponIgnoreArmor());
    }
    public static boolean laserHit(ServerPlayer shooter,ServerLevel level,LivingEntity target,boolean shooterVoid,double damageFraction,double executeFraction,boolean ignoreArmor){
        if(shooter==null||level==null||level.getServer()!=shooter.serverLevel().getServer()
                ||!canHit(level,shooter.getUUID(),target,shooterVoid))return false;
        var options=AddonConfig.weapons();
        return ranged(target,kind(target,options,false),options,shooter,null,shooterVoid,damageFraction,executeFraction,true,ignoreArmor);
    }
    static boolean hit(ServerLevel level,UUID owner,LivingEntity target,boolean shooterVoid,double damageFraction,double executeFraction){
        if(!canHit(level,owner,target,shooterVoid))return false;
        var options=AddonConfig.weapons();
        return ranged(target,kind(target,options,false),options,level.getServer().getPlayerList().getPlayer(owner),null,
            shooterVoid,damageFraction,executeFraction,false,options.weaponIgnoreArmor());
    }
    /** One snapshot prices this tick and supplies both the damage and armor policy for all its targets. */
    static boolean laserHit(ServerPlayer shooter,ServerLevel level,LivingEntity target,boolean phase,int stage,double attenuation,WeaponOptions options){
        if(level.getServer()!=shooter.server||!canHit(level,shooter.getUUID(),target,phase))return false;
        return laser(shooter,target,phase,kind(target,options,false),stage,attenuation,options);
    }
    private static boolean laser(LivingEntity shooter,LivingEntity target,boolean phase,Kind kind,int stage,double attenuation,WeaponOptions options){
        double rate=kind.reduced()?options.bossLaserDamageForStage(stage):options.laserDamageForStage(stage);
        return ranged(target,kind,options,shooter,null,phase,rate/options.singleIntervalTicks()*.90*attenuation,
            rate*attenuation,true,options.weaponIgnoreArmor());
    }
    private static boolean ranged(LivingEntity target,Kind kind,WeaponOptions options,Entity owner,Entity projectile,
                                  boolean phase,double damage,double execute,boolean laser,boolean ignoreArmor){
        var registry=target.level().registryAccess().registryOrThrow(Registries.DAMAGE_TYPE);
        if(kind.player()){
            var source=new PortalSeveranceDamageSource(registry.getHolderOrThrow(ModDamageTypes.PORTAL_SEVERANCE),owner);
            return apply(target,phase,target.getMaxHealth(),damage,execute,laser,ignoreArmor,source,false);
        }
        // The old severance holder bypassed spawn protection and totems even for non-lethal hits.
        // Keep the real bullet for native arrow checks. Beams have no projectile entity.
        var source=new DamageSource(registry.getHolderOrThrow(WEAPON),projectile==null?owner:projectile,owner){
            @Override public boolean is(TagKey<DamageType> tag){
                return tag.equals(DamageTypeTags.IS_PROJECTILE)||super.is(tag);
            }
        };
        double maximum=target.getMaxHealth();
        return apply(target,phase,kind==Kind.MOB?options.ordinaryHealth(maximum):maximum,damage,0,laser,ignoreArmor,source,false);
    }
    /** Keep the native intersection, payment and owner checks. A paid cut executes ordinary
     * mobs; against a boss it is a finite centre hit without the native bypass tags. */
    static boolean portalHit(ServerLevel level,UUID owner,LivingEntity target,boolean phase,WeaponOptions options,DamageSource source){
        // Vanilla permits only excess damage from a stronger source in this half of its hurt timer.
        // Traps honor the full native window, including damage tagged to bypass cooldown.
        if(!canHit(level,owner,target,phase)||target.invulnerableTime>target.invulnerableDuration/2)return false;
        int tick=level.getServer().getTickCount();
        if(Integer.valueOf(tick).equals(PORTAL_HIT_TICKS.get(target)))return false;
        boolean boss=boss(target,options);
        // Reserve before hurt() because damage and death listeners can synchronously close another pair.
        PORTAL_HIT_TICKS.put(target,tick);
        boolean damaged=false;
        try {
            if(boss){
                var holder=level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(WEAPON);
                source=new DamageSource(holder,source.getEntity());
            }
            damaged=apply(target,phase,target.getMaxHealth(),boss?blastDamage(options.bossSingleDamage(),true,0):Double.MAX_VALUE,
                boss?0:options.singleDamage(),false,options.weaponIgnoreArmor(),source,true);
            return damaged;
        } finally {
            if(!damaged)PORTAL_HIT_TICKS.remove(target);
        }
    }
    private static boolean apply(LivingEntity target,boolean shooterVoid,double maximum,double damageFraction,double executeFraction,
                                 boolean laser,boolean ignoreArmor,DamageSource source,boolean portal){
        if(!Double.isFinite(damageFraction)||!Double.isFinite(executeFraction)||damageFraction<=0)return false;
        if(!(maximum>0)||!Double.isFinite(maximum))return false;
        boolean execute=executeFraction>0&&target.getHealth()<=maximum*executeFraction;
        float amount=execute?Float.MAX_VALUE:(float)Math.min(Float.MAX_VALUE,maximum*damageFraction);
        HitContext prior=CURRENT.get();
        int oldInvulnerability=target.invulnerableTime;
        float healthBefore=target.getHealth(),absorptionBefore=target.getAbsorptionAmount();
        CURRENT.set(new HitContext(target,source,shooterVoid,laser,execute,ignoreArmor));
        if(!portal)target.invulnerableTime=0;
        boolean damaged=false;
        try{
            // Dragon routes body damage through its part entry point; generic hurt() alone is a no-op.
            boolean accepted=target instanceof EnderDragon dragon?dragon.hurt(dragon.head,source,amount):target.hurt(source,amount);
            // Native hurt may return true after armor/effects reduce the actual damage to zero.
            // Real health or absorption loss advances pressure or claims the same-tick trap hit.
            damaged=target.getHealth()<healthBefore||target.getAbsorptionAmount()<absorptionBefore;
            return accepted&&(!(laser||portal)||damaged);
        }finally{
            if(!portal)target.invulnerableTime=Math.max(target.invulnerableTime,oldInvulnerability);
            // Forge can cancel actual damage after vanilla has started its timer.
            else if(!damaged)target.invulnerableTime=oldInvulnerability;
            if(prior==null)CURRENT.remove();else CURRENT.set(prior);
        }
    }
    /** Only execution bypasses absorption; ordinary weapon damage consumes it through native actuallyHurt. */
    public static boolean bypassAbsorption(LivingEntity target,DamageSource source){
        HitContext hit=CURRENT.get();return matches(hit,target,source)&&hit.execute();
    }
    /** WeaponAbsorptionMixin wraps only the native armor/magic reduction tag queries. */
    public static boolean mitigationTag(LivingEntity target,DamageSource source,TagKey<DamageType> tag,boolean original){
        HitContext hit=CURRENT.get();
        if(!matches(hit,target,source))return original;
        if(tag.equals(DamageTypeTags.BYPASSES_ARMOR)||tag.equals(DamageTypeTags.BYPASSES_EFFECTS)
                ||tag.equals(DamageTypeTags.BYPASSES_RESISTANCE)||tag.equals(DamageTypeTags.BYPASSES_ENCHANTMENTS))
            return hit.execute()||hit.ignoreArmor();
        return original;
    }
    /** Local argument view used only by native EnchantmentHelper.getDamageProtection.
     * ProtectionEnchantment rejects BYPASSES_INVULNERABILITY before reading its projectile flag;
     * changing these two queries here preserves the real source's shield/invulnerability policy.
     */
    public static DamageSource protectionSource(LivingEntity target,DamageSource source){
        HitContext hit=CURRENT.get();
        if(!matches(hit,target,source)||hit.execute()||hit.ignoreArmor())return source;
        return new DamageSource(source.typeHolder(),source.getDirectEntity(),source.getEntity()){
            @Override public boolean is(TagKey<DamageType> tag){
                if(tag.equals(DamageTypeTags.BYPASSES_INVULNERABILITY))return false;
                return tag.equals(DamageTypeTags.IS_PROJECTILE)||source.is(tag);
            }
        };
    }
    private static boolean matches(HitContext hit,LivingEntity target,DamageSource source){
        return hit!=null&&hit.target()==target&&hit.source()==source;
    }
    public static boolean allowsVoidDamage(Entity target,DamageSource source){
        HitContext hit=CURRENT.get();return hit!=null&&hit.target()==target&&hit.source()==source&&hit.voidPhase();
    }
    /** Checked at the native hurt -> knockback call, preserving unrelated hits and existing motion. */
    public static boolean suppressKnockback(LivingEntity target,DamageSource source){
        HitContext hit=CURRENT.get();return hit!=null&&hit.target()==target&&hit.source()==source&&hit.laser();
    }
    static boolean single(ServerLevel level,UUID shooter,LivingEntity target,boolean phase){
        return single(level,shooter,target,phase,null);
    }
    static boolean single(ServerLevel level,UUID shooter,LivingEntity target,boolean phase,PortalBullet bullet){
        if(!canHit(level,shooter,target,phase))return false;
        var options=AddonConfig.weapons();
        var kind=kind(target,options,false);
        double fraction=kind.single(options);
        return ranged(target,kind,options,level.getServer().getPlayerList().getPlayer(shooter),bullet,
            phase,fraction,fraction,false,options.weaponIgnoreArmor());
    }

    public static boolean citadelCanHit(LivingEntity shooter, Entity candidate) {
        LivingEntity target=living(candidate);
        if(!(shooter.level() instanceof ServerLevel level)||target==null||target==shooter||!target.isAlive()
            ||target.isRemoved()||target.isSpectator()||target.level()!=level||VoidState.differs(shooter,target))return false;
        if(shooter.isAlliedTo(target)&&(shooter.getTeam()==null||!shooter.getTeam().isAllowFriendlyFire()))return false;
        return ServerRuntime.get(level.getServer()).store().get(shooter.getUUID(),EntityIdentity.existing(target))==null;
    }

    public static boolean citadelSingle(LivingEntity shooter, LivingEntity target) {
        if(!citadelCanHit(shooter,target))return false;
        var options=AddonConfig.weapons();
        var kind=kind(target,options,true);
        double fraction=kind.single(options);
        return ranged(target,kind,options,shooter,null,VoidState.active(shooter),fraction,fraction,false,options.weaponIgnoreArmor());
    }

    public static boolean citadelLaser(LivingEntity shooter, LivingEntity target, int stage) {
        return citadelLaser(shooter,target,stage,AddonConfig.weapons());
    }
    public static boolean citadelLaser(LivingEntity shooter,LivingEntity target,int stage,WeaponOptions options){
        if(!citadelCanHit(shooter,target))return false;
        return laser(shooter,target,VoidState.active(shooter),kind(target,options,true),stage,1,options);
    }

    public static void citadelBlast(LivingEntity shooter, Vec3 center) {
        if(!(shooter.level() instanceof ServerLevel level))return;
        blast(level,shooter.getUUID(),center,VoidState.active(shooter),null,shooter);
    }
    static void blast(ServerLevel level,UUID shooter,Vec3 center,boolean phase){
        blast(level,shooter,center,phase,null,null);
    }
    static void blast(ServerLevel level,UUID shooter,Vec3 center,boolean phase,PortalBullet bullet){
        blast(level,shooter,center,phase,bullet,null);
    }
    private static void blast(ServerLevel level,UUID shooter,Vec3 center,boolean phase,PortalBullet bullet,LivingEntity resident){
        var options=AddonConfig.weapons();
        double inner=options.blastRadius(),middle=inner+1.5,outer=inner+3;
        AABB area=new AABB(center,center).inflate(outer);
        // Recheck eligibility just before each hit: an earlier victim's event can change the team,
        // phase or online state of the next one, even on the same server thread.
        for(LivingEntity target:level.getEntitiesOfClass(LivingEntity.class,area)){
            double distance=distanceToBox(center,target.getBoundingBox());
            if(distance>outer)continue;
            if(resident==null?!canHit(level,shooter,target,phase):!citadelCanHit(resident,target))continue;
            Kind kind=kind(target,options,resident!=null);
            double single=kind.single(options);
            int band=distance<=inner?0:distance<=middle?1:2;
            double damage=band==0&&kind.player()?(kind==Kind.PLAYER?Double.MAX_VALUE:single*5)
                :blastDamage(single,kind.reduced(),band);
            var owner=resident==null?level.getServer().getPlayerList().getPlayer(shooter):resident;
            ranged(target,kind,options,owner,bullet,phase,damage,single*(band==0?1:band==1?.6:.3),false,options.weaponIgnoreArmor());
        }
    }
    static double blastDamage(double single,boolean boss,int band){
        return band==0?single*(boss?2:3):band==1?single*2:single;
    }
    static double distanceToBox(Vec3 point,AABB box){
        double x=Math.max(box.minX,Math.min(box.maxX,point.x)),y=Math.max(box.minY,Math.min(box.maxY,point.y)),z=Math.max(box.minZ,Math.min(box.maxZ,point.z));
        return point.distanceTo(new Vec3(x,y,z));
    }
}
