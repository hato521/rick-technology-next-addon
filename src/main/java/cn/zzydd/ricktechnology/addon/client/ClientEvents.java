/** 【本体】在枪面板注册名单及升级入口，分别打开 TargetScreen 与 UpgradeMenu。
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 外部入口：Forge 事件订阅；维护事件优先级和注册位置时一并核对以下服务调用。
 * 本类直接引用：
 * {@code network/AddonNetwork.java}、{@code client/ClientTargetState.java}、{@code Diagnostics.java}
 * {@code portal/EmergencyFall.java}
 * {@code client/GunPanel.java}、{@code RickTechnologyAddon.java}
 * {@code client/UpgradeControls.java}、{@code upgrade/UpgradeRegistry.java}
 * {@code client/UpgradeScreen.java}、{@code phase/VoidState.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.client.screen.PortalGunScreen;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.*;

@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID,bus=Mod.EventBusSubscriber.Bus.FORGE,value=Dist.CLIENT)
public final class ClientEvents {
    private static final KeyMapping EMERGENCY=new KeyMapping("key.rick_technology_addon.emergency",InputConstants.Type.KEYSYM,-1,"key.categories.rick_technology");
    private static final KeyMapping VOID=new KeyMapping("key.rick_technology_addon.void",InputConstants.Type.KEYSYM,-1,"key.categories.rick_technology");
    private static final KeyMapping INSPECT=new KeyMapping("key.rick_technology_addon.inspect",InputConstants.Type.KEYSYM,-1,"key.categories.rick_technology");
    @Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID,bus=Mod.EventBusSubscriber.Bus.MOD,value=Dist.CLIENT)
    public static final class ModEvents {
        @SubscribeEvent public static void setup(net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent event) {
            event.enqueueWork(()->{
                GunPanel.install();
                cn.zzydd.ricktechnology.addon.client.wheel.WheelEditor.install();
                cn.zzydd.mcmod.rick_technology.client.api.RickTechnologyClientApi.registerGunAppearance(new GunStatus());
                net.minecraft.client.gui.screens.MenuScreens.register(
                cn.zzydd.ricktechnology.addon.upgrade.UpgradeRegistry.UPGRADE_MENU.get(),UpgradeScreen::new);
            });
        }
        @SubscribeEvent public static void keys(RegisterKeyMappingsEvent event) {
            event.register(EMERGENCY);event.register(VOID);AddonNetwork.setClientReceiver(ClientTargetState::receive);
            event.register(INSPECT);
            event.register(cn.zzydd.ricktechnology.addon.client.wheel.WheelInput.KEY);
        }
    }
    private static net.minecraft.client.player.LocalPlayer lastInputPlayer;
    private static Boolean lastVoidBound;
    private static boolean phasePressed;
    @SubscribeEvent public static void holidaysEnd(net.minecraftforge.client.event.ClientPlayerNetworkEvent.LoggingOut event){
        OwnerSounds.clear();
        cn.zzydd.ricktechnology.addon.holiday.Holidays.disconnected();
    }
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase!=TickEvent.Phase.END) return;
        OwnerSounds.tick();
        GunInspection.tick();
        while(INSPECT.consumeClick()){} // Start strictly on the physical press below, never on repeat.
        ClientTargetState.tick();UniverseToast.tick();Minecraft mc=Minecraft.getInstance();
        if(mc.player==null){lastInputPlayer=null;lastVoidBound=null;phasePressed=false;return;}
        if(lastInputPlayer!=mc.player){lastInputPlayer=mc.player;UpgradeGear.synchronize();lastVoidBound=null;phasePressed=false;}
        boolean bound=!VOID.isUnbound();
        if(lastVoidBound==null||bound!=lastVoidBound){AddonNetwork.send(new AddonNetwork.VoidBinding(bound));lastVoidBound=bound;}
        if(phasePressed&&mc.screen!=null){phasePressed=false;AddonNetwork.send(new AddonNetwork.VoidToggle(false));}
        while(EMERGENCY.consumeClick()){}
        while(VOID.consumeClick()){}
    }
    // Handle before either hand uses its item: a pearl in the main hand must stay in the inventory.
    @SubscribeEvent(priority=net.minecraftforge.eventbus.api.EventPriority.HIGH)
    public static void inspectManifest(net.minecraftforge.client.event.InputEvent.InteractionKeyMappingTriggered event) {
        if(!event.isUseItem())return;
        Minecraft mc=Minecraft.getInstance();
        if(mc.screen!=null||mc.player==null||!mc.player.isShiftKeyDown()||mc.player.isSpectator()
                ||mc.hitResult==null||mc.hitResult.getType()!=net.minecraft.world.phys.HitResult.Type.MISS
                ||mc.options.keyUse.same(EMERGENCY)
                ||!mc.player.isHolding(cn.zzydd.ricktechnology.addon.upgrade.CustomsSeal.ITEM.get()))return;
        event.setSwingHand(false);
        event.setCanceled(true);
        ManifestScreen.openSeal();
    }

    @SubscribeEvent public static void key(net.minecraftforge.client.event.InputEvent.Key e){
        if(e.getAction()==1&&INSPECT.matches(e.getKey(),e.getScanCode())&&!EMERGENCY.matches(e.getKey(),e.getScanCode())&&!VOID.matches(e.getKey(),e.getScanCode()))GunInspection.start();
        if(e.getAction()==0||e.getAction()==1)phaseOrEmergency(EMERGENCY.matches(e.getKey(),e.getScanCode()),VOID.matches(e.getKey(),e.getScanCode()),e.getAction()==1);
    }
    @SubscribeEvent public static void mouse(net.minecraftforge.client.event.InputEvent.MouseButton.Post e){
        if(e.getAction()==1&&INSPECT.matchesMouse(e.getButton())&&!EMERGENCY.matchesMouse(e.getButton())&&!VOID.matchesMouse(e.getButton()))GunInspection.start();
        if(e.getAction()==0||e.getAction()==1)phaseOrEmergency(EMERGENCY.matchesMouse(e.getButton()),VOID.matchesMouse(e.getButton()),e.getAction()==1);
    }
    public static boolean emergencyKey(int key,int scan){return EMERGENCY.matches(key,scan);}
    public static boolean emergencyMouse(int button){return EMERGENCY.matchesMouse(button);}
    public static void wheelEmergency(){phaseOrEmergency(true,false,true);}

    private static void phaseOrEmergency(boolean emergency,boolean phase,boolean pressed){
        Minecraft mc=Minecraft.getInstance();if(mc.player==null)return;
        if(emergency){
            if(pressed&&mc.screen==null){
                cn.zzydd.ricktechnology.addon.client.wheel.WheelInput.emergencyPressed();
                GunSpin.interrupt();
                AddonNetwork.send(new AddonNetwork.EmergencyFire(cn.zzydd.ricktechnology.addon.portal.EmergencyFall.Input.capture(mc.player)));
            }
            return; // Shared key belongs entirely to emergency, including release.
        }
        if(!phase||pressed&&mc.screen!=null)return;
        // The server selects from all native inventory slots and may combine live fractional accounts.
        phasePressed=pressed;AddonNetwork.send(new AddonNetwork.VoidToggle(pressed));
    }
}
