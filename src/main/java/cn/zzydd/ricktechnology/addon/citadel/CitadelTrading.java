package cn.zzydd.ricktechnology.addon.citadel;

import cn.zzydd.ricktechnology.addon.citadel.resident.CitadelResident;
import cn.zzydd.ricktechnology.addon.citadel.resident.CitadelMerchantMenu;
import cn.zzydd.ricktechnology.addon.citadel.trade.CitadelTradeOffers;
import cn.zzydd.ricktechnology.addon.citadel.trade.RescueTrade;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.inventory.MerchantMenu;

final class CitadelTrading {
    private CitadelTrading() {}

    static InteractionResult open(CitadelResident rick, ServerPlayer player) {
        if (!rick.canTradeWith(player)) return InteractionResult.PASS;
        if (rick.getTradingPlayer() == player && player.containerMenu instanceof MerchantMenu) return InteractionResult.CONSUME;
        var common = rick.getOffers();
        // Seed existing and newly generated stock once. Reopening or changing buyers keeps the preview.
        var data = cn.zzydd.ricktechnology.addon.compat.EntityIdentity.data(rick);
        if (!data.getBoolean("rick_technology_addon:bottles_prepared") && !common.isEmpty()) {
            for (var offer : common) CitadelTradeOffers.prepareBottle(offer, rick.getRandom());
            data.putBoolean("rick_technology_addon:bottles_prepared", true);
        }
        var view = RescueTrade.view(rick, player, common);
        var offers = view.offers();
        if (offers.isEmpty()) return InteractionResult.PASS;
        CitadelTradeOffers.applyReputation(offers, rick.reputation(player.getUUID()));
        var previous = player.containerMenu;
        rick.setTradingPlayer(player);
        // Same opening and offer sync as Merchant.openTradingScreen, with a resident-only click hook.
        var opened = player.openMenu(new SimpleMenuProvider(
            (id, inventory, buyer) -> new CitadelMerchantMenu(id, inventory, rick, view), rick.getDisplayName()));
        if (opened.isPresent() && player.containerMenu != previous && player.containerMenu instanceof CitadelMerchantMenu) {
            player.sendMerchantOffers(opened.getAsInt(), offers, 1, rick.getVillagerXp(), rick.showProgressBar(), rick.canRestock());
            return InteractionResult.CONSUME;
        }
        rick.setTradingPlayer(null);
        return InteractionResult.PASS;
    }
}
