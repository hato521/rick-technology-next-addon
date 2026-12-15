package cn.zzydd.ricktechnology.addon.weapon;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.compat.CooldownAccess;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.config.WeaponOptions;
import cn.zzydd.ricktechnology.addon.emergency.EmergencyHeat;
import cn.zzydd.ricktechnology.addon.holiday.Holiday;
import cn.zzydd.ricktechnology.addon.holiday.Holidays;
import cn.zzydd.ricktechnology.addon.holiday.decoy.DecoyService;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import cn.zzydd.mcmod.rick_technology.api.PortalFluidBilling;
import cn.zzydd.ricktechnology.addon.upgrade.DiceBilling;
import cn.zzydd.ricktechnology.addon.upgrade.DiceLaser;
import cn.zzydd.mcmod.rick_technology.portal.PortalPeek;
import cn.zzydd.ricktechnology.addon.phase.VoidState;
import cn.zzydd.ricktechnology.addon.server.AddonGunDisplay;
import cn.zzydd.ricktechnology.addon.server.EmergencyService;
import cn.zzydd.ricktechnology.addon.server.FailureFeedback;
import cn.zzydd.ricktechnology.addon.upgrade.ModuleStore;
import cn.zzydd.ricktechnology.addon.upgrade.UpgradeMenu;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import java.util.*;

/** Network intent -> held session -> server tick. No client shot counts or hit coordinates accepted.
 * Linked: AddonNetwork, WeaponEvents, LaserPath, WeaponDamage.laserHit, WeaponPressure,
 * ModuleStore, PortalFluidBilling, PortalWeaponService's successful deployment/invalidation and native teleport guards.
 */
