package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.holiday.decoy.DecoyTargeting;
import java.util.UUID;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.Bee;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.animal.PolarBear;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.monster.ZombifiedPiglin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** NeutralMob.updatePersistentAnger writes a replacement UUID and then restarts the timer.
 * Suppress only that pair for the active lure. Countdown and player retaliation remain vanilla. */
@Mixin(value = {EnderMan.class, ZombifiedPiglin.class, Bee.class, IronGolem.class, PolarBear.class, Wolf.class}, remap = false)
public abstract class DecoyAngerMixin {
    @Unique private boolean rtaddon$skipLureTimer;

    @Inject(method = "m_6925_(Ljava/util/UUID;)V", at = @At("HEAD"), cancellable = true)
    private void rtaddon$rememberRealAttacker(UUID id, CallbackInfo ci) {
        rtaddon$skipLureTimer = id != null && DecoyTargeting.temporaryTarget((Mob)(Object)this, id);
        if (rtaddon$skipLureTimer) ci.cancel();
    }

    @Inject(method = "m_6825_()V", at = @At("HEAD"), cancellable = true)
    private void rtaddon$doNotRefreshAnger(CallbackInfo ci) {
        if (rtaddon$skipLureTimer) {
            rtaddon$skipLureTimer = false;
            ci.cancel();
        }
    }
}
