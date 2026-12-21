package cn.zzydd.ricktechnology.addon.research;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.advancement.AddonAdvancement;
import cn.zzydd.ricktechnology.addon.compat.EntityIdentity;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.config.AddonConfigFile;
import cn.zzydd.ricktechnology.addon.emergency.HeatLedger;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import cn.zzydd.ricktechnology.addon.network.ResearchPackets.*;
import cn.zzydd.ricktechnology.addon.parallel.ResearchResidence;
import cn.zzydd.ricktechnology.addon.phase.PhaseResearch;
import cn.zzydd.ricktechnology.addon.upgrade.UpgradeMenu;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Server-only transitions. Study and eraser inventory both follow the same playerdata save. */
@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID)
public final class Research {
    static final String KEY="rick_technology_addon:research";
    private static final Map<UUID,Session> OPEN=new HashMap<>();
    private Research(){}
    public static Study study(ServerPlayer player){
        var raw=EntityIdentity.data(player).get(KEY);
        return raw instanceof CompoundTag t?Study.read(t):Study.EMPTY;
    }
    static void save(ServerPlayer p,Study state){
        var t=new CompoundTag();
        state.write(t);
        EntityIdentity.data(p).put(KEY,t);
        PhaseResearch.prepare(p);
    }
    public static boolean reflex(ServerPlayer p){
        if(p==null)return false;
        var state=study(p);
        return state.choice(1)==1 && state.automatic() && reflexChance()>0;
    }
    public static boolean echo(ServerPlayer p){return p!=null && study(p).choice(1)==2;}
    public static int motion(ServerPlayer p){return p==null?0:study(p).choice(0);}
    public static int heat(ServerPlayer p){return p==null?0:study(p).choice(2);}
    public static double reflexChance(){return AddonConfig.settings().voidPhase().reflexPercent()/100d;}
    public static int reflexCooldownTicks(){return 20*AddonConfig.settings().voidPhase().reflexCooldownSeconds();}
    public static int reflexHeatTicks(){return 20*AddonConfig.settings().voidPhase().reflexThermalSeconds();}

    @SubscribeEvent public static void clone(PlayerEvent.Clone event){
        if(event.getEntity() instanceof ServerPlayer){
            var old=EntityIdentity.data(event.getOriginal()).get(KEY);
            if(old instanceof CompoundTag t)EntityIdentity.data(event.getEntity()).put(KEY,t.copy());
            OPEN.remove(event.getOriginal().getUUID());
        }
    }
    @SubscribeEvent public static void joined(PlayerEvent.PlayerLoggedInEvent event){
        if(!(event.getEntity() instanceof ServerPlayer p))return;
        if(EntityIdentity.data(p).getCompound(KEY).contains("gate")){
            var current=study(p);
            save(p,current);
            Diagnostics.info("RESEARCH_RETIRED_GATE","player",p.getUUID(),"points",current.points());
        }
        // Existing saves can prove the first successful return. A historical third-channel
        // award alone does not prove that that particular journey also ended successfully.
        if(!EntityIdentity.data(p).contains(KEY) && !AddonAdvancement.RETURN.pending(p))earn(p,Study.RETURN);
    }
    @SubscribeEvent public static void left(PlayerEvent.PlayerLoggedOutEvent event){
        if(event.getEntity() instanceof ServerPlayer p)OPEN.remove(p.getUUID());
    }
    @SubscribeEvent public static void stopped(ServerStoppedEvent e){OPEN.clear();}
    public static void returned(ServerPlayer p,boolean home,boolean surveyed){
        int awards=Study.returnAwards(home,surveyed);
        if(awards!=0)earn(p,awards);
    }
    private static void earn(ServerPlayer p,int source){
        Study old=study(p),next=old.earn(source);
        if(old.equals(next))return;
        save(p,next);
        p.displayClientMessage(Component.translatable("research.rt.earned",next.total()-old.total(),next.total())
                .withStyle(ChatFormatting.AQUA),true);
        Diagnostics.info("RESEARCH_EARNED","player",p.getUUID(),"source",source,"total",next.total());
    }

