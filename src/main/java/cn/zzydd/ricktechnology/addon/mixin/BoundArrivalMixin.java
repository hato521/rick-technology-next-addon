package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.mcmod.rick_technology.portal.PortalEntity;
import cn.zzydd.ricktechnology.addon.portal.BoundArrival;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import java.util.List;

/** The base handles accepted player packets and level-tick mob motion in this same loop.
 * Skip just the protected destination before floor-step/contact, so walking out never raises a policy wall. */
@Mixin(targets="cn.zzydd.mcmod.rick_technology.portal.PortalGameEvents",remap=false)
public abstract class BoundArrivalMixin {
    @ModifyExpressionValue(method="tickPortalInteraction",at=@At(value="INVOKE",
        target="Lcn/zzydd/mcmod/rick_technology/portal/PortalPairService;nearbyPortals(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"),remap=false)
    private static List<PortalEntity> rtaddon$boundArrival(List<PortalEntity> nearby, Entity traveller) {
        return BoundArrival.passableFor(nearby,traveller);
    }
}
