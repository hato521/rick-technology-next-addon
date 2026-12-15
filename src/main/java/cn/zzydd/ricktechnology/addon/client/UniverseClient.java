package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.client.screen.PortalGunScreen;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.network.UniverseNetwork;
import cn.zzydd.ricktechnology.addon.network.UniversePackets;
import cn.zzydd.ricktechnology.addon.parallel.UniverseEnvironment;
import cn.zzydd.ricktechnology.addon.parallel.UniverseTraits;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

/** Restoring a view preserves its unsubmitted draft. Explicit universe selection uses the native useTarget path. */
public final class UniverseClient {
    private static PortalGunData.Target draft;
    private static InteractionHand hand;
    private static Integer distance;
    private static boolean returnToUniverse;
    static void showUniverseOnReturn(){returnToUniverse=true;}
    private UniverseClient() {}
    public static void remember(PortalGunScreen screen) {
        draft=screen.draftTarget(); distance=screen.draftDistance(); hand=screen.hand();
    }
    @Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID,value=Dist.CLIENT,bus=Mod.EventBusSubscriber.Bus.MOD)
    public static final class Setup {
        @SubscribeEvent public static void setup(FMLClientSetupEvent event) {
            event.enqueueWork(()->UniverseNetwork.client(packet->{
                var mc=Minecraft.getInstance();
                if(packet instanceof UniverseNetwork.Snapshot snapshot) {
                    UniverseNames.accept(snapshot.data());
                    if(mc.screen instanceof PortalGunScreen gunPanel)gunPanel.refreshDimensionName();
                    if(mc.screen instanceof UniverseDimensionDisplay display)display.rtaddon$refreshDimensionName();
                    if(snapshot.menu()==-1) {
                        if(snapshot.data().getBoolean("refresh")&&mc.screen instanceof UniverseScreen screen)screen.refresh();
                        else if(snapshot.data().getBoolean("refresh")&&mc.screen instanceof UniverseDelegationScreen screen)screen.refresh();
                    } else if(mc.screen instanceof UniverseScreen screen)screen.update(snapshot);
                    else if(mc.screen instanceof UniverseDelegationScreen screen)screen.update(snapshot);
                }
                else if(packet instanceof UniverseNetwork.Notice notice)UniverseToast.show(notice.text(),notice.success());
                else if(packet instanceof UniverseNetwork.Decay decay)UniverseToast.showDecay(decay.items());
                else if(packet instanceof UniversePackets.Enter enter) {
                    UniverseHud.enter(enter);
                    if(enter.active())UniverseEnvironment.acceptClient(enter.dimension(),UniverseTraits.load(enter.traits()));
                    else UniverseEnvironment.clearClient();
                }
                else if(packet instanceof UniversePackets.Border border)UniverseHud.border(border);
                else if(packet instanceof UniversePackets.PortalWait wait)UniversePortalLoading.accept(wait);
            }));
        }
    }
    @Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID,value=Dist.CLIENT)
    public static final class Screens {
        @SubscribeEvent public static void initialize(ScreenEvent.Init.Pre event) {
            if(!(event.getScreen() instanceof PortalGunScreen screen)||screen.hand()!=hand)return;
            if(draft!=null)screen.draftTarget(draft);
            if(distance!=null)screen.draftDistance(distance);
            draft=null;distance=null;
        }
        @SubscribeEvent public static void opened(ScreenEvent.Init.Post event) {
            if (!returnToUniverse || !(event.getScreen() instanceof PortalGunScreen screen)) return;
            returnToUniverse=false;
            var mc=Minecraft.getInstance();
            mc.tell(()->{
                if(mc.screen==screen && !WeaponPanelLocks.locked(screen)
                        && cn.zzydd.ricktechnology.addon.upgrade.ModuleStore.interdimensionalAnchor(screen.getMenu().gun()) && screen.captureDraft())
                    mc.setScreen(new UniverseScreen(screen));
            });
        }
        @SubscribeEvent public static void logout(net.minecraftforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) {
            draft=null;distance=null;hand=null;returnToUniverse=false;
            UniverseToast.clear();
            UniverseNames.clear();
            UniverseHud.clear();
            UniverseEnvironment.clearClient();
            UniversePortalLoading.clear();
        }
    }
}
