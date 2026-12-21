package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.client.PassageRow;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.world.item.trading.MerchantOffers;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The native button has a separate offer lookup for each hover column. */
@Mixin(targets="net.minecraft.client.gui.screens.inventory.MerchantScreen$TradeOfferButton",remap=false)
public abstract class PassageTooltipMixin {
    @Shadow(remap=false) @Final private MerchantScreen f_99202_;
    @Shadow(remap=false) @Final private int f_99201_;

    @Inject(method="m_280089_",at=@At("HEAD"),cancellable=true,remap=false)
    private void rtaddon$tip(GuiGraphics graphics,int mx,int my,CallbackInfo ci){
        var view=(PassageRow.View)f_99202_;
        var row=view.rtaddon$passage();
        if(row==null||f_99201_+view.rtaddon$scroll()!=0)return;
        var widget=(net.minecraft.client.gui.components.Button)(Object)this;
        if(widget.isMouseOver(mx,my))row.tooltip(graphics,mx,my);
        ci.cancel();
    }
    @ModifyExpressionValue(method="m_280089_",at=@At(value="INVOKE",
        target="Lnet/minecraft/world/inventory/MerchantMenu;m_40075_()Lnet/minecraft/world/item/trading/MerchantOffers;"),
        require=4,remap=false)
    private MerchantOffers rtaddon$tooltipOffers(MerchantOffers original){
        var row=((PassageRow.View)f_99202_).rtaddon$passage();
        return row==null?original:row.display(original);
    }
}
