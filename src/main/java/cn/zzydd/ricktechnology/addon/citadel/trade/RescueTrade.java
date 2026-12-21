package cn.zzydd.ricktechnology.addon.citadel.trade;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.citadel.resident.CitadelResident;
import cn.zzydd.ricktechnology.addon.compat.CarriedEquipment;
import cn.zzydd.ricktechnology.addon.inventory.LocalInventories;
import cn.zzydd.ricktechnology.addon.parallel.ExpeditionService;
import cn.zzydd.ricktechnology.addon.server.EntityResolver;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;

/** Field residents call qualify on assignment. CitadelTrading opens a private row list with
 * shared MerchantOffer instances, and CitadelMerchantMenu commits only a real result-slot sale. */
public final class RescueTrade {
    public record View(MerchantOffers offers, MerchantOffer rescueRow) {}

    private RescueTrade() {}

    public static CitadelTradePolicy.PricedOffer birthPrice(double multiplier, int percent) {
        return CitadelTradePolicy.price(CitadelTradeCatalog.RESCUE_GUN, multiplier, percent, CitadelTradeOffers::stackLimit);
    }

    public static void qualify(CitadelResident resident, ServerPlayer buyer) {
        var record = ExpeditionService.record(buyer);
        if (!resident.isFieldResident() || !record.rescueAvailable()) return;
        boolean hasGun = hasCarriedGun(buyer);
        if (hasGun) record.assignRescue(resident.getUUID(), null);
        else if (!record.reassignRescue(resident.getUUID())) record.assignRescue(resident.getUUID(),
                CitadelTradeOffers.create(resident.rescuePrice(), CitadelTradeOffers.adapt(resident.getRandom())).createTag());
        resident.refreshBuyerOffers(buyer);
        Diagnostics.debug("FIELD_RESCUE_CHECKED", "resident", resident.getUUID(), "buyer", buyer.getUUID(), "eligible", !hasGun);
    }

    public static boolean hasCarriedGun(ServerPlayer buyer) {
        var inventory = buyer.getInventory();
        if (EntityResolver.hasSupportedGun(inventory)) return true;
        CarriedScan scan = new CarriedScan();
        for (var root : inventory.items) if (scan.contains(root, 0)) return true;
        for (var root : inventory.armor) if (scan.contains(root, 0)) return true;
        if (scan.contains(buyer.containerMenu.getCarried(), 0)) return true;
        for (int i = 1; i <= 4; i++) if (scan.contains(buyer.inventoryMenu.getSlot(i).getItem(), 0)) return true;
        if (scan.contains(buyer.getOffhandItem(), 0)) return true;
        try {
            for (var slot : CarriedEquipment.slots(buyer)) if (scan.contains(slot.get(), 0)) return true;
        } catch (RuntimeException failure) {
            CarriedEquipment.report(failure);
        }
        return false;
    }

    private static final class CarriedScan {
        private int remaining = LocalInventories.MAX_ITEMS;

        boolean contains(ItemStack stack, int depth) {
            if (stack.isEmpty() || depth > LocalInventories.MAX_DEPTH || remaining <= 0 || LocalInventories.remote(stack)) return false;
            remaining--;
            if (EntityResolver.supportedGun(stack)) return true;
            LocalInventories.Edit contents;
            try {
                contents = LocalInventories.item(stack);
            } catch (IllegalArgumentException unreadable) {
                // This item exposes no readable local inventory. Other carried roots still count.
                return false;
            }
            if (contents != null) {
                for (var slots : contents.views()) {
                    for (var child : slots.items()) if (contains(child, depth + 1)) return true;
                    if (remaining <= 0) break;
                }
            }
            return false;
        }
    }

    public static View view(CitadelResident resident, ServerPlayer buyer, MerchantOffers common) {
        if (!resident.isFieldResident()) return new View(common, null);
        var saved = ExpeditionService.record(buyer).rescueOffer(resident.getUUID());
        if (saved == null) return new View(common, null);
        MerchantOffer personal = new MerchantOffer(saved);
        MerchantOffers rows = new MerchantOffers();
        MerchantOffer merged = null;
        for (var offer : common) {
            if (offer.getResult().is(personal.getResult().getItem())) {
                // Preserve the old personal currencies if today's R07 is priced differently.
                boolean samePrice = ItemStack.matches(offer.getBaseCostA(), personal.getBaseCostA())
                        && ItemStack.matches(offer.getCostB(), personal.getCostB());
                merged = offer.isOutOfStock() || !samePrice ? personal : offer;
                rows.add(merged);
            } else rows.add(offer);
        }
        if (merged != null) return new View(rows, merged);
        rows.add(personal);
        return new View(rows, personal);
    }

    public static void sold(CitadelResident resident, ServerPlayer buyer) {
        if (ExpeditionService.record(buyer).purchaseRescue(resident.getUUID()))
            Diagnostics.debug("FIELD_RESCUE_PURCHASED", "resident", resident.getUUID(), "buyer", buyer.getUUID());
    }
}
