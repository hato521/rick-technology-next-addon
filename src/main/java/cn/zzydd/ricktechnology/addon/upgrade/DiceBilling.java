package cn.zzydd.ricktechnology.addon.upgrade;

import cn.zzydd.mcmod.rick_technology.api.PortalFluidBilling;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.advancement.AddonAdvancement;
import cn.zzydd.ricktechnology.addon.server.AddonGunDisplay;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;

import java.util.function.IntSupplier;
import java.util.concurrent.ThreadLocalRandom;

/** The addon quotes dice odds. The base owns all ordinary stock and fractional credit. */
public final class DiceBilling {
    public enum Prize {
        PAY(0), FREE(0), QUARTER(.25), HALF(.5), DOUBLE_SIX(1), TRIPLE_SIX(3);
        public final double bonus;
        Prize(double bonus) { this.bonus=bonus; }
    }

    public static Prize draw(IntSupplier die) {
        int first=die.getAsInt();
        if (first<=4) return Prize.PAY;
        if (first<=5) return Prize.FREE;
        int second=die.getAsInt();
        if (second<=3) return Prize.QUARTER;
        if (second<=5) return Prize.HALF;
        return die.getAsInt()==6 ? Prize.TRIPLE_SIX : Prize.DOUBLE_SIX;
    }
    public static Prize roll() { return draw(() -> ThreadLocalRandom.current().nextInt(1,7)); }
    public static Prize roll(ItemStack gun,double price) {
        return price>0 && ModuleStore.dice(gun) ? roll() : Prize.PAY;
    }

    /** Check the original price even if this discrete shot later costs no fluid. */
    public static boolean payShot(ServerPlayer player,ItemStack gun,int price) {
        if (!ModuleStore.dice(gun)) return PortalFluidBilling.debitWhole(gun,price)!=null;
        if (PortalFluidBilling.availableWhole(gun)<price) return false;
        Prize prize=price>0 ? roll() : Prize.PAY;
        if (prize==Prize.PAY) return PortalFluidBilling.debitWhole(gun,price)!=null;
        double bonus=PortalFluidBilling.credit(gun,price*prize.bonus);
        feedback(player,gun,prize,bonus);
        return true;
    }

    /** Deployed traps and ordinary doors have a real debit; laser windows contain
     * the sum of actual paid ticks. Restore the price before allowing any bonus to fit. */
    public static void prepaid(ServerPlayer player,ItemStack gun,double price,Prize prize) {
        if (prize==Prize.PAY) return;
        PortalFluidBilling.credit(gun,price);
        double bonus=PortalFluidBilling.credit(gun,price*prize.bonus);
        feedback(player,gun,prize,bonus);
    }
    public static void feedback(ServerPlayer player,ItemStack gun,Prize prize,double actualBonus) {
        if (prize!=Prize.TRIPLE_SIX) return;
        AddonGunDisplay.jackpot(player,gun,actualBonus);
        player.playNotifySound(SoundEvents.STONE_BUTTON_CLICK_ON,SoundSource.PLAYERS,.55f,1.55f);
        AddonAdvancement.DICE_JACKPOT.award(player);
        Diagnostics.info("DICE_JACKPOT","owner",player.getUUID(),"bonus",actualBonus);
    }
    private DiceBilling() {}
}
