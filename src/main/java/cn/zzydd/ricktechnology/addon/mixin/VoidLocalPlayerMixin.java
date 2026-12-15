/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 注入注册见 src/main/resources/rick_technology_addon.mixins.json；方法名、描述符与位置见本类注解。
 * 本类直接引用：
 * {@code phase/VoidState.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.phase.VoidState;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value=LocalPlayer.class,remap=false)
public abstract class VoidLocalPlayerMixin {
    @Inject(method="m_108704_",at=@At("HEAD"),cancellable=true,remap=false)
    private void rtaddon$phaseNoPushOut(double x,double z,CallbackInfo ci){
        if(VoidState.active((LocalPlayer)(Object)this))ci.cancel();
    }
}
