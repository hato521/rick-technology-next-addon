package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.client.api.GunClientModels;
import cn.zzydd.mcmod.rick_technology.client.api.GunModelDefinition;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.phase.VoidState;
import cn.zzydd.ricktechnology.addon.server.RefundService;
import cn.zzydd.ricktechnology.addon.upgrade.ModuleStore;
import cn.zzydd.ricktechnology.addon.weapon.PortalWeaponService;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import net.minecraft.client.renderer.MultiBufferSource;
import org.joml.Vector3f;
import org.joml.Matrix4f;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.concurrent.ThreadLocalRandom;

/** Only local deliberate equip inputs create a candidate. The hand renderer consumes the chosen
 * animation when the newly selected gun actually reaches the hand, including delayed F swaps. */
@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID,value=Dist.CLIENT)
public final class GunSpin {
    private static LocalPlayer owner;
    private static ClientLevel level;
    private static ItemStack expected=ItemStack.EMPTY;
    private static GunModelDefinition definition;
    private static int selected=-1,settle,deadline,interruptTick=Integer.MIN_VALUE;
    private static boolean awaitingSwap,playing;
    private static float started=Float.NaN,handTime=Float.NaN;
    private static final Vector3f lift=new Vector3f();
    private static boolean claimed,savedArm;
    private static final Matrix4f hostGun=new Matrix4f(),hostArm=new Matrix4f();
    private GunSpin(){}

