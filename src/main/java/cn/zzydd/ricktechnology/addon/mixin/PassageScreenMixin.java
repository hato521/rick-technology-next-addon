package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.client.PassageRow;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.trading.MerchantOffers;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Only an authenticated Rick quote installs the extra display row. MerchantMenu,
 * selection packets, recipe matching and result-slot accounting keep their original indices. */
@Mixin(value=MerchantScreen.class,remap=false)
public abstract class PassageScreenMixin extends net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<MerchantMenu> implements PassageRow.View {
    protected PassageScreenMixin(MerchantMenu menu, Inventory inv, Component name){super(menu,inv,name);}
    @Shadow(remap=false) private int f_99117_; // shopItem
    @Shadow(remap=false) private int f_99119_; // scrollOff
    @Unique private PassageRow rtaddon$row;
    @Override public PassageRow rtaddon$passage(){return rtaddon$row;}
    @Override public int rtaddon$scroll(){return f_99119_;}
    @Override public void rtaddon$quote(PassageRow row){rtaddon$row=row;}

    @Inject(method="m_88315_",at=@At("HEAD"),remap=false)
    private void rtaddon$clamp(GuiGraphics graphics,int mx,int my,float partial,CallbackInfo ci){
        if(rtaddon$row==null)return;
        int size=menu.getOffers().size()+1;
        f_99117_=Math.max(0,Math.min(f_99117_,size-1));
        f_99119_=Math.max(0,Math.min(f_99119_,size-7));
    }

    // render, renderBg, wheel, drag and the scrollbar hitbox all need the same length.
    @ModifyExpressionValue(method={"m_88315_","m_7286_","m_6050_","m_7979_","m_6375_"},
        at=@At(value="INVOKE",target="Lnet/minecraft/world/inventory/MerchantMenu;m_40075_()Lnet/minecraft/world/item/trading/MerchantOffers;"),
        require=6,remap=false)
    private MerchantOffers rtaddon$display(MerchantOffers offers){
        return rtaddon$row==null?offers:rtaddon$row.display(offers);
    }

    @Inject(method="m_99200_",at=@At("HEAD"),cancellable=true,remap=false)
    private void rtaddon$choose(CallbackInfo ci){
        if(rtaddon$row!=null&&rtaddon$row.select(menu,f_99117_))ci.cancel();
    }

    // Only postButtonClick reads these fields to move payments and send the native packet.
    @ModifyExpressionValue(method="m_99200_",at=@At(value="FIELD",
        target="Lnet/minecraft/client/gui/screens/inventory/MerchantScreen;f_99117_:I"),require=3,remap=false)
    private int rtaddon$nativeIndex(int shown){return rtaddon$row==null?shown:shown-1;}

    @Inject(method="m_6375_",at=@At("HEAD"),cancellable=true,remap=false)
    private void rtaddon$confirm(double mx,double my,int button,CallbackInfoReturnable<Boolean> cir){
        if(rtaddon$row!=null&&rtaddon$row.confirm(menu,mx,my,button,leftPos,topPos))cir.setReturnValue(true);
    }

    @Inject(method="m_88315_",at=@At(value="FIELD",
        target="Lnet/minecraft/client/gui/screens/inventory/MerchantScreen;f_99118_:[Lnet/minecraft/client/gui/screens/inventory/MerchantScreen$TradeOfferButton;"),remap=false)
    private void rtaddon$preview(GuiGraphics graphics,int mx,int my,float partial,CallbackInfo ci){
        if(rtaddon$row!=null)rtaddon$row.draw(menu,graphics,leftPos,topPos,f_99119_,mx,my);
    }
    @Inject(method="m_88315_",at=@At("TAIL"),remap=false)
    private void rtaddon$tip(GuiGraphics graphics,int mx,int my,float partial,CallbackInfo ci){
        if(rtaddon$row!=null)rtaddon$row.previewTip(menu,graphics,leftPos,topPos,mx,my);
    }
}
