/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 注入注册见 src/main/resources/rick_technology_addon.mixins.json；方法名、描述符与位置见本类注解。
 * 本类直接引用：
 * {@code compat/CooldownAccess.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.compat.CooldownAccess;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemCooldowns;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.HashSet;
import java.util.Set;

/** Attach cause to the cooldown owner itself; no global player/world references or tick polling. */
@Mixin(value=ItemCooldowns.class,remap=false)
public abstract class ItemCooldownsMixin implements CooldownAccess {
    @Unique private Set<Item> rtaddon$btcItems;
    @Unique private Set<Item> rtaddon$blastItems;
    @Inject(method="m_41524_",at=@At("HEAD"),remap=false)
    private void rtaddon$replaced(Item item,int ticks,CallbackInfo ci){rtaddon$forget(item);}
    @Inject(method="m_41527_",at=@At("HEAD"),remap=false)
    private void rtaddon$removed(Item item,CallbackInfo ci){rtaddon$forget(item);}
    @Unique private void rtaddon$forget(Item item) {
        if(rtaddon$btcItems!=null){rtaddon$btcItems.remove(item);if(rtaddon$btcItems.isEmpty())rtaddon$btcItems=null;}
        if(rtaddon$blastItems!=null){rtaddon$blastItems.remove(item);if(rtaddon$blastItems.isEmpty())rtaddon$blastItems=null;}
    }
    @Override public void rtaddon$markBtc(Item item) {
        if(rtaddon$btcItems==null)rtaddon$btcItems=new HashSet<>();
        rtaddon$btcItems.add(item);
    }
    @Override public boolean rtaddon$isBtc(Item item) {
        if(!((ItemCooldowns)(Object)this).isOnCooldown(item)){rtaddon$forget(item);return false;}
        return rtaddon$btcItems!=null&&rtaddon$btcItems.contains(item);
    }
    @Override public void rtaddon$markBlast(Item item){
        if(rtaddon$blastItems==null)rtaddon$blastItems=new HashSet<>();
        rtaddon$blastItems.add(item);
    }
    @Override public boolean rtaddon$isBlast(Item item){
        if(!((ItemCooldowns)(Object)this).isOnCooldown(item)){rtaddon$forget(item);return false;}
        return rtaddon$blastItems!=null&&rtaddon$blastItems.contains(item);
    }
}
