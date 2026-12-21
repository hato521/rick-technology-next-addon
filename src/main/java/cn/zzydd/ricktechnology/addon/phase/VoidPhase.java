/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code config/AddonConfig.java}、{@code network/AddonNetwork.java}、{@code Diagnostics.java}
 * {@code server/EmergencyService.java}、{@code upgrade/ModuleOverload.java}、{@code upgrade/ModuleStore.java}
 * {@code phase/VoidAccess.java}、{@code phase/VoidExit.java}
 * {@code phase/VoidGeometry.java}、{@code phase/VoidGunSelection.java}、{@code phase/VoidInput.java}
 * {@code phase/VoidMotion.java}、{@code config/VoidOptions.java}
 * {@code phase/VoidState.java}、{@code phase/PhaseReadout.java}（向枪屏提供本人实扣凭据）
 * 反向引用（改接口/语义时同步核对）：
 * {@code network/AddonNetwork.java}、{@code upgrade/ModuleClock.java}
 * {@code mixin/ModuleInventoryMixin.java}、{@code mixin/ModuleStackMixin.java}
 * {@code upgrade/ModuleStore.java}、{@code mixin/VoidConnectionMixin.java}
 * {@code mixin/VoidDamageMixin.java}、{@code phase/VoidEvents.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.phase;

import cn.zzydd.mcmod.rick_technology.api.PortalFluidBilling;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.config.*;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import cn.zzydd.ricktechnology.addon.server.EmergencyService;
import cn.zzydd.ricktechnology.addon.upgrade.*;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import java.math.BigDecimal;
import java.util.*;

/** Server-thread owner. Sessions exist only while an installed upgrade is actively phasing. */
public final class VoidPhase {
    private static final Map<UUID,Session> SESSIONS=new HashMap<>();
    private static final Map<UUID,VoidInput> INPUTS=new HashMap<>();
    private static final class Session {
        final ServerPlayer player;
        ItemStack gun = ItemStack.EMPTY;
        final VoidOptions options;
        // A lease, a selection or a free roll alone never qualifies a gun for the display.
        final Map<ItemStack,UUID> payers=new IdentityHashMap<>();
        final boolean lethal,toggle,echo;
        PhaseResearch.Flash flash;
        VoidExit.Anchor lastClear;
        int slot = -1;
        boolean exhausted,freeEchoEntry;
        // Session time drives bills and timeout. Load survives exits and prices the next bill.
        long ticks,load,chargedUses;
        PhaseSpeed speed;
        Session(ServerPlayer p,VoidOptions options,boolean lethal,PhaseResearch.Flash flash,boolean echo){
            this.player=p;this.options=options;this.lethal=lethal;
            this.flash=flash;this.echo=echo;
            // Gesture is latched at entry, prices are read at the next paid second.
            this.toggle=cn.zzydd.ricktechnology.addon.network.GearSettings.toggle(p);

        }
    }
    private VoidPhase(){}
    public static void binding(ServerPlayer p,boolean bound){((VoidAccess)p).rtaddon$voidBound(bound);}
    public static void input(ServerPlayer p,boolean pressed){
        Session s=SESSIONS.get(p.getUUID());
        VoidInput input=INPUTS.computeIfAbsent(p.getUUID(),id->new VoidInput());
        // A real press during reflex takes over the same session. The release edge still belongs
        // to the original hold/toggle gesture; repeated network presses cannot double-charge.
        var action=input.update(pressed,s!=null&&s.flash==null,s==null?cn.zzydd.ricktechnology.addon.network.GearSettings.toggle(p):s.toggle);
        if(action==VoidInput.Action.EXIT)exit(p,"manual");
        else if(action==VoidInput.Action.ENTER){
            if(s!=null&&s.flash!=null){
                if((!ownsGun(s)||!ModuleStore.voidPhase(s.gun))&&!replaceInvalid(s)){
                    paymentNotice(p);
                    return;
                }
                long load=PhaseResearch.load(p);
                double price=AddonConfig.settings().voidPhase().rate(load,false);
                if(charge(s,price,true)<0){notice(p,"void_insufficient");return;}
                s.flash=null;s.ticks=0;s.load=load;
                syncSpeed(s,AddonConfig.settings().voidPhase().speed());
                Diagnostics.info("RESEARCH_REFLEX_TAKEOVER","owner",p.getUUID(),"slot",s.slot,"load",load,"price",price);
            }else{
                boolean echo=PhaseResearch.echoReady(p);
                if(!canEnter(p,false))return;
                int remaining=PhaseResearch.reentryRemaining(p);
                if(!echo&&remaining>0){
                    notice(p,"phase_reentry",seconds(remaining));
                    return;
                }
                VoidOptions options=AddonConfig.settings().voidPhase();
                long load=PhaseResearch.load(p);
                // A discounted echo still requires the entire normal first quote, before rolling.
                var first=echo?freeSource(p,options,load):null;
                if(echo&&first==null){
                    if(VoidGunSelection.hasUpgrade(p.getInventory()))
                        notice(p,"phase_echo_funds",amount(options.rate(load,false)));
                    else notice(p,"void_missing_upgrade");
                    return;
                }
                if(!enter(p,false,null,first,options,load))paymentNotice(p);
            }
        }
    }
    private static void paymentNotice(ServerPlayer p){
        notice(p,VoidGunSelection.hasUpgrade(p.getInventory())?"void_insufficient":"void_missing_upgrade");
    }
    /** Called only after the vanilla totem check returns false; final damage is already known. */
    public static boolean protectLethal(ServerPlayer p,DamageSource source){
        if(source.is(DamageTypes.GENERIC_KILL)||source.is(DamageTypeTags.BYPASSES_INVULNERABILITY))return false;
        if(!canEnter(p,true))return false;
        int remaining=PhaseResearch.rescueRemaining(p);
        if(remaining>0){
            rescueNotice(p,remaining);
            return false;
        }
        VoidOptions options=AddonConfig.settings().voidPhase();
        long load=PhaseResearch.load(p);
        if(!enter(p,true,null,null,options,load)){
            if(VoidGunSelection.hasUpgrade(p.getInventory()))notice(p,"phase_rescue_funds",amount(options.rescueRate(load)));
            return false;
        }
        INPUTS.computeIfAbsent(p.getUUID(),id->new VoidInput()).autoEntered();
        cn.zzydd.ricktechnology.addon.advancement.AddonAdvancement.VOID_RESCUE.award(p);
        p.displayClientMessage(Component.translatable("message.rick_technology_addon.phase_rescue_used",
                amount(options.rescueRate(load)),seconds(PhaseCharge.RESCUE_TICKS)).withStyle(ChatFormatting.AQUA),true);
        Diagnostics.info("VOID_LETHAL_RESCUE","owner",p.getUUID(),"health",1,"source",source.getMsgId(),"cooldown",PhaseCharge.RESCUE_TICKS);
        return true;
    }
    static VoidGunSelection.Draw freeSource(ServerPlayer p){
        return freeSource(p,AddonConfig.settings().voidPhase(),PhaseResearch.load(p));
    }
    private static VoidGunSelection.Draw freeSource(ServerPlayer p,VoidOptions options,long load){
        var draws=VoidGunSelection.quote(p.getInventory(),ItemStack.EMPTY,
                PortalFluidBilling.wholeUses(options.rate(load,false)));
        return draws.isEmpty()?null:draws.get(0);
    }
    private static boolean canEnter(ServerPlayer p,boolean lethal){
        return !VoidState.active(p)&&!SESSIONS.containsKey(p.getUUID())
                &&!p.isRemoved()&&!p.isSpectator()&&!p.isSleeping()&&(lethal||p.isAlive());
    }
    static boolean reflect(ServerPlayer p,PhaseResearch.Flash flash,VoidGunSelection.Draw grant){
        return enter(p,false,flash,grant,AddonConfig.settings().voidPhase(),0);
    }
    private static boolean enter(ServerPlayer p,boolean lethal,PhaseResearch.Flash flash,
                                 VoidGunSelection.Draw grant,VoidOptions options,long load){
        if(!canEnter(p,lethal))return false;
        Session s=new Session(p,options,lethal,flash,grant!=null&&flash==null);
        s.load=load;
        double price=flash!=null?0:lethal?options.rescueRate(load):options.rate(load,0,false,s.echo);
        int chosen;
        if(price>0){
            // The whole rescue payment is exempt from dice, even for split funding.
            chosen=charge(s,price,!lethal);
            if(chosen<0)return false;
        }else{
            // A pure flash or a zero-price echo has already passed the normal quote.
            s.freeEchoEntry=s.echo;
            chosen=grant.slot();
            lock(s,chosen,grant.gun());
        }
        ItemStack firstGun=lethal?p.getInventory().getItem(chosen):ItemStack.EMPTY;
        SESSIONS.put(p.getUUID(),s);
        if(s.echo)PhaseResearch.useEcho(p);
        if(flash!=null)INPUTS.computeIfAbsent(p.getUUID(),id->new VoidInput()).autoEntered();
        if(lethal){
            PhaseResearch.rescued(p,s.payers);
            p.setHealth(1.0f);
        }
        VoidAccess a=(VoidAccess)p;a.rtaddon$voidDepth(options.maxWallDepth());a.rtaddon$voidBreaking(options.allowBreaking());
        a.rtaddon$voidOrigin(p.position());
        // Inventory/menu callbacks can deal nested damage. Establish protection before invoking them.
        setMode(p,VoidState.ACTIVE);
        p.stopRiding();p.stopFallFlying();p.stopUsingItem();p.resetFallDistance();
        if(p.containerMenu!=p.inventoryMenu)p.closeContainer();
        PhaseTargeting.hideNow(p);
        // Only the owner needs the rescue delay. The shared phase snapshot intentionally has no rescue flag.
        if(flash==null)cn.zzydd.ricktechnology.addon.holiday.halloween.Visitors.phased(p,lethal);
        // A menu close callback may have moved the first contributor. Never swap a replacement
        // from the old slot or present the last gun of a split payment in its place.
        if(lethal){
            int slot=slotOf(p,firstGun,chosen);
            if(slot>=0)EmergencyService.equip(p,slot);
            ownsGun(s);
        }
        PhaseReadout.refresh(p);
        if(!new VoidGeometry(p.serverLevel()).inside(p))s.lastClear=new VoidExit.Anchor(p.serverLevel(),p.position());
        Diagnostics.info("VOID_ENTER","owner",p.getUUID(),"firstSlot",chosen,"billingSlot",s.slot,"lethal",lethal,
                "firstQuote",price,"load",load,"echo",s.echo,"remainingUses",ModuleOverload.available(s.gun),
                "credit",PortalFluidBilling.meter(s.gun).remainder());
        return true;
    }
    /** Only the exact damage call that entered this phase may stop the vanilla hurt continuation. */
    public static boolean reflected(ServerPlayer p,DamageSource damage){
        if(!VoidState.active(p))return false;
        Session s=SESSIONS.get(p.getUUID());
        if(s==null||s.flash==null||s.flash.hit!=damage)return false;
        s.flash.hit=null;
        return true;
    }
    public static void tick(ServerPlayer p){
        Session s=SESSIONS.get(p.getUUID());if(s==null)return;
        if(p.isRemoved()||!p.isAlive()){clear(p);return;}
        if(p.isSpectator()||p.isSleeping()){exit(p,"mode_changed");return;}
        if((!ownsGun(s)||!ModuleStore.voidPhase(s.gun))&&!replaceInvalid(s))return;
        p.stopRiding();p.resetFallDistance();
        // A config reload may change the curve mid-session. Keep the wall origin and paid load.
        PhaseSpeed speed=AddonConfig.settings().voidPhase().speed();
        if(!speed.equals(s.speed))syncSpeed(s,speed);
        if(s.flash!=null){
            if(s.flash.done(p))exit(p,"reflex_timeout");
            return;
        }
        if(s.load<Long.MAX_VALUE)s.load++;
        s.ticks++;
        if(s.lethal&&!((VoidAccess)p).rtaddon$voidBound()&&s.ticks>=100){exit(p,"unbound_lethal_timeout");return;}
        if(s.ticks%20==0){
            boolean wall=new VoidGeometry(p.serverLevel()).inside(p);
            if(!wall)s.lastClear=new VoidExit.Anchor(p.serverLevel(),p.position());
            double rate=AddonConfig.settings().voidPhase().rate(s.load,s.ticks,wall,s.echo);
            if(charge(s,rate,true)<0)exit(p,"fuel_exhausted");
        }
    }
    /** Returns the slot that started this payment. The locked wallet is the one that finished it. */
    private static int charge(Session s,double uses,boolean dice) {
        long units=PortalFluidBilling.wholeUses(uses);
        if(s.slot>=0&&!s.exhausted){
            if (dice && ModuleStore.dice(s.gun) && units>0 && PortalFluidBilling.canPayUnits(s.gun,units)) {
                var prize=DiceBilling.roll();
                if (prize!=DiceBilling.Prize.PAY) {
                    double credited=PortalFluidBilling.credit(s.gun,units/10000d*prize.bonus);
                    DiceBilling.feedback(s.player,s.gun,prize,credited);
                    return s.slot;
                }
            }
            int whole=PortalFluidBilling.payUnits(s.gun,units);
            if(whole>=0){
                // A fractional payment can consume existing change with zero whole uses.
                if(units>0)paid(s);
                s.chargedUses+=whole;
                s.exhausted=VoidGunSelection.empty(s.gun);
                return s.slot;
            }
        }
        var draws=VoidGunSelection.quote(s.player.getInventory(),s.exhausted?ItemStack.EMPTY:s.gun,units);
        if(draws.isEmpty())return -1;
        // Roll once for the entire preflighted second. Each participating gun receives
        // its own share, including prepaid sub-unit change, independent of its color.
        var first=draws.get(0);
        var prize=dice?DiceBilling.roll(first.gun(),units):DiceBilling.Prize.PAY;
        double bonus=0;
        for(var draw:draws){
            lock(s,draw.slot(),draw.gun());
            if (prize==DiceBilling.Prize.PAY) {
                s.chargedUses+=VoidGunSelection.debit(draw);
                if(draw.units().signum()>0)paid(s);
            }
            else bonus+=PortalFluidBilling.credit(draw.gun(),draw.units().doubleValue()/10000d*prize.bonus);
        }
        DiceBilling.feedback(s.player,first.gun(),prize,bonus);
        // A paid second remains valid even when this last share drained the last gun.
        s.exhausted=VoidGunSelection.empty(s.gun);
        return draws.get(0).slot();
    }
    private static void paid(Session s){
        if(s.payers.containsKey(s.gun))return;
        UUID id=cn.zzydd.ricktechnology.addon.server.RefundService.identify(s.gun);
        s.payers.put(s.gun,id);
        Diagnostics.debug("VOID_PHASE_PAYER","owner",s.player.getUUID(),
                "gun",id,"slot",s.slot,"rescueEntry",s.lethal&&s.ticks==0);
    }
    private static void lock(Session s,int slot,ItemStack gun){
        if(s.gun!=gun){
            PortalFluidBilling.begin(gun,s.player,slot);
            if(s.slot>=0){
                PortalFluidBilling.finish(s.gun);
                Diagnostics.debug("VOID_FUEL_HANDOFF","owner",s.player.getUUID(),"fromSlot",s.slot,"toSlot",slot,"ticks",s.ticks);
            }
            s.gun=gun;
        }
        s.slot=slot;
        s.exhausted=false;
    }
    private static boolean replaceInvalid(Session s){
        var inventory=s.player.getInventory();
        int next;
        if(s.flash!=null||(s.freeEchoEntry&&s.ticks<20)){
            var first=freeSource(s.player);
            next=first==null?-1:first.slot();
        }else next=VoidGunSelection.richest(inventory);
        if(next<0){exit(s.player,"phase_gun_removed");return false;}
        lock(s,next,inventory.getItem(next));
        return true;
    }
    public static boolean allowMove(ServerPlayer p,Vec3 next){
        Session s=SESSIONS.get(p.getUUID());if(s==null)return true;
        // Only VoidConnectionMixin calls this, with native validated/clamped XYZ locals.
        // Reuse that work instead of reading/clamping/checking the same packet again here.
        VoidAccess a=(VoidAccess)p;Vec3 origin=a.rtaddon$voidOrigin();
        VoidGeometry geometry=new VoidGeometry(p.serverLevel());
        if(!geometry.inside(p)){
            s.lastClear=new VoidExit.Anchor(p.serverLevel(),p.position());
            origin=p.position();a.rtaddon$voidOrigin(origin);
        }
        double dy=next.y-p.getY();
        if(dy<0&&geometry.downward(p,p.getBoundingBox(),dy)>dy+1e-4){
            p.connection.teleport(p.getX(),p.getY(),p.getZ(),p.getYRot(),p.getXRot());return false;
        }
        // Native movement still checks excessive speed; teleport commands bypass this packet guard.
        if(origin!=null&&VoidMotion.beyond(origin,p.position(),next,s.options.maxWallDepth())&&geometry.insideAt(p,next)){
            p.connection.teleport(p.getX(),p.getY(),p.getZ(),p.getYRot(),p.getXRot());return false;
        }
        return true;
    }
    private static boolean ownsGun(Session s){
        int slot=slotOf(s.player,s.gun,s.slot);
        if(slot<0)return false;
        s.slot=slot;
        return true;
    }
    private static int slotOf(ServerPlayer player,ItemStack original,int last){
        var inventory=player.getInventory();
        if(original.isEmpty())return -1;
        if(inventory.getItem(last)==original)return last;
        for(int slot=0;slot<36;slot++)if(inventory.getItem(slot)==original)return slot;
        return inventory.getItem(40)==original?40:-1;
    }
    public static void exit(ServerPlayer p,String reason){
        Session s=SESSIONS.get(p.getUUID());if(s==null)return;
        boolean relocated = VoidExit.relocate(p, s.options.maxWallDepth(), s.lastClear);
        p.resetFallDistance();clear(p); // No safe point => normal suffocation at the current position.
        if("manual".equals(reason)&&!s.lethal&&!s.echo&&s.flash==null)PhaseResearch.offerEcho(p);
        if(s.lethal&&!"logout".equals(reason))rescueNotice(p);
        Diagnostics.info("VOID_EXIT","owner",p.getUUID(),"reason",reason,"ticks",s.ticks,"load",s.load,"credit",PortalFluidBilling.meter(s.gun).remainder(),"chargedWholeUses",s.chargedUses,"relocated",relocated);
    }
    public static void changedDimension(ServerPlayer p){
        Session s=SESSIONS.get(p.getUUID());if(s==null)return;
        s.lastClear=null;((VoidAccess)p).rtaddon$voidOrigin(p.position());sync(p);
    }
    public static void login(ServerPlayer p){
        PhaseResearch.restoreTimers(p);
        PhaseResearch.interrupted(p); // An autosave made during a live echo cannot reopen its window.
        PhaseResearch.prepare(p);
        VoidAccess a=(VoidAccess)p;
        if(a.rtaddon$voidRecovery()){
            VoidExit.relocate(p, AddonConfig.settings().voidPhase().maxWallDepth(), null);
            setMode(p,VoidState.OFF);
        }
        rescueNotice(p);
    }
    public static void logout(ServerPlayer p){
        if(VoidState.active(p))exit(p,"logout");
        PhaseResearch.interrupted(p);
        INPUTS.remove(p.getUUID());
    }
    public static void modulesChanged(ServerPlayer p,ItemStack gun){
        cn.zzydd.mcmod.rick_technology.api.GunDisplay.refresh(p,gun);
        Session s=SESSIONS.get(p.getUUID());
        if(s!=null&&s.gun==gun&&!ModuleStore.voidPhase(gun))replaceInvalid(s);
    }
    /** Command death must neither relocate nor restore health. Normal death owns the rest. */
    public static void commandKill(ServerPlayer p){
        if(!VoidState.active(p))return;
        clear(p);Diagnostics.info("VOID_EXIT","owner",p.getUUID(),"reason","command_kill");
    }
    public static void clear(ServerPlayer p){
        Session s=SESSIONS.remove(p.getUUID());
        if(s!=null){
            if(s.flash==null)PhaseResearch.paidExit(p,s.load,s.payers,s.lethal);
            PortalFluidBilling.finish(s.gun);
            p.getInventory().setChanged();
        }
        setMode(p,VoidState.OFF);
        if(s!=null)PhaseReadout.refresh(p);
    }
    public static void saveSnapshot(ServerPlayer player,net.minecraft.nbt.CompoundTag saved){
        Session s=SESSIONS.get(player.getUUID());
        if(s!=null&&s.player==player&&s.flash==null)PhaseResearch.saveActive(player,saved,s.load,s.payers,s.lethal);
        else PhaseResearch.saveTimers(player,saved);
    }
    public static void resetInput(ServerPlayer p){INPUTS.remove(p.getUUID());}
    public static void stop(){for(Session s:SESSIONS.values())PortalFluidBilling.finish(s.gun);SESSIONS.clear();INPUTS.clear();}
    private static void setMode(ServerPlayer p,byte mode){
        boolean current=VoidState.active(p);
        PhaseBlend edge=VISUALS.getOrDefault(p,PhaseBlend.stable(current));
        // A six-tick reflex would end before the normal twelve-tick fade shows the full stripes.
        Session session=SESSIONS.get(p.getUUID());
        if(mode==VoidState.ACTIVE&&session!=null&&session.flash!=null)edge=PhaseBlend.stable(true);
        VISUALS.put(p,edge.change(p.level().getGameTime(),mode!=VoidState.OFF));
        VoidAccess a=(VoidAccess)p;a.rtaddon$voidMode(mode);a.rtaddon$voidRecovery(mode!=VoidState.OFF);
        if(mode==0){a.rtaddon$voidOrigin(null);a.rtaddon$voidWall(false);}
        sync(p);
    }
    public static AddonNetwork.VoidSync snapshot(ServerPlayer p){
        VoidAccess a=(VoidAccess)p;PhaseBlend edge=VISUALS.getOrDefault(p,PhaseBlend.stable(VoidState.active(p)));
        return new AddonNetwork.VoidSync(p.getUUID(),VoidState.mode(p),a.rtaddon$voidDepth(),a.rtaddon$voidBreaking(),edge.tick(),edge.from());
    }
    private static final java.util.Map<ServerPlayer,PhaseBlend> VISUALS=new java.util.WeakHashMap<>();
    public static void sync(ServerPlayer p){
        AddonNetwork.tracking(p,snapshot(p));
        Session s=SESSIONS.get(p.getUUID());
        if(s!=null&&s.player==p)syncSpeed(s,AddonConfig.settings().voidPhase().speed());
    }
    private static void syncSpeed(Session s,PhaseSpeed speed){
        ServerPlayer p=s.player;
        s.speed=speed;
        PhaseSpeedSample sample=PhaseSpeedSample.capture(p.getUUID(),p.level().getGameTime(),s.load,s.flash!=null,speed);
        ((VoidAccess)p).rtaddon$voidSpeed(sample);
        AddonNetwork.send(p,sample);
        Diagnostics.debug("VOID_SPEED","owner",p.getUUID(),"load",s.load,"flash",s.flash!=null,"speed",speed);
    }
    private static int seconds(int ticks){return 1+(ticks-1)/20;}
    private static String amount(double rate){
        return BigDecimal.valueOf(PortalFluidBilling.wholeUses(rate),4).stripTrailingZeros().toPlainString();
    }
    static void rescueNotice(ServerPlayer p){rescueNotice(p,PhaseResearch.rescueRemaining(p));}
    private static void rescueNotice(ServerPlayer p,int remaining){
        if(remaining<=0)return;
        p.displayClientMessage(Component.translatable("message.rick_technology_addon.phase_rescue_cooldown",
                seconds(remaining)).withStyle(ChatFormatting.AQUA),true);
    }
    private static void notice(ServerPlayer p,String suffix,Object... args){
        p.displayClientMessage(Component.translatable("message.rick_technology_addon."+suffix,args)
                .withStyle(ChatFormatting.RED),true);
    }
}
