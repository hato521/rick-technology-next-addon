package cn.zzydd.ricktechnology.addon.config;

import com.electronwill.nightconfig.core.UnmodifiableConfig;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Work budgets, separate from the world's persistent capacity limits. */
public record MirrorCaptureOptions(int concurrent, int waiting, int snapshotMillis, int snapshotMiB) {
    public static final MirrorCaptureOptions DEFAULTS = new MirrorCaptureOptions(4, 2048, 2000, 256);
    public MirrorCaptureOptions {
        if (concurrent < 1 || waiting < 1 || snapshotMillis < 1 || snapshotMiB < 1)
            throw new IllegalArgumentException("Invalid mirror work budget");
    }
    public long snapshotBytes() { return (long) snapshotMiB << 20; }
    public long chunkBytes() { return snapshotBytes() / concurrent; }

    public static MirrorCaptureOptions parse(UnmodifiableConfig config, String text, List<String> invalid) {
        return new MirrorCaptureOptions(
            integer(config, text, invalid, "parallelCaptureConcurrent", 4, 128),
            integer(config, text, invalid, "parallelCaptureWaiting", 2048, 8192),
            integer(config, text, invalid, "parallelSnapshotMillis", 2000, 60000),
            integer(config, text, invalid, "parallelSnapshotMiB", 256, 4096));
    }
    private static int integer(UnmodifiableConfig config, String text, List<String> invalid,
            String key, int fallback, int maximum) {
        return ConfigValues.integer(key, config.get(key), text, fallback, 1, maximum, invalid);
    }
    public static Map<String, String> templates() {
        Map<String, String> result = new LinkedHashMap<>();
        result.put("parallelCaptureConcurrent", "# 每个镜像世界同时制作后续区块快照的任务上限，1～128；非线程数。\nparallelCaptureConcurrent = 4\n");
        result.put("parallelCaptureWaiting", "# 等待制作区块快照的任务上限，1～8192；建议≥2048，队列满时拒绝新请求。\nparallelCaptureWaiting = 2048\n");
        result.put("parallelSnapshotMillis", "# 首次入口区块快照的预算：1～60000毫秒／1～4096 MiB，超额中止；其余按实际加载逐块捕获。\nparallelSnapshotMillis = 2000\n");
        result.put("parallelSnapshotMiB", "parallelSnapshotMiB = 256\n");
        return result;
    }
}
