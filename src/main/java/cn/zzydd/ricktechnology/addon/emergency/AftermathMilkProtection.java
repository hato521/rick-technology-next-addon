/**
 * 联动维护索引：AftermathEffects 在施加前结算旧保护、施加后记新保护；AftermathMilkMixin 仅在牛奶的原生解毒判定调用本类。
 * compat/EntityIdentity 保存玩家附属数据，emergency/EffectBundle 提供真正生效的效果；config/EmergencyAftermathOptions 提供有界配方。
 * Diagnostics 只在每次牛奶被标记阻止时记录一次，不改 Forge 的全局药水或永久 curativeItems。
 */
package cn.zzydd.ricktechnology.addon.emergency;

import cn.zzydd.ricktechnology.addon.compat.EntityIdentity;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.config.EmergencyAftermathOptions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.*;
import java.util.*;
import java.util.function.Function;

/** Per-application protection follows the native marker's remaining duration, including offline pause.
 * Native Minecraft merges equal effect types; an overlapping external effect shares this protection
 * only while that aftermath component remains active. Nothing changes future effect instances.
 */
public final class AftermathMilkProtection {
    public static final String KEY="rick_technology_addon:aftermath_milk";
    private static final int MAX_TICKS=EmergencyAftermathOptions.MAX_EFFECT_SECONDS*20;
    private AftermathMilkProtection(){}

    /** Called only by the Forge cure predicate; commands, expiration and death never enter here. */
    public static boolean blocks(LivingEntity entity,MobEffectInstance effect,ItemStack cure) {
        if(!(entity instanceof ServerPlayer)||!cure.is(Items.MILK_BUCKET))return false;
        MobEffect marker=AftermathEffects.AFTERMATH.get();MobEffectInstance active=entity.getEffect(marker);
        if(active==null)return false;
        CompoundTag data=EntityIdentity.data(entity);
        // Upgrade an already-active 1.4.4 bundle using its recorded hidden IDs, never new config values.
        if(!data.contains(KEY,Tag.TAG_COMPOUND)) {
            Map<ResourceLocation,Integer> legacy=new LinkedHashMap<>();
            for(ResourceLocation id:AftermathEffects.readOwned(data)) {
                MobEffect nativeEffect=BuiltInRegistries.MOB_EFFECT.get(id);
                MobEffectInstance existing=nativeEffect==null?null:entity.getEffect(nativeEffect);
                if(existing!=null&&existing.getDuration()>0)legacy.put(id,Math.min(active.getDuration(),existing.getDuration()));
            }
            save(data,active,legacy);
        }
        boolean protectedEffect=protects(data,active,effect);
        if(protectedEffect&&effect.getEffect()==marker)
            Diagnostics.info("EMERGENCY_AFTERMATH_MILK_BLOCKED","owner",entity.getUUID(),"markerTicks",active.getDuration());
        return protectedEffect;
    }

    /** Public policy seam used by real MobEffectInstance/NBT tests without requiring FML registration. */
    public static boolean protects(CompoundTag data,MobEffectInstance marker,MobEffectInstance effect) {
        if(marker==null||marker.getDuration()<=0)return false;
        if(effect.getEffect()==marker.getEffect())return true;
        return remaining(data,marker).containsKey(BuiltInRegistries.MOB_EFFECT.getKey(effect.getEffect()));
    }

    public static Map<ResourceLocation,Integer> remaining(CompoundTag data,MobEffectInstance marker) {
        Map<ResourceLocation,Integer> result=new LinkedHashMap<>();
        if(marker==null||marker.getDuration()<=0)return result;
        CompoundTag saved=data.getCompound(KEY);int anchor=saved.getInt("markerTicks");
        if(anchor<=0||anchor>MAX_TICKS)return result;
        int elapsed=Math.max(0,anchor-marker.getDuration());ListTag effects=saved.getList("effects",Tag.TAG_COMPOUND);
        for(int i=0;i<Math.min(EmergencyAftermathOptions.MAX_EFFECTS,effects.size());i++) {
            CompoundTag entry=effects.getCompound(i);ResourceLocation id=ResourceLocation.tryParse(entry.getString("id"));
            int ticks=entry.getInt("ticks");
            if(id!=null&&ticks>elapsed&&ticks<=MAX_TICKS)result.merge(id,ticks-elapsed,Math::max);
        }
        return result;
    }

    public static void record(CompoundTag data,LivingEntity entity,MobEffect marker,
            Map<ResourceLocation,Integer> previous,EmergencyAftermathOptions options,Function<ResourceLocation,MobEffect> resolve) {
        Map<ResourceLocation,Integer> applied=new LinkedHashMap<>();
        previous.forEach((id,ticks)->{MobEffect effect=resolve.apply(id);if(effect!=null&&entity.hasEffect(effect))applied.put(id,ticks);});
        for(var spec:options.effects()) {
            ResourceLocation id=new ResourceLocation(spec.id());MobEffect effect=resolve.apply(id);
            if(effect!=null&&effect!=marker&&!effect.isInstantenous()&&entity.hasEffect(effect))
                applied.merge(id,spec.durationTicks(),Math::max);
        }
        save(data,entity.getEffect(marker),applied);
    }

    private static void save(CompoundTag data,MobEffectInstance marker,Map<ResourceLocation,Integer> effects) {
        if(marker==null||marker.getDuration()<=0){data.remove(KEY);return;}
        CompoundTag saved=new CompoundTag();saved.putInt("markerTicks",marker.getDuration());ListTag entries=new ListTag();
        for(var entry:effects.entrySet()) {
            if(entries.size()>=EmergencyAftermathOptions.MAX_EFFECTS)break;
            CompoundTag value=new CompoundTag();value.putString("id",entry.getKey().toString());
            value.putInt("ticks",Math.min(marker.getDuration(),entry.getValue()));entries.add(value);
        }
        saved.put("effects",entries);data.put(KEY,saved);
    }
}
