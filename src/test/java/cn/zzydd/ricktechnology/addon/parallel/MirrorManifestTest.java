package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.config.MirrorCaptureOptions;
import net.minecraft.nbt.*;
import java.nio.file.*;
import java.util.stream.LongStream;

/** The new minimal initial manifest must not invalidate already-frozen 128-chunk worlds. */
public final class MirrorManifestTest {
    public static void main(String[] args)throws Exception {
        Path root=Files.createTempDirectory(Path.of("build"),"mirror-manifest-");
        Path records=Files.createDirectories(root.resolve("mirror-source"));
        long[] old=LongStream.range(0,128).map(i->new net.minecraft.world.level.ChunkPos((int)i,0).toLong()).toArray();
        for(int x=0;x<128;x++)Files.write(records.resolve(x+".0.dat"),new byte[0]);
        var manifest=new CompoundTag();manifest.putInt("Schema",1);manifest.putLong("Tick",37);manifest.putLongArray("Chunks",old);
        NbtIo.writeCompressed(manifest,records.resolve("initial.dat").toFile());
        assert new MirrorSourceCapture(null,root,MirrorCaptureOptions.DEFAULTS).initialComplete():"Old complete manifest is read without rewriting/capturing";
        manifest.putLongArray("Chunks",new long[]{old[0]});
        NbtIo.writeCompressed(manifest,records.resolve("initial.dat").toFile());
        assert new MirrorSourceCapture(null,root,MirrorCaptureOptions.DEFAULTS).initialComplete():"New single-entry manifest is valid";
        manifest.putLongArray("Chunks",new long[]{old[0],old[1]});
        NbtIo.writeCompressed(manifest,records.resolve("initial.dat").toFile());
        boolean rejected=false;
        try{new MirrorSourceCapture(null,root,MirrorCaptureOptions.DEFAULTS).initialComplete();}
        catch(java.io.UncheckedIOException failure){rejected=true;}
        assert rejected:"Do not accept an arbitrary partial legacy manifest";
        System.out.println("PASS mirror manifests: one-entry bootstrap, legacy 128 frozen records retained, partial manifest rejected");
    }
}
