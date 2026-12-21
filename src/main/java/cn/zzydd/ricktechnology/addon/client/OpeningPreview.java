package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.menu.PortalGunMenu;
import cn.zzydd.ricktechnology.addon.config.ModuleOptions;
import cn.zzydd.ricktechnology.addon.upgrade.ModuleStore;
import cn.zzydd.ricktechnology.addon.upgrade.PanelExtension;
import cn.zzydd.ricktechnology.addon.upgrade.UpgradePower;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** Read only the current menu. Never resolve a seed, reserve a universe or anticipate a refill or dice roll. */
record OpeningPreview(int energy, long fluid, int perPortal, int capacity, int rate) {
    static OpeningPreview read(PortalGunMenu menu, int serverRate) {
        if (serverRate<1 || serverRate>ModuleOptions.MAX_FUEL_EXTRA_USES+1) return null;
        long liquid=(long)menu.fluid()+menu.value(PanelExtension.OVERLOAD);
        return new OpeningPreview(menu.energy(),liquid,menu.tier().defaultOpenEnergyCost(),
                menu.tier().defaultEnergyCapacity(),ModuleStore.reagent(menu.gun())?serverRate:0);
    }

    private static MutableComponent line(String key,Object... values) {
        return Component.translatable("gui.rick_technology_addon.universe.estimate."+key,values);
    }

    enum Entry { SAME, DIFFERENT, PENDING }

    Component hint(int uses, Entry entry) {
        var price=UpgradePower.quote(uses,perPortal,energy,rate);
        long charge=(long)perPortal*uses;
        long missingFE=Math.max(0,charge-energy);
        long missingFluid=Math.max(0,price.fluid()-fluid);
        String title=switch(entry) {
            case SAME -> "new";
            case DIFFERENT -> "discovery";
            case PENDING -> "pending";
        };
        var body=Component.empty().append(line(title,uses).withStyle(ChatFormatting.AQUA));
        if (price.compensated()) {
            body.append("\n").append(line("replacement",price.fluid()).withStyle(ChatFormatting.GOLD));
        } else {
            body.append("\n").append(line("cost",charge,uses));
        }
        if (price.coveredBy(energy,fluid)) {
            long leftFE=energy-price.energy(), leftFluid=fluid-price.fluid();
            body.append("\n").append(line("left",leftFE,leftFluid));
            // A second ordinary portal may use a different payment mode from the first.
            boolean enough=UpgradePower.quote(1,perPortal,leftFE,rate).coveredBy(leftFE,leftFluid);
            body.append("\n").append(line(enough?"enough":"short")
                    .withStyle(enough?ChatFormatting.GREEN:ChatFormatting.RED));
        } else {
            if (!price.compensated() && missingFE>0)
                body.append("\n").append(line(charge>capacity?"capacity":"energy",missingFE).withStyle(ChatFormatting.RED));
            if (missingFluid>0)
                body.append("\n").append(line("fluid",missingFluid).withStyle(ChatFormatting.RED));
        }
        if (price.compensated() && charge<=capacity && fluid>=uses && price.fluid()>uses)
            body.append("\n").append(line("save",missingFE,price.fluid()-uses).withStyle(ChatFormatting.YELLOW));
        body.append("\n").append(line("fee",uses-1).withStyle(ChatFormatting.GRAY));
        // A typed seed may resolve to a paid UUID. Quote both outcomes without probing the directory.
        if (entry==Entry.DIFFERENT) {
            var revisit=UpgradePower.quote(1,perPortal,energy,rate);
            var alternative=revisit.compensated()?line("revisit_fuel",revisit.fluid()):line("revisit",perPortal);
            body.append("\n").append(alternative.withStyle(revisit.coveredBy(energy,fluid)?ChatFormatting.GREEN:ChatFormatting.GRAY));
        }
        return body;
    }
}
