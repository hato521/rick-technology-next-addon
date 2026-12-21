package cn.zzydd.ricktechnology.addon.server;

import cn.zzydd.mcmod.rick_technology.api.GunDisplay;
import cn.zzydd.mcmod.rick_technology.api.GunDisplay.Page;
import cn.zzydd.mcmod.rick_technology.api.GunScreenOptions;
import cn.zzydd.mcmod.rick_technology.registry.ModItems;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.emergency.EmergencyHeat;
import cn.zzydd.ricktechnology.addon.parallel.UniverseCatalog;
import cn.zzydd.ricktechnology.addon.phase.PhaseResearch;
import cn.zzydd.ricktechnology.addon.upgrade.*;
import cn.zzydd.ricktechnology.addon.weapon.WeaponMode;
import cn.zzydd.ricktechnology.addon.weapon.WeaponService;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Publishes only the readings visible on this physical gun. The addon owns target validity,
 * heat accounting and weapon modes; the base knows only page keys and displayable values. */
@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID)
public final class AddonGunDisplay {
    public static final ResourceLocation HEAT=key("heat"), PING=key("ping"), ENTITY=key("entity"),
            MODE=key("mode"), ADDRESS=key("universe_address"), PORTAL=key("portal"), OVER_LIQ=key("over_liq");
    public static final ResourceLocation REENTRY=key("phase_reentry"), RESCUE=key("phase_rescue");
    private record Jackpot(ItemStack gun,String value,long until) {}
    private static final Map<ServerPlayer,Jackpot> JACKPOTS=new WeakHashMap<>();
    public static void jackpot(ServerPlayer player,ItemStack gun,double bonus) {
        if (!gun.is(ModItems.RICK_PORTAL_GUN.get()) ||
                (player.getMainHandItem()!=gun && player.getOffhandItem()!=gun)) return;
        String value=bonus<=0 ? "已满" : bonus<0.01 ? "+<0.01" : "+"+
                java.math.BigDecimal.valueOf(bonus).setScale(2,java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
        JACKPOTS.put(player,new Jackpot(gun,value,player.level().getGameTime()+30));
        GunDisplay.refresh(player,gun);
    }
    private record Trigger(ItemStack gun, int mode, int slot, long until) {}
    private static final Map<ServerPlayer, Trigger> TRIGGERS=new WeakHashMap<>();
    private static final Map<ServerPlayer, Trigger> OFFHAND_TRIGGERS=new WeakHashMap<>();
    /** The observer uses server input edges and the holder renders the same icon immediately in GunStatus. */
    public static void trigger(ServerPlayer player, boolean pressed) {
        trigger(player,pressed,player.getMainHandItem(),TRIGGERS);
        // Mixed yellow/green pairs can have the only visible display on the off hand.
        if(!pressed||WeaponService.paired(player))trigger(player,pressed,player.getOffhandItem(),OFFHAND_TRIGGERS);
    }
    private static void trigger(ServerPlayer player,boolean pressed,ItemStack gun,Map<ServerPlayer,Trigger> triggers) {
        var previous=triggers.get(player);
        if (pressed) {
            if (!gun.is(ModItems.RICK_PORTAL_GUN.get())) return;
            triggers.put(player,new Trigger(gun,ModuleStore.weaponMode(gun),player.getInventory().selected,Long.MAX_VALUE));
        } else {
            if (previous==null || previous.until()!=Long.MAX_VALUE) return;
            if (previous.gun()!=gun) { triggers.remove(player); return; }
            triggers.put(player,new Trigger(gun,previous.mode(),previous.slot(),player.level().getGameTime()+10));
        }
        GunDisplay.refresh(player,gun);
        Diagnostics.debug("WEAPON_MODE_DISPLAY","owner",player.getUUID(),"pressed",pressed,"mode",ModuleStore.weaponMode(gun));
    }
    public static void registerSettings() {
        GunScreenOptions.register(HEAT,"HEAT · 红温",2);
        GunScreenOptions.register(PING,"PING · 标点");
        GunScreenOptions.register(ENTITY,"ENTITY · 实体锁定");
        GunScreenOptions.register(MODE,"武器模式",3);
        GunScreenOptions.register(ADDRESS,"宇宙编号",3);
        GunScreenOptions.register(OVER_LIQ,"OVER LIQ · 超载液");
        GunScreenOptions.register(RESCUE,"濒死相位冷却",2);
    }
    private static ResourceLocation key(String path) { return new ResourceLocation(RickTechnologyAddon.ID,path); }
    @SubscribeEvent public static void collect(GunDisplay event) {
        var p=event.player;
        var gun=event.gun;
        var runtime=ServerRuntime.get(p.server);
        var jackpot=JACKPOTS.get(p);
        if (jackpot!=null) {
            if (p.level().getGameTime()>=jackpot.until()) JACKPOTS.remove(p);
            else if (jackpot.gun()==gun) {
                event.result=Page.value("6·6·6",jackpot.value());
                event.resultUntil=jackpot.until();
            }
        }
        var thermal=EmergencyHeat.panelReading(p,gun);
        event.overheated=thermal.lockSeconds()>0;
        event.panelOpen=p.containerMenu instanceof UpgradeMenu;
        boolean weapon=ModuleStore.lethalActive(gun);
        var mode=WeaponMode.fromId(ModuleStore.weaponMode(gun));
        if (!weapon || mode==WeaponMode.PORTAL) {
            if (event.hand==InteractionHand.MAIN_HAND && runtime.pings.active(p)) event.pages.put(PING,Page.text("PING").asStatus());
            if (runtime.selections.armed(p,event.hand,gun)) event.pages.put(ENTITY,Page.text("ENTITY").asStatus());
        }
        if (weapon) event.pages.put(MODE,Page.icon(mode.screenTexture()));
        if (event.hand!=null) {
            var triggers=event.hand==InteractionHand.MAIN_HAND?TRIGGERS:OFFHAND_TRIGGERS;
            var trigger=triggers.get(p);
            if (trigger!=null) {
                if (weapon && trigger.gun()==gun && trigger.mode()==mode.id() && trigger.slot()==p.getInventory().selected
                        && (event.hand==InteractionHand.MAIN_HAND||WeaponService.paired(p))
                        && p.containerMenu==p.inventoryMenu && p.isAlive() && !p.isSpectator() && p.level().getGameTime()<trigger.until()) {
                    event.input=event.pages.get(MODE);
                    event.inputUntil=trigger.until();
                } else triggers.remove(p);
            }
        }
        if (thermal.percent()>0) event.pages.put(HEAT,Page.value("HEAT",thermal.percent()+"%").asStatus());
        int over=ModuleOverload.active(gun);
        if (over>0) event.pages.put(OVER_LIQ,Page.value("OVER LIQ",Integer.toString(over)));
        if (!weapon) event.background.put(PORTAL,Page.text("PORTAL"));
        PhaseResearch.collectTimers(event);
        var dimension=p.level().dimension().location();
        if (dimension.getNamespace().equals(RickTechnologyAddon.ID))
            UniverseCatalog.get(p.server).forDimension(dimension).filter(UniverseCatalog.Entry::exists)
                    .ifPresent(entry->event.pages.put(ADDRESS,Page.text(entry.address())));
    }
    private AddonGunDisplay() {}
}