public final class WeaponService {
    public static final String NEXT="rick_technology_addon:weapon_next";
    public static final String BLAST_UNTIL="rick_technology_addon:blast_until";
    public static final int BLAST_COOLDOWN=100, BLAST_OVERLAY=60;
    public static final double LASER_RANGE=30;
    private static final Map<UUID,Session> ACTIVE=new HashMap<>();
    // Player lifetime, not hold-session lifetime: START/STOP spam cannot multiply laser ticks.
    private static final Map<UUID,Long> LAST_FIRED=new HashMap<>();
    private static final class Session {
        final ServerPlayer player; final InteractionHand hand; final ItemStack gun; final int mode;
        ItemStack partner;
        DualCadence dual;
        final WeaponPressure pressure=new WeaponPressure(); long lastTick=Long.MIN_VALUE;
        boolean pressed=true,firing;long lastFeedback=Long.MIN_VALUE/2;
        Session(ServerPlayer p,InteractionHand h,ItemStack g){
            player=p;hand=h;gun=g;mode=ModuleStore.weaponMode(g);
            if(mode==WeaponMode.SINGLE.id()&&paired(p)){
                partner=p.getOffhandItem();
                dual=new DualCadence();
            }
        }
        boolean samePair(){
            return dual==null || player.getOffhandItem()==partner&&paired(player);
        }
    }
    private WeaponService(){}
    private static boolean single(ItemStack gun){
        return locked(gun)&&ModuleStore.weaponMode(gun)==WeaponMode.SINGLE.id();
    }
    public static boolean paired(ServerPlayer player){
        return Holidays.active(player.server,Holiday.DOUBLE)&&single(player.getMainHandItem())
                &&single(player.getOffhandItem())&&player.getMainHandItem()!=player.getOffhandItem();
    }
    private static int projectileCost(WeaponOptions options,WeaponMode mode){
        return mode==WeaponMode.MORTY?(int)Math.ceil(3*options.singleFluidCost())
                :options.projectileFluidCost(mode==WeaponMode.BLAST);
    }
    public static cn.zzydd.mcmod.rick_technology.api.PortalLifecycle.ScreenBlock screenBlock(ServerPlayer player,ItemStack gun) {
        var mode=WeaponMode.fromId(ModuleStore.weaponMode(gun));
        var options=AddonConfig.weapons();
        var session=ACTIVE.get(player.getUUID());
        int stage=session!=null && session.gun==gun ? session.pressure.stage() : 0;
        boolean covered = mode==WeaponMode.LASER
                ? PortalFluidBilling.canPay(gun, options.laserFluidCostForStage(stage))
                : PortalFluidBilling.availableWhole(gun)>=projectileCost(options,mode);
        if (!covered) return cn.zzydd.mcmod.rick_technology.api.PortalLifecycle.ScreenBlock.NO_FLUID;
        long now=time(player);
        if (((CooldownAccess)player.getCooldowns()).rtaddon$isBtc(gun.getItem()))
            return cn.zzydd.mcmod.rick_technology.api.PortalLifecycle.ScreenBlock.UNAVAILABLE;
        return now<deadline(gun,BLAST_UNTIL)||now<deadline(gun,NEXT)
                ||mode==WeaponMode.MORTY&&!DecoyService.canFire(player)
                ? cn.zzydd.mcmod.rick_technology.api.PortalLifecycle.ScreenBlock.ACTION_COOLDOWN
                : cn.zzydd.mcmod.rick_technology.api.PortalLifecycle.ScreenBlock.READY;
    }
    public static boolean locked(ItemStack gun){return ModuleStore.lethalActive(gun);}
    public static boolean blocksPortal(ItemStack gun){
        return EmergencyService.isActive(gun)?PortalWeaponService.mode(gun):locked(gun)&&!PortalWeaponService.mode(gun);
    }
    public static boolean blocksPortalCooldown(ServerPlayer player,ItemStack gun){
        return !EmergencyService.isActive(gun)&&time(player)<deadline(gun,BLAST_UNTIL);
    }
    public static void trigger(ServerPlayer p,boolean pressed,int handId,int mode) {
        if(handId!=InteractionHand.MAIN_HAND.ordinal())return;
        ItemStack gun=p.getMainHandItem();
        if(pressed && (!eligible(p)||!locked(gun)||ModuleStore.weaponMode(gun)!=mode))return;
        AddonGunDisplay.trigger(p,pressed);
        // Trap mode keeps its native placement packet. Its input edges here only drive the gun display.
        if(mode!=WeaponMode.PORTAL.id())input(p,pressed,handId);
    }
    public static void input(ServerPlayer p,boolean pressed,int handId){
        if(!pressed){release(p);return;}
        if(handId!=InteractionHand.MAIN_HAND.ordinal())return;
        InteractionHand hand=InteractionHand.values()[handId];ItemStack gun=p.getItemInHand(hand);
        // Portal mode uses the existing native left-click/fire path, not a second projectile session.
        if(!eligible(p)||!locked(gun)||PortalWeaponService.mode(gun))return;
        Session old=ACTIVE.get(p.getUUID());
        if(old!=null&&old.player==p&&old.gun==gun&&old.hand==hand&&old.mode==ModuleStore.weaponMode(gun)&&old.samePair()){
            if(old.pressed)return;
            old.pressed=true;
            if (old.mode == WeaponMode.LASER.id()) PortalFluidBilling.begin(gun,p,-1);
            Diagnostics.debug("WEAPON_RESUME","owner",p.getUUID(),"mode",old.mode,"stage",old.pressure.stage());
            advance(old);return;
        }
        if(old!=null)stop(old.player);
        Session session=new Session(p,hand,gun);
        if (session.mode == WeaponMode.LASER.id()) PortalFluidBilling.begin(gun,p,-1);
        ACTIVE.put(p.getUUID(),session);
        Diagnostics.debug("WEAPON_START","owner",p.getUUID(),"mode",session.mode);
        advance(session);
    }
    public static void cycle(ServerPlayer p,int menuId,int handId){
        cycle(p,menuId,handId,0);
    }
    public static void cycle(ServerPlayer p,int menuId,int handId,int direction){
        if(direction< -1||direction>1)return;
        if(!(p.containerMenu instanceof UpgradeMenu menu)||menu.containerId!=menuId||!menu.stillValid(p))return;
        ItemStack gun=menu.gun();
        if(handId!=menu.hand().ordinal()||p.getItemInHand(menu.hand())!=gun||!ModuleStore.lethal(gun))return;
        if(!menu.allowModeChange(p,direction))return;
        stop(p);
        ModuleStore.setWeaponMode(gun,WeaponMode.step(ModuleStore.weaponMode(gun),direction,Holidays.active(p.server,Holiday.APRIL)));
        cn.zzydd.mcmod.rick_technology.api.GunDisplay.operated(p,gun,cn.zzydd.ricktechnology.addon.server.AddonGunDisplay.MODE);
        PortalWeaponService.modulesChanged(p,gun);
        menu.syncGun(p);
        Diagnostics.debug("WEAPON_MODE","owner",p.getUUID(),"mode",ModuleStore.weaponMode(gun));
    }
    public static boolean toggle(ServerPlayer p,UpgradeMenu menu){
        if(p.containerMenu!=menu || !menu.stillValid(p) || p.getItemInHand(menu.hand())!=menu.gun())return false;
        if(!toggleHeld(p,menu.gun()))return false;
        menu.syncGun(p);
        return true;
    }
    public static void togglePanel(ServerPlayer p,int menuId,int hand){
        if(!(p.containerMenu instanceof cn.zzydd.mcmod.rick_technology.menu.PortalGunMenu panel)
                || panel.containerId!=menuId || panel.hand().ordinal()!=hand || !panel.stillValid(p))return;
        if(!toggleHeld(p,panel.gun()))return;
        int slot=panel.hand()==net.minecraft.world.InteractionHand.OFF_HAND?40:p.getInventory().selected;
        p.connection.send(new net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket(-2,0,slot,panel.gun()));
        panel.broadcastChanges();
    }
    private static boolean toggleHeld(ServerPlayer p,ItemStack gun){
        if(!ModuleStore.lethal(gun))return false;
        boolean enabled=!ModuleStore.lethalActive(gun);
        stop(p);ModuleStore.setLethalEnabled(gun,enabled);
        cn.zzydd.mcmod.rick_technology.api.GunDisplay.operated(p,gun,cn.zzydd.ricktechnology.addon.server.AddonGunDisplay.MODE);
        PortalWeaponService.modulesChanged(p,gun);
        Diagnostics.info("WEAPON_TOGGLE","owner",p.getUUID(),"enabled",enabled,"mode",ModuleStore.weaponMode(gun));
        return true;
    }
    public static void modulesChanged(ItemStack gun){
        for(Session session:new ArrayList<>(ACTIVE.values()))if(session.gun==gun||session.partner==gun)stop(session.player);
    }
    public static void tick(MinecraftServer server){
        // Just active sessions, lasers cooling down, and idle pairs that remember the next hand.
        for(Session session:new ArrayList<>(ACTIVE.values()))if(session.player.server==server)advance(session);
    }
    private static boolean eligible(ServerPlayer p){
        // Covers both fresh trigger packets and beams held before the body reached the portal.
        return p.isAlive()&&!p.isSpectator()&&p.containerMenu==p.inventoryMenu&&!PortalPeek.isObserving(p);
    }
    private static long time(ServerPlayer p){return p.server.overworld().getGameTime();}
    private static long deadline(ItemStack gun,String key){return gun.hasTag()?gun.getTag().getLong(key):0;}
    /** PortalWeaponService calls once after real pair success, including the native pending path. */
    public static void portalDeployed(ServerPlayer player,ItemStack gun){
        long until=time(player)+PortalWeaponService.COOLDOWN_TICKS;
        gun.getOrCreateTag().putLong(NEXT,until);gun.getOrCreateTag().putLong(BLAST_UNTIL,until);
        player.getCooldowns().addCooldown(gun.getItem(),PortalWeaponService.COOLDOWN_TICKS);
        ((CooldownAccess)player.getCooldowns()).rtaddon$markBlast(gun.getItem());
    }
    /** Native fire writes a short refresh cooldown after synchronous success; retain weapon duration. */
    public static int nativePortalCooldown(ServerPlayer player,ItemStack gun,int nativeTicks){
        return PortalWeaponService.mode(gun)?(int)Math.max(nativeTicks,deadline(gun,BLAST_UNTIL)-time(player)):nativeTicks;
    }
    private static void advance(Session s){
        ServerPlayer p=s.player;long now=time(p);
        if(!eligible(p)||p.getItemInHand(s.hand)!=s.gun||!locked(s.gun)||ModuleStore.weaponMode(s.gun)!=s.mode){stop(p);return;}
        if(!s.samePair()){
            // Never carry an alternating session or a pending shot over to the replacement gun.
            s.partner=null;
            s.dual=null;
        }
        // An idle pair remembers its cadence, but must not consume the tick before
        // a new press arriving after the server's end-of-tick session pass.
        if(!s.pressed&&s.dual!=null)return;
        if(s.lastTick==now)return;s.lastTick=now;
        WeaponOptions options=AddonConfig.weapons();
        // Reload limits and the no-hit clock also apply while the trigger is released.
        if(s.mode==1)s.pressure.configure(options.laserHitsPerStage(),options.laserMaxStage());
        if(!s.pressed){
            s.pressure.tick(false);
            if(s.pressure.empty())ACTIVE.remove(p.getUUID());
            return;
        }
        boolean decoy=s.mode==WeaponMode.MORTY.id();
        if(LAST_FIRED.getOrDefault(p.getUUID(),Long.MIN_VALUE)==now){
            if(decoy)stop(p);
            return;
        }
        if(s.dual!=null&&s.dual.waiting(now))return;
        // WeaponPressure applies reload limits before WeaponOptions prices this tick's confirmed stage.
        double cost=s.mode==WeaponMode.LASER.id()?options.laserFluidCostForStage(s.pressure.stage())
                :projectileCost(options,WeaponMode.fromId(s.mode));
        InteractionHand hand=s.hand;
        boolean both=false;
        if(s.dual!=null){
            boolean main=usable(p,s.gun,now,cost),off=usable(p,s.partner,now,cost);
            both=main&&off;
            if(s.dual.offhand(main,off))hand=InteractionHand.OFF_HAND;
        }
        ItemStack gun=hand==s.hand?s.gun:s.partner;
        if(now<deadline(gun,BLAST_UNTIL)||now<deadline(gun,NEXT)){
            if(s.mode==1)s.pressure.tick(false);
            if(decoy)stop(p);
            return;
        }
        LAST_FIRED.put(p.getUUID(),now); // Also coalesce rejected-start spam into one notice per tick.
        if(EmergencyHeat.rejectWeaponFire(p,gun,cost)){stop(p);return;}
        if(btcBlocked(p,gun)){
            reject(s,gun,"message.rick_technology_addon.weapon_btc_cooldown",cost);return;
        }
        if(decoy){launchDecoy(s,(int)cost);return;}
        boolean paid = s.mode == WeaponMode.LASER.id() ? PortalFluidBilling.pay(gun, cost)
                : DiceBilling.payShot(p,gun,(int)cost);
        if(!paid){
            // Reuse the base translation and notification surface; no competing empty-fluid message.
            p.displayClientMessage(Component.translatable("message.rick_technology.fluid_empty").withStyle(ChatFormatting.RED),true);
            stop(p);return;
        }
        firing(s,true);
        if(s.mode==1){
            DiceLaser.paidTick(p,s.gun,cost);
            laser(s,options);
            return;
        }
        var bullet=WeaponProjectiles.fire(p,hand,s.mode==WeaponMode.BLAST.id());
        if(!bullet.isRemoved()){
            feedback(s,hand,gun,bullet.position());
            SpringRecoil.shot(p,s.mode==WeaponMode.BLAST.id());
        }
        gun.getOrCreateTag().putLong(NEXT,now+(s.mode==2?BLAST_COOLDOWN:options.singleIntervalTicks()));
        if(s.dual!=null)s.dual.accepted(now,options.singleIntervalTicks(),hand==InteractionHand.OFF_HAND,both);
        if(s.mode==2){
            gun.getOrCreateTag().putLong(BLAST_UNTIL,now+BLAST_COOLDOWN);
            p.getCooldowns().addCooldown(gun.getItem(),BLAST_OVERLAY);
            ((CooldownAccess)p.getCooldowns()).rtaddon$markBlast(gun.getItem());
        }
        Diagnostics.debug("WEAPON_FIRED","owner",p.getUUID(),"mode",s.mode,"hand",hand,"paired",both,"fluid",cost);
    }
    private static boolean btcBlocked(ServerPlayer p,ItemStack gun){
        return p.getCooldowns().isOnCooldown(gun.getItem())&&((CooldownAccess)p.getCooldowns()).rtaddon$isBtc(gun.getItem());
    }
    private static boolean usable(ServerPlayer p,ItemStack gun,long now,double cost){
        // NEXT is the short, ordinary single-shot deadline. It is enforced after choosing
        // the hand; counting it as unavailable here would break every 7-tick alternation.
        return now>=deadline(gun,BLAST_UNTIL)&&!btcBlocked(p,gun)
                &&PortalFluidBilling.availableWhole(gun)>=cost&&EmergencyHeat.panelReading(p,gun).lockSeconds()==0;
    }
    private static void launchDecoy(Session s,int cost){
        // One physical press only. No firing state, muzzle flash, recoil, sound or explosion.
        var p=s.player;
        try{
            String reason;
            if(VoidState.active(p))reason="message.rick_technology_addon.decoy_phased";
            else if(!Holidays.active(p.server,Holiday.APRIL)||!DecoyService.canFire(p))
                reason="message.rick_technology_addon.decoy_unavailable";
            else if(PortalFluidBilling.availableWhole(s.gun)<cost)reason="message.rick_technology.fluid_empty";
            else if(DecoyService.fire(p,s.hand,()->eligible(p)&&p.getItemInHand(s.hand)==s.gun&&locked(s.gun)
                    &&ModuleStore.weaponMode(s.gun)==s.mode&&DiceBilling.payShot(p,s.gun,cost))){
                Diagnostics.debug("DECOY_CHARGED","owner",p.getUUID(),"price",cost);
                return;
            }else reason="message.rick_technology_addon.decoy_unavailable";
            p.displayClientMessage(Component.translatable(reason).withStyle(ChatFormatting.RED),true);
        }finally{
            if(ACTIVE.get(p.getUUID())==s)stop(p);
        }
    }
    private static void reject(Session session,ItemStack gun,String key,double cost){
        session.player.displayClientMessage(Component.translatable(key).withStyle(ChatFormatting.RED),true);
        FailureFeedback.weaponSound(session.player,gun,key,cost);stop(session.player);
    }
    private static void laser(Session s,WeaponOptions options){
        ServerPlayer p=s.player;
        var aim=MuzzleAim.aim(p,s.hand,LASER_RANGE);
        var path=LaserPath.trace(p,aim,LASER_RANGE);
        boolean phase=VoidState.active(p);
        int hits=0;boolean effective=false;int stage=s.pressure.stage();
        for(var hit:path.hits()){
            double parameter=WeaponDamage.boss(hit.target(),options)?options.bossLaserDamageForStage(stage):options.laserDamageForStage(stage);
            double attenuation=Math.scalb(1.0,-hits);
            effective|=WeaponDamage.laserHit(p,hit.level(),hit.target(),phase,parameter/options.singleIntervalTicks()*.90*attenuation,parameter*attenuation,options.weaponIgnoreArmor());
            if(++hits==LaserPath.MAX_TARGETS)break;
        }
        // Only real accepted damage counts; at most one hit per server tick across all three targets.
        // The configured final hit finishes the current stage; subsequent damage/billing uses it.
        s.pressure.tick(effective);
        var segments=path.segments().stream().map(segment->new AddonNetwork.BeamSegment(
            segment.level().dimension().location(),segment.from(),segment.to())).toList();
        // Protocol 24 carries up to three hits and visual stages 0..6; gameplay pressure stays server-authoritative.
        AddonNetwork.beam(p,segments,Math.min(6,s.pressure.stage()),hits);
        if(time(p)-s.lastFeedback>=4)feedback(s,s.hand,s.gun,aim.origin());
    }
    private static void feedback(Session s,InteractionHand hand,ItemStack stack,net.minecraft.world.phys.Vec3 muzzle){
        s.lastFeedback=time(s.player);
        boolean yellow=stack.getItem() instanceof cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem gun
            &&gun.tier()==cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier.EVIL_MORTY;
        AddonNetwork.weaponFired(s.player,muzzle,s.mode,hand.ordinal(),yellow);
    }
    private static void firing(Session s,boolean value){
        if(s.firing==value)return;
        s.firing=value;WeaponMovement.firing(s.player,value);
        AddonNetwork.weaponFiring(s.player,value);
    }
    /** Trigger release ends billing and visuals immediately; remaining laser hits cool in memory. */
    private static void release(ServerPlayer p){
        Session s=ACTIVE.get(p.getUUID());if(s==null||s.player!=p||!s.pressed)return;
        release(s);
        if(s.dual==null&&(s.mode!=1||s.pressure.empty()))ACTIVE.remove(p.getUUID());
        Diagnostics.debug("WEAPON_RELEASE","owner",p.getUUID(),"mode",s.mode,"stage",s.pressure.stage());
    }
    private static void release(Session s){
        if(!s.pressed)return;
        s.pressed=false;
        try{firing(s,false);if(s.mode==1)AddonNetwork.beam(s.player,List.of(),-1,0);}
        finally{
            if (s.mode == WeaponMode.LASER.id()) {
                DiceLaser.finish(s.gun);
                PortalFluidBilling.finish(s.gun);
            }
        }
    }
    public static void stop(ServerPlayer p){
        Session s=ACTIVE.get(p.getUUID());if(s==null||s.player!=p)return;
        ACTIVE.remove(p.getUUID());
        release(s);
        Diagnostics.debug("WEAPON_STOP","owner",p.getUUID(),"mode",s.mode);
    }
    public static void stop(MinecraftServer server){for(Session s:new ArrayList<>(ACTIVE.values()))if(s.player.server==server)stop(s.player);}
    public static void logout(ServerPlayer p){
        stop(p);
        Session current=ACTIVE.get(p.getUUID());
        if(current==null||current.player==p)LAST_FIRED.remove(p.getUUID());
    }
    public static void shutdown(MinecraftServer server){stop(server);LAST_FIRED.clear();AddonNetwork.clearBeams(server);}
}
