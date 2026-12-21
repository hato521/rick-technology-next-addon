package cn.zzydd.ricktechnology.addon.citadel.resident;

import cn.zzydd.ricktechnology.addon.citadel.trade.RescueTrade;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.MerchantMenu;

/** Server menu installed by CitadelTrading. The client still uses the vanilla merchant screen and packets. */
public final class CitadelMerchantMenu extends MerchantMenu {
    private final CitadelResident resident;
    private RescueTrade.View view;
    private FieldPassage passage;
    private long browseAt = Long.MAX_VALUE;
    private int browseChance;
    private boolean browseHit;

    public CitadelMerchantMenu(int id, Inventory inventory, CitadelResident resident, RescueTrade.View view) {
        super(id, inventory, resident);
        this.resident = resident;
        this.view = view;
    }

    MerchantOffers buyerOffers() { return view.offers(); }

    void refresh(ServerPlayer buyer, RescueTrade.View replacement) {
        view = replacement;
        setSelectionHint(-1); // Re-evaluate any deposited inputs against the replacement rows.
        buyer.sendMerchantOffers(containerId, view.offers(), 1, resident.getVillagerXp(), resident.showProgressBar(), resident.canRestock());
        broadcastChanges();
        offerPassage(buyer);
    }

    private void offerPassage(ServerPlayer buyer) {
        passage = FieldPassage.offer(resident,buyer,containerId);
    }

    public void requestPassage(ServerPlayer player, long nonce) {
        if (passage == null || !passage.matches(nonce) || !resident.ownsTrade(player, this)) return;
        // Vanilla would return a deposited payment to the ground if the inventory was full.
        if (!getCarried().isEmpty() || !getSlot(0).getItem().isEmpty() || !getSlot(1).getItem().isEmpty()) {
            FieldPassage.notice(player, "empty_inputs");
            return;
        }
        var accepted = passage;
        if (!accepted.validOrder() || !accepted.samePrice()) {
            offerPassage(player);
            FieldPassage.notice(player, passage == null ? "unavailable" : "requote");
            return;
        }
        if (!accepted.affordable()) {
            FieldPassage.notice(player, "missing", accepted.price());
            return;
        }
        passage = null;
        player.closeContainer();
        accepted.open();
    }

    @Override public boolean stillValid(net.minecraft.world.entity.player.Player player) {
        return player instanceof ServerPlayer buyer && super.stillValid(player) && resident.canTradeWith(buyer);
    }

    void opened(ServerLevel level) {
        if (resident.getTradingPlayer() instanceof ServerPlayer buyer) offerPassage(buyer);
        resident.voice.say(resident, level, ResidentVoiceCue.TRADE_OPEN);
        scheduleBrowse(level.getGameTime());
    }

    void browse(ServerLevel level) {
        long now = level.getGameTime();
        if (now < browseAt) return;
        if (!browseHit) {
            scheduleBrowse(now);
            return;
        }
        if (now < resident.voice.readyAt()) {
            browseAt = resident.voice.readyAt();
            return;
        }
        browseAt = Long.MAX_VALUE;
        resident.voice.browse(resident, level);
    }

    private void scheduleBrowse(long now) {
        browseChance = Math.min(100, browseChance + ResidentVoiceCue.BROWSE_NO_BUY.chance);
        browseHit = resident.voice.roll(browseChance);
        browseAt = now + ResidentVoice.BROWSE_DELAY;
    }

    void traded(ServerLevel level, ServerPlayer buyer, MerchantOffer offer) {
        if (offer == view.rescueRow()) RescueTrade.sold(resident, buyer);
        // Ordinary trades update this resident's gossip first. Requote the named
        // buyer, including a rescue gun purchase, and invalidate the previous nonce.
        offerPassage(buyer);
        if (!offer.isOutOfStock() && cn.zzydd.ricktechnology.addon.citadel.trade.CitadelTradeOffers.prepareBottle(offer, resident.getRandom())) {
            buyer.sendMerchantOffers(containerId, view.offers(), 1, resident.getVillagerXp(), resident.showProgressBar(), resident.canRestock());
        }
        browseAt = Long.MAX_VALUE;
        resident.voice.say(resident, level, ResidentVoiceCue.TRADE_SUCCESS);
    }

    @Override public void tryMoveItems(int index) {
        // The merchant screen sends a trade selection packet when a row is clicked, including a sold-out row.
        var offers = getOffers();
        if (index < 0 || index >= offers.size()) return;
        super.tryMoveItems(index);
        if (offers.get(index).isOutOfStock() && resident.getTradingPlayer() instanceof ServerPlayer buyer
            && resident.ownsTrade(buyer, this)) {
            browseAt = Long.MAX_VALUE;
            resident.voice.say(resident, buyer.serverLevel(), ResidentVoiceCue.TRADE_FAIL);
        }
    }
}
