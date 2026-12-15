package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.weapon.WeaponMotionAccess;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Linked: WeaponMovement, WeaponService and ClientWeaponFeedback. Never persisted or copied on death. */
@Mixin(value=Player.class,remap=false)
public abstract class WeaponPlayerStateMixin implements WeaponMotionAccess {
    @Unique private boolean rtaddon$firing;
    public boolean rtaddon$weaponFiring(){return rtaddon$firing;}
    public void rtaddon$weaponFiring(boolean value){rtaddon$firing=value;}
}
