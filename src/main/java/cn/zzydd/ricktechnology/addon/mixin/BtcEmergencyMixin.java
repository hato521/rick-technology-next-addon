/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 【BTC】cn.zzydd.mcmod.rick_technology_btc.network.BtcNetworking.handleEmergencyReturn；只观察成功添加的 BTC 冷却并标记来源，不替换 BTC 发射。
 * 该修改通过附属运行时 Hook/Accessor 接入；本体与 BTC 原始 JAR 不改写。
 * 注入注册见 src/main/resources/rick_technology_addon.mixins.json；方法名、描述符与位置见本类注解。
 * 本类直接引用：
 * {@code compat/CooldownAccess.java}、{@code Diagnostics.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.compat.CooldownAccess;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemCooldowns;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

/** Optional observer of successful BTC emergency return. No BTC classes are linked or bundled. */
@Pseudo
@Mixin(targets="cn.zzydd.mcmod.rick_technology_btc.network.BtcNetworking",remap=false)
public abstract class BtcEmergencyMixin {
    @WrapOperation(method="handleEmergencyReturn",at=@At(value="INVOKE",
        target="Lnet/minecraft/world/item/ItemCooldowns;m_41524_(Lnet/minecraft/world/item/Item;I)V"),remap=false)
    private static void rtaddon$btcCooldown(ItemCooldowns cooldowns,Item item,int ticks,Operation<Void> original,
            @Coerce Object payload,ServerPlayer player) {
        original.call(cooldowns,item,ticks);
        if(cooldowns.isOnCooldown(item))((CooldownAccess)cooldowns).rtaddon$markBtc(item);
        Diagnostics.info("BTC_COOLDOWN_OBSERVED","owner",player.getUUID(),"item",item,"ticks",ticks);
    }
}
