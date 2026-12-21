package cn.zzydd.ricktechnology.addon.server;

import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.api.PortalFire;
import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle.Requested;
import net.minecraft.world.InteractionHand;
import cn.zzydd.mcmod.rick_technology.portal.PortalPlacementService.Placement;
import cn.zzydd.mcmod.rick_technology.portal.PortalStyle;
import cn.zzydd.mcmod.rick_technology.history.PortalHistoryEntry;
import cn.zzydd.mcmod.rick_technology.waypoint.PortalWaypoint;
import cn.zzydd.ricktechnology.addon.core.SelectionBook;
import cn.zzydd.ricktechnology.addon.portal.PingPlacement;
import cn.zzydd.ricktechnology.addon.portal.PortalHooks;
import net.minecraft.SharedConstants;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.*;
import java.nio.file.*;
import java.util.*;

/** Execute the actual intent and request boundaries with no world or network. */
public final class PingLifecycleTest {
    public static void main(String[] args)throws Exception {
        SharedConstants.tryDetectVersion();Bootstrap.bootStrap();
        verifySource();
        verifyCaptureBoundary(PingService.class,"receive");
        verifyCaptureBoundary(PingPlacement.class,"initial");
        verifyOrientationScope();
        AsyncIntentTest.verify();
        cn.zzydd.ricktechnology.addon.portal.HeightCorrectionTest.verify();
        String result="PASS ping lifecycle: only the winning source may supply a seed or veto, same-address replacements lose old metadata, deferred and repeated offers do not advance the choice, emergency wins, automatic only fills an empty selection\n"
            +"PASS async intent: actual native identity ownership accepts hotbar/offhand moves and rejects copies; prefire still requires hand; continuation rejects panel changes, offline players and newer intents\n"
            +"PASS ping capture boundary: receive and initial-placement bytecode contain no geometry evaluation or chunk/block access\n"
            +"PASS orientation scope: native terminal normal survives point capture and deferred placement, actual mode/Y recorded in history, ordinary scopes unchanged, emergency preserves saved waypoint orientation\nPASS Y readiness: cold staging reads nothing; search after native terrain readiness, 10-second preparation excluded, bounded loaded terrain reads, native orientation retained, water unchanged, exemptions, disabled/reload-disabled searches and debug notices skip all world access";
        Files.writeString(Path.of("build/test-ping-lifecycle.result.txt"),result+"\n");System.out.println(result);
    }

    @SuppressWarnings("unchecked")
    private static void verifySource()throws Exception {
        var field=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");field.setAccessible(true);
        var player=(AsyncIntentTest.Player)((sun.misc.Unsafe)field.get(null)).allocateInstance(AsyncIntentTest.Player.class);
        var gun=new ItemStack(Items.STICK);
        var dimension=new ResourceLocation("minecraft","overworld");
        var baseline=new PortalGunData.Target(0,64,0,dimension,false);
        var target=new PortalGunData.Target(1,65,1,dimension,false);
        var equal=new PortalGunData.Target(1,65,1,dimension,false);
        var mark=new PingService.Mark(dimension,null,
            new PingPlacement.Seed(new Vec3(1.2,65,1.7),Vec3.ZERO,Direction.NORTH),Long.MAX_VALUE,PortalFire.nextSequence());
        var pending=new SelectionService.Pending(null,null,gun,baseline,true,1,100L,mark.trace(),mark.sequence(),mark);
        var shot=new SelectionService.Shot(new SelectionService(null),
            new SelectionBook.Token(new SelectionBook.Key(player.getUUID(),0),0,0),pending,player,target);
        var intent=new PortalFire.Intent(player,gun,baseline);
        var hand=InteractionHand.MAIN_HAND;
        shot.offer(intent);
        intent.offer(PortalFire.Kind.AUTOMATIC,Long.MAX_VALUE,baseline);
        assert intent.target()==target;
        var route=new PortalFire.Route(intent,hand);
        assert !route.panel && route.source==shot;
        var other=new PortalFire.Intent(player,gun.copy(),baseline);
        shot.offer(other);
        assert new PortalFire.Route(other,hand).panel:"A different gun cannot consume the mark";
        Object newer=new Object();
        intent.offer(PortalFire.Kind.EXPLICIT,PortalFire.nextSequence(),equal,newer);
        shot.offer(intent);
        var winning=new PortalFire.Route(intent,hand);
        assert winning.source==newer && intent.target()==equal : "A late ping must not inherit a fresh timestamp";
        var foreign=new Requested(player,gun,null,equal,hand,false,null,winning,true);
        assert SelectionService.selected(foreign,equal)==null;
        var foreignScope=PortalHooks.opening(foreign,equal);
        assert !foreignScope.metadata.contains("ping") && foreignScope.boundEntity==null;
        assert !SelectionService.suppressNativeFailure(foreign.source);
        intent.offer(PortalFire.Kind.EMERGENCY,1,baseline,newer);
        intent.offer(PortalFire.Kind.EXPLICIT,Long.MAX_VALUE,target,shot);
        assert intent.emergency() && intent.target()==baseline;
        var request=new Requested(player,gun,null,target,hand,false,null,route,true);
        assert SelectionService.selected(request,target).pointPing()==mark;
        assert PortalHooks.opening(request,target).metadata.contains("ping");
        assert !PortalHooks.opening(request,baseline).metadata.contains("ping");
        assert SelectionService.selected(request,baseline)==null;
        var replaced=new Requested(player,gun,null,target,hand,false,null,route,false);
        assert SelectionService.selected(replaced,target)==null;
        var empty=new PortalFire.Intent(player,gun,null);
        empty.offer(PortalFire.Kind.AUTOMATIC,1,target);
        empty.offer(PortalFire.Kind.AUTOMATIC,2,baseline);
        assert empty.target()==target && !new PortalFire.Route(empty,hand).panel;
    }

