/** 【本体】仅替换本体历史详情的平行维度显示，不替换 RickTechnologyClientApi 的维度身份映射。 */
package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.client.UniverseNames;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(targets="cn.zzydd.mcmod.rick_technology.client.screen.PortalHistoryDetailScreen",remap=false)
public abstract class UniverseHistoryDimensionMixin {
    @Redirect(method="drawEndpoint",at=@At(value="INVOKE",target="Lnet/minecraft/resources/ResourceLocation;toString()Ljava/lang/String;"),remap=false)
    private String rtaddon$address(ResourceLocation dimension) {
        String name=UniverseNames.label(dimension);
        return name==null?dimension.toString():name;
    }
}
