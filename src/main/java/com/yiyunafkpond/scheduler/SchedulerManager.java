package com.yiyunafkpond.scheduler;

import com.tcoded.folialib.wrapper.task.WrappedTask;
import com.yiyunafkpond.YiyunAFKpond;
import com.yiyunafkpond.util.DailyClock;
import org.bukkit.entity.Player;

import java.time.LocalDate;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

public class SchedulerManager {
    /** 每 30 秒检查一次是否进入新的统计日：不受服务器卡顿和系统时间调整影响。 */
    private static final long DAY_CHECK_TICKS = 20L * 30L;

    private final YiyunAFKpond plugin;
    private final FoliaSchedulerAdapter adapter;
    private final ExecutorService asyncExecutor;

    private WrappedTask dailyResetTask;
    private volatile LocalDate currentDay;

    public SchedulerManager(YiyunAFKpond plugin) {
        this.plugin = plugin;
        this.adapter = new FoliaSchedulerAdapter(plugin);
        this.asyncExecutor = Executors.newVirtualThreadPerTaskExecutor();
    }

    public void startAllSchedulers() {
        stopDailyResetTask();
        currentDay = DailyClock.today();
        dailyResetTask = adapter.runSyncRepeating(this::checkNewDay, DAY_CHECK_TICKS, DAY_CHECK_TICKS);
    }

    /** 配置变化（比如修改了重置时间）后重新开始计算。 */
    public void restartAllSchedulers() {
        startAllSchedulers();
    }

    private void checkNewDay() {
        LocalDate today = DailyClock.today();
        if (today.equals(currentDay)) return;
        currentDay = today;
        int count = plugin.getDataManager().resetOnlineDailyData();
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            plugin.getUiManager().markDirty(player);
        }
        plugin.getLogger().info("已进入新的一天（" + today + "），重置了 " + count + " 名在线玩家的今日数据");
    }

    private void stopDailyResetTask() {
        if (dailyResetTask != null) {
            dailyResetTask.cancel();
            dailyResetTask = null;
        }
    }

    public void shutdownAllSchedulers() {
        stopDailyResetTask();
        adapter.cancelAllTasks();
        asyncExecutor.shutdown();
        try {
            if (!asyncExecutor.awaitTermination(5, TimeUnit.SECONDS)) {
                asyncExecutor.shutdownNow();
            }
        } catch (InterruptedException e) {
            asyncExecutor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    public void runAsync(Runnable task) {
        if (asyncExecutor.isShutdown()) {
            task.run();
            return;
        }
        try {
            asyncExecutor.execute(() -> {
                try {
                    task.run();
                } catch (Exception e) {
                    plugin.getLogger().log(java.util.logging.Level.SEVERE, "异步任务执行失败", e);
                }
            });
        } catch (RejectedExecutionException e) {
            task.run();
        }
    }

    public WrappedTask runAsyncRepeating(Runnable task, long delay, long period) {
        return adapter.runAsyncRepeating(task, delay, period);
    }

    public <T> Future<T> submitAsync(Callable<T> task) {
        if (!asyncExecutor.isShutdown()) {
            return asyncExecutor.submit(task);
        }
        CompletableFuture<T> future = new CompletableFuture<>();
        future.completeExceptionally(new RejectedExecutionException("异步执行器已关闭"));
        return future;
    }

    public void runSync(Runnable task) {
        adapter.runSync(task);
    }

    public WrappedTask runSyncRepeating(Runnable task, long delay, long period) {
        return adapter.runSyncRepeating(task, delay, period);
    }

    public FoliaSchedulerAdapter getAdapter() {
        return adapter;
    }
}
