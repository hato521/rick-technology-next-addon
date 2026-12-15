package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.client.WeaponPresentation;
import cn.zzydd.ricktechnology.addon.client.GunSpin;
import cn.zzydd.ricktechnology.addon.client.GunInspection;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 【主附属】原有杀伤射击握姿。转枪仅使用原生举枪高度，由现行手部系统绘制。
 * m_109371_ is the verified Forge 1.20.1 renderArmWithItem descriptor, not the third-person item layer.
 */
@Mixin(value=ItemInHandRenderer.class,remap=false)
public abstract class WeaponHandMixin implements GunSpin.EquipHeight {
    @Shadow(remap=false) private float f_109302_;
    @Shadow(remap=false) private float f_109303_;

    @Override public float rtaddon$mainHeight(float partial){
        return net.minecraft.util.Mth.lerp(partial,f_109303_,f_109302_);
    }
    @Inject(method="m_109371_",at=@At("HEAD"),cancellable=true,remap=false)
    private void rtaddon$weaponPose(AbstractClientPlayer player,float partial,float pitch,InteractionHand hand,float swing,
            ItemStack stack,float equip,PoseStack pose,MultiBufferSource buffers,int light,CallbackInfo ci){
        if(GunInspection.render(player,hand,stack,equip,swing,partial,pose,buffers,light)
            ||WeaponPresentation.render(player,hand,stack,equip,swing,partial,pose,buffers,light))ci.cancel();
    }
}
