package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.weapon.PortalBullet;
import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.PlayMessages;

/** Native Forge spawn and vanilla motion/metadata codecs, with isolated world storage; no GPU. */
public final class SingleShotMotionTest {
    private static final class World extends ServerLevel {
        private World(){super(null,null,null,null,null,null,null,false,0,null,false,null);}
        @Override public int getMinBuildHeight(){return -64;}
        @Override public int getHeight(){return 384;}
        @Override public BlockState getBlockState(BlockPos position){return Blocks.AIR.defaultBlockState();}
    }
    public static void main(String[] args)throws Exception{
        SharedConstants.tryDetectVersion();Bootstrap.bootStrap();
        var field=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");field.setAccessible(true);
        var unsafe=(sun.misc.Unsafe)field.get(null);
        World server=(World)unsafe.allocateInstance(World.class),client=(World)unsafe.allocateInstance(World.class);
        var random=Level.class.getDeclaredField("random");random.setAccessible(true);
        random.set(server,net.minecraft.util.RandomSource.create(1));random.set(client,net.minecraft.util.RandomSource.create(2));
        var side=Level.class.getDeclaredField("isClientSide");side.setAccessible(true);side.setBoolean(client,true);
        @SuppressWarnings("unchecked") EntityType<PortalBullet> type=(EntityType<PortalBullet>)(Object)EntityType.ARROW;
        PortalBullet original=new PortalBullet(type,server),received=new PortalBullet(type,client);
        Vec3 velocity=new Vec3(1,-2,7.681145747868608); // Exactly speed 8, with a deliberately uneven pitch/yaw.
        original.setPos(.2,65,.7);original.setDeltaMovement(velocity);
        var constructor=PlayMessages.SpawnEntity.class.getDeclaredConstructor(Entity.class);constructor.setAccessible(true);
        var spawn=(PlayMessages.SpawnEntity)constructor.newInstance(original);
        FriendlyByteBuf buffer=new FriendlyByteBuf(Unpooled.buffer());
        try{
            PlayMessages.SpawnEntity.encode(spawn,buffer);var decoded=PlayMessages.SpawnEntity.decode(buffer);
            Vec3 truncated=new Vec3(decoded.getVelX()/8000.0,decoded.getVelY()/8000.0,decoded.getVelZ()/8000.0);
            assert Math.abs(truncated.z-3.9)<1e-8&&truncated.normalize().distanceTo(velocity.normalize())>.1:
                "Real Forge packet must reproduce the old per-axis clipping and wrong angle";
            received.lerpMotion(truncated.x,truncated.y,truncated.z);
            received.readSpawnData(decoded.getAdditionalData());
            assert received.getDeltaMovement().distanceTo(velocity)<1e-10:"Additional spawn data restores actual speed and angle";
            decoded.getAdditionalData().release();
        }finally{buffer.release();}
        for(Vec3 changed:new Vec3[]{new Vec3(0,-.15,7.76),new Vec3(-8,1,0),new Vec3(0,2,-8)}){
            original.setDeltaMovement(changed);
            buffer=new FriendlyByteBuf(Unpooled.buffer());
            try{
                new ClientboundSetEntityDataPacket(original.getId(),original.getEntityData().packDirty()).write(buffer);
                var data=new ClientboundSetEntityDataPacket(buffer);
                received.getEntityData().assignValues(data.packedItems());
                assert received.getDeltaMovement().distanceTo(changed)<1e-6:"Drag, reflections and portals sync without clipping";
            }finally{buffer.release();}
            var motion=new ClientboundSetEntityMotionPacket(original);
            received.lerpMotion(motion.getXa()/8000.0,motion.getYa()/8000.0,motion.getZa()/8000.0);
            assert received.getDeltaMovement().distanceTo(changed)<1e-6:"Later clipped motion packet cannot overwrite full velocity";
        }
        received.xo=.2;received.yo=65;received.zo=.7;received.setPos(1.2,63,8.381145747868608);
        Vec3 light=PortalBulletRenderer.lightSegment(received,.5F);
        assert light.distanceTo(velocity.scale(.425))<1e-7:"Entity light ends on interpolated traveled segment, not future velocity or target feet";
        assert PortalBulletRenderer.lightSegment(received,0).lengthSqr()==0:"No long tail behind the spawn muzzle";
        received.lerpTo(1000,70,-300,90,0,3,true);
        assert PortalBulletRenderer.lightSegment(received,.5F).lengthSqr()==0:"Portal/correction jump cannot draw a connecting line";
        System.out.println("PASS single-shot motion: real Forge 3.9-axis clipping reproduced; exact spawn velocity and native metadata roundtrip preserve 8-block motion, drag/reflection/portal vectors; clipped vanilla updates cannot overwrite; one original entity light bounded to interpolated traveled segment, no spawn/portal bridge. No sockets or GPU claim.");
    }
}
