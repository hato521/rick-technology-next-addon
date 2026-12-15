package cn.zzydd.ricktechnology.addon.weapon;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.holiday.Holiday;
import cn.zzydd.ricktechnology.addon.holiday.Holidays;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import cn.zzydd.ricktechnology.addon.phase.VoidState;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** Successful, physical single and blast shots only. The server supplies the entire impulse.
 * A player movement packet contains a displacement, not the shooter's velocity. Replacing
 * client velocity with ServerPlayer.getDeltaMovement() would erase an ongoing fall. */
public final class SpringRecoil {
    private SpringRecoil() {}

    public record Payload(int entity,ResourceLocation dimension,Vec3 impulse,boolean blast) {
        public void write(FriendlyByteBuf buffer) {
            buffer.writeVarInt(entity);
            buffer.writeResourceLocation(dimension);
            buffer.writeDouble(impulse.x).writeDouble(impulse.y).writeDouble(impulse.z);
            buffer.writeBoolean(blast);
        }
        public static Payload read(FriendlyByteBuf buffer) {
            int id=buffer.readVarInt();
            var dimension=buffer.readResourceLocation();
            Vec3 impulse=new Vec3(buffer.readDouble(),buffer.readDouble(),buffer.readDouble());
            boolean blast=buffer.readBoolean();
            if(!Double.isFinite(impulse.lengthSqr())||impulse.lengthSqr()>1.701)
                throw new IllegalArgumentException("Invalid spring impulse");
            return new Payload(id,dimension,impulse,blast);
        }
    }

    /** SpringFallMixin stores only the bounded, unconfirmed brake on this particular player. */
    public interface Brake {
        void rtaddon$springBrake(double upward);
        boolean rtaddon$consumeSpringLift();
    }

    public static boolean airborne(Player player) {
        return player.isAlive()&&!player.isSpectator()&&!player.onGround()&&!player.isPassenger()
                &&!player.getAbilities().flying&&!player.isFallFlying()&&!player.isSwimming()
                &&!player.isInWaterOrBubble()&&!player.isInLava()&&!player.onClimbable()&&!VoidState.active(player);
    }

    static void shot(ServerPlayer player,boolean blast) {
        if(!Holidays.active(player.server,Holiday.SPRING)||!airborne(player))return;
        // Use the sight direction, not the offset muzzle's ballistic compensation at close range.
        Vec3 impulse=player.getLookAngle().normalize().scale(blast?-1.30:-.90);
        if(impulse.y>0 && player instanceof Brake brake)brake.rtaddon$springBrake(impulse.y);
        AddonNetwork.send(player,new Payload(player.getId(),player.level().dimension().location(),impulse,blast));
        Diagnostics.debug("SPRING_RECOIL","owner",player.getUUID(),"blast",blast,"up",impulse.y);
    }

    public static Vec3 apply(Vec3 velocity,Vec3 impulse,boolean blast) {
        // Cap only the new upward gain. External launch effects can already be faster.
        double gain=impulse.y>0?Math.min(impulse.y,Math.max(0,(blast?.96:.75)-velocity.y)):impulse.y;
        return velocity.add(impulse.x,gain,impulse.z);
    }

    public static float fallAfterBrake(float accumulated,double before,double after) {
        if(before>=0||after<=before)return accumulated;
        return after>=0?0:(float)(accumulated*(after/before));
    }
}
