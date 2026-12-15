package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.upgrade.UpgradeRegistry;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterColorHandlersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID, bus=Mod.EventBusSubscriber.Bus.MOD, value=Dist.CLIENT)
public final class DiceColors {
    @SubscribeEvent public static void items(RegisterColorHandlersEvent.Item event) {
        event.register((stack, layer) -> layer==1 ? EnergyCoreRenderer.feedColor(Minecraft.getInstance(),stack) : -1,
                UpgradeRegistry.DICE.get());
    }
    private DiceColors() {}
}
