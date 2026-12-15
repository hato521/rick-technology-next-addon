package cn.zzydd.ricktechnology.addon.client.holiday;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.holiday.Holiday;
import cn.zzydd.ricktechnology.addon.holiday.Holidays;
import cn.zzydd.ricktechnology.addon.holiday.halloween.VisitFrame;
import cn.zzydd.ricktechnology.addon.phase.VoidState;
import com.mojang.blaze3d.vertex.BufferBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/** The visitor is shared. The short views inside the void exist only in the local player's main camera. */
@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID,value=Dist.CLIENT)
public final class ParallelSelves {
    private ParallelSelves(){}
    private static final Map<UUID,Track> VISITS=new LinkedHashMap<>();
    private static ClientLevel world;
    private static MultiBufferSource.BufferSource buffers;
    private static SelfModel normal,slim;
    private static long next=-1,answerUntil=-1;
    private static Moment moment;
    private static Motion previous;
    private static int count;

    private static final class Track {
        VisitFrame prior,now;
        long received;
        Track(VisitFrame f){prior=now=f;}
        void push(VisitFrame f,long time){
            prior=f.age()<=now.age()?f:now;
            now=f;
            received=time;
        }
    }
    enum Motion { RUN, JUMP, CROUCH, TEASE, ARCHER, OPEN, LISTEN, STILL, WAVE, STOP }
    record Moment(Vec3 origin,Vec3 velocity,float yaw,Motion motion,long start,int duration){}