    public static void terminal(ServerPlayer p,BlockPos pos){
        if(!eligible(p)||p.containerMenu!=p.inventoryMenu||!nearby(p,pos))return;
        UUID house=ResearchResidence.identify(p.serverLevel(),pos);
        if(house==null){
            p.displayClientMessage(Component.translatable("research.rt.detached"),true);
            return;
        }
        open(p,new Session(p,From.LAB,null,pos.immutable(),house));
    }
    public static void erase(ServerPlayer p,InteractionHand hand){
        if(eligible(p)&&p.containerMenu==p.inventoryMenu && p.getItemInHand(hand).is(ResearchItems.ERASER.get()))
            open(p,new Session(p,From.ERASER,hand,null,null));
    }
    private static void open(ServerPlayer p,Session s){
        OPEN.put(p.getUUID(),s);s.send(p,Status.OPENED);
    }
    private static boolean eligible(ServerPlayer p){
        return p.isAlive()&&!p.isRemoved()&&!p.isSpectator()&&!p.isSleeping();
    }
    private static boolean nearby(ServerPlayer p,BlockPos pos){return p.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos))<=36;}
    private static long now(ServerPlayer p){return p.server.overworld().getGameTime();}

    /** A manifest reads only this player's inventory, from a live research menu or a held seal. */
    public static boolean viewing(ServerPlayer player) {
        Session session=OPEN.get(player.getUUID());
        return session!=null && session.valid(player);
    }

    /** Bound to the actual menu or item in hand, and the actual placed lab in the live world. */
    private static final class Session {
        final long token=ThreadLocalRandom.current().nextLong();
        final From origin;
        final AbstractContainerMenu menu;
        final ServerLevel level;
        final InteractionHand hand;
        final ItemStack item;
        final BlockPos pos;
        final UUID house;
        int revision;
        long expires,finish;
        Study shown;
        AddonConfigFile.Settings lastConfig;
        Session(ServerPlayer p,From from,InteractionHand hand,BlockPos pos,UUID house){
            origin=from;menu=p.containerMenu;level=p.serverLevel();this.hand=hand;
            item=hand==null?ItemStack.EMPTY:p.getItemInHand(hand);
            this.pos=pos;this.house=house;
        }
        boolean valid(ServerPlayer p){
            if(!eligible(p)||p.containerMenu!=menu||p.serverLevel()!=level||now(p)>expires)return false;
            return switch(origin){
                case UPGRADE -> menu instanceof UpgradeMenu m && m.stillValid(p)&&m.getCarried().isEmpty();
                case ERASER -> p.getItemInHand(hand)==item && item.is(ResearchItems.ERASER.get());
                case LAB -> nearby(p,pos) && house.equals(ResearchResidence.identify(level,pos));
            };
        }
        void send(ServerPlayer p,Status status){
            shown=study(p);
            expires=now(p)+20*300;
            lastConfig=AddonConfig.settings();
            var config=lastConfig.voidPhase();
            var heat=lastConfig.emergencyAftermath();
            AddonNetwork.send(p,new View(token,++revision,origin,menu.containerId,shown,erasers(p),
                    PhaseResearch.cooldown(p),config.reflexPercent(),config.reflexCooldownSeconds(),
                    config.reflexThermalSeconds(),HeatLedger.State.layerTicks(heat,0),HeatLedger.State.layerTicks(heat,1),status));
        }
    }
    public static void accept(Request request,ServerPlayer player){
        if(request.action()==Action.OPEN){
            if(eligible(player)&&player.containerMenu instanceof UpgradeMenu menu && menu.containerId==request.index()
                    &&menu.stillValid(player)&&menu.getCarried().isEmpty())
                open(player,new Session(player,From.UPGRADE,null,null,null));
            return;
        }
        UUID id=player.getUUID();Session s=OPEN.get(id);
        if(s==null||s.token!=request.session())return;
        if(request.action()==Action.CLOSE){OPEN.remove(id);return;}
        if(request.revision()!=s.revision||s.finish!=0)return;
        if(!s.valid(player)){expire(player,s);return;}
        if(!study(player).equals(s.shown)){s.send(player,Status.CHANGED);return;}
        if(request.action()==Action.DOWNLOAD && s.origin==From.LAB && !s.shown.has(Study.LAB)){
            s.finish=now(player)+30;
            s.send(player,Status.READING);return;
        }
        Status result=apply(player,s,request);
        // If a stack ran out, even another eraser elsewhere cannot authorize this old hand session.
        boolean finished=s.origin==From.ERASER && s.item.isEmpty();
        s.send(player,finished?Status.FINISHED:result);
        if(finished)OPEN.remove(id);
    }
    private static void expire(ServerPlayer player,Session s){
        OPEN.remove(player.getUUID());s.send(player,Status.EXPIRED);
    }
    @SubscribeEvent public static void tick(TickEvent.PlayerTickEvent e){
        if(e.phase!=TickEvent.Phase.END || !(e.player instanceof ServerPlayer p) || OPEN.isEmpty())return;
        Session s=OPEN.get(p.getUUID());
        if(s==null)return;
        if(!eligible(p)||p.containerMenu!=s.menu||p.serverLevel()!=s.level||now(p)>s.expires){expire(p,s);return;}
        if(s.finish==0){
            // A live server reload must also refresh an open detail sheet. No recurring readout packets.
            if(s.lastConfig!=AddonConfig.settings())s.send(p,Status.CONFIG);
            return;
        }
        if(!nearby(p,s.pos)){expire(p,s);return;}
        if(now(p)<s.finish)return;
        if(!s.valid(p)){expire(p,s);return;}
        s.finish=0;
        earn(p,Study.LAB);
        Diagnostics.info("RESEARCH_DOWNLOAD","player",p.getUUID(),"universe",s.house);
        s.send(p,Status.LEARNED);
    }
    private static Status apply(ServerPlayer p,Session s,Request request){
        Study old=s.shown;
        Study next=switch(request.action()){
            case TOGGLE -> old.toggle();
            case CHOOSE -> old.choose(request.index(),request.value());
            default -> old;
        };
        if(next.equals(old))return Status.NO_POINT;
        if(request.action()==Action.CHOOSE){
            int row=request.index();
            if(row==0 && TransitBonus.busy(p))return Status.MOVING;
            if(row==1 && PhaseResearch.busy(p))return Status.BUSY;
            if(old.choice(row)!=0 && !old.free(row)){
                ItemStack eraser=s.origin==From.ERASER?s.item:firstEraser(p);
                if(eraser.isEmpty())return Status.NO_ERASER;
                eraser.shrink(1);
                p.getInventory().setChanged();
                p.containerMenu.broadcastChanges();
            }
        }
        save(p,next);
        Diagnostics.info("RESEARCH_UPDATED","player",p.getUUID(),"action",request.action(),
                "row",request.index(),"choice",next.choices(),"automatic",next.automatic());
        return Status.OK;
    }
    private static int erasers(ServerPlayer p){
        int n=0;
        for(var stack:p.getInventory().items)if(stack.is(ResearchItems.ERASER.get()))n+=stack.getCount();
        for(var stack:p.getInventory().offhand)if(stack.is(ResearchItems.ERASER.get()))n+=stack.getCount();
        return n;
    }
    private static ItemStack firstEraser(ServerPlayer p){
        for(var stack:p.getInventory().items)if(stack.is(ResearchItems.ERASER.get()))return stack;
        ItemStack off=p.getOffhandItem();return off.is(ResearchItems.ERASER.get())?off:ItemStack.EMPTY;
    }
}
