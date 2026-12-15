package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.weapon.SpringRecoil;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Vanilla ServerPlayer.doCheckFallDamage runs on accepted movement before adding this
 * packet's displacement. An in-flight impulse must not forgive a landing that preceded it. */
@Mixin(value=ServerPlayer.class,remap=false)
public abstract class SpringFallMixin implements SpringRecoil.Brake {
    @Unique private double rtaddon$verticalStep;
    @Unique private double rtaddon$upward;
    @Unique private int rtaddon$brakeUntil;
    @Unique private boolean rtaddon$lift;
    @Unique private ResourceKey<Level> rtaddon$brakeWorld;

    @Override public void rtaddon$springBrake(double upward) {
        ServerPlayer player=(ServerPlayer)(Object)this;
        rtaddon$brakeWorld=player.level().dimension();
        rtaddon$upward=upward;
        rtaddon$brakeUntil=player.tickCount+10;
    }

    @Override public boolean rtaddon$consumeSpringLift(){
        boolean accepted=rtaddon$lift;
        rtaddon$lift=false;
        return accepted;
    }

    @Inject(method="m_289599_(DDDZ)V",at=@At("HEAD"),remap=false)
    private void rtaddon$fallStep(double dx,double dy,double dz,boolean grounded,CallbackInfo ci) {
        double previous=rtaddon$verticalStep;
        if(grounded||dy!=0)rtaddon$verticalStep=grounded?0:dy;
        if(rtaddon$upward<=0)return;
        ServerPlayer player=(ServerPlayer)(Object)this;
        if(grounded||player.tickCount>rtaddon$brakeUntil
                ||player.level().dimension()!=rtaddon$brakeWorld||!SpringRecoil.airborne(player)) {
            rtaddon$upward=0;
            return;
        }
        double before=(previous-.08)*.98;
        if(dy>0){
            // Only a real upward acceleration after a paid shot can end a floating streak.
            // Earlier packets following the old arc can be in flight when the impulse is sent.
            if(dy<=.961 && dy-before>=Math.min(.02,rtaddon$upward*.5)){
                rtaddon$lift=true;
                rtaddon$upward=0;
            }
            // Vanilla resets fall distance for upward movement in handleMovePlayer.
            return;
        }
        if(dy==0||previous>=0)return;
        // A waiting packet still accelerates downwards. Only credit a real change toward
        // the requested impulse, once, bounded by what this shot could have cancelled.
        if(dy-before<rtaddon$upward*.5)return;
        player.fallDistance=SpringRecoil.fallAfterBrake(player.fallDistance,before,Math.min(dy,before+rtaddon$upward));
        rtaddon$upward=0;
    }
}
