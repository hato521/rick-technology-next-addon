/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 反向引用（改接口/语义时同步核对）：
 * {@code config/AddonConfig.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.config;

import java.io.IOException;
import java.nio.file.*;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Blocks on OS notifications. Handles coalesced writes and editors that replace the file. */
public final class ConfigWatcher implements AutoCloseable {
    private final WatchService service;
    private final Path name;
    private final Runnable reload;
    private final Consumer<Exception> failed;
    private volatile boolean closed;

    public ConfigWatcher(Path file,Runnable reload,Consumer<Exception> failed) throws IOException {
        this.name=file.getFileName();this.reload=reload;this.failed=failed;
        service=file.getFileSystem().newWatchService();
        try {
            file.toAbsolutePath().getParent().register(service,StandardWatchEventKinds.ENTRY_CREATE,
                StandardWatchEventKinds.ENTRY_MODIFY,StandardWatchEventKinds.ENTRY_DELETE);
        } catch (IOException | RuntimeException error) { service.close();throw error; }
        Thread thread=new Thread(this::run,"RickTechnologyAddon-Config");
        thread.setDaemon(true);thread.start();
    }
    private void run() {
        try {
            while (!closed) {
                if (!changed(service.take())) continue;
                // Wait for a short quiet period so truncate/write and atomic replace are one reload.
                WatchKey next;
                while ((next=service.poll(200,TimeUnit.MILLISECONDS))!=null) changed(next);
                if (!closed) try { reload.run(); }
                catch (RuntimeException error) { failed.accept(error); }
            }
        } catch (ClosedWatchServiceException ignored) {
            // Normal shutdown of this watcher.
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (IOException | RuntimeException error) {
            if (!closed) failed.accept(error);
        } finally {
            try { close(); } catch (IOException ignored) {}
        }
    }
    private boolean changed(WatchKey key) throws IOException {
        boolean changed=false;
        for (WatchEvent<?> event:key.pollEvents())
            if (event.kind()==StandardWatchEventKinds.OVERFLOW || name.equals(event.context())) changed=true;
        if (!key.reset()) throw new IOException("Configuration watch directory is unavailable");
        return changed;
    }
    @Override public void close() throws IOException { closed=true;service.close(); }
}
