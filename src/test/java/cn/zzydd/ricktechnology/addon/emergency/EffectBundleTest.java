package cn.zzydd.ricktechnology.addon.emergency;

import cn.zzydd.ricktechnology.addon.config.EmergencyAftermathOptions;
import net.minecraft.SharedConstants;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.*;
import net.minecraft.world.effect.*;
import net.minecraft.world.damagesource.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.item.*;
import java.util.*;

/** Real vanilla addEffect/update/tick/NBT/remove semantics; no FML, network, attributes or screen simulation. */
public final class EffectBundleTest {
    private static final class World extends ServerLevel {
        private World(){super(null,null,null,null,null,null,null,false,0,null,false,null);}
    }
    private static final class Player extends ServerPlayer {
        Level world;float exhaustion,health;int poisonDamage;DamageSources damage;
        private Player(){super(null,null,null);}
        @Override public Level level(){return world;}
        @Override public boolean canBeAffected(MobEffectInstance effect){return true;}
        @Override protected void onEffectAdded(MobEffectInstance effect,Entity source){}
        @Override protected void onEffectUpdated(MobEffectInstance effect,boolean changed,Entity source){}
        @Override protected void onEffectRemoved(MobEffectInstance effect){}
        @Override public void causeFoodExhaustion(float amount){exhaustion+=amount;}
        @Override public float getHealth(){return health;}
        @Override public DamageSources damageSources(){return damage;}
        @Override public boolean hurt(DamageSource source,float amount){assert source==damage.magic();health-=amount;poisonDamage++;return true;}
    }
    private static final class TestEffect extends MobEffect {TestEffect(){super(MobEffectCategory.HARMFUL,0xff0000);}}
    public static void main(String[] args)throws Exception {
        SharedConstants.tryDetectVersion();Bootstrap.bootStrap();
        var f=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");f.setAccessible(true);var unsafe=(sun.misc.Unsafe)f.get(null);
        Player p=(Player)unsafe.allocateInstance(Player.class);p.world=(World)unsafe.allocateInstance(World.class);
        p.health=20;p.damage=(DamageSources)unsafe.allocateInstance(DamageSources.class);
        var magic=DamageSources.class.getDeclaredField("magic");magic.setAccessible(true);
        magic.set(p.damage,new DamageSource(Holder.direct(new DamageType("magic",0))));
        var active=LivingEntity.class.getDeclaredField("activeEffects");active.setAccessible(true);active.set(p,new HashMap<>());
        var registry=(MappedRegistry<MobEffect>)BuiltInRegistries.MOB_EFFECT;
        var frozen=MappedRegistry.class.getDeclaredField("frozen");frozen.setAccessible(true);frozen.setBoolean(registry,false);
        MobEffect marker=Registry.register(registry,new ResourceLocation("rtaddon_test:aftermath"),new TestEffect());
        MobEffect custom=Registry.register(registry,new ResourceLocation("rtaddon_test:custom"),new TestEffect());registry.freeze();
        var result=EffectBundle.apply(p,EmergencyAftermathOptions.DEFAULTS,marker,id->registry.get(id),List.of());
        assert p.getActiveEffects().size()==8&&result.hidden().size()==7&&result.duration()==3600;
        MobEffect[] effects={MobEffects.MOVEMENT_SLOWDOWN,MobEffects.BLINDNESS,MobEffects.CONFUSION,MobEffects.HUNGER,MobEffects.WEAKNESS,MobEffects.DIG_SLOWDOWN,MobEffects.POISON};
        int[] amps={3,0,1,1,1,1,1},ticks={3600,1200,3600,3600,3600,3600,2400};
        for(int i=0;i<7;i++){
            var instance=p.getEffect(effects[i]);assert instance.getAmplifier()==amps[i]&&instance.getDuration()==ticks[i]&&!instance.showIcon();
            var restored=MobEffectInstance.load(instance.save(new CompoundTag()));
            assert restored!=null&&restored.getEffect()==effects[i]&&restored.getAmplifier()==amps[i]&&restored.getDuration()==ticks[i]&&!restored.showIcon();
        }
        assert p.getEffect(marker).showIcon();Set<ResourceLocation> hidden=Set.copyOf(result.hidden());
        assert p.getActiveEffects().stream().filter(e->!EffectBundle.hidden(e,true,hidden)).count()==1;
        for(int tick=0;tick<1200;tick++)for(var instance:List.copyOf(p.getActiveEffects()))if(!instance.tick(p,()->{}))p.removeEffect(instance.getEffect());
        assert !p.hasEffect(MobEffects.BLINDNESS)&&p.getEffect(MobEffects.CONFUSION).getDuration()==2400;
        assert p.exhaustion>0 : "real hunger tick ran";
        assert p.poisonDamage==19&&p.health==1&&p.getEffect(MobEffects.POISON).getDuration()==1200 : "native poison deals magic damage and stops at one health";
        assert p.removeAllEffects()&&p.getActiveEffects().isEmpty();
        // More powerful external effects keep their strength, duration and visible icon.
        p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,10000,8,false,true,true));
        result=EffectBundle.apply(p,EmergencyAftermathOptions.DEFAULTS,marker,id->registry.get(id),List.of());
        assert p.getEffect(MobEffects.MOVEMENT_SLOWDOWN).getAmplifier()==8&&p.getEffect(MobEffects.MOVEMENT_SLOWDOWN).getDuration()==10000;
        assert p.getEffect(MobEffects.MOVEMENT_SLOWDOWN).showIcon();
        assert !EffectBundle.hidden(p.getEffect(MobEffects.MOVEMENT_SLOWDOWN),true,Set.copyOf(result.hidden()));
        p.removeAllEffects();
        var customOptions=new EmergencyAftermathOptions(true,10,2,List.of(new EmergencyAftermathOptions.EffectSpec("rtaddon_test:custom",5,15),
            new EmergencyAftermathOptions.EffectSpec("absent:missing",1,1)),3);
        result=EffectBundle.apply(p,customOptions,marker,id->registry.get(id),List.of());
        assert p.getEffect(custom).getAmplifier()==4&&p.getEffect(custom).getDuration()==300&&result.hidden().size()==1;
        milk(p,registry,marker);
        System.out.println("PASS aftermath effects: actual vanilla add/update/tick/remove and NBT, exact seven defaults including poison II/120s, blindness expires at 60 seconds, hunger executes, one grouped icon, visible stronger unrelated effect preserved, registry-resolved custom effect and absent ID; milk protection persists, pauses offline, expires per component and retains native command clearing");
    }
    private static void milk(Player p,MappedRegistry<MobEffect> registry,MobEffect marker) {
        p.removeAllEffects();CompoundTag data=new CompoundTag();
        EffectBundle.apply(p,EmergencyAftermathOptions.DEFAULTS,marker,registry::get,List.of());
        AftermathMilkProtection.record(data,p,marker,Map.of(),EmergencyAftermathOptions.DEFAULTS,registry::get);
        p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED,6000,1));
        p.addEffect(new MobEffectInstance(MobEffects.POISON,6000,4));
        // Real native merge: external stronger poison is protected only for the aftermath's own 2400 ticks.
        assert AftermathMilkProtection.protects(data,p.getEffect(marker),p.getEffect(MobEffects.POISON));
        assert !AftermathMilkProtection.protects(data,p.getEffect(marker),p.getEffect(MobEffects.MOVEMENT_SPEED));
        assert !AftermathMilkProtection.blocks(p,p.getEffect(MobEffects.POISON),new ItemStack(Items.HONEY_BOTTLE));
        assert !AftermathMilkProtection.blocks(p,p.getEffect(MobEffects.POISON),ItemStack.EMPTY);
        var savedMarker=p.getEffect(marker).save(new CompoundTag());CompoundTag savedData=data.copy();
        var reloadedMarker=MobEffectInstance.load(savedMarker);
        assert reloadedMarker!=null&&AftermathMilkProtection.protects(savedData,reloadedMarker,p.getEffect(MobEffects.POISON));
        assert AftermathMilkProtection.remaining(savedData,reloadedMarker).get(new ResourceLocation("minecraft:poison"))==2400;
        // No world time is used: the untouched serialized native duration remains unchanged across logout.
        assert AftermathMilkProtection.remaining(savedData,MobEffectInstance.load(savedMarker)).equals(AftermathMilkProtection.remaining(savedData,reloadedMarker));
        for(int i=0;i<1200;i++)assert reloadedMarker.tick(p,()->{});
        assert !AftermathMilkProtection.protects(savedData,reloadedMarker,new MobEffectInstance(MobEffects.BLINDNESS,6000));
        assert AftermathMilkProtection.protects(savedData,reloadedMarker,p.getEffect(MobEffects.POISON));
        for(int i=0;i<1200;i++)assert reloadedMarker.tick(p,()->{});
        assert !AftermathMilkProtection.protects(savedData,reloadedMarker,p.getEffect(MobEffects.POISON));
        assert AftermathMilkProtection.protects(savedData,reloadedMarker,p.getEffect(MobEffects.WEAKNESS));
        assert AftermathMilkProtection.protects(savedData,reloadedMarker,reloadedMarker);
        // Refreshing a different configured bundle cannot extend the old poison's remaining protection.
        var previous=AftermathMilkProtection.remaining(savedData,new MobEffectInstance(marker,3000));
        var custom=new EmergencyAftermathOptions(true,10,2,List.of(new EmergencyAftermathOptions.EffectSpec("minecraft:weakness",1,300)),3);
        p.addEffect(new MobEffectInstance(marker,6000));
        AftermathMilkProtection.record(data,p,marker,previous,custom,registry::get);
        assert AftermathMilkProtection.remaining(data,p.getEffect(marker)).get(new ResourceLocation("minecraft:poison"))==1800;
        assert AftermathMilkProtection.remaining(data,p.getEffect(marker)).get(new ResourceLocation("minecraft:weakness"))==6000;
        // Native removeAllEffects, used by explicit clearing, remains available and never consults milk policy.
        assert p.removeAllEffects()&&p.getActiveEffects().isEmpty();
        assert !AftermathMilkProtection.protects(data,null,new MobEffectInstance(MobEffects.POISON,500));
    }
}
