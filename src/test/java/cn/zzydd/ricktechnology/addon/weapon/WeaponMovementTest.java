package cn.zzydd.ricktechnology.addon.weapon;

import cn.zzydd.ricktechnology.addon.phase.VoidAccess;
import cn.zzydd.ricktechnology.addon.config.PhaseSpeed;
import cn.zzydd.ricktechnology.addon.phase.PhaseSpeedSample;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** Public movement policy with native player/effect types; no running server or movement packets. */
public final class WeaponMovementTest {
    private static final class Person extends ServerPlayer implements WeaponMotionAccess,VoidAccess {
        boolean fire,ground,flight,passenger,wall,water,lava,sprint;byte phase;Abilities abilities;MobEffectInstance slow;
        private Person(){super(null,null,null);}
        @Override public boolean onGround(){return ground;}
        @Override public Abilities getAbilities(){return abilities;}
        @Override public boolean isFallFlying(){return flight;}
        @Override public boolean isPassenger(){return passenger;}
        @Override public boolean isInWater(){return water;}
        @Override public boolean isInLava(){return lava;}
        @Override public boolean isSprinting(){return sprint;}
        float nativeAirAcceleration(){return super.getFlyingSpeed();}
        @Override public MobEffectInstance getEffect(MobEffect effect){return effect==MobEffects.MOVEMENT_SLOWDOWN?slow:null;}
        public boolean rtaddon$weaponFiring(){return fire;}
        public void rtaddon$weaponFiring(boolean value){fire=value;}
        public byte rtaddon$voidMode(){return phase;}public void rtaddon$voidMode(byte value){phase=value;}
        PhaseSpeedSample sample;
        long now;
        public void rtaddon$voidSpeed(PhaseSpeedSample value){sample=value;}
        public double rtaddon$voidReduction(){return sample.reduction(now,wall);}
        public boolean rtaddon$voidWall(){return wall;}public void rtaddon$voidWall(boolean value){wall=value;}
        public int rtaddon$voidDepth(){return 8;}public void rtaddon$voidDepth(int value){}
        public boolean rtaddon$voidBound(){return false;}public void rtaddon$voidBound(boolean value){}
        public boolean rtaddon$voidBreaking(){return false;}public void rtaddon$voidBreaking(boolean value){}
        public boolean rtaddon$voidRecovery(){return false;}public void rtaddon$voidRecovery(boolean value){}
        public Vec3 rtaddon$voidOrigin(){return Vec3.ZERO;}public void rtaddon$voidOrigin(Vec3 value){}
    }
    public static void main(String[] args)throws Exception{
        SharedConstants.tryDetectVersion();Bootstrap.bootStrap();
        var field=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");field.setAccessible(true);
        Person p=(Person)((sun.misc.Unsafe)field.get(null)).allocateInstance(Person.class);p.abilities=new Abilities();p.ground=true;
        // Exercise the real Player#getFlyingSpeed implementation rather than supplying a
        // fictional air input already reduced by the movement-speed Slowness attribute.
        var nativeAbilities=Player.class.getDeclaredField("abilities");nativeAbilities.setAccessible(true);nativeAbilities.set(p,p.abilities);
        close(WeaponMovement.acceleration(p,.1f),.1); // merely holding, no accepted firing
        WeaponMovement.firing(p,true);close(WeaponMovement.acceleration(p,.1f),.07);
        p.ground=false;close(WeaponMovement.acceleration(p,.1f),.1);p.ground=true;
        p.abilities.flying=true;close(WeaponMovement.acceleration(p,.1f),.1);p.abilities.flying=false;
        p.flight=true;close(WeaponMovement.acceleration(p,.1f),.1);p.flight=false;
        p.passenger=true;close(WeaponMovement.acceleration(p,.1f),.1);p.passenger=false;
        var id=java.util.UUID.randomUUID();
        p.phase=1;
        p.rtaddon$voidSpeed(PhaseSpeedSample.capture(id,0,0,false,PhaseSpeed.DEFAULTS));
        close(WeaponMovement.acceleration(p,.1f),.09); // initial boost with active ground firing
        WeaponMovement.firing(p,false);
        close(WeaponMovement.acceleration(p,.135f),.162); // TransitBonus multiplicative
        p.wall=true;close(WeaponMovement.acceleration(p,.1f),.11);
        p.now=50;close(WeaponMovement.acceleration(p,.1f),.10);
        p.now=100;close(WeaponMovement.acceleration(p,.1f),.09);
        p.wall=false;close(WeaponMovement.acceleration(p,.1f),.10);
        p.now=150;close(WeaponMovement.acceleration(p,.1f),.09);
        p.now=200;close(WeaponMovement.acceleration(p,.1f),.08);
        WeaponMovement.firing(p,true);
        close(WeaponMovement.acceleration(p,.1f),.05);
        p.slow=new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,200,1);
        close(WeaponMovement.acceleration(p,.07f),.02); // 30% Slowness II + 20% void + 30% firing = 80%
        p.wall=true;close(WeaponMovement.acceleration(p,.07f),.01); // wall void 30%, summed 90%
        p.wall=false;p.ground=false;
        close(p.nativeAirAcceleration(),.02);close(WeaponMovement.acceleration(p,p.nativeAirAcceleration()),.016);
        p.sprint=true;close(p.nativeAirAcceleration(),.026);close(WeaponMovement.acceleration(p,p.nativeAirAcceleration()),.0208);p.sprint=false;
        p.slow=new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,200,6);
        close(WeaponMovement.acceleration(p,p.nativeAirAcceleration()),.016); // Slowness VII cannot erase air control
        p.wall=true;close(WeaponMovement.acceleration(p,p.nativeAirAcceleration()),.014);p.wall=false;
        p.abilities.flying=true;close(WeaponMovement.acceleration(p,p.nativeAirAcceleration()),p.abilities.getFlyingSpeed()*.8);
        p.abilities.flying=false;p.flight=true;close(WeaponMovement.acceleration(p,.02f),.016);p.flight=false;
        // No artificial Slowness compensation in water/lava (including partial Depth Strider inputs).
        // Standing on the fluid floor still combines void 20% + accepted firing 30%.
        p.ground=true;p.water=true;close(WeaponMovement.acceleration(p,.02f),.01);
        close(WeaponMovement.acceleration(p,.045f),.0225);
        p.water=false;p.lava=true;close(WeaponMovement.acceleration(p,.02f),.01);
        p.ground=false;close(WeaponMovement.acceleration(p,.02f),.016);p.ground=true;
        p.phase=0;close(WeaponMovement.acceleration(p,.02f),.014);p.phase=1;p.lava=false;
        p.ground=true;p.slow=new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,200,4);
        close(WeaponMovement.acceleration(p,.025f),0); // never reverse from >100% combined reduction
        p.phase=0;p.slow=null;close(WeaponMovement.acceleration(p,.13f),.091); // unrelated speed boost preserved
        WeaponMovement.firing(p,false);close(WeaponMovement.acceleration(p,.13f),.13);
        p.slow=new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,200,1);
        close(WeaponMovement.acceleration(p,.07f),.07);
        System.out.println("PASS weapon movement: phase +20 to -20, wall -10, momentum x1.62, accepted ground firing 30%, native Player air/sprint/flight acceleration with Slowness II/VII, water/lava floor firing, idle/gliding/riding exemptions, additive ground void20/wall30/SlownessII30, zero floor, unrelated boosts and stop restoration; native Mixin wiring checked separately");
    }
    private static void close(double value,double expected){assert Math.abs(value-expected)<1e-7:value+" != "+expected;}
}
