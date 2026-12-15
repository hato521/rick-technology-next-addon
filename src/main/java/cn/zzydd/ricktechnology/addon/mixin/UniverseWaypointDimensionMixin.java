/** 【本体】仅替换本体标点编辑页的平行维度文字，保存的维度键保持原值。 */
package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.client.UniverseDimensionDisplay;
import cn.zzydd.ricktechnology.addon.client.UniverseNames;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.List;

@Mixin(targets="cn.zzydd.mcmod.rick_technology.client.screen.PortalWaypointEditScreen",remap=false)
public abstract class UniverseWaypointDimensionMixin implements UniverseDimensionDisplay {
    @Shadow private List<ResourceLocation> dimensions;
    @Shadow private int dimensionIndex;
    @Shadow private Button dimensionButton;
    @Shadow private Component dimensionText(){throw new AssertionError();}
    @Inject(method="dimensionText",at=@At("HEAD"),cancellable=true,remap=false)
    private void rtaddon$address(CallbackInfoReturnable<Component> cir) {
        if(dimensions.isEmpty())return;
        String name=UniverseNames.label(dimensions.get(dimensionIndex));
        if(name!=null)cir.setReturnValue(Component.literal(name));
    }
    @Override public void rtaddon$refreshDimensionName() {
        if(dimensionButton!=null)dimensionButton.setMessage(dimensionText());
    }
}
