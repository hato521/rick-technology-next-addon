package cn.zzydd.ricktechnology.addon.holiday.halloween;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.holiday.Holiday;
import cn.zzydd.ricktechnology.addon.holiday.Holidays;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.util.UUID;
import static cn.zzydd.ricktechnology.addon.holiday.halloween.VisitFrame.Act;

/** A short, bounded recording followed by an independent performance. No fake Player enters the world. */
final class Visit {
    private static final int DELAY=44, REPLAY=62;
    private record Pose(Vec3 pos,float yaw,float pitch,boolean crouch,boolean air) {
        static Pose of(ServerPlayer p) {
            return new Pose(p.position(),p.getYRot(),p.getXRot(),p.isCrouching(),!p.onGround()&&Math.abs(p.getDeltaMovement().y)>.09);
        }
    }

    private final ServerLevel world;
    private final UUID owner;
    private final long token;
    private final int year,life;
    private final boolean first,lead;
    private final Vec3 exit;
    private final Pose[] trail=new Pose[REPLAY];
    private int age=-DELAY;
    private Vec3 pos,glance,from,to;
    private float yaw,pitch,head,step,stride;
    private boolean crouch,air,started;
    private Act act=Act.FOLLOW;

    Visit(ServerPlayer p,int year,boolean first,Vec3 exit) {
        this.year=year;this.first=first;this.exit=exit;
        world=p.serverLevel();owner=p.getUUID();token=Holidays.token(p.server,Holiday.HALLOWEEN);
        life=160+p.getRandom().nextInt(81);
        lead=p.getRandom().nextInt(16)==0;
        pos=p.position();yaw=p.getYRot();
    }

    boolean advance(ServerPlayer p) {
        if(world!=p.level()||token!=Holidays.token(p.server,Holiday.HALLOWEEN)||age>=life
            ||pos.distanceToSqr(p.position())>32*32)return false;
        int record=age+DELAY;
        if(record<REPLAY)trail[record]=Pose.of(p);
        if(age<0){age++;return true;}

        Vec3 prev=pos;
        if(age<REPLAY) {
            Pose q=trail[age];
            if(q.pos.distanceToSqr(pos)<4 && clear(q.pos))pos=q.pos;
            yaw=q.yaw; pitch=q.pitch; crouch=q.crouch; air=q.air;
            if(!started){
                // Never spend the once-per-season encounter for a solid or occupied exit.
                if(pos.distanceToSqr(p.position())<1.15 || !clear(pos)){
                    Vec3 beside=side(p);
                    if(beside==null)return false;
                    pos=beside;
                }
                started=true; prev=pos;
                VisitHistory.forPlayer(p).shown(owner,year,p.server.overworld().getGameTime());
                Diagnostics.debug("HALLOWEEN_VISIT","owner",owner,"year",year,"first",first,"lead",lead,"life",life);
            }
            // If the player stayed in the doorway, keep a personal space between the silhouettes.
            if(pos.distanceToSqr(p.position())<.64 && clear(prev))pos=prev;
        } else {
            if(age==REPLAY)choose(p);
            act(p);
        }
        if(!clear(pos))return false;
        double dist=pos.subtract(prev).horizontalDistance();
        step+=(float)Math.min(dist,.45)*4.7f;
        stride=Mth.lerp(.45f,stride,(float)Math.min(1,dist*4));
        if((age&1)==0)send(act);
        age++;
        return true;
    }

    private void choose(ServerPlayer p) {
        from=pos; to=pos;
        air=false;crouch=false;
        glance=exit;
        double nearest=10*10;
        for(ServerPlayer other:world.players()) {
            if(other==p || !Visitors.visible(other))continue;
            double d=pos.distanceToSqr(other.position());
            // Don't raycast past the local loaded area while choosing a greeting.
            if(d<nearest && p.distanceToSqr(other)<100 && world.hasChunksAt(p.blockPosition().offset(-11,-11,-11),
                    p.blockPosition().offset(11,11,11)) && p.hasLineOfSight(other)){
                nearest=d;glance=other.getEyePosition();
            }
        }
        // A different choice, never a prediction. Occasionally the other self heads for the exit first.
        Vec3 offset=exit.subtract(pos).multiply(1,0,1);
        if(lead && offset.length()>1.2){
            Vec3 near=pos.add(offset.normalize().scale(Math.min(2.6,offset.length()-.65)));
            if(route(pos,near))to=near;
        }
        if(to.equals(pos)){
            Vec3 beside=side(p);
            if(beside!=null)to=beside;
        }
    }

    private void act(ServerPlayer p) {
        int t=age-REPLAY;
        float f=Mth.clamp((t-9)/20f,0,1);
        pos=from.lerp(to,f*f*(3-2*f));
        boolean friend=glance!=exit;
        Vec3 focus=p.getEyePosition();
        act=Act.CURIOUS;
        if(t<29){
            focus=to.equals(from)?exit:to.add(0,1.55,0);
            act=Act.WAIT;
        }else if(t<60){
            focus=glance;
            act=lead?Act.CHECK:friend?Act.GREET:Act.WAIT;
        }else if(age>=life-32){
            act=lead?Act.BECKON:Act.WAVE;
        }else if(t<84){
            act=lead?Act.BECKON:Act.CURIOUS;
        }else if(t<108){
            act=Act.CHECK;
        }
        Vec3 delta=focus.subtract(pos.add(0,1.55,0));
        float desired=(float)Math.toDegrees(Math.atan2(-delta.x,delta.z));
        yaw=Mth.approachDegrees(yaw,desired,8f);
        head=Mth.clamp(Mth.wrapDegrees(desired-yaw),-60,60);
        pitch=Mth.approach(pitch,act==Act.CHECK?38:Mth.clamp((float)-Math.toDegrees(Math.atan2(delta.y,delta.horizontalDistance())),-45,45),5f);
        crouch=act==Act.CURIOUS && t>69 && t<78;
    }

    private Vec3 side(ServerPlayer p){
        Vec3 right=Vec3.directionFromRotation(0,yaw+90);
        for(double d:new double[]{1.35,-1.35, .9,-.9}){
            Vec3 q=pos.add(right.scale(d));
            if(q.distanceToSqr(p.position())>1.0 && route(pos,q))return q;
        }
        return null;
    }

    private boolean route(Vec3 a,Vec3 b) {
        for(int i=1;i<=6;i++){
            Vec3 v=a.lerp(b,i/6d);
            if(!clear(v)||world.noCollision(box(v).move(0,-.28,0)))return false;
        }
        return true;
    }

    private AABB box(Vec3 v){return new AABB(v.x-.29,v.y+.01,v.z-.29,v.x+.29,v.y+1.79,v.z+.29);}
    private boolean clear(Vec3 v){
        BlockPos b=BlockPos.containing(v);
        return world.hasChunksAt(b.offset(-2,-1,-2),b.offset(2,2,2))&&world.getWorldBorder().isWithinBounds(b)
            &&world.noCollision(box(v));
    }

    void close(){if(started)send(Act.END);}

    // A fresh full pose every two ticks also admits observers who walk up mid-scene.
    private void send(Act action) {
        var frame=new VisitFrame(token,world.dimension().location(),owner,pos,yaw,pitch,head,step,stride,crouch,air,age,life,action);
        for(ServerPlayer observer:world.players()){
            if(observer.position().distanceToSqr(pos)<=40*40 || observer.getUUID().equals(owner))
                AddonNetwork.send(observer,frame);
        }
    }
}