    public static int slot(){
        var player=Minecraft.getInstance().player;
        return player==null?-1:player.getInventory().selected;
    }
    public static void selected(int previous){
        int current=slot();
        if(previous<0||current<0||current==previous)return;
        GunInspection.cancel();
        var mc=Minecraft.getInstance();
        candidate(mc,mc.player.getMainHandItem(),false);
    }
    public static void swapped(){
        GunInspection.cancel();
        var mc=Minecraft.getInstance();
        if(mc.player!=null)candidate(mc,mc.player.getOffhandItem(),true);
    }
    private static void candidate(Minecraft mc,ItemStack incoming,boolean swap){
        clear();
        if(mc.player!=owner||mc.level!=level||!GunSpinPunchy.available()||!eligible(incoming)
                ||!visible(mc)||interruptTick==owner.tickCount)return;
        selected=slot();expected=incoming.copy();definition=GunClientModels.resolve(incoming);awaitingSwap=swap;
        settle=owner.tickCount+2;deadline=owner.tickCount+25;
    }
    private static boolean eligible(ItemStack stack){
        return ModuleStore.supported(stack)&&(!ModuleStore.lethalActive(stack)||PortalWeaponService.mode(stack));
    }
    private static boolean same(ItemStack rendered){
        // A different shell can be installed on the same UUID. Its pivot and Punchy matrix are new.
        if(expected.getItem()!=rendered.getItem()||GunClientModels.resolve(rendered)!=definition)return false;
        // An assigned physical ID survives server stack replacement, heat and liquid updates.
        var before=expected.getTag();
        if(before!=null&&before.hasUUID(RefundService.GUN_ID)){
            var now=rendered.getTag();
            return now!=null&&now.hasUUID(RefundService.GUN_ID)&&before.getUUID(RefundService.GUN_ID).equals(now.getUUID(RefundService.GUN_ID));
        }
        return !awaitingSwap||ItemStack.isSameItemSameTags(expected,rendered);
    }
    static boolean visible(Minecraft mc){
        var player=mc.player;
        if(player==null||player!=mc.getCameraEntity()||!player.isAlive()||player.isSleeping()||player.isSpectator()
                ||mc.screen!=null||mc.options.hideGui||!mc.options.getCameraType().isFirstPerson()
                ||player.isUsingItem()||mc.options.keyAttack.isDown()||mc.options.keyUse.isDown())return false;
        float amount=PhaseAppearance.amount(player,mc.getFrameTime());
        return VoidState.active(player)?amount>=1&&PhaseAppearance.opacity()>0:amount==0;
    }
    private static void clear(){
        claimed=false;savedArm=false;
        selected=-1;expected=ItemStack.EMPTY;definition=null;awaitingSwap=false;playing=false;started=Float.NaN;
    }
    public static void interrupt(){
        GunInspection.cancel();
        var player=Minecraft.getInstance().player;
        if(player!=null)interruptTick=player.tickCount;
        clear();
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST,receiveCanceled=true)
    public static void action(InputEvent.InteractionKeyMappingTriggered event){
        if(event.isAttack()||event.isUseItem())interrupt();
    }
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event){
        if(event.phase!=TickEvent.Phase.END)return;
        var mc=Minecraft.getInstance();
        if(owner!=mc.player||level!=mc.level){
            owner=mc.player;level=mc.level;interruptTick=Integer.MIN_VALUE;clear();return;
        }
        if(selected<0)return;
        if(selected!=slot()||!visible(mc)||UpgradeGear.spinChance()==0){clear();return;}
        int tick=owner.tickCount;
        ItemStack gun=owner.getMainHandItem();
        if(!same(gun)){
            if(!awaitingSwap||tick>=deadline)clear();
            return;
        }
        awaitingSwap=false;
        if(!eligible(gun)){clear();return;}
        if(playing){
            if(Float.isNaN(started)?tick>=deadline:tick-started>=GunSpinPose.END)clear();
            return;
        }
        if(tick<settle)return;
        int chance=UpgradeGear.spinChance();
        if(ThreadLocalRandom.current().nextInt(100)>=chance){clear();return;}
        playing=true;deadline=tick+12;
        Diagnostics.debug("GUN_SPIN_START","slot",selected,"chance",chance,"gun",gun.getItem(),"model",definition.id());
    }
    public interface EquipHeight { float rtaddon$mainHeight(float partial); }

    public static float enterHandPass(LocalPlayer player,float partial,EquipHeight equip){
        float previous=handTime;
        handTime=Float.NaN;
        if(playing&&player==owner&&(Float.isFinite(started)||equip.rtaddon$mainHeight(partial)>=.72f)){
            handTime=player.tickCount+partial;
        }
        return previous;
    }
    public static void leaveHandPass(float previous){handTime=previous;}

    static boolean claimsHand(Object player,boolean mainHand){
        return claimed&&playing&&mainHand&&player==owner&&same(owner.getMainHandItem());
    }
    public static void transform(ItemStack stack,ItemDisplayContext context,PoseStack pose,MultiBufferSource buffers,int light){
        if(!playing||!Float.isFinite(handTime))return;
        boolean right=owner.getMainArm()==HumanoidArm.RIGHT;
        boolean thisHand=right?(context==ItemDisplayContext.FIRST_PERSON_RIGHT_HAND||context==ItemDisplayContext.THIRD_PERSON_RIGHT_HAND)
            :(context==ItemDisplayContext.FIRST_PERSON_LEFT_HAND||context==ItemDisplayContext.THIRD_PERSON_LEFT_HAND);
        if(!thisHand||!same(stack)||!eligible(stack))return;
        if(!visible(Minecraft.getInstance())||selected!=slot()||!eligible(owner.getMainHandItem())
                ||!same(owner.getMainHandItem())){clear();return;}
        // Capture Punchy's live item and skin pose before giving this main hand to the native pass.
        if(GunSpinPunchy.present()&&!claimed&&Float.isNaN(started)&&GunSpinPunchy.ownsMainHand()){
            hostGun.set(pose.last().pose());
            savedArm=GunSpinPunchy.readArm(right,hostArm);
            if(savedArm){
                float center=(right?-1f:1f)*("slim".equals(owner.getModelName())?.5f:1f)/16;
                hostArm.rotateZ((float)Math.PI).translate(-center,0,0);
            }
            claimed=true;
            return;
        }
        if(context==ItemDisplayContext.THIRD_PERSON_LEFT_HAND||context==ItemDisplayContext.THIRD_PERSON_RIGHT_HAND)return;
        if(Float.isNaN(started)){
            started=handTime;
            Diagnostics.debug("GUN_SPIN_DRAW","slot",selected,"side",owner.getMainArm(),"gun",stack.getItem(),"model",definition.id(),"context",context);
        }
        float age=handTime-started;
        if(age>=GunSpinPose.END){clear();return;}
        GunSpinPose.apply(pose,owner,right,definition,age,lift,buffers,light,claimed?hostGun:null,claimed&&savedArm?hostArm:null);
    }
}
