package cn.zzydd.ricktechnology.addon.server;

import cn.zzydd.ricktechnology.addon.core.Availability;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Real SavedData/NBT objects and files, without starting a Minecraft world or mocking its APIs. */
public final class BindingPersistenceTest {
    public static void main(String[] args) throws Exception {
        Path result=Path.of("build/test-bindings.result.txt");
        Files.writeString(result,"STARTED\n");
        try { verify();verifyPortalLedger(); }
        catch (Throwable error) {
            var text=new java.io.StringWriter();error.printStackTrace(new java.io.PrintWriter(text));
            Files.writeString(result,text.toString());throw error;
        }
        Files.writeString(result,"PASS bindings: reject 257th without overwrite, per-owner limits, lowered limit preserves records and updates, real compressed NBT round-trip and unbinding\nPASS portal ledger: actual-charge receipts, two-ended close deduplication, traversal cancels refund, per-gun partial credits, offline persistence, single pin replacement\n");
    }
    private static void verify() throws Exception {
        UUID owner=UUID.randomUUID(),other=UUID.randomUUID();
        AtomicInteger limit=new AtomicInteger(256);
        var store=new BindingStore(limit::get);
        List<Binding> entries=new ArrayList<>();
        for (int i=0;i<256;i++) {
            Binding binding=binding("目标-"+i);entries.add(binding);assert store.put(owner,binding);
        }
        assert !store.put(owner,binding("257th"));
        assert store.bindings(owner).size()==256 && store.get(owner,entries.get(0).id)==entries.get(0);
        assert store.put(other,binding("separate-owner"));
        entries.get(0).availability=Availability.DEAD;
        entries.get(1).availability=Availability.STORED;
        entries.get(1).name="model.geckolib.winefox_momo.name";
        entries.get(1).translateName=true;
        entries.get(2).entityId=UUID.randomUUID();
        entries.get(3).player=true;entries.get(3).availability=Availability.OFFLINE;
        limit.set(1);
        assert !store.put(owner,binding("after-lowering"));
        assert store.put(owner,entries.get(0)); // Updating a known identity remains allowed.
        CompoundTag payload=store.save(new CompoundTag());
        BindingStore restored=BindingStore.load(payload,limit::get);
        assert restored.bindings(owner).size()==256;
        assert !restored.put(owner,binding("over-loaded-limit"));
        assert restored.get(owner,entries.get(0).id).availability==Availability.DEAD;
        assert restored.get(owner,entries.get(1).id).availability==Availability.STORED;
        Binding maid=restored.get(owner,entries.get(1).id);
        assert maid.translateName && maid.name.equals("model.geckolib.winefox_momo.name");
        CompoundTag legacy=maid.save();
        legacy.remove("translateName");
        assert !Binding.load(legacy).translateName && Binding.load(legacy).id.equals(maid.id);
        Binding literal=binding(maid.name);
        assert !Binding.load(literal.save()).translateName;
        assert restored.get(owner,entries.get(2).id).entityId.equals(entries.get(2).entityId);
        assert restored.get(owner,entries.get(3).id).availability==Availability.OFFLINE;
        for (Binding entry:entries) assert restored.remove(owner,entry.id);
        assert restored.put(owner,binding("new-after-removal"));
        assert !restored.put(owner,binding("second-at-limit-one"));
        Path directory=Files.createTempDirectory("rick-binding-save-");
        try {
            Path current=directory.resolve(BindingStore.DATA_NAME+".dat");
            CompoundTag envelope=new CompoundTag();envelope.put("data",payload);envelope.putInt("DataVersion",3465);
            NbtIo.writeCompressed(envelope,current.toFile());
            BindingStore disk=BindingStore.load(NbtIo.readCompressed(current.toFile()).getCompound("data"),limit::get);
            assert disk.bindings(owner).size()==256;
            assert disk.get(owner,entries.get(1).id).availability==Availability.STORED;
            assert disk.get(owner,entries.get(2).id).entityId.equals(entries.get(2).entityId);
            assert disk.remove(owner,entries.get(0).id);
            envelope.put("data",disk.save(new CompoundTag()));NbtIo.writeCompressed(envelope,current.toFile());
            BindingStore reloaded=BindingStore.load(NbtIo.readCompressed(current.toFile()).getCompound("data"),limit::get);
            assert reloaded.get(owner,entries.get(0).id)==null;
            assert reloaded.bindings(owner).size()==255;
        } finally {
            try (var paths=Files.walk(directory)) {
                for (Path path:paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
    }

    private static void verifyPortalLedger() throws Exception {
        UUID owner=UUID.randomUUID(),gun=UUID.randomUUID(),pair=UUID.randomUUID(),used=UUID.randomUUID();
        var wallet=new PortalLedger.Wallet(owner,gun);var ledger=new PortalLedger();
        ledger.charged(pair,owner,gun,1500,1);
        ledger.charged(pair,owner,gun,1500,1); // Duplicate capture cannot double the receipt.
        ledger.charged(used,owner,gun,1500,1);ledger.traversed(used);ledger.traversed(used);
        assert !ledger.closed(used)&&ledger.credits(owner).isEmpty();
        ledger=PortalLedger.load(ledger.save(new CompoundTag()));
        assert ledger.closed(pair)&&!ledger.closed(pair);
        assert ledger.credits(owner).get(wallet).equals(new PortalLedger.Amount(1500,1));
        ledger.paid(wallet,500,0);
        assert ledger.credits(owner).get(wallet).equals(new PortalLedger.Amount(1000,1));
        assert ledger.credits(UUID.randomUUID()).isEmpty();
        UUID pin=UUID.randomUUID(),newPin=UUID.randomUUID();
        ledger.pin(owner,pin);ledger.pin(owner,newPin);assert ledger.pin(owner).equals(newPin);
        Path file=Files.createTempFile("rick-refund-",".dat");
        try {
            NbtIo.writeCompressed(ledger.save(new CompoundTag()),file.toFile());
            ledger=PortalLedger.load(NbtIo.readCompressed(file.toFile()));
            assert ledger.pin(owner).equals(newPin)&&!ledger.closed(pair)&&!ledger.closed(used);
            assert ledger.credits(owner).get(wallet).equals(new PortalLedger.Amount(1000,1));
            ledger.paid(wallet,1000,1);ledger.paid(wallet,1000,1);assert ledger.credits(owner).isEmpty();
            ledger.pin(owner,null);assert ledger.pin(owner)==null;
            var scope=new cn.zzydd.ricktechnology.addon.portal.PortalHooks.Scope(null,null,new CompoundTag());
            try {cn.zzydd.ricktechnology.addon.portal.PortalHooks.scoped(scope,()->{throw new IllegalStateException("scope test");});}
            catch(IllegalStateException expected){}
            assert cn.zzydd.ricktechnology.addon.portal.PortalHooks.active()==null;
            var placement=new cn.zzydd.mcmod.rick_technology.portal.PortalPlacementService.Placement(
                new net.minecraft.world.phys.Vec3(3.5,61.5,-8.5),net.minecraft.core.Direction.WEST);
            var moved=cn.zzydd.ricktechnology.addon.portal.PortalHooks.shiftY(placement,60,75);
            assert moved.center().equals(new net.minecraft.world.phys.Vec3(3.5,76.5,-8.5));
            assert moved.normal()==net.minecraft.core.Direction.WEST;
            assert cn.zzydd.ricktechnology.addon.portal.PortalHooks.shiftY(placement,60,60)==placement;
        } finally {Files.deleteIfExists(file);}
    }
    private static Binding binding(String name) {
        UUID id=UUID.randomUUID();
        return new Binding(id,id,name,false,"minecraft:overworld",12,-7,true,Availability.LIVE);
    }
}
