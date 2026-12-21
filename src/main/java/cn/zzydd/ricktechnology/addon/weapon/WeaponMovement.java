package cn.zzydd.ricktechnology.addon.weapon;

import cn.zzydd.ricktechnology.addon.phase.VoidAccess;
import cn.zzydd.ricktechnology.addon.phase.VoidState;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.common.extensions.IForgeEntity;

/** Linked: VoidEntityMixin's single acceleration hook, WeaponService's accepted session and S2C feedback.
 * Preserve gravity, existing momentum and unrelated attribute modifiers; apply the signed phase contribution, wall drag and firing once.
 */
public final class WeaponMovement {
    private WeaponMovement(){}
    public static void firing(Player player,boolean value){
        if(player instanceof WeaponMotionAccess state)state.rtaddon$weaponFiring(value);
    }
    public static boolean firing(Player player){
        return player instanceof WeaponMotionAccess state&&state.rtaddon$weaponFiring();
    }
    public static boolean groundedFiring(Player player){
        return firing(player)&&player.onGround()&&!player.getAbilities().flying&&!player.isFallFlying()
            &&!player.isPassenger();
    }
    public static float acceleration(Entity entity,float nativeAcceleration){
        if(!(entity instanceof Player player))return nativeAcceleration;
        boolean phase=VoidState.active(player),shooting=groundedFiring(player);
        if(!phase&&!shooting)return nativeAcceleration;
        double voidReduction=phase?((VoidAccess)player).rtaddon$voidReduction():0;
        // 1.20.1 LivingEntity#getFrictionInfluencedSpeed uses getSpeed only on the ground.
        // Player#getFlyingSpeed uses .02/.026 or abilities.flySpeed; liquid travel has its
        // own .02 / Depth Strider / SWIM_SPEED mix. None has a full Slowness factor to undo.
        // Preserve those native inputs and the phase curve, even at Slowness VII+.
        if(!attributeDriven(player))return (float)(nativeAcceleration*Math.max(0,1-voidReduction-(shooting?.30:0)));
        var slow=player.getEffect(MobEffects.MOVEMENT_SLOWDOWN);
        double nativeSlow=slow==null?0:Math.min(1,.15*(slow.getAmplifier()+1.0));
        return (float)(nativeAcceleration*correction(nativeSlow,voidReduction,shooting?.30:0));
    }
    private static boolean attributeDriven(Player player){
        return player.onGround()&&!player.getAbilities().flying&&!player.isFallFlying()&&!player.isPassenger()
            &&!player.isInWater()&&!player.isInLava()
            &&(!(player instanceof IForgeEntity forge)||!forge.isInFluidType());
    }
    /** Native ground walking already includes Slowness. Divide it out once before adding our reductions.
     * Other effects (Speed, sprinting, equipment, TransitBonus) retain their original relative multipliers.
     */
    static double correction(double nativeSlow,double phase,double firing){
        if(nativeSlow>=1)return 0;
        return Math.max(0,1-nativeSlow-phase-firing)/(1-nativeSlow);
    }
}
