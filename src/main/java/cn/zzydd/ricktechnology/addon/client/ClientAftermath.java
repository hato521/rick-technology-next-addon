/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code network/AddonNetwork.java}、{@code emergency/AftermathEffects.java}
 * {@code emergency/EffectBundle.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code mixin/AftermathInventoryMixin.java}、{@code client/ClientTargetState.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */

package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.emergency.AftermathEffects;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffectInstance;
import java.util.*;

/** Linked to AftermathSync and AftermathInventoryMixin: display-only provenance, never gameplay. */
public final class ClientAftermath {
    private static Set<ResourceLocation> owned=Set.of();
    private ClientAftermath(){}
    public static void receive(AddonNetwork.AftermathSync message){owned=Set.copyOf(message.effects());}
    public static void clear(){owned=Set.of();}
    public static Collection<MobEffectInstance> visible(Collection<MobEffectInstance> effects) {
        var player=Minecraft.getInstance().player;
        if(player==null||owned.isEmpty()||!player.hasEffect(AftermathEffects.AFTERMATH.get()))return effects;
        return effects.stream().filter(instance->!cn.zzydd.ricktechnology.addon.emergency.EffectBundle.hidden(instance,true,owned)).toList();
    }
}