    private static void verifyOrientationScope() {
        var dimension=new ResourceLocation("minecraft","overworld");
        var seed=new PingPlacement.Seed(new Vec3(-16.125,64.25,-1.5),Vec3.ZERO,Direction.WEST);
        var nativePlacement=new Placement(new Vec3(90.5,10.035,90.5),Direction.UP);
        assert PortalHooks.initialPlacement(nativePlacement)==nativePlacement;
        CompoundTag metadata=new CompoundTag();metadata.put("ping",PingPlacement.encode(seed));
        var scope=new PortalHooks.Scope(null,ItemStack.EMPTY,metadata);
        Placement deferred=PortalHooks.scoped(scope,()->PortalHooks.initialPlacement(nativePlacement));
        assert deferred.center().equals(seed.point())&&deferred.normal()==Direction.UP;
        assert PortalHooks.active()==null;
        // Async preparation retains its original Placement; the Seed's old facing cannot overwrite it.
        var restored=PingPlacement.initial(metadata.copy().getCompound("ping"),deferred);
        assert restored.equals(deferred);
        var verticalNative=new Placement(nativePlacement.center(),Direction.SOUTH);
        assert PortalHooks.scoped(scope,()->PortalHooks.initialPlacement(verticalNative)).normal()==Direction.SOUTH;
        var ordinary=new PortalHooks.Scope(null,ItemStack.EMPTY,new CompoundTag());
        assert PortalHooks.scoped(ordinary,()->PortalHooks.initialPlacement(nativePlacement))==nativePlacement;
        // Even conflicting legacy metadata cannot make an emergency shot use a stale ping placement.
        CompoundTag emergencyMeta=metadata.copy();emergencyMeta.putBoolean("emergency",true);
        var emergency=new PortalHooks.Scope(null,ItemStack.EMPTY,emergencyMeta);
        assert PortalHooks.scoped(emergency,()->PortalHooks.initialPlacement(nativePlacement))==nativePlacement;
        for(boolean horizontal:new boolean[]{false,true}) {
            var point=new Vec3(-15.5,64+(horizontal?.035:1.53),-.5);
            scope.correctedTarget=PingPlacement.target(point,dimension,horizontal);
            var target=scope.correctedTarget;
            assert target.horizontal()==horizontal&&target.x()==-16&&target.y()==64&&target.z()==-1:target;
            var old=new PortalHistoryEntry.Endpoint(10,20,30,dimension,!horizontal);
            var entry=new PortalHistoryEntry(UUID.randomUUID(),old,old,PortalStyle.GREEN,10);
            var history=PortalHooks.scoped(scope,()->PortalHooks.history(entry));
            assert history.source()==old&&history.destination().horizontal()==horizontal&&history.destination().y()==64;
            assert history.id().equals(entry.id())&&history.style()==entry.style()&&history.createdAt()==entry.createdAt();
            var pin=new PortalWaypoint(UUID.randomUUID(),"safe",1,2,3,dimension,horizontal,0,1);
            assert EmergencyService.target(pin).horizontal()==horizontal;
            assert EmergencyService.target(pin).y()==pin.y();
        }
    }
    private static void verifyCaptureBoundary(Class<?> type,String name)throws Exception {
        ClassNode node=new ClassNode();
        try(var stream=type.getResourceAsStream("/"+type.getName().replace('.','/')+".class")) {
            new ClassReader(Objects.requireNonNull(stream)).accept(node,0);
        }
        for(MethodNode method:node.methods)if(method.name.equals(name))for(var insn:method.instructions)
            if(insn instanceof MethodInsnNode call) {
                assert !(call.owner.equals(PingPlacement.class.getName().replace('.','/'))&&Set.of("loaded","resolve","preview").contains(call.name));
                assert !Set.of("getChunk","getChunkNow","getChunkSource","getChunkFuture","getBlockState","getFluidState","addRegionTicket").contains(call.name)
                    :"Capture must remain world-free: "+call.owner+"."+call.name;
            }
    }
}
