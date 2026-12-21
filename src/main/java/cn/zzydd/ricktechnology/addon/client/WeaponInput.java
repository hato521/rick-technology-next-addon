package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.holiday.Holiday;
import cn.zzydd.ricktechnology.addon.holiday.Holidays;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import cn.zzydd.ricktechnology.addon.server.RefundService;
import cn.zzydd.ricktechnology.addon.upgrade.ModuleStore;
import cn.zzydd.ricktechnology.addon.weapon.PortalWeaponService;
import cn.zzydd.ricktechnology.addon.weapon.SpringRecoil;
import cn.zzydd.ricktechnology.addon.weapon.WeaponMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.UUID;

/** Only edge requests leave the client. WeaponService owns cadence, ammunition, aiming and damage.
 * WeaponClientAttackMixin suppresses native portal sends even if another input subscriber reorders events.
 */
@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID,value=Dist.CLIENT)
public final class WeaponInput {
    private static LocalPlayer player;
    private static InteractionHand activeHand;
    private static UUID activeGun;
    private static int mode, slot;
    private static long iconUntil;
    private static net.minecraft.client.multiplayer.ClientLevel iconWorld;
    private static ItemStack untaggedGun;
    private static ItemStack partner;
    private static UUID partnerId;
    private static boolean awaitRelease;
    private WeaponInput(){}
    /** Holidays changes the visible mode immediately. Never turn a held decoy input
     * into a fresh ordinary shot or a native trap placement at midnight. */
    public static void holidayChanged(){
        var mc=Minecraft.getInstance();
        awaitRelease=mc.player!=null&&mc.options.keyAttack.isDown()&&ModuleStore.lethalActive(mc.player.getMainHandItem());
        stop();
        iconWorld=null;iconUntil=0;partner=null;partnerId=null;
    }
    /** The only source is the server's accepted, airborne shot. Apply to current motion,
     * so stopping fire does not cancel an upward arc and a fast fall still takes several shots. */
    public static void spring(SpringRecoil.Payload packet){
        var p=Minecraft.getInstance().player;
        if(p==null||p.getId()!=packet.entity()||!p.level().dimension().location().equals(packet.dimension())
                ||!Holidays.active(Holiday.SPRING)||!SpringRecoil.airborne(p))return;
        var before=p.getDeltaMovement();
        var after=SpringRecoil.apply(before,packet.impulse(),packet.blast());
        p.setDeltaMovement(after);
        p.fallDistance=SpringRecoil.fallAfterBrake(p.fallDistance,before.y,after.y);
    }
    public static InteractionHand weaponHand(){
        var mc=Minecraft.getInstance();if(mc.player==null)return null;
        if(awaitRelease&&ModuleStore.lethalActive(mc.player.getMainHandItem()))return InteractionHand.MAIN_HAND;
        if(ModuleStore.supported(mc.player.getMainHandItem()))
            return projectileMode(mc.player.getMainHandItem())?InteractionHand.MAIN_HAND:null;
        return projectileMode(mc.player.getOffhandItem())?InteractionHand.OFF_HAND:null;
    }
    private static boolean projectileMode(ItemStack gun){return ModuleStore.lethalActive(gun)&&!PortalWeaponService.mode(gun);}
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void attack(InputEvent.InteractionKeyMappingTriggered event){
        if(!event.isAttack())return;
        // Portal mode observes the edge but still lets the base send the native placement request.
        if(weaponHand()!=null){event.setCanceled(true);event.setSwingHand(false);}
        if(Minecraft.getInstance().screen==null)start();
    }
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event){
        if(event.phase!=TickEvent.Phase.END)return;
        var mc=Minecraft.getInstance();
        if(mc.player==null||!mc.options.keyAttack.isDown())awaitRelease=false;
        if(mc.player!=player){stop();player=mc.player;}
        if(activeHand==null && iconWorld!=null && (mc.player==null || !showsMode(mc.player.getMainHandItem(),InteractionHand.MAIN_HAND))){
            iconWorld=null;activeGun=null;untaggedGun=null;iconUntil=0;partner=null;partnerId=null;
        }
        InteractionHand hand=inputHand();
        if(cn.zzydd.ricktechnology.addon.client.wheel.WheelInput.active()||mc.player==null||mc.screen!=null||!mc.player.isAlive()||mc.player.isSpectator()||hand==null||!mc.options.keyAttack.isDown()){
            stop();return;
        }
        ItemStack gun=mc.player.getItemInHand(hand);
        if(activeHand!=null){
            boolean changed=slot!=mc.player.getInventory().selected || !sameGun(gun);
            if(activeHand!=hand||iconWorld!=mc.level||changed||mode!=ModuleStore.weaponMode(gun)||!samePartner()){
                // 切到另一把激光枪时旧按压到此结束。新枪首次收到 WeaponEvents 补发的身份也不能代按扳机。
                if(changed && mode==WeaponMode.LASER.id() && ModuleStore.weaponMode(gun)==mode
                        && (slot!=mc.player.getInventory().selected || activeGun!=null))awaitRelease=true;
                stop();
            }
        }
        start();
    }
    private static InteractionHand inputHand(){
        var p=Minecraft.getInstance().player;
        return p!=null && PortalWeaponService.mode(p.getMainHandItem()) ? InteractionHand.MAIN_HAND : weaponHand();
    }
    private static void start(){
        if(awaitRelease)return;
        var mc=Minecraft.getInstance();InteractionHand hand=inputHand();
        if(cn.zzydd.ricktechnology.addon.client.wheel.WheelInput.active()||hand==null||mc.player==null||mc.screen!=null||activeHand!=null||!mc.player.isAlive()||mc.player.isSpectator())return;
        player=mc.player;activeHand=hand;ItemStack gun=mc.player.getItemInHand(hand);
        mode=ModuleStore.weaponMode(gun);slot=player.getInventory().selected;
        activeGun=id(gun);untaggedGun=activeGun==null?gun:null;
        partner=dual()?player.getOffhandItem():null;
        partnerId=partner==null?null:id(partner);
        if(mode==WeaponMode.MORTY.id())awaitRelease=true;
        iconWorld=mc.level;iconUntil=Long.MAX_VALUE;
        AddonNetwork.send(new AddonNetwork.WeaponAttack(true,hand.ordinal(),mode));
    }
    public static void stop(){
        if(activeHand==null)return;
        if(mode!=WeaponMode.PORTAL.id()){
            if(player!=null)cn.zzydd.ricktechnology.addon.weapon.WeaponMovement.firing(player,false);
            WeaponPresentation.stop();
        }
        var mc=Minecraft.getInstance();
        iconUntil=mc.player==player && mc.screen==null && iconWorld==mc.level && mc.level!=null
                && !mc.options.keyAttack.isDown()?mc.level.getGameTime()+10:0;
        if(Minecraft.getInstance().getConnection()!=null)
            AddonNetwork.send(new AddonNetwork.WeaponAttack(false,activeHand.ordinal(),mode));
        activeHand=null;
    }
    static boolean showsMode(ItemStack gun,InteractionHand hand){
        var mc=Minecraft.getInstance();
        if(player==null||mc.player!=player)return false;
        if(hand==InteractionHand.OFF_HAND){
            if(partner==null||gun!=player.getOffhandItem()||!samePartner())return false;
            gun=player.getMainHandItem();
        }else if(hand!=InteractionHand.MAIN_HAND)return false;
        return mc.level!=null
                && mc.level==iconWorld && mc.screen==null && player.isAlive() && !player.isSpectator()
                && mc.level.getGameTime()<iconUntil && player.getInventory().selected==slot
                && player.getMainHandItem()==gun && sameGun(gun) && ModuleStore.lethalActive(gun)
                && ModuleStore.weaponMode(gun)==mode;
    }
    private static boolean dual(){
        if(activeHand!=InteractionHand.MAIN_HAND||mode!=WeaponMode.SINGLE.id()||!Holidays.active(Holiday.DOUBLE))return false;
        var other=player.getOffhandItem();
        return ModuleStore.lethalActive(other)&&ModuleStore.weaponMode(other)==WeaponMode.SINGLE.id();
    }
    private static boolean samePartner(){
        if(partner==null)return !dual();
        var other=player.getOffhandItem();
        return (activeHand==null||dual())&&ModuleStore.lethalActive(other)&&ModuleStore.weaponMode(other)==WeaponMode.SINGLE.id()
                &&(partnerId!=null?partnerId.equals(id(other)):partner==other);
    }
    private static UUID id(ItemStack gun){return gun.hasTag()&&gun.getTag().hasUUID(RefundService.GUN_ID)?gun.getTag().getUUID(RefundService.GUN_ID):null;}
    private static boolean sameGun(ItemStack gun){return activeGun!=null?activeGun.equals(id(gun)):gun==untaggedGun;}
}
