package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.client.ShaderPackState;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.network.UniversePackets;
import cn.zzydd.ricktechnology.addon.parallel.UniverseDimension;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Linked: UniverseSkyMixin changes only the sky draw; Forge events change only air fog.
 * No client trait generation, world lookup, resource reload or logging occurs on a render callback. */
@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID, value=Dist.CLIENT)
public final class UniverseVisuals {
    private UniverseVisuals() {}
    private static UniversePackets.Enter eligible(Camera camera) {
        var entry = UniverseHud.current();
        if (entry == null || entry.rgb() == 0) return null;
        boolean effect = camera.getEntity() instanceof LivingEntity living
            && (living.hasEffect(MobEffects.BLINDNESS) || living.hasEffect(MobEffects.DARKNESS));
        return UniverseVisualMath.applies(UniverseDimension.of(entry.dimension()) == UniverseDimension.OVERWORLD,
            camera.getFluidInCamera() == FogType.NONE, effect) ? entry : null;
    }
    public static Vec3 sky(ClientLevel level, Vec3 original) {
        var mc = Minecraft.getInstance();
        if (level != mc.level) return original;
        var entry = eligible(mc.gameRenderer.getMainCamera());
        if (entry == null) return original;
        double strength = UpgradeGear.strength();
        if (strength == 0) return original;
        // The base queries the live Iris/Oculus pipeline. A pack can be toggled during a visit.
        return ShaderPackState.active()
            ? UniverseVisualMath.tint(original, entry.rgb(), entry.visualTrait(), strength)
            : UniverseVisualMath.skyTint(original, entry.rgb(), entry.visualTrait(), strength);
    }
    @SubscribeEvent(priority=EventPriority.LOW)
    public static void color(ViewportEvent.ComputeFogColor event) {
        var entry = eligible(event.getCamera());
        if (entry == null) return;
        Vec3 color = UniverseVisualMath.tint(new Vec3(event.getRed(), event.getGreen(), event.getBlue()),
            entry.rgb(), entry.visualTrait(), UpgradeGear.strength());
        event.setRed((float)color.x); event.setGreen((float)color.y); event.setBlue((float)color.z);
    }
    @SubscribeEvent(priority=EventPriority.LOW)
    public static void distance(ViewportEvent.RenderFog event) {
        var entry = eligible(event.getCamera());
        if (entry == null || !entry.visualTrait() || event.getType() != FogType.NONE) return;
        double strength = UpgradeGear.strength();
        if (UniverseVisualMath.strength(strength) == 0) return;
        float far = UniverseVisualMath.farPlane(event.getFarPlaneDistance(), true, strength);
        // Near distance and fog shape remain vanilla. Never invert a short pre-existing fog interval.
        event.setFarPlaneDistance(Math.max(event.getNearPlaneDistance(), far));
        event.setCanceled(true);
    }
}
