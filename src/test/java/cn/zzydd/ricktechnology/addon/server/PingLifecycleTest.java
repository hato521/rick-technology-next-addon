package cn.zzydd.ricktechnology.addon.server;

import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.portal.PortalPairService.OpenResult;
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
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/** Execute the actual callback wrapper without a game server. Reflection only constructs its private
 * shot fixture; it does not replace production methods or assert a complete Minecraft UI lifecycle.
 */
public final class PingLifecycleTest {
    private static ThreadLocal<SelectionService.Shot> active;
    private static Map<ItemStack,SelectionService.Shot> async;
    private record Fixture(ItemStack gun,SelectionService.Shot shot) {}
    @SuppressWarnings("unchecked")
    public static void main(String[] args)throws Exception {
        SharedConstants.tryDetectVersion();Bootstrap.bootStrap();
        var activeField=SelectionService.class.getDeclaredField("ACTIVE");activeField.setAccessible(true);
        var asyncField=SelectionService.class.getDeclaredField("ASYNC");asyncField.setAccessible(true);
        active=(ThreadLocal<SelectionService.Shot>)activeField.get(null);
        async=(Map<ItemStack,SelectionService.Shot>)asyncField.get(null);
        try {
            Fixture f=fixture();active.set(f.shot());
            assert SelectionService.open(f.gun(),ok->{throw new AssertionError();},cb->OpenResult.FAILED)==OpenResult.FAILED;
            assert f.shot().addonBlockReason==null&&async.isEmpty():"Native FAILED must not manufacture an addon veto";
            f=fixture();active.set(f.shot());
            assert SelectionService.open(f.gun(),ok->{throw new AssertionError();},cb->OpenResult.OPENED)==OpenResult.OPENED;
            assert f.shot().addonBlockReason==null&&async.isEmpty();
            nativeAsyncFailure(false);nativeAsyncFailure(true);
            f=fixture();active.set(f.shot());final Fixture syncVeto=f;
            SelectionService.open(f.gun(),ok->{throw new AssertionError();},cb->{
                SelectionService.pingCreationBlocked(new ItemStack(Items.STICK),"blocked");
                assert syncVeto.shot().addonBlockReason==null:"A different gun cannot own the veto";
                SelectionService.pingCreationBlocked(syncVeto.gun(),"unsafe_block");
                SelectionService.pingCreationBlocked(syncVeto.gun(),"failed");
                return OpenResult.FAILED;
            });
            assert f.shot().addonBlockReason.equals("unsafe_block")&&async.isEmpty();
            f=fixture();active.set(f.shot());final Fixture delayedVeto=f;
            var delayed=new AtomicReference<Consumer<Boolean>>();int[] calls={0};
            SelectionService.open(f.gun(),ok->{
                calls[0]++;assert !ok&&delayedVeto.shot().addonBlockReason.equals("unsafe_block");
                assert !delayedVeto.shot().failureNotified:"Original callback must run before our feedback";
            },cb->{delayed.set(cb);return OpenResult.PREPARING;});
            active.remove();SelectionService.pingCreationBlocked(f.gun(),"unsafe_block");delayed.get().accept(false);
            // This fixture's token has been superseded: no player/UI access or stale feedback is allowed.
            assert calls[0]==1&&!f.shot().failureNotified&&f.shot().addonBlockReason==null&&async.isEmpty();
            f=fixture();active.set(f.shot());RuntimeException failure=new RuntimeException("native open error");
            try{SelectionService.open(f.gun(),ok->{},cb->{throw failure;});throw new AssertionError();}
            catch(RuntimeException error){assert error==failure;}
            assert async.isEmpty():"Exception must release async association";
            verifyCaptureBoundary(PingService.class,"receive");
            verifyCaptureBoundary(PingPlacement.class,"initial");
            verifyOrientationScope();
            AsyncIntentTest.verify();
            cn.zzydd.ricktechnology.addon.portal.HeightCorrectionTest.verify();
        } finally {active.remove();async.clear();}
        String result="PASS ping lifecycle: native sync/async failure retains original feedback, addon-only veto reason, first cause and gun isolation, callback before addon feedback, superseded failure suppression, callback/open exceptions clean async state\n"
            +"PASS async intent: actual native identity ownership accepts hotbar/offhand moves and rejects copies; prefire still requires hand; continuation rejects panel changes, offline players and newer intents\n"
            +"PASS ping capture boundary: receive and initial-placement bytecode contain no geometry evaluation or chunk/block access\n"
            +"PASS orientation scope: native terminal normal survives point capture and deferred placement, actual mode/Y recorded in history, ordinary scopes unchanged, emergency preserves saved waypoint orientation\nPASS Y readiness: cold staging reads nothing; search after native terrain readiness, 10-second preparation excluded, bounded loaded terrain reads, native orientation retained, water unchanged, exemptions, disabled/reload-disabled searches and debug notices skip all world access";
        Files.writeString(Path.of("build/test-ping-lifecycle.result.txt"),result+"\n");System.out.println(result);
    }
    private static void nativeAsyncFailure(boolean callbackThrows)throws Exception {
        Fixture f=fixture();active.set(f.shot());var delayed=new AtomicReference<Consumer<Boolean>>();int[] calls={0};
        RuntimeException failure=new RuntimeException("original callback error");
        SelectionService.open(f.gun(),ok->{
            calls[0]++;assert !ok&&f.shot().addonBlockReason==null:"Native callback failure must keep native feedback";
            if(callbackThrows)throw failure;
        },cb->{delayed.set(cb);return OpenResult.PREPARING;});
        active.remove();assert async.get(f.gun())==f.shot();
        try{delayed.get().accept(false);assert !callbackThrows;}
        catch(RuntimeException error){assert callbackThrows&&error==failure;}
        assert calls[0]==1&&async.isEmpty()&&f.shot().addonBlockReason==null&&!f.shot().failureNotified;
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
    private static Fixture fixture()throws Exception {
        var service=new SelectionService(null);var gun=new ItemStack(Items.STICK);
        var dimension=new ResourceLocation("minecraft","overworld");
        var target=new PortalGunData.Target(0,64,0,dimension,false);
        var mark=new PingService.Mark(dimension,null,new PingPlacement.Seed(Vec3.ZERO,Vec3.ZERO,Direction.NORTH),1);
        var pendingClass=Class.forName(SelectionService.class.getName()+"$Pending");
        var pendingConstructor=pendingClass.getDeclaredConstructors()[0];pendingConstructor.setAccessible(true);
        Object pending=pendingConstructor.newInstance(null,null,gun,target,true,1,100L,1L,mark);
        var constructor=SelectionService.Shot.class.getDeclaredConstructors()[0];constructor.setAccessible(true);
        var stale=new SelectionBook.Token(new SelectionBook.Key(UUID.randomUUID(),0),1,0);
        return new Fixture(gun,(SelectionService.Shot)constructor.newInstance(service,stale,pending,null,target));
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
