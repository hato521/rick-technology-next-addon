/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code Diagnostics.java}、{@code config/EmergencyAftermathOptions.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code emergency/AftermathEffects.java}、{@code client/ClientAftermath.java}；施加结果由 {@code emergency/AftermathMilkProtection.java} 按原生时长记录防奶范围。
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */

package cn.zzydd.ricktechnology.addon.emergency;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.config.EmergencyAftermathOptions;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.*;
import net.minecraft.world.entity.LivingEntity;
import java.util.*;
import java.util.function.Function;

/** Native-effect application shared by AftermathEffects and its real LivingEntity regression fixture. */
public final class EffectBundle {
    public record Result(List<ResourceLocation> hidden,int duration){}
    private EffectBundle(){}
    public static Result apply(LivingEntity player,EmergencyAftermathOptions options,MobEffect marker,
            Function<ResourceLocation,MobEffect> resolve,List<ResourceLocation> previous) {
        List<ResourceLocation> owned=new ArrayList<>(previous);int duration=20;
        for(var spec:options.effects()) {
            ResourceLocation id=new ResourceLocation(spec.id());MobEffect effect=resolve.apply(id);
            if(effect==null||effect==marker){Diagnostics.warn("EMERGENCY_EFFECT_UNAVAILABLE","id",id);continue;}
            duration=Math.max(duration,spec.durationTicks());
            if(effect.isInstantenous()){effect.applyInstantenousEffect(player,player,player,spec.amplifier(),1);continue;}
            MobEffectInstance existing=player.getEffect(effect);
            boolean visible=existing!=null&&existing.isVisible(),icon=existing!=null&&existing.showIcon();
            player.addEffect(new MobEffectInstance(effect,spec.durationTicks(),spec.amplifier(),false,visible,icon));
            MobEffectInstance applied=player.getEffect(effect);
            // Never claim an unrelated effect that was already intentionally hidden by another mod.
            if(applied!=null&&!applied.showIcon()&&(existing==null||previous.contains(id))&&!owned.contains(id)&&owned.size()<64)owned.add(id);
        }
        if(options.effects().isEmpty())duration=3600;
        player.addEffect(new MobEffectInstance(marker,duration,0,false,false,true));
        return new Result(List.copyOf(owned),duration);
    }
    public static boolean hidden(MobEffectInstance instance,boolean active,Set<ResourceLocation> owned) {
        if(!active||instance.showIcon())return false;
        return owned.contains(net.minecraft.core.registries.BuiltInRegistries.MOB_EFFECT.getKey(instance.getEffect()));
    }
}
