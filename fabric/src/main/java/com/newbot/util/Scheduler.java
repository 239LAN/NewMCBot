package com.newbot.util;

import com.newbot.NewBotMod;
import net.minecraft.server.MinecraftServer;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Fabric 调度适配：异步任务走独立线程池，主线程任务交给 MinecraftServer#execute。
 */
public final class Scheduler {

    private static final ScheduledExecutorService ASYNC = Executors.newScheduledThreadPool(2, runnable -> {
        Thread thread = new Thread(runnable, "NewBot-Async");
        thread.setDaemon(true);
        return thread;
    });

    private Scheduler() {
    }

    public static void async(Runnable task) {
        ASYNC.execute(wrap(task));
    }

    public static ScheduledFuture<?> asyncTimer(Runnable task, long delayMillis, long periodMillis) {
        return ASYNC.scheduleAtFixedRate(wrap(task),
                Math.max(1L, delayMillis), Math.max(1L, periodMillis), TimeUnit.MILLISECONDS);
    }

    public static void sync(Runnable task) {
        MinecraftServer server = NewBotMod.server();
        if (server != null) {
            server.execute(wrap(task));
        } else {
            wrap(task).run();
        }
    }

    public static void shutdown() {
        ASYNC.shutdownNow();
    }

    private static Runnable wrap(Runnable task) {
        return () -> {
            try {
                task.run();
            } catch (Throwable throwable) {
                NewBotMod.LOGGER.warn("调度任务异常", throwable);
            }
        };
    }
}
