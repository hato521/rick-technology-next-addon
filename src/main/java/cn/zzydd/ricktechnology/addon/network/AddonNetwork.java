/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code core/Availability.java}、{@code portal/EmergencyFall.java}、{@code RickTechnologyAddon.java}
 * {@code server/ServerRuntime.java}、{@code network/TargetRow.java}、{@code upgrade/UpgradeMenu.java}
 * {@code phase/VoidPhase.java}、{@code weapon/PortalBullet.java}
 * {@code weapon/WeaponService.java}、{@code client/WeaponVisuals.java}、{@code client/BeamVisualCache.java}
 * {@code server/FailureFeedback.java}、{@code client/FailureSmoke.java}：20tick统一反馈及16格发送范围。
 * 反向引用（改接口/语义时同步核对）：
 * {@code emergency/AftermathEffects.java}、{@code interaction/BindingInteractions.java}
 * {@code client/BindingNotices.java}、{@code client/ClientAftermath.java}
 * {@code client/ClientEmergencyState.java}、{@code client/ClientEvents.java}
 * {@code client/ClientTargetState.java}、{@code client/ClientVoidState.java}
 * {@code client/EmergencyControls.java}、{@code server/EmergencyService.java}
 * {@code server/HeightFeedback.java}、{@code upgrade/ModuleClock.java}、{@code client/PinButton.java}
 * {@code RickTechnologyAddon.java}、{@code server/SelectionService.java}、{@code server/ServerRuntime.java}
 * {@code client/TargetScreen.java}、{@code client/UpgradeControls.java}、{@code phase/VoidEvents.java}
 * {@code phase/VoidPhase.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */

package cn.zzydd.ricktechnology.addon.network;

import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.prime.PrimeInvitation;
import cn.zzydd.ricktechnology.addon.phase.PhaseSpeedSample;
import cn.zzydd.ricktechnology.addon.core.Availability;
import cn.zzydd.ricktechnology.addon.server.ServerRuntime;
import cn.zzydd.ricktechnology.addon.portal.EmergencyFall;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;
import java.util.*;
import java.lang.ref.WeakReference;
import java.util.function.*;

/** Wire-only layer. Every message has a direction, bounds, and main-thread dispatch. */
public final class AddonNetwork {
    // 56 is an owner-only speed clock. Older clients predict the fixed slowdown.
    public static final String PROTOCOL = "51";
    public record CitadelAvailability(boolean open) {}
    private static SimpleChannel channel;
    private static Consumer<Object> clientReceiver = ignored -> {};
    private record BeamSubscription(WeakReference<ServerPlayer> owner,Set<UUID> viewers){}
    // Weak server/owner keys avoid keeping an integrated world alive; explicit stops remove sessions.
    private static final Map<MinecraftServer,Map<UUID,BeamSubscription>> BEAM_VIEWERS=new WeakHashMap<>();
    public record Bind(UUID entityId) {}
    public record Unbind(UUID bindingId) {}
    public record Select(UUID bindingId, int hand, long requestId) {}
    public record Cancel(int hand, long requestId) {}
    public record ListRequest() {}
    public record Snapshot(List<TargetRow> rows) {}
    public record Reply(int hand, long requestId, String state, String reason) {}
    public enum BindRejection { LIMIT, INVALID_TARGET, NO_GUN, SELF, TOO_FAR }
    public record BindingRejected(BindRejection reason,int limit) {}

    public record EmergencyFire(EmergencyFall.Input snapshot) {}
    public record Pin(UUID id) {}
    public record PinRequest() {}
    public record PinState(UUID id) {}
    public record Notice(String reason) {}
    public record OpenUpgrades(int containerId,int hand) {}
    public record ModuleRefilled(int added) {}
    public record AftermathSync(List<ResourceLocation> effects) { public AftermathSync { effects=List.copyOf(effects); } }
    public record VoidToggle(boolean pressed) {}
    public record VoidBinding(boolean bound) {}
    public record VoidSync(UUID player,byte mode,int depth,boolean breaking,long edgeTick,float from) {
        public VoidSync(UUID player,byte mode,int depth,boolean breaking){this(player,mode,depth,breaking,-1,mode==0?0:1);}
    }
    public record PhaseOpacity(int percent) {}
    public record GunThermal(UUID gun,int hand,long sampleTick,long debt,long period,int capacity,long lockTicks,int cooling){
        public GunThermal(UUID gun,int hand,long sampleTick,long debt,long period,int capacity,long lockTicks){
            this(gun,hand,sampleTick,debt,period,capacity,lockTicks,capacity);
        }
        public GunThermal{
            if(hand<0||hand>1||period<1||capacity<1||period>Long.MAX_VALUE/100/(capacity+1L)||
                    debt<0||debt>period*(capacity+1L)||lockTicks<0||cooling<1||cooling>5_000_000)throw new IllegalArgumentException("Invalid gun thermal snapshot");
        }
    }
    public record GunPingHint(int milliseconds){}
    public record WeaponAttack(boolean pressed,int hand,int mode) {}
    public record PanelWeaponToggle(int menuId,int hand) {}
    public record WeaponMode(int menuId,int hand,int direction,long window) {
        public WeaponMode(int menuId,int hand,int direction) {
            this(menuId,hand,direction,cn.zzydd.ricktechnology.addon.holiday.Holidays.aprilToken());
        }
    }
    /** Server decisions only. The client never infers a cue from gun display refreshes. */
    public enum OwnerCue {
        REENTRY, RESCUE, REFLEX, FULL_HEAT;
        public void notifyOwner(ServerPlayer player) {
            if (channel == null) return;
            send(player, this);
            cn.zzydd.ricktechnology.addon.Diagnostics.debug("OWNER_CUE","owner",player.getUUID(),"cue",this,
                    "tick",player.server.overworld().getGameTime());
        }
    }
    public record WeaponFiring(UUID owner,boolean active){}
    /** FailureFeedback authorizes this once per 20 ticks; no client failure/teleport decision. */
    public record PortalFailure(UUID owner,UUID gun,ResourceLocation dimension,Vec3 point,int hand,boolean yellow){
        public PortalFailure{
            Objects.requireNonNull(owner);Objects.requireNonNull(gun);Objects.requireNonNull(dimension);Objects.requireNonNull(point);
            if(hand<0||hand>1||!Double.isFinite(point.x)||!Double.isFinite(point.y)||!Double.isFinite(point.z))
                throw new IllegalArgumentException("Invalid failure feedback");
        }
        public void write(FriendlyByteBuf b){
            b.writeUUID(owner);b.writeUUID(gun);b.writeResourceLocation(dimension);
            b.writeDouble(point.x);b.writeDouble(point.y);b.writeDouble(point.z);b.writeByte(hand);b.writeBoolean(yellow);
        }
        public static PortalFailure read(FriendlyByteBuf b){
            return new PortalFailure(b.readUUID(),b.readUUID(),b.readResourceLocation(),
                new Vec3(b.readDouble(),b.readDouble(),b.readDouble()),readHand(b),b.readBoolean());
        }
    }
    public record WeaponImpact(ResourceLocation dimension,Vec3 point){
        public WeaponImpact{
            Objects.requireNonNull(dimension);Objects.requireNonNull(point);
            if(!Double.isFinite(point.x)||!Double.isFinite(point.y)||!Double.isFinite(point.z))
                throw new IllegalArgumentException("Invalid impact feedback");
        }
        public void write(FriendlyByteBuf b){b.writeResourceLocation(dimension);b.writeDouble(point.x);b.writeDouble(point.y);b.writeDouble(point.z);}
        public static WeaponImpact read(FriendlyByteBuf b){return new WeaponImpact(b.readResourceLocation(),new Vec3(b.readDouble(),b.readDouble(),b.readDouble()));}
    }
    /** Accepted server shot only; this packet never asks the client to simulate damage. */
    public record WeaponFired(UUID owner,ResourceLocation dimension,Vec3 muzzle,int mode,int hand,boolean yellow){
        public WeaponFired{
            Objects.requireNonNull(owner);Objects.requireNonNull(dimension);Objects.requireNonNull(muzzle);
            if(!Double.isFinite(muzzle.x)||!Double.isFinite(muzzle.y)||!Double.isFinite(muzzle.z)
                ||mode<0||mode>2||hand<0||hand>1)throw new IllegalArgumentException("Invalid firing feedback");
        }
        public void write(FriendlyByteBuf b){
            b.writeUUID(owner);b.writeResourceLocation(dimension);
            b.writeDouble(muzzle.x);b.writeDouble(muzzle.y);b.writeDouble(muzzle.z);
            b.writeByte(mode);b.writeByte(hand);b.writeBoolean(yellow);
        }
        public static WeaponFired read(FriendlyByteBuf b){
            return new WeaponFired(b.readUUID(),b.readResourceLocation(),new Vec3(b.readDouble(),b.readDouble(),b.readDouble()),
                countByte(b,2),readHand(b),b.readBoolean());
        }
    }
    public record BeamSegment(ResourceLocation dimension,Vec3 start,Vec3 end) {
        public BeamSegment {
            Objects.requireNonNull(dimension);Objects.requireNonNull(start);Objects.requireNonNull(end);
            if(!finite(start)||!finite(end)||start.distanceToSqr(end)>30*30+1e-6)
                throw new IllegalArgumentException("Invalid laser segment");
        }
        private static boolean finite(Vec3 value){return Double.isFinite(value.x)&&Double.isFinite(value.y)&&Double.isFinite(value.z);}
        public double length(){return start.distanceTo(end);}
        boolean near(Vec3 point){double radius=96+length()*.5;return start.lerp(end,.5).distanceToSqr(point)<=radius*radius;}
    }
    /** One atomic path update, including every same-world re-entry; portal gaps do not consume range. */
    public record WeaponBeam(UUID owner,List<BeamSegment> segments,int stage,int hitCount) {
        public WeaponBeam {
            Objects.requireNonNull(owner);segments=List.copyOf(segments);
            if(segments.size()>9||stage< -1||stage>6||hitCount<0||hitCount>3
                ||(stage<0&&(!segments.isEmpty()||hitCount!=0)))throw new IllegalArgumentException("Invalid laser packet range");
            double length=0;for(BeamSegment segment:segments)length+=segment.length();
            if(length>30+1e-6)throw new IllegalArgumentException("Laser path exceeds 30 blocks");
        }
        public void write(FriendlyByteBuf buffer){
            buffer.writeUUID(owner);buffer.writeByte(stage);buffer.writeByte(hitCount);buffer.writeVarInt(segments.size());
            for(BeamSegment segment:segments){
                buffer.writeResourceLocation(segment.dimension());
                buffer.writeDouble(segment.start().x);buffer.writeDouble(segment.start().y);buffer.writeDouble(segment.start().z);
                buffer.writeDouble(segment.end().x);buffer.writeDouble(segment.end().y);buffer.writeDouble(segment.end().z);
            }
        }
        public static WeaponBeam read(FriendlyByteBuf buffer){
            UUID owner=buffer.readUUID();int stage=buffer.readByte(),hits=countByte(buffer,3),size=count(buffer,9);
            List<BeamSegment> segments=new ArrayList<>(size);
            for(int i=0;i<size;i++)segments.add(new BeamSegment(buffer.readResourceLocation(),
                new Vec3(buffer.readDouble(),buffer.readDouble(),buffer.readDouble()),
                new Vec3(buffer.readDouble(),buffer.readDouble(),buffer.readDouble())));
            return new WeaponBeam(owner,segments,stage,hits);
        }
    }
    /** One real same-dimension flight segment; no entity ID is needed after an immediate impact. */
    public record WeaponTrace(ResourceLocation dimension,double fromX,double fromY,double fromZ,double toX,double toY,double toZ,boolean yellow) {
        public WeaponTrace(ResourceLocation dimension,double fromX,double fromY,double fromZ,double toX,double toY,double toZ){
            this(dimension,fromX,fromY,fromZ,toX,toY,toZ,true);
        }
        public WeaponTrace {
            Objects.requireNonNull(dimension);
            if(!validSegment(fromX,fromY,fromZ,toX,toY,toZ))
                throw new IllegalArgumentException("Invalid single-shot movement segment");
        }
        private static boolean validSegment(double fromX,double fromY,double fromZ,double toX,double toY,double toZ){
            double dx=toX-fromX,dy=toY-fromY,dz=toZ-fromZ,lengthSqr=dx*dx+dy*dy+dz*dz;
            return Double.isFinite(fromX)&&Double.isFinite(fromY)&&Double.isFinite(fromZ)
                &&Double.isFinite(toX)&&Double.isFinite(toY)&&Double.isFinite(toZ)
                &&lengthSqr>=1e-12&&lengthSqr<=32*32+1e-6;
        }
        public Vec3 from(){return new Vec3(fromX,fromY,fromZ);}
        public Vec3 to(){return new Vec3(toX,toY,toZ);}
        public void write(FriendlyByteBuf buffer){
            buffer.writeResourceLocation(dimension);
            buffer.writeDouble(fromX);buffer.writeDouble(fromY);buffer.writeDouble(fromZ);
            buffer.writeDouble(toX);buffer.writeDouble(toY);buffer.writeDouble(toZ);
            buffer.writeBoolean(yellow);
        }
        public static WeaponTrace read(FriendlyByteBuf buffer){
            return new WeaponTrace(buffer.readResourceLocation(),buffer.readDouble(),buffer.readDouble(),buffer.readDouble(),
                buffer.readDouble(),buffer.readDouble(),buffer.readDouble(),buffer.readBoolean());
        }
    }
    private AddonNetwork() {}
    public static void setClientReceiver(Consumer<Object> receiver) { clientReceiver = receiver; }
    public static void initialize() {
        channel = NetworkRegistry.newSimpleChannel(new ResourceLocation(RickTechnologyAddon.ID, "entity_target"),
            () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);
        register(0, Bind.class, (p,b) -> b.writeUUID(p.entityId()), b -> new Bind(b.readUUID()),
            NetworkDirection.PLAY_TO_SERVER, (p,s) -> ServerRuntime.get(s.server).bind(s, p.entityId()));
        register(1, Unbind.class, (p,b) -> b.writeUUID(p.bindingId()), b -> new Unbind(b.readUUID()),
            NetworkDirection.PLAY_TO_SERVER, (p,s) -> ServerRuntime.get(s.server).unbind(s, p.bindingId()));
        register(2, Select.class, (p,b) -> { b.writeUUID(p.bindingId()); b.writeByte(p.hand()); b.writeLong(p.requestId()); },
            b -> new Select(b.readUUID(), readHand(b), b.readLong()), NetworkDirection.PLAY_TO_SERVER,
            (p,s) -> ServerRuntime.get(s.server).selections.select(s,p));
        register(3, Cancel.class, (p,b) -> { b.writeByte(p.hand()); b.writeLong(p.requestId()); },
            b -> new Cancel(readHand(b),b.readLong()), NetworkDirection.PLAY_TO_SERVER,
            (p,s) -> ServerRuntime.get(s.server).selections.cancelRequest(s,p));
        register(4, ListRequest.class, (p,b) -> {}, b -> new ListRequest(), NetworkDirection.PLAY_TO_SERVER,
            (p,s) -> ServerRuntime.get(s.server).requestList(s));
        register(5, Snapshot.class, AddonNetwork::writeSnapshot, AddonNetwork::readSnapshot,
            NetworkDirection.PLAY_TO_CLIENT, (p,s) -> clientReceiver.accept(p));
        register(6, Reply.class, (p,b) -> {
            b.writeByte(p.hand()); b.writeLong(p.requestId()); b.writeUtf(p.state(),32); b.writeUtf(p.reason(),128);
        }, b -> new Reply(readHand(b),b.readLong(),b.readUtf(32),b.readUtf(128)),
            NetworkDirection.PLAY_TO_CLIENT, (p,s) -> clientReceiver.accept(p));
        register(7, BindingRejected.class, (p,b) -> { b.writeEnum(p.reason());b.writeVarInt(p.limit()); },
            b -> new BindingRejected(b.readEnum(BindRejection.class),count(b,256)),
            NetworkDirection.PLAY_TO_CLIENT, (p,s) -> clientReceiver.accept(p));
        register(8,EmergencyFire.class,(p,b)->p.snapshot().write(b),b->new EmergencyFire(EmergencyFall.Input.read(b)),NetworkDirection.PLAY_TO_SERVER,
            (p,s)->ServerRuntime.get(s.server).emergency.fire(s,p.snapshot()));
        register(9,Pin.class,(p,b)->b.writeUUID(p.id()),b->new Pin(b.readUUID()),NetworkDirection.PLAY_TO_SERVER,
            (p,s)->ServerRuntime.get(s.server).emergency.pin(s,p.id()));
        register(10,PinRequest.class,(p,b)->{},b->new PinRequest(),NetworkDirection.PLAY_TO_SERVER,
            (p,s)->ServerRuntime.get(s.server).emergency.sync(s));
        register(11,PinState.class,(p,b)->{b.writeBoolean(p.id()!=null);if(p.id()!=null)b.writeUUID(p.id());},
            b->new PinState(b.readBoolean()?b.readUUID():null),NetworkDirection.PLAY_TO_CLIENT,(p,s)->clientReceiver.accept(p));
        register(12,Notice.class,(p,b)->b.writeUtf(p.reason(),48),b->new Notice(b.readUtf(48)),
            NetworkDirection.PLAY_TO_CLIENT,(p,s)->clientReceiver.accept(p));
        register(13,OpenUpgrades.class,(p,b)->{b.writeVarInt(p.containerId());b.writeByte(p.hand());},
            b->new OpenUpgrades(count(b,255),readHand(b)),NetworkDirection.PLAY_TO_SERVER,
            (p,s)->cn.zzydd.ricktechnology.addon.upgrade.UpgradeMenu.open(s,p.containerId(),p.hand()));
        register(14,ModuleRefilled.class,(p,b)->b.writeVarInt(p.added()),b->new ModuleRefilled(count(b,1000000)),
            NetworkDirection.PLAY_TO_CLIENT,(p,s)->clientReceiver.accept(p));
        register(15,VoidToggle.class,(p,b)->b.writeBoolean(p.pressed()),b->new VoidToggle(b.readBoolean()),NetworkDirection.PLAY_TO_SERVER,
            (p,s)->cn.zzydd.ricktechnology.addon.phase.VoidPhase.input(s,p.pressed()));
        register(16,VoidSync.class,(p,b)->{b.writeUUID(p.player());b.writeByte(p.mode());b.writeByte(p.depth());b.writeBoolean(p.breaking());b.writeLong(p.edgeTick());b.writeByte(Math.round(255*p.from()));},
            b->new VoidSync(b.readUUID(),(byte)countByte(b,1),Math.max(1,countByte(b,30)),b.readBoolean(),b.readLong(),b.readUnsignedByte()/255f),NetworkDirection.PLAY_TO_CLIENT,(p,s)->clientReceiver.accept(p));
        register(33,PhaseOpacity.class,(p,b)->b.writeByte(p.percent()),b->new PhaseOpacity(countByte(b,50)),NetworkDirection.PLAY_TO_CLIENT,(p,s)->clientReceiver.accept(p));
        register(34,GunPingHint.class,(p,b)->b.writeVarInt(p.milliseconds()),b->new GunPingHint(Math.max(0,b.readVarInt())),NetworkDirection.PLAY_TO_CLIENT,(p,s)->clientReceiver.accept(p));
        register(35,GunThermal.class,(p,b)->{b.writeUUID(p.gun());b.writeByte(p.hand());b.writeVarLong(p.sampleTick());b.writeVarLong(p.debt());b.writeVarLong(p.period());b.writeVarInt(p.capacity());b.writeVarLong(p.lockTicks());b.writeVarInt(p.cooling());},
            b->new GunThermal(b.readUUID(),countByte(b,1),b.readVarLong(),b.readVarLong(),b.readVarLong(),b.readVarInt(),b.readVarLong(),b.readVarInt()),NetworkDirection.PLAY_TO_CLIENT,(p,s)->clientReceiver.accept(p));
        register(17,VoidBinding.class,(p,b)->b.writeBoolean(p.bound()),b->new VoidBinding(b.readBoolean()),NetworkDirection.PLAY_TO_SERVER,
            (p,s)->cn.zzydd.ricktechnology.addon.phase.VoidPhase.binding(s,p.bound()));
        // Linked to AftermathEffects / ClientAftermath; bounded display provenance, no client authority.
        register(18,AftermathSync.class,(p,b)->{b.writeVarInt(p.effects().size());for(var id:p.effects())b.writeResourceLocation(id);},
            b->{int n=count(b,64);List<ResourceLocation> ids=new ArrayList<>();for(int i=0;i<n;i++)ids.add(b.readResourceLocation());return new AftermathSync(ids);},
            NetworkDirection.PLAY_TO_CLIENT,(p,s)->clientReceiver.accept(p));
        register(19,WeaponAttack.class,(p,b)->{b.writeBoolean(p.pressed());b.writeByte(p.hand());b.writeByte(p.mode());},
            b->new WeaponAttack(b.readBoolean(),readHand(b),countByte(b,cn.zzydd.ricktechnology.addon.weapon.WeaponMode.COUNT-1)),NetworkDirection.PLAY_TO_SERVER,
            (p,s)->cn.zzydd.ricktechnology.addon.weapon.WeaponService.trigger(s,p.pressed(),p.hand(),p.mode()));
        register(20,WeaponMode.class,(p,b)->{b.writeVarInt(p.menuId());b.writeByte(p.hand());b.writeByte(p.direction());b.writeLong(p.window());},
            b->new WeaponMode(count(b,255),readHand(b),b.readByte(),b.readLong()),NetworkDirection.PLAY_TO_SERVER,
            (p,s)->{
                if(p.direction()>=-1 && p.direction()<=1 && p.window()==cn.zzydd.ricktechnology.addon.holiday.Holidays.aprilToken())
                    cn.zzydd.ricktechnology.addon.weapon.WeaponService.cycle(s,p.menuId(),p.hand(),p.direction());
            });
        register(21,WeaponBeam.class,WeaponBeam::write,WeaponBeam::read,
            NetworkDirection.PLAY_TO_CLIENT,(p,s)->clientReceiver.accept(p));
        register(22,WeaponTrace.class,WeaponTrace::write,WeaponTrace::read,
            NetworkDirection.PLAY_TO_CLIENT,(p,s)->clientReceiver.accept(p));
        register(23,WeaponFired.class,WeaponFired::write,WeaponFired::read,
            NetworkDirection.PLAY_TO_CLIENT,(p,s)->clientReceiver.accept(p));
        register(24,WeaponFiring.class,(p,b)->{b.writeUUID(p.owner());b.writeBoolean(p.active());},
            b->new WeaponFiring(b.readUUID(),b.readBoolean()),NetworkDirection.PLAY_TO_CLIENT,(p,s)->clientReceiver.accept(p));
        register(25,WeaponImpact.class,WeaponImpact::write,WeaponImpact::read,
            NetworkDirection.PLAY_TO_CLIENT,(p,s)->clientReceiver.accept(p));
        // Linked to server/FailureFeedback and client/FailureSmoke: cosmetic only, server to client.
        register(26,PortalFailure.class,PortalFailure::write,PortalFailure::read,
            NetworkDirection.PLAY_TO_CLIENT,(p,s)->clientReceiver.accept(p));
        register(27,CitadelAvailability.class,(packet,buffer)->buffer.writeBoolean(packet.open()),
            buffer->new CitadelAvailability(buffer.readBoolean()),NetworkDirection.PLAY_TO_CLIENT,(p,s)->clientReceiver.accept(p));
        register(28,cn.zzydd.ricktechnology.addon.citadel.CitadelAdmin.Status.class,
            cn.zzydd.ricktechnology.addon.citadel.CitadelAdmin.Status::write,cn.zzydd.ricktechnology.addon.citadel.CitadelAdmin.Status::read,
            NetworkDirection.PLAY_TO_CLIENT,(p,s)->clientReceiver.accept(p));
        register(29,cn.zzydd.ricktechnology.addon.citadel.CitadelAdmin.Reset.class,
            cn.zzydd.ricktechnology.addon.citadel.CitadelAdmin.Reset::write,cn.zzydd.ricktechnology.addon.citadel.CitadelAdmin.Reset::read,
            NetworkDirection.PLAY_TO_SERVER,cn.zzydd.ricktechnology.addon.citadel.CitadelAdmin::request);
        register(30,PrimeInvitation.Open.class,(p,b)->b.writeUUID(p.actor()),
            b->new PrimeInvitation.Open(b.readUUID()),NetworkDirection.PLAY_TO_CLIENT,(p,s)->clientReceiver.accept(p));
        register(31,PrimeInvitation.Answer.class,(p,b)->{
            b.writeUUID(p.actor()); b.writeByte(p.round()); b.writeBoolean(p.join());
        },b->new PrimeInvitation.Answer(b.readUUID(),b.readUnsignedByte(),b.readBoolean()),
            NetworkDirection.PLAY_TO_SERVER,(p,s)->PrimeInvitation.answer(s,p));
        register(36,GearSettings.Personal.class,GearSettings.Personal::write,GearSettings.Personal::read,
            NetworkDirection.PLAY_TO_SERVER,GearSettings::received);
        register(37,GearSettings.Save.class,GearSettings.Save::write,GearSettings.Save::read,
            NetworkDirection.PLAY_TO_SERVER,GearSettings::save);
        register(38,GearSettings.Reply.class,GearSettings.Reply::write,GearSettings.Reply::read,
            NetworkDirection.PLAY_TO_CLIENT,(p,s)->clientReceiver.accept(p));
        WheelPackets.register(message -> clientReceiver.accept(message));
        ResearchPackets.register(message -> clientReceiver.accept(message));
        CustomsPackets.register(message -> clientReceiver.accept(message));
        FieldPassagePackets.register(message -> clientReceiver.accept(message));
        register(56,PhaseSpeedSample.class,PhaseSpeedSample::write,PhaseSpeedSample::read,
                NetworkDirection.PLAY_TO_CLIENT,(sample,s)->clientReceiver.accept(sample));
        register(55,OwnerCue.class,(cue,b)->b.writeEnum(cue),b->b.readEnum(OwnerCue.class),
                NetworkDirection.PLAY_TO_CLIENT,(cue,s)->clientReceiver.accept(cue));
        register(44,cn.zzydd.ricktechnology.addon.holiday.Holidays.Window.class,(p,b)->{b.writeEnum(p.holiday());b.writeLong(p.token());},
            b->new cn.zzydd.ricktechnology.addon.holiday.Holidays.Window(b.readEnum(cn.zzydd.ricktechnology.addon.holiday.Holiday.class),b.readLong()),
            NetworkDirection.PLAY_TO_CLIENT,(p,s)->clientReceiver.accept(p));
        register(45,cn.zzydd.ricktechnology.addon.weapon.SpringRecoil.Payload.class,
            cn.zzydd.ricktechnology.addon.weapon.SpringRecoil.Payload::write,cn.zzydd.ricktechnology.addon.weapon.SpringRecoil.Payload::read,
            NetworkDirection.PLAY_TO_CLIENT,(p,s)->clientReceiver.accept(p));
        register(46,cn.zzydd.ricktechnology.addon.holiday.christmas.GiftPacket.class,
            cn.zzydd.ricktechnology.addon.holiday.christmas.GiftPacket::encode,cn.zzydd.ricktechnology.addon.holiday.christmas.GiftPacket::decode,
            NetworkDirection.PLAY_TO_CLIENT,(p,s)->clientReceiver.accept(p));
        register(47,cn.zzydd.ricktechnology.addon.holiday.halloween.VisitFrame.class,
            cn.zzydd.ricktechnology.addon.holiday.halloween.VisitFrame::write,cn.zzydd.ricktechnology.addon.holiday.halloween.VisitFrame::read,
            NetworkDirection.PLAY_TO_CLIENT,(p,s)->clientReceiver.accept(p));
        register(48,cn.zzydd.ricktechnology.addon.holiday.halloween.VisitFrame.Glimpse.class,
            (p,b)->{b.writeLong(p.window());b.writeBoolean(p.rescue());},
            b->new cn.zzydd.ricktechnology.addon.holiday.halloween.VisitFrame.Glimpse(b.readLong(),b.readBoolean()),
            NetworkDirection.PLAY_TO_CLIENT,(p,s)->clientReceiver.accept(p));
        register(32,PanelWeaponToggle.class,(p,b)->{b.writeVarInt(p.menuId());b.writeByte(p.hand());},
            b->new PanelWeaponToggle(count(b,255),readHand(b)),NetworkDirection.PLAY_TO_SERVER,
            (p,s)->cn.zzydd.ricktechnology.addon.weapon.WeaponService.togglePanel(s,p.menuId(),p.hand()));
    }
    /** Same 16-block audience as the native volume-1 failure sound; includes the firing player. */
    public static void portalFailure(ServerPlayer shooter,UUID gun,int hand,boolean yellow){
        if(channel==null)return;
        Vec3 origin=shooter.getEyePosition();
        var packet=new PortalFailure(shooter.getUUID(),gun,shooter.serverLevel().dimension().location(),origin,hand,yellow);
        for(ServerPlayer observer:shooter.serverLevel().players())
            if(observer==shooter||observer.getEyePosition().distanceToSqr(origin)<=16*16)send(observer,packet);
    }
    /** WeaponService changes this only on accepted-start/stop edges, including gun removal and logout. */
    public static void weaponFiring(ServerPlayer shooter,boolean active){
        if(channel!=null)send(shooter,new WeaponFiring(shooter.getUUID(),active));
    }
    public static void weaponFired(ServerPlayer shooter,Vec3 muzzle,int mode,int hand,boolean yellow){
        if(channel==null)return;
        var packet=new WeaponFired(shooter.getUUID(),shooter.serverLevel().dimension().location(),muzzle,mode,hand,yellow);
        // Visual feedback may be seen farther away; the client still gates all M79 gun audio at 16.
        double radius=Math.max(96,cn.zzydd.ricktechnology.addon.sound.WeaponSoundProfile.MAX_DISTANCE);
        for(ServerPlayer observer:shooter.serverLevel().players())
            if(observer==shooter||observer.position().distanceToSqr(muzzle)<=radius*radius)send(observer,packet);
    }
    /** WeaponImpactFeedback sends exactly one cosmetic burst, never an Explosion or terrain update. */
    public static void weaponImpact(ServerLevel world,Vec3 point){
        if(channel==null)return;
        var packet=new WeaponImpact(world.dimension().location(),point);
        double radius=cn.zzydd.ricktechnology.addon.sound.WeaponSoundProfile.EXPLOSION_DISTANCE;
        for(ServerPlayer observer:world.players())if(observer.position().distanceToSqr(point)<=radius*radius)send(observer,packet);
    }
    /** WeaponService owns start/stop/logout; route only to nearby players in worlds in this path.
     * Previous observers receive a targeted clear when the path moves away or the session stops.
     */
    public static void beam(ServerPlayer shooter,List<BeamSegment> segments,int stage,int hitCount){
        if(channel==null)return;
        UUID owner=shooter.getUUID();MinecraftServer server=shooter.server;
        var sessions=BEAM_VIEWERS.get(server);
        BeamSubscription previous=sessions==null?null:sessions.get(owner);
        // A stale logout from an old instance must not erase this UUID's newly connected session.
        if(stage<0&&previous!=null&&previous.owner().get()!=shooter)return;
        WeaponBeam packet=new WeaponBeam(owner,segments,stage,hitCount);
        Map<UUID,ServerPlayer> recipients=new LinkedHashMap<>();
        if(stage>=0){
            recipients.put(owner,shooter);
            Map<ResourceLocation,List<BeamSegment>> worlds=new LinkedHashMap<>();
            for(BeamSegment segment:segments)worlds.computeIfAbsent(segment.dimension(),ignored->new ArrayList<>()).add(segment);
            for(var entry:worlds.entrySet()){
                ServerLevel world=server.getLevel(ResourceKey.create(Registries.DIMENSION,entry.getKey()));
                if(world==null)continue;
                for(ServerPlayer viewer:world.players())for(BeamSegment segment:entry.getValue())if(segment.near(viewer.position())){
                    recipients.put(viewer.getUUID(),viewer);break;
                }
            }
        }
        WeaponBeam stopped=new WeaponBeam(owner,List.of(),-1,0);
        if(previous!=null)for(UUID viewerId:previous.viewers())if(!recipients.containsKey(viewerId)){
            ServerPlayer viewer=server.getPlayerList().getPlayer(viewerId);
            if(viewer!=null)send(viewer,stopped);
        }
        if(stage<0){
            if(previous==null)send(shooter,stopped);
            if(sessions!=null){sessions.remove(owner);if(sessions.isEmpty())BEAM_VIEWERS.remove(server);}
            return;
        }
        for(ServerPlayer viewer:recipients.values())send(viewer,packet);
        if(sessions==null){sessions=new HashMap<>();BEAM_VIEWERS.put(server,sessions);}
        sessions.put(owner,new BeamSubscription(new WeakReference<>(shooter),Set.copyOf(recipients.keySet())));
    }
    /** Called during server shutdown after WeaponService has stopped its active owners. */
    public static void clearBeams(MinecraftServer server){BEAM_VIEWERS.remove(server);}
    private static int countByte(FriendlyByteBuf b,int max){int n=b.readUnsignedByte();if(n>max)throw new IllegalArgumentException("phase packet range");return n;}
    public static void tracking(net.minecraft.world.entity.item.ItemEntity item,Object message) {
        channel.send(PacketDistributor.TRACKING_ENTITY.with(()->item),message);
    }
    public static void tracking(ServerPlayer p,Object message) {
        channel.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(()->p),message);
    }
    static <T> void register(int id, Class<T> type, BiConsumer<T,FriendlyByteBuf> encoder,
                                    Function<FriendlyByteBuf,T> decoder, NetworkDirection direction,
                                    BiConsumer<T,ServerPlayer> action) {
        channel.registerMessage(id,type,encoder,decoder,(message,supplier) -> {
            NetworkEvent.Context context = supplier.get();
            context.enqueueWork(() -> {
                ServerPlayer sender = context.getSender();
                if (direction == NetworkDirection.PLAY_TO_CLIENT || sender != null) action.accept(message,sender);
            });
            context.setPacketHandled(true);
        }, Optional.of(direction));
    }
    public static void send(Object message) { channel.sendToServer(message); }
    public static void send(ServerPlayer player, Object message) {
        channel.send(PacketDistributor.PLAYER.with(() -> player),message);
    }
    private static int readHand(FriendlyByteBuf b) {
        int hand = b.readUnsignedByte();
        if (hand > 1) throw new IllegalArgumentException("Invalid RickTechnologyAddon hand: " + hand);
        return hand;
    }
    private static int count(FriendlyByteBuf b, int max) {
        int size = b.readVarInt();
        if (size < 0 || size > max) throw new IllegalArgumentException("Invalid RickTechnologyAddon count: " + size);
        return size;
    }
    private static void writeSnapshot(Snapshot packet, FriendlyByteBuf b) {
        b.writeVarInt(packet.rows().size());
        for (TargetRow row : packet.rows()) {
            b.writeUUID(row.id()); b.writeUUID(row.entityId()); b.writeUtf(trim(row.name(),256),256);
            b.writeBoolean(row.translateName()); b.writeBoolean(row.player()); b.writeBoolean(row.bound());
            b.writeEnum(row.availability()); b.writeUtf(row.dimension(),256);
        }
    }
    private static Snapshot readSnapshot(FriendlyByteBuf b) {
        int size = count(b,512); List<TargetRow> rows = new ArrayList<>(size);
        for (int i=0;i<size;i++) rows.add(new TargetRow(b.readUUID(),b.readUUID(),b.readUtf(256),
            b.readBoolean(),b.readBoolean(),b.readBoolean(),b.readEnum(Availability.class),b.readUtf(256)));
        return new Snapshot(List.copyOf(rows));
    }
    private static String trim(String text, int length) { return text.length() <= length ? text : text.substring(0,length); }
}
