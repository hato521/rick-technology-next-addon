package cn.zzydd.ricktechnology.addon.weapon;

import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import net.minecraft.SharedConstants;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Runs production feedback/audience selection at the concrete PLAYER target boundary; no socket/GPU/audio/FML. */
public final class WeaponImpactFeedbackTest {
    private static final class Channel extends SimpleChannel {
        private Channel(){super(null);}
        @Override public <MSG> void send(PacketDistributor.PacketTarget target,MSG message){
            assert message instanceof AddonNetwork.WeaponImpact:"One combined impact packet, no duplicate sound/particle packets";
            try{
                var consumerField=target.getClass().getDeclaredField("packetConsumer");consumerField.setAccessible(true);
                Object consumer=consumerField.get(target);
                for(var field:consumer.getClass().getDeclaredFields()){
                    field.setAccessible(true);Object value=field.get(consumer);
                    if(value instanceof Supplier<?> supplier&&supplier.get() instanceof Observer player){
                        player.messages.add((AddonNetwork.WeaponImpact)message);return;
                    }
                }
                throw new AssertionError("Missing concrete player target");
            }catch(ReflectiveOperationException error){throw new AssertionError(error);}
        }
    }
    private static final class Observer extends ServerPlayer {
        Vec3 point;List<AddonNetwork.WeaponImpact> messages;
        private Observer(){super(null,null,null);}
        @Override public Vec3 position(){return point;}
    }
    private static final class World extends ServerLevel {
        List<ServerPlayer> observers;
        private World(){super(null,null,null,null,null,null,null,false,0,null,false,null);}
        @Override public List<ServerPlayer> players(){return observers;}
        @Override public <T extends ParticleOptions> int sendParticles(T type,double x,double y,double z,int count,
                double dx,double dy,double dz,double speed){throw new AssertionError("Only client creates cosmetic particles");}
        @Override public void playSound(Player except,double x,double y,double z,SoundEvent event,
                SoundSource source,float volume,float pitch){throw new AssertionError("Client handles distance sound after one combined packet");}
        @Override public Explosion explode(Entity entity,DamageSource source,ExplosionDamageCalculator calculator,
                double x,double y,double z,float radius,boolean fire,Level.ExplosionInteraction interaction){
            throw new AssertionError("Cosmetic feedback must not create a damaging or block-changing explosion");
        }
        @Override public Explosion explode(Entity entity,DamageSource source,ExplosionDamageCalculator calculator,
                double x,double y,double z,float radius,boolean fire,Level.ExplosionInteraction interaction,boolean particles){
            throw new AssertionError("Cosmetic feedback must not create an explosion through the Level overload");
        }
    }
    public static void main(String[] args)throws Exception{
        SharedConstants.tryDetectVersion();Bootstrap.bootStrap();
        var field=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");field.setAccessible(true);var unsafe=(sun.misc.Unsafe)field.get(null);
        World world=(World)unsafe.allocateInstance(World.class);
        var dimensionField=Level.class.getDeclaredField("dimension");dimensionField.setAccessible(true);dimensionField.set(world,Level.NETHER);
        Observer near=(Observer)unsafe.allocateInstance(Observer.class),far=(Observer)unsafe.allocateInstance(Observer.class);
        near.messages=new ArrayList<>();far.messages=new ArrayList<>();world.observers=List.of(near,far);
        var channelField=AddonNetwork.class.getDeclaredField("channel");channelField.setAccessible(true);Object old=channelField.get(null);
        Vec3[] points={new Vec3(5,64,0),new Vec3(-12.25,-8.5,79.875),new Vec3(1.125,300.5,-4.75)};
        try{
            channelField.set(null,unsafe.allocateInstance(Channel.class));
            for(int i=0;i<128;i++){
                Vec3 point=points[i%points.length];near.point=point.add(10,0,0);far.point=point.add(513,0,0);
                WeaponImpactFeedback.blast(world,point);
                assert near.messages.size()==i+1&&far.messages.isEmpty():"Exactly one packet per nearby observer within 512 blocks";
                var packet=near.messages.get(i);
                assert packet.dimension().equals(Level.NETHER.location())&&packet.point().equals(point):"Actual world and fractional collision point";
            }
            channelField.set(null,null);WeaponImpactFeedback.blast(world,points[0]);
            assert near.messages.size()==128:"Missing network is a no-op";
        }finally{channelField.set(null,old);}
        System.out.println("PASS blast feedback: 128 production impact broadcasts, exact dimension/fractional point, one combined packet, near/far recipient filter, no direct TNT sound/particle or real explosion; socket/GPU/audio/FML not exercised");
    }
}
