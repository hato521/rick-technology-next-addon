/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code config/AddonConfig.java}、{@code network/AddonNetwork.java}、{@code Diagnostics.java}
 * {@code server/EmergencyService.java}、{@code upgrade/ModuleOverload.java}、{@code upgrade/ModuleStore.java}
 * {@code phase/VoidAccess.java}、{@code phase/VoidExit.java}
 * {@code phase/VoidGeometry.java}、{@code phase/VoidGunSelection.java}、{@code phase/VoidInput.java}
 * {@code phase/VoidMotion.java}、{@code config/VoidOptions.java}
 * {@code phase/VoidState.java}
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
import java.util.*;

/** Server-thread owner. Sessions exist only while an installed upgrade is actively phasing. */
public final class VoidPhase {
    private static final Map<UUID,Session> SESSIONS=new HashMap<>();
    private static final Map<UUID,VoidInput> INPUTS=new HashMap<>();
    private static final class Session {
        final ServerPlayer player;
        ItemStack gun = ItemStack.EMPTY;
        final VoidOptions options;
        final boolean lethal,toggle,echo;
        PhaseResearch.Flash flash;
        VoidExit.Anchor lastClear;
        int slot = -1;
        boolean exhausted;
        long ticks,chargedUses;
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
                if(charge(s,AddonConfig.settings().voidPhase().base())<0){notice(p,"void_insufficient");return;}
                s.flash=null;s.ticks=0;
                Diagnostics.info("RESEARCH_REFLEX_TAKEOVER","owner",p.getUUID(),"slot",s.slot);
            }else{
                boolean echo=PhaseResearch.echoReady(p);
                var first=echo?freeSource(p):null;
                if((echo&&first==null)||!enter(p,false,null,first)){
                    // Spectator, sleep and lifecycle rejections say nothing about the inventory.
                    if(canEnter(p,false))paymentNotice(p);
                }
            }
        }
    }
    private static void paymentNotice(ServerPlayer p){
        notice(p,VoidGunSelection.hasUpgrade(p.getInventory())?"void_insufficient":"void_missing_upgrade");
    }
    /** Called only after the vanilla totem check returns false; final damage is already known. */
    public static boolean protectLethal(ServerPlayer p,DamageSource source){
        if(source.is(DamageTypes.GENERIC_KILL)||source.is(DamageTypeTags.BYPASSES_INVULNERABILITY))return false;
        if(!enter(p,true,null,null))return false;
        p.setHealth(1.0f);
        INPUTS.computeIfAbsent(p.getUUID(),id->new VoidInput()).autoEntered();
        cn.zzydd.ricktechnology.addon.advancement.AddonAdvancement.VOID_RESCUE.award(p);
        Diagnostics.info("VOID_LETHAL_RESCUE","owner",p.getUUID(),"health",1,"source",source.getMsgId());
        return true;
    }
    static VoidGunSelection.Draw freeSource(ServerPlayer p){
        var draws=VoidGunSelection.quote(p.getInventory(),ItemStack.EMPTY,
                PortalFluidBilling.wholeUses(AddonConfig.settings().voidPhase().base()));
        return draws.isEmpty()?null:draws.get(0);
    }
    private static boolean canEnter(ServerPlayer p,boolean lethal){
        return !VoidState.active(p)&&!p.isRemoved()&&!p.isSpectator()&&!p.isSleeping()&&(lethal||p.isAlive());
    }
    /** A granted first interval must still own a valid phase gun. Lock it without debit or dice. */
    static boolean enter(ServerPlayer p,boolean lethal,PhaseResearch.Flash flash,VoidGunSelection.Draw grant){
        if(!canEnter(p,lethal))return false;
        VoidOptions options=AddonConfig.settings().voidPhase();
        Session s=new Session(p,options,lethal,flash,grant!=null&&flash==null);
        int chosen;
        if(grant==null){
            chosen=charge(s,options.base());
            if(chosen<0)return false;
        }else{
            chosen=grant.slot();
            lock(s,chosen,grant.gun());
        }
        SESSIONS.put(p.getUUID(),s);
        if(s.echo)PhaseResearch.useEcho(p);
        if(flash!=null)INPUTS.computeIfAbsent(p.getUUID(),id->new VoidInput()).autoEntered();
        p.stopRiding();p.stopFallFlying();p.stopUsingItem();p.resetFallDistance();
        if(p.containerMenu!=p.inventoryMenu)p.closeContainer();
        VoidAccess a=(VoidAccess)p;a.rtaddon$voidDepth(options.maxWallDepth());a.rtaddon$voidBreaking(options.allowBreaking());
        a.rtaddon$voidOrigin(p.position());
        setMode(p,VoidState.ACTIVE); // Protection is established BEFORE the native inventory swap.
        PhaseTargeting.hideNow(p);
        // Only the owner needs the rescue delay. The shared phase snapshot intentionally has no rescue flag.
        if(flash==null)cn.zzydd.ricktechnology.addon.holiday.halloween.Visitors.phased(p,lethal);
        // Rescue presents the first selected gun, even when another wallet finished the first bill.
        if(lethal){EmergencyService.equip(p,chosen);ownsGun(s);}
        if(!new VoidGeometry(p.serverLevel()).inside(p))s.lastClear=new VoidExit.Anchor(p.serverLevel(),p.position());
        Diagnostics.info("VOID_ENTER","owner",p.getUUID(),"firstSlot",chosen,"billingSlot",s.slot,"lethal",lethal,"firstSecondPaid",grant==null?options.base():0,"remainingUses",ModuleOverload.available(s.gun),"credit",PortalFluidBilling.meter(s.gun).remainder());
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
        p.stopRiding();p.resetFallDistance();s.ticks++;
        if(s.flash!=null){
            if(s.flash.done(p))exit(p,"reflex_timeout");
            return;
        }
        if(s.lethal&&!((VoidAccess)p).rtaddon$voidBound()&&s.ticks>=100){exit(p,"unbound_lethal_timeout");return;}
        if(s.ticks%20==0){
            boolean wall=new VoidGeometry(p.serverLevel()).inside(p);
            if(!wall)s.lastClear=new VoidExit.Anchor(p.serverLevel(),p.position());
            double rate=AddonConfig.settings().voidPhase().rate(s.ticks,wall,s.echo);
            if(charge(s,rate)<0)exit(p,"fuel_exhausted");
        }
    }
    /** Returns the slot that started this payment. The locked wallet is the one that finished it. */
    private static int charge(Session s,double uses) {
        long units=PortalFluidBilling.wholeUses(uses);
        if(s.slot>=0&&!s.exhausted){
            if (ModuleStore.dice(s.gun) && units>0 && PortalFluidBilling.canPayUnits(s.gun,units)) {
                var prize=DiceBilling.roll();
                if (prize!=DiceBilling.Prize.PAY) {
                    double credited=PortalFluidBilling.credit(s.gun,units/10000d*prize.bonus);
                    DiceBilling.feedback(s.player,s.gun,prize,credited);
                    return s.slot;
                }
            }
            int whole=PortalFluidBilling.payUnits(s.gun,units);
            if(whole>=0){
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
        var prize=DiceBilling.roll(first.gun(),units);
        double bonus=0;
        for(var draw:draws){
            lock(s,draw.slot(),draw.gun());
            if (prize==DiceBilling.Prize.PAY) s.chargedUses+=VoidGunSelection.debit(draw);
            else bonus+=PortalFluidBilling.credit(draw.gun(),draw.units().doubleValue()/10000d*prize.bonus);
        }
        DiceBilling.feedback(s.player,first.gun(),prize,bonus);
        // A paid second remains valid even when this last share drained the last gun.
        s.exhausted=VoidGunSelection.empty(s.gun);
        return draws.get(0).slot();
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
        if(s.flash!=null||(s.echo&&s.ticks<20)){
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
        var inv=s.player.getInventory();if(inv.getItem(s.slot)==s.gun)return true;
        for(int slot=0;slot<36;slot++)if(inv.getItem(slot)==s.gun){s.slot=slot;return true;}
        if(inv.getItem(40)==s.gun){s.slot=40;return true;}
        return false;
    }
    public static void exit(ServerPlayer p,String reason){
        Session s=SESSIONS.get(p.getUUID());if(s==null)return;
        VoidExit.Anchor target=null;
        if(!new VoidGeometry(p.serverLevel()).clear(p,p.position(),false)){
            var search=new VoidExit(p.serverLevel(),p.position(),s.options.maxWallDepth(),s.lastClear);
            target=search.next(p,304); // At most 6*30 + 4*30+4, once on exit, no background search.
        }
        if(target!=null)p.teleportTo(target.level(),target.position().x,target.position().y,target.position().z,p.getYRot(),p.getXRot());
        p.resetFallDistance();clear(p); // No safe point => normal suffocation at the current position.
        if("manual".equals(reason)&&!s.lethal&&!s.echo&&s.flash==null)PhaseResearch.offerEcho(p);
        Diagnostics.info("VOID_EXIT","owner",p.getUUID(),"reason",reason,"ticks",s.ticks,"credit",PortalFluidBilling.meter(s.gun).remainder(),"chargedWholeUses",s.chargedUses,"relocated",target!=null);
    }
    public static void changedDimension(ServerPlayer p){
        Session s=SESSIONS.get(p.getUUID());if(s==null)return;
        s.lastClear=null;((VoidAccess)p).rtaddon$voidOrigin(p.position());sync(p);
    }
    public static void login(ServerPlayer p){
        PhaseResearch.prepare(p);
        VoidAccess a=(VoidAccess)p;
        if(a.rtaddon$voidRecovery()){
            if(!new VoidGeometry(p.serverLevel()).clear(p,p.position(),false)){
                var target=new VoidExit(p.serverLevel(),p.position(),AddonConfig.settings().voidPhase().maxWallDepth(),null).next(p,180);
                if(target!=null)p.teleportTo(target.level(),target.position().x,target.position().y,target.position().z,p.getYRot(),p.getXRot());
            }
            setMode(p,VoidState.OFF);
        }
    }
    public static void logout(ServerPlayer p){
        if(VoidState.active(p))exit(p,"logout");
        PhaseResearch.interrupted(p);
        INPUTS.remove(p.getUUID());
    }
    public static void modulesChanged(ServerPlayer p,ItemStack gun){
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
        if(s!=null){PortalFluidBilling.finish(s.gun);p.getInventory().setChanged();}
        setMode(p,VoidState.OFF);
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
    public static void sync(ServerPlayer p){AddonNetwork.tracking(p,snapshot(p));}
    private static void notice(ServerPlayer p,String suffix){p.displayClientMessage(Component.translatable("message.rick_technology_addon."+suffix).withStyle(ChatFormatting.RED),true);}
}
