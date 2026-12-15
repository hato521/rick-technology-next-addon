/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code logging/AddonFileLog.java}、{@code logging/GameLogBridge.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code config/AddonConfig.java}、{@code emergency/AftermathEffects.java}
 * {@code upgrade/AncientCityModuleLoot.java}、{@code interaction/BindingInteractions.java}
 * {@code server/BindingStore.java}、{@code mixin/BtcEmergencyMixin.java}
 * {@code client/ClientEmergencyState.java}、{@code client/ClientEvents.java}
 * {@code client/ClientTargetState.java}、{@code emergency/EffectBundle.java}
 * {@code portal/EmergencyFall.java}、{@code emergency/EmergencyHeat.java}
 * {@code portal/EmergencyOpening.java}、{@code server/EmergencyService.java}
 * {@code server/FailureFeedback.java}、{@code portal/HeightCorrection.java}
 * {@code server/HeightFeedback.java}、{@code compat/MaidCompatibility.java}、{@code upgrade/ModuleClock.java}
 * {@code upgrade/ModuleOverload.java}、{@code upgrade/ModuleStore.java}、{@code upgrade/OverloadAnvil.java}
 * {@code upgrade/OverloadBookLoot.java}、{@code logging/PerformanceTracker.java}
 * {@code client/PinButton.java}、{@code portal/PingBlockPolicy.java}、{@code server/PingService.java}
 * {@code compat/PingWheelCompatibility.java}、{@code mixin/PortalEntityMixin.java}
 * {@code portal/PortalHooks.java}、{@code server/PortalLedger.java}
 * {@code portal/NativePortalEvents.java}
 * {@code server/RefundService.java}、{@code RickTechnologyAddon.java}、{@code portal/SafeBlockPolicy.java}
 * {@code server/SelectionService.java}、{@code server/ServerRuntime.java}
 * {@code client/UpgradeControls.java}、{@code upgrade/UpgradeMenu.java}、{@code upgrade/UpgradePortals.java}
 * {@code upgrade/UpgradePower.java}、{@code phase/VoidEvents.java}、{@code phase/VoidPhase.java}
 * {@code client/WeaponVisuals.java}、{@code client/WeaponPresentation.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon;

import cn.zzydd.ricktechnology.addon.logging.AddonFileLog;
import cn.zzydd.ricktechnology.addon.logging.GameLogBridge;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import java.io.IOException;
import cn.zzydd.mcmod.rick_technology.logging.RecordingFile;
import cn.zzydd.mcmod.rick_technology.logging.RecordingSession;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicLong;

/** Stable events and stack traces in the addon-only file; game logger is an I/O-failure fallback. */
public final class Diagnostics {
    private static final Logger FALLBACK = LogManager.getLogger("rick_technology_addon");
    private static volatile Logger output=FALLBACK;
    private static AddonFileLog fileLog;
    private static GameLogBridge gameBridge;
    private static volatile boolean debugEnabled;
    private static final AtomicLong TRACE = new AtomicLong();
    // Linked: mixin/ServerErrorLogMixin; suppress only this synchronous duplicate, not other failures.
    private static final ThreadLocal<Throwable> SERVER_ERROR = new ThreadLocal<>();
    private static volatile RecordingFile recording;
    private static boolean configuredDebug;

    // Debug config controls gameplay hints independently. The recording only changes these file logger levels.
    private static final RecordingSession.Sink RECORDER = new RecordingSession.Sink() {
        @Override public void start(Path path) throws IOException {
            synchronized (Diagnostics.class) {
                recording = new RecordingFile(path);
                levels(true);
                write(Level.INFO, RecordingFile.START, null);
            }
        }

        @Override public void stop() {
            synchronized (Diagnostics.class) {
                if (recording == null) return;
                write(Level.INFO, RecordingFile.END, null);
                try { recording.close(); }
                catch (IOException failure) { FALLBACK.error("Closing diagnostic recording", failure); }
                recording = null;
                levels(configuredDebug);
            }
        }
    };

    private Diagnostics() {}

    public static synchronized void initialize(Path directory,String side) {
        RecordingSession.register("rick_technology_addon", RECORDER);
        if (fileLog!=null) return;
        try {
            fileLog=AddonFileLog.open(directory,side,debugEnabled);
            output=fileLog.logger();
        } catch (IOException | RuntimeException | LinkageError error) {
            FALLBACK.error("[RTAddon] event=LOG_INIT_FAILED path="+directory+"; using game log",error);
        }
        if (fileLog!=null) {
            try { gameBridge=new GameLogBridge((LoggerContext)LogManager.getContext(false),debugEnabled,Diagnostics::captureGameEvent); }
            catch (RuntimeException | LinkageError failure) {
                error("GAME_LOG_BRIDGE_UNAVAILABLE",failure,"fallback","direct-addon-logging");
            }
        }
    }

    public static synchronized void setDebug(boolean enabled) {
        configuredDebug = enabled;
        levels(enabled || recording != null);
        info("LOG_READY","path",fileLog==null?"game-log-fallback":fileLog.file(),
            "debug",enabled,"levels",enabled?"DEBUG/INFO/WARN/ERROR/FATAL":"ERROR/FATAL",
            "rolloverKB",1024,"archives",AddonFileLog.ARCHIVES);
    }

    private static void levels(boolean enabled) {
        if (!enabled) debugEnabled=false;
        if (fileLog!=null) fileLog.setDebug(enabled);
        if (gameBridge!=null) gameBridge.setDebug(enabled);
        debugEnabled=enabled;

    }

    public static boolean isDetailed() { return debugEnabled; }
    public static long nextTrace() { return TRACE.incrementAndGet(); }
    public static void info(String event, Object... fields) { emit(Level.INFO,event,null,fields); }
    public static void debug(String event, Object... fields) {
        emit(Level.DEBUG,event,null,fields);
    }
    public static void warn(String event, Object... fields) { emit(Level.WARN,event,null,fields); }
    public static void warn(String event,Throwable error,Object... fields) { emit(Level.WARN,event,error,fields); }
    public static void error(String event, Throwable error, Object... fields) {
        emit(Level.ERROR,event,error,fields);
    }
    public static void fatal(String event,Throwable error,Object... fields) { emit(Level.FATAL,event,error,fields); }
    /**
     * Linked: ServerErrorLogMixin observes the native runServer error calls, including shutdown errors.
     * A server crash must not depend on the game logger's context/level/appender still reaching our tap.
     * This is observation only: the native log call always runs, and its exception is never swallowed.
     */
    public static void observeServerError(String message,Throwable error,Runnable original) {
        if (!GameLogBridge.related(error)) {
            original.run();
            return;
        }
        Throwable previous=SERVER_ERROR.get();
        SERVER_ERROR.set(error);
        try {
            if (previous!=error)
                write(Level.ERROR,"[RTAddon] event=SERVER_ERROR source=net.minecraft.server.MinecraftServer\n"+message,error);
        } finally {
            try { original.run(); }
            finally {
                if (previous==null) SERVER_ERROR.remove(); else SERVER_ERROR.set(previous);
            }
        }
    }
    private static void emit(Level level,String event,Throwable error,Object[] fields) {
        // Gate BEFORE formatting and file I/O. No traversal or stack rendering for quiet-mode INFO/WARN.
        if (!debugEnabled && !level.isMoreSpecificThan(Level.ERROR)) return;
        write(level,format(event,fields),error);
    }
    private static void captureGameEvent(LogEvent event) {
        if (output==FALLBACK) return;
        if (event.getThrown()!=null && event.getThrown()==SERVER_ERROR.get()) return;
        if (!debugEnabled && !event.getLevel().isMoreSpecificThan(Level.ERROR)) return;
        String message="[RTAddon] event=GAME_LOG_CAPTURED source="+event.getLoggerName()
            +" sourceThread="+event.getThreadName()+" sourceTimeMillis="+event.getTimeMillis()
            +"\n"+(event.getMessage()==null?"":event.getMessage().getFormattedMessage());
        write(event.getLevel(),message,event.getThrown());
    }
    private static synchronized void write(Level level,String message,Throwable error) {
        if (recording != null) {
            try { recording.append(level, message, error); }
            catch (IOException io) { FALLBACK.error("Writing diagnostic recording", io); }
        }
        Logger destination=output;
        try { destination.log(level,message,error); }
        catch (RuntimeException failure) {
            // Disk full / read-only config must not interrupt gameplay or silently discard diagnostics.
            if (destination==FALLBACK) return;
            synchronized (Diagnostics.class) {
                if (output==destination) {
                    output=FALLBACK;
                    FALLBACK.error("[RTAddon] event=LOG_WRITE_FAILED; using game log for this session",failure);
                }
            }
            FALLBACK.log(level,message,error);
        }
    }
    private static String format(String event, Object[] fields) {
        StringBuilder text = new StringBuilder("[RTAddon] event=").append(event);
        for (int i = 0; i + 1 < fields.length; i += 2) {
            text.append(' ').append(fields[i]).append('=').append(String.valueOf(fields[i + 1])
                .replace('\n', ' ').replace('\r', ' ').replace('\t', ' '));
        }
        return text.toString();
    }
}
