package cn.zzydd.ricktechnology.addon.advancement;

import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.parallel.ContainerParts;
import cn.zzydd.ricktechnology.addon.parallel.ParallelRuinLoot;
import cn.zzydd.ricktechnology.addon.parallel.WorldMountAdapter;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraftforge.event.entity.player.PlayerContainerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Read the actual opened menu, including both physical halves of a double chest. */
@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID)
public final class GraveAdvancements {
    private GraveAdvancements() {}

    @SubscribeEvent
    public static void opened(PlayerContainerEvent.Open event) {
        if(!(event.getEntity() instanceof ServerPlayer player)||player.isSpectator()
                ||!(event.getContainer() instanceof ChestMenu menu)||!WorldMountAdapter.owns(player.serverLevel()))return;
        Container container=menu.getContainer();
        boolean grave=container instanceof ContainerParts parts
            ?grave(parts.rtaddon$firstContainer(),player)||grave(parts.rtaddon$secondContainer(),player)
            :grave(container,player);
        if(grave)AddonAdvancement.GRAVE.award(player);
    }

    private static boolean grave(Container container,ServerPlayer player) {
        return container instanceof ChestBlockEntity chest&&!chest.isRemoved()&&chest.getLevel()==player.level()
            &&ParallelRuinLoot.graveSupply(chest);
    }
}
