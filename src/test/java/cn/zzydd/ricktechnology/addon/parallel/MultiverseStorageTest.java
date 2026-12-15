package cn.zzydd.ricktechnology.addon.parallel;

import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

/** Same X/Z in three children must never share completion or a pending-write lifetime. */
public final class MultiverseStorageTest {
    public static void main(String[] args) throws Exception {
        var file=java.nio.file.Files.createTempFile("universe-live-size-",".mca");
        try(var writer=java.nio.channels.FileChannel.open(file,java.nio.file.StandardOpenOption.WRITE)){
            writer.write(java.nio.ByteBuffer.allocate(12288));
            assert UniverseStorage.liveFileSize(file)==12288 : "Account for a growing region before its writer closes";
            writer.write(java.nio.ByteBuffer.allocate(4096));
            assert UniverseStorage.liveFileSize(file)==16384;
        } finally { java.nio.file.Files.delete(file); }
        UUID id=UUID.randomUUID();
        UniverseQuota quota=new UniverseQuota();
        DiskReservations disk=new DiskReservations();
        for(UniverseDimension child:UniverseDimension.values()) {
            assert UniverseDimension.of(new ResourceLocation("rick_technology_addon","universe/"+id+"/"+child.suffix()))==child;
            assert quota.reserve(id,child,List.of(7L),Long.MAX_VALUE);
            disk.reserve(id,child,List.of(7L));
        }
        assert UniverseDimension.of(new ResourceLocation("other","universe/"+id+"/end"))==null;
        assert quota.count(id)==3;
        assert disk.size()==3;
        quota.saved(id,UniverseDimension.END,7L);
        UniverseQuota restored=UniverseQuota.load(quota.save(new CompoundTag()));
        assert restored.completed(id,UniverseDimension.END,7L);
        assert !restored.completed(id,UniverseDimension.OVERWORLD,7L);
        assert !restored.completed(id,UniverseDimension.NETHER,7L);
        long endToken=disk.token(id,UniverseDimension.END,7L);
        disk.written(id,UniverseDimension.NETHER,7L,endToken);
        assert disk.needsWrite(id,UniverseDimension.NETHER,7L);
        disk.written(id,UniverseDimension.END,7L,endToken);
        var sample=disk.sampleBoundary();
        disk.renew(id,UniverseDimension.END,7L);
        disk.sampled(sample);
        assert disk.size()==3;
        disk.closed(id);
        disk.sampled(disk.sampleBoundary());
        assert disk.size()==0;
        restored.removed(id);
        assert restored.count(id)==0;
        System.out.println("PASS multiverse storage: child identity, independent quotas/completion/tokens, restart and grouped release");
    }
}
