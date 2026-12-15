/** 【主附属】复用本体 PortalSeveranceDamageSource；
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
import cn.zzydd.ricktechnology.addon.upgrade.ModuleStore;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.EnderDragonPart;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.util.UUID;
import java.util.WeakHashMap;

/** Native severance damage, with a scoped exception for same-phase combat and absorption. */
public final class WeaponDamage {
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
        return options.bossEntityIds().contains(BuiltInRegistries.ENTITY_TYPE.getKey(target.getType()).toString());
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
            // Only checked for an actual candidate hit, never as an inventory tick scan.
            for(int slot=0;slot<player.getInventory().getContainerSize();slot++)
                if(ModuleStore.antiCrush(player.getInventory().getItem(slot)))return false;
        }else{
            for(var stack:target.getAllSlots())if(ModuleStore.antiCrush(stack))return false;
        }
        var store=ServerRuntime.get(level.getServer()).store();
        return store.get(shooter,EntityIdentity.existing(target))==null;
    }

    public static boolean hit(ServerPlayer shooter,LivingEntity target,boolean shooterVoid,double damageFraction,double executeFraction){
        return shooter!=null&&hit(shooter.serverLevel(),shooter.getUUID(),target,shooterVoid,damageFraction,executeFraction);
    }
    /** WeaponService's continuous laser is the sole caller allowed to suppress impact knockback. */
    public static boolean laserHit(ServerPlayer shooter,LivingEntity target,boolean shooterVoid,double damageFraction,double executeFraction){
        return shooter!=null&&laserHit(shooter,shooter.serverLevel(),target,shooterVoid,damageFraction,executeFraction);
    }
    /** LaserPath's destination world supplies the damage registry; the original shooter retains ownership/permissions. */
    public static boolean laserHit(ServerPlayer shooter,ServerLevel level,LivingEntity target,boolean shooterVoid,double damageFraction,double executeFraction){
        return laserHit(shooter,level,target,shooterVoid,damageFraction,executeFraction,AddonConfig.weapons().weaponIgnoreArmor());
    }
    /** WeaponService supplies its tick snapshot so a reload cannot change mitigation halfway through billing. */
    public static boolean laserHit(ServerPlayer shooter,ServerLevel level,LivingEntity target,boolean shooterVoid,double damageFraction,double executeFraction,boolean ignoreArmor){
        return shooter!=null&&level!=null&&level.getServer()==shooter.serverLevel().getServer()
            &&hit(level,shooter.getUUID(),target,shooterVoid,damageFraction,executeFraction,true,ignoreArmor);
    }
    static boolean hit(ServerLevel level,UUID owner,LivingEntity target,boolean shooterVoid,double damageFraction,double executeFraction){
        return hit(level,owner,target,shooterVoid,damageFraction,executeFraction,false,AddonConfig.weapons().weaponIgnoreArmor());
    }
    private static boolean hit(ServerLevel level,UUID owner,LivingEntity target,boolean shooterVoid,double damageFraction,double executeFraction,boolean laser,boolean ignoreArmor){
        if(!canHit(level,owner,target,shooterVoid))return false;
        var holder=level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(ModDamageTypes.PORTAL_SEVERANCE);
        var source=new PortalSeveranceDamageSource(holder,level.getServer().getPlayerList().getPlayer(owner));
        return apply(target,shooterVoid,damageFraction,executeFraction,laser,ignoreArmor,source,false);
    }
    /** PortalWeaponService preserves native severance geometry/source and reuses blast-center policy.
     * This entry owns the same mitigation, absorption, void and boss boundaries as every other weapon. */
    static boolean portalHit(ServerLevel level,UUID owner,LivingEntity target,boolean phase,WeaponOptions options,DamageSource source){
        // Vanilla permits only excess damage from a stronger source in this half of its hurt timer.
        // Traps honor the full native window, including damage tagged to bypass cooldown.
        if(!canHit(level,owner,target,phase)||target.invulnerableTime>target.invulnerableDuration/2)return false;
        int tick=level.getServer().getTickCount();
        if(Integer.valueOf(tick).equals(PORTAL_HIT_TICKS.get(target)))return false;
        boolean boss=boss(target,options);
        double single=boss?options.bossSingleDamage():options.singleDamage();
        // Reserve before hurt() because damage and death listeners can synchronously close another pair.
        PORTAL_HIT_TICKS.put(target,tick);
        boolean damaged=false;
        try {
            damaged=apply(target,phase,blastDamage(single,boss,0),single,false,options.weaponIgnoreArmor(),source,true);
            return damaged;
        } finally {
            if(!damaged)PORTAL_HIT_TICKS.remove(target);
        }
    }
    private static boolean apply(LivingEntity target,boolean shooterVoid,double damageFraction,double executeFraction,
                                 boolean laser,boolean ignoreArmor,DamageSource source,boolean portal){
        if(!Double.isFinite(damageFraction)||!Double.isFinite(executeFraction)||damageFraction<=0)return false;
        float maximum=target.getMaxHealth();
        if(!(maximum>0)||!Float.isFinite(maximum))return false;
        boolean execute=target.getHealth()<=maximum*executeFraction;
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
        var options=AddonConfig.weapons();
        double fraction=boss(target,options)?options.bossSingleDamage():options.singleDamage();
        return hit(level,shooter,target,phase,fraction,fraction,false,options.weaponIgnoreArmor());
    }

    public static boolean citadelCanHit(LivingEntity shooter, Entity candidate) {
        LivingEntity target=living(candidate);
        if(!(shooter.level() instanceof ServerLevel level)||target==null||target==shooter||!target.isAlive()
            ||target.isRemoved()||target.isSpectator()||target.level()!=level||VoidState.differs(shooter,target))return false;
        if(shooter.isAlliedTo(target)&&(shooter.getTeam()==null||!shooter.getTeam().isAllowFriendlyFire()))return false;
        if(target instanceof Player player){
            for(int slot=0;slot<player.getInventory().getContainerSize();slot++)
                if(ModuleStore.antiCrush(player.getInventory().getItem(slot)))return false;
        }else{
            for(var stack:target.getAllSlots())if(ModuleStore.antiCrush(stack))return false;
        }
        return ServerRuntime.get(level.getServer()).store().get(shooter.getUUID(),EntityIdentity.existing(target))==null;
    }

    public static boolean citadelSingle(LivingEntity shooter, LivingEntity target) {
        var options=AddonConfig.weapons();
        double fraction=citadelBossRate(target,options)?options.bossSingleDamage():options.singleDamage();
        return citadelHit(shooter,target,fraction,fraction,false,options);
    }

    public static boolean citadelLaser(LivingEntity shooter, LivingEntity target, int stage) {
        var options=AddonConfig.weapons();
        double fraction=citadelBossRate(target,options)?options.bossLaserDamageForStage(stage):options.laserDamageForStage(stage);
        return citadelHit(shooter,target,fraction/options.singleIntervalTicks()*.90,fraction,true,options);
    }

    public static void citadelBlast(LivingEntity shooter, Vec3 center) {
        if(!(shooter.level() instanceof ServerLevel level))return;
        var options=AddonConfig.weapons();
        double inner=options.blastRadius(),middle=inner+1.5,outer=inner+3;
        for(LivingEntity target:level.getEntitiesOfClass(LivingEntity.class,new AABB(center,center).inflate(outer),
            candidate->citadelCanHit(shooter,candidate))){
            double distance=distanceToBox(center,target.getBoundingBox());
            if(distance>outer)continue;
            boolean boss=citadelBossRate(target,options);
            double single=boss?options.bossSingleDamage():options.singleDamage();
            int band=distance<=inner?0:distance<=middle?1:2;
            citadelHit(shooter,target,blastDamage(single,boss,band),single*(band==0?1:band==1?.6:.3),false,options);
        }
    }

    private static boolean citadelBossRate(LivingEntity target,WeaponOptions options){
        return target instanceof Player||boss(target,options);
    }

    private static boolean citadelHit(LivingEntity shooter,LivingEntity target,double damage,double execute,boolean laser,
                                      WeaponOptions options){
        if(!citadelCanHit(shooter,target))return false;
        var holder=shooter.level().registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(ModDamageTypes.PORTAL_SEVERANCE);
        return apply(target,VoidState.active(shooter),damage,execute,laser,options.weaponIgnoreArmor(),new PortalSeveranceDamageSource(holder,shooter),false);
    }
    static void blast(ServerLevel level,UUID shooter,Vec3 center,boolean phase){
        var options=AddonConfig.weapons();
        double inner=options.blastRadius(),middle=inner+1.5,outer=inner+3;
        AABB area=new AABB(center,center).inflate(outer);
        for(LivingEntity target:level.getEntitiesOfClass(LivingEntity.class,area,e->canHit(level,shooter,e,phase))){
            double distance=distanceToBox(center,target.getBoundingBox());
            if(distance>outer)continue;
            boolean boss=boss(target,options);
            double single=boss?options.bossSingleDamage():options.singleDamage();
            int band=distance<=inner?0:distance<=middle?1:2;
            double damage=blastDamage(single,boss,band),execute=single*(band==0?1:band==1?.6:.3);
            hit(level,shooter,target,phase,damage,execute,false,options.weaponIgnoreArmor());
        }
    }
    static double blastDamage(double single,boolean boss,int band){
        return band==0?(boss?single*5:Double.MAX_VALUE):band==1?single*2:single;
    }
    static double distanceToBox(Vec3 point,AABB box){
        double x=Math.max(box.minX,Math.min(box.maxX,point.x)),y=Math.max(box.minY,Math.min(box.maxY,point.y)),z=Math.max(box.minZ,Math.min(box.maxZ,point.z));
        return point.distanceTo(new Vec3(x,y,z));
    }
}