    public static void clear(){
        VISITS.clear(); world=null; moment=null; next=-1; answerUntil=-1; previous=null; count=0;
    }
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut e){
        clear();normal=slim=null;
    }
    private static boolean accept(long window){
        var mc=Minecraft.getInstance();
        if(window==0||Holidays.clientToken(Holiday.HALLOWEEN)!=window||mc.level==null||mc.player==null)return false;
        if(world!=mc.player.level()){clear();world=(ClientLevel)mc.player.level();}
        return true;
    }
    public static void receive(VisitFrame f){
        if(!accept(f.window())||!world.dimension().location().equals(f.level()))return;
        if(f.act()==VisitFrame.Act.END){VISITS.remove(f.owner());return;}
        Track t=VISITS.get(f.owner());
        if(t==null){
            if(VISITS.size()>=16)return;
            t=new Track(f);VISITS.put(f.owner(),t);
            Diagnostics.debug("HALLOWEEN_VIEW","owner",f.owner(),"age",f.age(),"life",f.life());
        }
        t.push(f,world.getGameTime());
        // A goodbye can be answered on the other side. Only retain the gesture, never the old position.
        if(f.act()==VisitFrame.Act.WAVE && f.owner().equals(Minecraft.getInstance().player.getUUID()))
            answerUntil=world.getGameTime()+800;
    }
    public static void enter(VisitFrame.Glimpse cue){
        if(!accept(cue.window()))return;
        moment=null;count=0;
        next=world.getGameTime()+(cue.rescue()?40:12);
    }
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent e){
        if(e.phase!=TickEvent.Phase.END || world==null)return;
        var mc=Minecraft.getInstance();
        if(mc.player==null||mc.player.level()!=world||!Holidays.active(Holiday.HALLOWEEN)){clear();return;}
        if(mc.isPaused())return;
        long time=world.getGameTime();
        VISITS.values().removeIf(t->time-t.received>7 || time<t.received);
        if(next<0)return;
        if(!VoidState.active(mc.player)){next=-1;moment=null;return;}
        if(moment!=null && time>=moment.start+moment.duration)moment=null;
        if(time<next||mc.level!=world||mc.screen!=null||mc.getCameraEntity()!=mc.player)return;
        var rand=ThreadLocalRandom.current();
        moment=compose(mc,time,rand);
        if(moment==null){next=time+6;return;}
        if(count==0)answerUntil=-1;
        previous=moment.motion;
        if(count++==0)Diagnostics.debug("HALLOWEEN_GLIMPSE","motion",previous,"position",moment.origin);
        next=time+rand.nextInt(80,141);
    }

    private static Moment compose(Minecraft mc,long time,ThreadLocalRandom rand){
        var camera=mc.gameRenderer.getMainCamera();
        Vec3 eye=camera.getPosition();
        float heading=camera.getYRot();
        Vec3 forward=Vec3.directionFromRotation(camera.getXRot(),heading);
        Vec3 side=Vec3.directionFromRotation(0,heading+90);
        Motion[] options=Motion.values();
        Motion motion=options[rand.nextInt(options.length)];
        if(motion==previous)motion=options[(motion.ordinal()+1)%options.length];
        if(count==0&&time<=answerUntil)motion=Motion.WAVE;
        int sign=rand.nextBoolean()?1:-1;
        for(int k=0;k<6;k++,sign=-sign){
            double distance=rand.nextDouble(3.4,6.1);
            Vec3 center=eye.add(forward.scale(distance)).add(side.scale(sign*distance*rand.nextDouble(.28,.49)));
            Vec3 origin=center.subtract(0,1.04,0);
            if(!world.hasChunkAt(BlockPos.containing(origin)))continue;
            // Use existing depth for world occlusion. Never draw through a wall as a screen overlay.
            if(!world.getBlockState(BlockPos.containing(center)).getCollisionShape(world,BlockPos.containing(center)).isEmpty())continue;
            boolean moving=motion==Motion.RUN||motion==Motion.JUMP||motion==Motion.STOP;
            float yaw=moving?heading+rand.nextFloat()*360-180:heading+180+rand.nextInt(-36,37);
            if(motion==Motion.OPEN||motion==Motion.ARCHER)yaw=heading+sign*68;
            Vec3 velocity=moving?Vec3.directionFromRotation(0,yaw).scale(.094):Vec3.ZERO;
            // Keep the entire trajectory off the crosshair even for a runner heading across the view.
            double drift=velocity.dot(side)*sign;
            if(drift<0)origin=origin.add(side.scale(sign*Math.max(0,1.08-distance*.28-16*drift)));
            return new Moment(origin,velocity,yaw,motion,time,rand.nextInt(10,17));
        }
        return null;
    }

    @SubscribeEvent public static void render(RenderLevelStageEvent e){
        if(e.getStage()!=RenderLevelStageEvent.Stage.AFTER_PARTICLES||world==null||VISITS.isEmpty()&&moment==null)return;
        var mc=Minecraft.getInstance();
        if(mc.level!=world||mc.player==null||e.getCamera()!=mc.gameRenderer.getMainCamera()||mc.getCameraEntity()!=mc.player)return;
        if(buffers==null)buffers=MultiBufferSource.immediate(new BufferBuilder(65536));
        Vec3 camera=e.getCamera().getPosition();
        long time=world.getGameTime();
        float partial=e.getPartialTick();
        try{
            for(Track t:VISITS.values()){
                var f=t.now;
                var player=world.getPlayerByUUID(f.owner());
                if(player!=null && (player.isInvisible()||VoidState.active(player)))continue;
                float q=Mth.clamp((time-t.received+partial)/2f,0,1);
                Vec3 pos=t.prior.foot().lerp(f.foot(),q);
                if(pos.distanceToSqr(camera)<.48||pos.distanceToSqr(camera)>42*42)continue;
                model(f.owner()).visitor(e.getPoseStack(),buffers,camera,pos,t.prior,f,q,player,partial);
            }
            if(moment!=null && VoidState.active(mc.player)){
                float age=time-moment.start+partial;
                if(age>=0&&age<moment.duration){
                    buffers.endBatch(); // Finish shared visitors before switching to the private phase target.
                    model(mc.player.getUUID()).glimpse(e.getPoseStack(),buffers,camera,moment,age,mc.player,partial);
                }
            }
        }finally{buffers.endBatch();}
    }

    private static SelfModel model(UUID owner){
        var info=Minecraft.getInstance().getConnection().getPlayerInfo(owner);
        boolean thin="slim".equals(info==null ? net.minecraft.client.resources.DefaultPlayerSkin.getSkinModelName(owner) : info.getModelName());
        if(thin){
            if(slim==null)slim=new SelfModel(true);
            return slim;
        }
        if(normal==null)normal=new SelfModel(false);
        return normal;
    }
}
