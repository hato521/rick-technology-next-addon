package cn.zzydd.ricktechnology.addon;
import cn.zzydd.ricktechnology.addon.config.AddonConfigFile;
import java.nio.file.*;
public final class ConfigDefaultsExport {
    public static void main(String[] args)throws Exception {
        Path path=Path.of(args[0]);
        if(Files.exists(path))Files.delete(path);
        var result=AddonConfigFile.read(path);
        if(result.failure()!=null||!result.invalidKeys().isEmpty())throw new AssertionError(result);
        System.out.println("PASS generated default common.toml from the actual configuration parser");
    }
}
