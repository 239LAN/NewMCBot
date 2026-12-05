package com.newbot.util;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * 调度器适配层。
 *
 * <p>Spigot / Paper 使用 Bukkit 调度器；Folia 的 Bukkit 调度器不可用，须改用
 * 全局区域调度器、异步调度器与实体调度器。Folia 相关类全部通过反射调用，
 * 以保证同一份 jar 在 Spigot 上不会出现 NoClassDefFoundError。</p>
 */
public final class Scheduler {

    private static final boolean FOLIA;
    private static final Object GLOBAL_SCHEDULER;
    private static final Object ASYNC_SCHEDULER;
    private static final Method GLOBAL_RUN;
    private static final Method ASYNC_RUN_NOW;
    private static final Method ASYNC_RUN_FIXED;
    private static final Method PLAYER_GET_SCHEDULER;
    private static final Method ENTITY_RUN;

    static {
        boolean folia = false;
        Object global = null;
        Object async = null;
        Method globalRun = null;
        Method asyncRunNow = null;
        Method asyncRunFixed = null;
        Method playerGetScheduler = null;
        Method entityRun = null;

        try {
            Class.forName("io.papermc.paper.threadedregions.RegionizedServer");
            folia = true;

            global = Bukkit.class.getMethod("getGlobalRegionScheduler").invoke(null);
            Class<?> globalClass = Class.forName("io.papermc.paper.threadedregions.scheduler.GlobalRegionScheduler");
            globalRun = globalClass.getMethod("run", Plugin.class, Consumer.class);

            async = Bukkit.class.getMethod("getAsyncScheduler").invoke(null);
            Class<?> asyncClass = Class.forName("io.papermc.paper.threadedregions.scheduler.AsyncScheduler");
            asyncRunNow = asyncClass.getMethod("runNow", Plugin.class, Consumer.class);
            asyncRunFixed = asyncClass.getMethod("runAtFixedRate", Plugin.class, Consumer.class,
                    long.class, long.class, TimeUnit.class);

            Class<?> entityClass = Class.forName("io.papermc.paper.threadedregions.scheduler.EntityScheduler");
            entityRun = entityClass.getMethod("run", Plugin.class, Consumer.class, Runnable.class);
            playerGetScheduler = Player.class.getMethod("getScheduler");
        } catch (Throwable ignored) {
            folia = false;
            global = null;
            async = null;
            globalRun = null;
            asyncRunNow = null;
            asyncRunFixed = null;
            playerGetScheduler = null;
            entityRun = null;
        }

        FOLIA = folia;
        GLOBAL_SCHEDULER = global;
        ASYNC_SCHEDULER = async;
        GLOBAL_RUN = globalRun;
        ASYNC_RUN_NOW = asyncRunNow;
        ASYNC_RUN_FIXED = asyncRunFixed;
        PLAYER_GET_SCHEDULER = playerGetScheduler;
        ENTITY_RUN = entityRun;
    }

    private Scheduler() {
    }

    public static boolean isFolia() {
        return FOLIA;
    }

    /** 异步执行一次。 */
    public static void async(Plugin plugin, Runnable task) {
        if (FOLIA && ASYNC_SCHEDULER != null) {
            invoke(ASYNC_RUN_NOW, ASYNC_SCHEDULER, plugin, (Consumer<Object>) t -> task.run());
            return;
        }
        Bukkit.getScheduler().runTaskAsynchronously(plugin, task);
    }

    /** 异步周期任务，时间单位为毫秒。 */
    public static void asyncTimer(Plugin plugin, Runnable task, long delayMillis, long periodMillis) {
        if (FOLIA && ASYNC_SCHEDULER != null) {
            invoke(ASYNC_RUN_FIXED, ASYNC_SCHEDULER, plugin, (Consumer<Object>) t -> task.run(),
                    Math.max(1L, delayMillis), Math.max(1L, periodMillis), TimeUnit.MILLISECONDS);
            return;
        }
        long delayTicks = Math.max(1L, delayMillis / 50L);
        long periodTicks = Math.max(1L, periodMillis / 50L);
        Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, task, delayTicks, periodTicks);
    }

    /** 在全局区域线程执行一次（Spigot 即主线程）。 */
    public static void global(Plugin plugin, Runnable task) {
        if (FOLIA && GLOBAL_SCHEDULER != null) {
            invoke(GLOBAL_RUN, GLOBAL_SCHEDULER, plugin, (Consumer<Object>) t -> task.run());
            return;
        }
        Bukkit.getScheduler().runTask(plugin, task);
    }

    /** 在玩家所属区域线程执行一次。 */
    public static void forPlayer(Plugin plugin, Player player, Runnable task) {
        if (FOLIA && PLAYER_GET_SCHEDULER != null && ENTITY_RUN != null) {
            try {
                Object entityScheduler = PLAYER_GET_SCHEDULER.invoke(player);
                if (entityScheduler != null) {
                    ENTITY_RUN.invoke(entityScheduler, plugin, (Consumer<Object>) t -> task.run(), null);
                    return;
                }
            } catch (Throwable ignored) {
                // 回退到全局调度
            }
        }
        Bukkit.getScheduler().runTask(plugin, task);
    }

    private static void invoke(Method method, Object target, Object... args) {
        if (method == null || target == null) {
            return;
        }
        try {
            method.invoke(target, args);
        } catch (Throwable ignored) {
            // 调度失败时不抛出，避免影响调用方线程
        }
    }
}
