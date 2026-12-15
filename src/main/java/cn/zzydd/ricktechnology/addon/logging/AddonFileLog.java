/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 反向引用（改接口/语义时同步核对）：
 * {@code Diagnostics.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.logging;

import cn.zzydd.mcmod.rick_technology.logging.ModFileLog;
import org.apache.logging.log4j.Logger;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;

/** The addon owns its directory and diagnostics. The base supplies isolated rolling file output. */
public final class AddonFileLog implements AutoCloseable {
    public static final int ARCHIVES = ModFileLog.ARCHIVES;
    private final ModFileLog file;

    private AddonFileLog(ModFileLog file) { this.file = file; }

    public static AddonFileLog open(Path directory, String side, boolean debug) throws IOException {
        return open(directory, side, debug, Clock.systemDefaultZone());
    }

    public static AddonFileLog open(Path directory, String side, boolean debug, Clock clock) throws IOException {
        return new AddonFileLog(ModFileLog.open(directory, side, debug, clock, "RickTechnologyAddon"));
    }

    public Logger logger() { return file.logger(); }
    public Path file() { return file.file(); }
    public void setDebug(boolean enabled) { file.setDebug(enabled); }
    @Override public void close() { file.close(); }
}
