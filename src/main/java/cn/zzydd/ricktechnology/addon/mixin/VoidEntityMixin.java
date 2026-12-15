/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 注入注册见 src/main/resources/rick_technology_addon.mixins.json；方法名、描述符与位置见本类注解。
 * 本类直接引用：
 * {@code phase/VoidAccess.java}、{@code phase/VoidMotion.java}、{@code phase/VoidState.java}、{@code weapon/WeaponMovement.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.phase.*;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

/** Local collision hooks; neither hitbox size nor spectator identity is changed. */
@Mixin(value=Entity.class,remap=false)
public abstract class VoidEntityMixin {
    @ModifyVariable(method="m_19920_",at=@At("HEAD"),argsOnly=true,remap=false)
    private float rtaddon$phaseSpeed(float acceleration){
        return cn.zzydd.ricktechnology.addon.weapon.WeaponMovement.acceleration((Entity)(Object)this,acceleration);
    }
    @Inject(method="m_20272_",at=@At("HEAD"),cancellable=true,remap=false)
    private void rtaddon$phaseCollide(Vec3 movement,CallbackInfoReturnable<Vec3> ci){
        if((Object)this instanceof Player player&&VoidState.active(player))ci.setReturnValue(VoidMotion.collide(player,movement));
    }
    @Inject(method="m_7334_",at=@At("HEAD"),cancellable=true,remap=false)
    private void rtaddon$noPush(Entity other,CallbackInfo ci){if(VoidState.active((Entity)(Object)this)||VoidState.active(other))ci.cancel();}
    @Inject(method="m_7337_",at=@At("HEAD"),cancellable=true,remap=false)
    private void rtaddon$noEntityCollision(Entity other,CallbackInfoReturnable<Boolean> ci){if(VoidState.active((Entity)(Object)this)||VoidState.active(other))ci.setReturnValue(false);}
    @Inject(method="m_6090_",at=@At("HEAD"),cancellable=true,remap=false)
    private void rtaddon$noTriggers(CallbackInfoReturnable<Boolean> ci){if(VoidState.active((Entity)(Object)this))ci.setReturnValue(true);}
    @Inject(method="m_20101_",at=@At("HEAD"),cancellable=true,remap=false)
    private void rtaddon$noInsideCallbacks(CallbackInfo ci){if(VoidState.active((Entity)(Object)this))ci.cancel();}
    @WrapOperation(method="m_6478_",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/block/Block;m_141947_(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/entity/Entity;)V"),remap=false)
    private void rtaddon$noStep(Block block,Level level,BlockPos pos,BlockState state,Entity entity,Operation<Void> original){
        if(!VoidState.active(entity))original.call(block,level,pos,state,entity);
    }
}
