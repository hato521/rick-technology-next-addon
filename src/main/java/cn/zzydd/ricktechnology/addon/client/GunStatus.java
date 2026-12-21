package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.client.api.RickTechnologyClientApi;
import cn.zzydd.mcmod.rick_technology.client.api.RickTechnologyClientApi.GunReadout;
import cn.zzydd.mcmod.rick_technology.client.api.RickTechnologyClientApi.GunGlyph;
import cn.zzydd.mcmod.rick_technology.client.api.RickTechnologyClientApi.ScreenPriority;
import cn.zzydd.ricktechnology.addon.server.RefundService;
import cn.zzydd.ricktechnology.addon.server.AddonGunDisplay;
import cn.zzydd.ricktechnology.addon.phase.PhaseReadout;
import net.minecraft.resources.ResourceLocation;
import cn.zzydd.ricktechnology.addon.upgrade.ModuleStore;
import cn.zzydd.ricktechnology.addon.weapon.WeaponMode;
import net.minecraft.world.item.ItemStack;

/** GunScreenState requests only synchronized item state. No identity is allocated for rendering. */
final class GunStatus implements RickTechnologyClientApi.GunAppearance {
    private static final ResourceLocation PHASE_ICON=new ResourceLocation("rick_technology_addon","textures/item/into_the_void_upgrade.png");
    // GunScreenState has already checked the current hand and the UUID on this private page.
    @Override public GunReadout ownerTimer(ItemStack stack,ResourceLocation key,int ticks){
        if(ticks<=0 || !ModuleStore.voidPhase(stack))return null;
        if(key.equals(AddonGunDisplay.REENTRY))return GunReadout.timer(PHASE_ICON,"",PhaseReadout.EXIT.time(ticks));
        if(key.equals(AddonGunDisplay.RESCUE))return GunReadout.timer(PHASE_ICON,"♥",PhaseReadout.RESCUE.time(ticks));
        return null;
    }
    private static final long[] selection={-1,-1},expires={0,0};
    private static final Object[] selectedGun=new Object[2];
    private static final int[] selectedSlot={-1,-1};
    private static long pingUntil;
    private record Thermal(java.util.UUID gun,net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension,
                           cn.zzydd.ricktechnology.addon.core.EmergencyHeatMeter meter,long lockTicks){}
    private static final Thermal[] THERMAL=new Thermal[2];
    static void receive(cn.zzydd.ricktechnology.addon.network.AddonNetwork.GunThermal message){
        var world=net.minecraft.client.Minecraft.getInstance().level;
        THERMAL[message.hand()]=world==null||message.debt()==0&&message.lockTicks()==0?null:
                new Thermal(message.gun(),world.dimension(),new cn.zzydd.ricktechnology.addon.core.EmergencyHeatMeter(
                        message.debt(),message.sampleTick(),message.period(),message.capacity(),message.cooling()),message.lockTicks());
    }
    @Override public GunReadout inputReadout(ItemStack stack,net.minecraft.world.InteractionHand hand){
        return WeaponInput.showsMode(stack,hand)?WeaponModeIcons.page(WeaponMode.fromId(ModuleStore.weaponMode(stack))):null;
    }
    @Override public boolean previewOnly(){return true;}
    @Override public GunReadout readout(ItemStack stack,net.minecraft.world.InteractionHand hand,int choice){
        if(hand!=null){
            var value=THERMAL[hand.ordinal()];var world=net.minecraft.client.Minecraft.getInstance().level;
            if(value!=null&&world!=null&&value.dimension.equals(world.dimension())&&value.gun.equals(identity(stack))){
                long now=world.getGameTime();
                if(value.lockTicks>0&&Math.max(0,now-value.meter.tick())<value.lockTicks)return GunReadout.glyph(GunGlyph.OVERHEATED);
                int heat=value.meter.at(now).percent();
                if(heat>0)return GunReadout.value("HEAT",heat+"%").withPriority(ScreenPriority.MEDIUM);
            }
        }
        var target=hand==null?null:target(stack,hand);
        if(target!=null)return GunReadout.text(target).withPriority(ScreenPriority.MEDIUM);
        if(ModuleStore.lethalActive(stack))
            return WeaponModeIcons.page(WeaponMode.fromId(ModuleStore.weaponMode(stack)));
        if (hand!=null) {
            var universe=UniverseHud.current();
            if (universe!=null && universe.traits().contains("ScreenAddress"))
                return GunReadout.text(universe.traits().getString("ScreenAddress"));
        }
        if(hand==null||choice==12||choice==13)return GunReadout.text("PORTAL");
        if(choice==14)return GunReadout.text(":)");
        if(choice==15)return GunReadout.glyph(GunGlyph.SLEEP);
        return null;
    }
    static void ping(int milliseconds){pingUntil=milliseconds==0?0:System.nanoTime()+milliseconds*1_000_000L;}
    static void reply(cn.zzydd.ricktechnology.addon.network.AddonNetwork.Reply reply){
        var mc=net.minecraft.client.Minecraft.getInstance();
        int i=reply.hand();if(mc.player==null||mc.level==null||i<0||i>1)return;
        if(reply.state().equals("ARMED")){
            var stack=mc.player.getItemInHand(net.minecraft.world.InteractionHand.values()[i]);
            selection[i]=reply.requestId();selectedGun[i]=gunKey(stack);
            selectedSlot[i]=mc.player.getInventory().selected;expires[i]=mc.level.getGameTime()+1200;
        }else if(selection[i]==reply.requestId()){selection[i]=-1;selectedGun[i]=null;}
    }
    static void clear(){pingUntil=0;for(int i=0;i<2;i++){selection[i]=-1;selectedGun[i]=null;THERMAL[i]=null;}}
    private static Object gunKey(ItemStack stack){
        var tag=stack.getTag();return tag!=null&&tag.hasUUID(RefundService.GUN_ID)?tag.getUUID(RefundService.GUN_ID):stack;
    }
    @Override public String target(ItemStack stack,net.minecraft.world.InteractionHand hand){
        int i=hand.ordinal();var mc=net.minecraft.client.Minecraft.getInstance();
        if(ModuleStore.lethalActive(stack)&&WeaponMode.fromId(ModuleStore.weaponMode(stack))!=WeaponMode.PORTAL)return null;
        if(hand==net.minecraft.world.InteractionHand.MAIN_HAND && System.nanoTime()<pingUntil)return "PING";
        if(selection[i]>=0&&mc.level!=null&&mc.level.getGameTime()<expires[i]&&mc.player!=null&&
                (i!=0||selectedSlot[i]==mc.player.getInventory().selected)&&java.util.Objects.equals(selectedGun[i],gunKey(stack)))return "ENTITY";
        return null;
    }
    @Override public String mode(ItemStack stack){
        if(!ModuleStore.lethalActive(stack))return null;
        var mode=WeaponMode.fromId(ModuleStore.weaponMode(stack));
        return mode==WeaponMode.PORTAL?"TRAP":mode.name();
    }
    @Override public Object identity(ItemStack stack){
        var tag=stack.getTag();
        return tag!=null&&tag.hasUUID(RefundService.GUN_ID)?tag.getUUID(RefundService.GUN_ID):null;
    }
}
