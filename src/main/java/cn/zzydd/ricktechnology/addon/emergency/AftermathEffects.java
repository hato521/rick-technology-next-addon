/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code network/AddonNetwork.java}、{@code Diagnostics.java}、{@code emergency/EffectBundle.java}、{@code emergency/AftermathMilkProtection.java}
 * {@code client/EmergencyAftermathIcon.java}、{@code config/EmergencyAftermathOptions.java}
 * {@code compat/EntityIdentity.java}、{@code RickTechnologyAddon.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code client/ClientAftermath.java}、{@code emergency/EmergencyEvents.java}
 * {@code emergency/EmergencyHeat.java}、{@code RickTechnologyAddon.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */

package cn.zzydd.ricktechnology.addon.emergency;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.compat.EntityIdentity;
import cn.zzydd.ricktechnology.addon.config.EmergencyAftermathOptions;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.registries.*;
import net.minecraftforge.eventbus.api.IEventBus;
import java.util.*;

/** Linked from EmergencyHeat on overheat. Native effects retain native attributes and mod hooks;
 * ClientAftermath / AftermathInventoryMixin hide only this service's hidden inventory entries.
 */
public final class AftermathEffects {
    public static final String OWNED="rick_technology_addon:aftermath_effects";
    public static final DeferredRegister<MobEffect> EFFECTS=DeferredRegister.create(ForgeRegistries.MOB_EFFECTS,RickTechnologyAddon.ID);
    public static final RegistryObject<MobEffect> AFTERMATH=EFFECTS.register("emergency_aftermath",Aftermath::new);
    public static final class Aftermath extends MobEffect {
        public Aftermath(){super(MobEffectCategory.HARMFUL,0xd82727);}
        // Forge adds this virtual entry to MobEffect; the standalone vanilla compile copy lacks it.
        public void initializeClient(java.util.function.Consumer<net.minecraftforge.client.extensions.common.IClientMobEffectExtensions> consumer) {
            consumer.accept(new cn.zzydd.ricktechnology.addon.client.EmergencyAftermathIcon());
        }
    }
    private AftermathEffects(){}
    public static void register(IEventBus bus){EFFECTS.register(bus);}
    public static void apply(ServerPlayer player,EmergencyAftermathOptions options) {
        CompoundTag data=EntityIdentity.data(player);
        var protectedBefore=AftermathMilkProtection.remaining(data,player.getEffect(AFTERMATH.get()));
        var result=EffectBundle.apply(player,options,AFTERMATH.get(),ForgeRegistries.MOB_EFFECTS::getValue,
            player.hasEffect(AFTERMATH.get())?readOwned(data):List.of());
        AftermathMilkProtection.record(data,player,AFTERMATH.get(),protectedBefore,options,ForgeRegistries.MOB_EFFECTS::getValue);
        var owned=result.hidden();int duration=result.duration();
        ListTag ids=new ListTag();for(ResourceLocation id:owned)ids.add(StringTag.valueOf(id.toString()));
        EntityIdentity.data(player).put(OWNED,ids);sync(player);
        Diagnostics.info("EMERGENCY_AFTERMATH_APPLIED","owner",player.getUUID(),"configured",options.effects(),"markerTicks",duration);
    }
    public static List<ResourceLocation> readOwned(CompoundTag data) {
        List<ResourceLocation> ids=new ArrayList<>();ListTag list=data.getList(OWNED,Tag.TAG_STRING);
        for(int i=0;i<Math.min(64,list.size());i++){ResourceLocation id=ResourceLocation.tryParse(list.getString(i));if(id!=null&&!ids.contains(id))ids.add(id);}
        return List.copyOf(ids);
    }
    public static void sync(ServerPlayer player) {
        if(!player.hasEffect(AFTERMATH.get())){EntityIdentity.data(player).remove(OWNED);EntityIdentity.data(player).remove(AftermathMilkProtection.KEY);}
        AddonNetwork.send(player,new AddonNetwork.AftermathSync(readOwned(EntityIdentity.data(player))));
    }
}
