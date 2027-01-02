package fansirsqi.xposed.sesame.hook.scheduler;

import java.util.Calendar;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import fansirsqi.xposed.sesame.data.Config;
import fansirsqi.xposed.sesame.hook.ApplicationHook;
import fansirsqi.xposed.sesame.hook.config.ConfigApplyManager;
import fansirsqi.xposed.sesame.hook.context.AppContext;
import fansirsqi.xposed.sesame.hook.lifecycle.LifecycleManager;
import fansirsqi.xposed.sesame.hook.resource.ExecutorManager;
import fansirsqi.xposed.sesame.model.BaseModel;
import fansirsqi.xposed.sesame.task.ModelTask;
import fansirsqi.xposed.sesame.task.TaskCommon;
import fansirsqi.xposed.sesame.util.Log;
import fansirsqi.xposed.sesame.util.Notify;
import fansirsqi.xposed.sesame.util.RuntimeHooks;
import fansirsqi.xposed.sesame.util.TimeUtil;
import fansirsqi.xposed.sesame.util.maps.UserMap;

/**
 * 任务调度器
 * 负责管理任务执行器和调度器，处理任务调度逻辑
 */
public class TaskScheduler {
    private static final String TAG = TaskScheduler.class.getSimpleName();

    // 单例执行器 - 用于任务调度
    private static volatile ExecutorService taskExecutor;
    private static final Object executorLock = new Object();

    // 调度器 - 用于定时任务
    private static volatile ScheduledExecutorService scheduler;
    private static volatile ScheduledFuture<?> scheduledTask;
    private static final Object schedulerLock = new Object();

    // 执行状态控制
    private static final AtomicBoolean isExecuting = new AtomicBoolean(false);
    private static final AtomicBoolean isScheduled = new AtomicBoolean(false);
    private static final AtomicBoolean isShuttingDown = new AtomicBoolean(false);
    private static final AtomicBoolean isPaused = new AtomicBoolean(false);
    private static final AtomicBoolean isStopped = new AtomicBoolean(false);

    static {
        RuntimeHooks.registerTaskHooks(
                TaskScheduler::isStopped,
                () -> {
                    ModelTask.touchCurrentActivity();
                    return kotlin.Unit.INSTANCE;
                }
        );
        RuntimeHooks.registerToastShower(msg -> {
            fansirsqi.xposed.sesame.hook.Toast.show(msg);
            return kotlin.Unit.INSTANCE;
        });
        RuntimeHooks.registerPauseChecker(TaskScheduler::isPaused);
    }

    // 当前正在执行的主任务句柄：停止时用于立即中断（引用由下次提交覆盖，不在任务 finally 中清空以避免误清新任务）
    private static volatile Future<?> executingTask;

    public static void setPaused(boolean paused) {
        isPaused.set(paused);
        if (!paused) {
            RuntimeHooks.notifyPauseStateChanged();
        }
    }

    public static boolean isPaused() {
        return isPaused.get();
    }

    /**
     * 设置停止状态，停止后阻止 executor 自动复活
     */
    public static void setStopped(boolean stopped) {
        isStopped.set(stopped);
        if (stopped) {
            RuntimeHooks.notifyPauseStateChanged();
        }
    }

    public static boolean isStopped() {
        return isStopped.get();
    }

    // 最小执行间隔（毫秒）
    private static final long MIN_EXECUTION_INTERVAL = 2000L;
    // 优雅关闭超时时间（秒）
    private static final int SHUTDOWN_TIMEOUT_SECONDS = 5;

    private static volatile long lastExecTime = 0;

    /**
     * 获取单例任务执行器（双重检查锁定）
     */
    private static ExecutorService getTaskExecutor() {
        if (isShuttingDown.get() || isStopped.get()) {
            return null;
        }

        ExecutorService executor = taskExecutor;
        if (executor == null || executor.isShutdown()) {
            synchronized (executorLock) {
                executor = taskExecutor;
                if (executor == null || executor.isShutdown()) {
                    taskExecutor = Executors.newSingleThreadExecutor(r -> {
                        Thread t = new Thread(r, "SesameTaskExecutor");
                        t.setDaemon(false);
                        return t;
                    });
                    executor = taskExecutor;
                }
            }
        }
        return executor;
    }

    /**
     * 获取单例调度器（双重检查锁定）
     */
    private static ScheduledExecutorService getScheduler() {
        if (isShuttingDown.get() || isStopped.get()) {
            return null;
        }

        ScheduledExecutorService sched = scheduler;
        if (sched == null || sched.isShutdown()) {
            synchronized (schedulerLock) {
                sched = scheduler;
                if (sched == null || sched.isShutdown()) {
                    scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
                        Thread t = new Thread(r, "SesameScheduler");
                        t.setDaemon(false);
                        return t;
                    });
                    sched = scheduler;
                }
            }
        }
        return sched;
    }

    /**
     * 优雅关闭执行器（带超时）
     * 使用 ExecutorManager 进行资源管理和泄漏检测
     */
    public static void shutdownExecutors() {
        if (!isShuttingDown.compareAndSet(false, true)) {
            return;
        }

        try {
            // 立即中断当前正在执行的主任务（cancel(true) 发送中断信号）
            fansirsqi.xposed.sesame.task.CoroutineTaskRunner.cancelActiveRun();
            Future<?> runningTask = executingTask;
            executingTask = null;

            if (runningTask != null && !runningTask.isDone()) {
                runningTask.cancel(true);
            }

            // 先取消调度任务
            synchronized (schedulerLock) {
                if (scheduledTask != null) {
                    scheduledTask.cancel(true);
                    scheduledTask = null;
                }
                isScheduled.set(false);

                // 使用 ExecutorManager 优雅关闭调度器
                if (scheduler != null) {
                    ExecutorManager.shutdownScheduler(scheduler, "SesameScheduler", SHUTDOWN_TIMEOUT_SECONDS);
                    scheduler = null;
                }
            }

            synchronized (executorLock) {
                // 使用 ExecutorManager 优雅关闭执行器
                if (taskExecutor != null) {
                    ExecutorManager.shutdownExecutor(taskExecutor, "SesameTaskExecutor", SHUTDOWN_TIMEOUT_SECONDS);
                    taskExecutor = null;
                }
                isExecuting.set(false);
            }
        } finally {
            isShuttingDown.set(false);
        }
    }

    /**
     * 主任务执行逻辑
     */
    private static void executeMainTask() {
        try {
            if (isShuttingDown.get() || isStopped.get()) {
                return;
            }

            if (isPaused.get()) {
                Log.runtime("⏸ 任务已暂停，跳过本次执行");
                scheduleNextExecution(System.currentTimeMillis());
                return;
            }

            // 配置热更新/运行变更期间不与定时全量调度交叉执行
            if (ConfigApplyManager.isApplying()) {
                Log.runtime("⚙ 配置热更新进行中，延后执行本次调度");
                executeDelayedTask(2000L);
                return;
            }

            TaskCommon.update();
            if (TaskCommon.IS_MODULE_SLEEP_TIME) {
                Log.runtime("️💤跳过执行-休眠时间");
                return;
            }

            if (!LifecycleManager.isInit()) {
                Log.runtime("️🐣跳过执行-未初始化");
                return;
            }

            if (!Config.isLoaded()) {
                Log.runtime("️⚙跳过执行-用户模块配置未加载");
                return;
            }

            long currentTime = System.currentTimeMillis();
            long elapsedSinceLastExec = currentTime - lastExecTime;
            if (elapsedSinceLastExec < MIN_EXECUTION_INTERVAL) {
                // 间隔保护仅用于防抖：补足剩余间隔后立即重试，
                // 而不是跟随执行间隔（可能长达数十分钟）续排
                long retryDelay = MIN_EXECUTION_INTERVAL - elapsedSinceLastExec;
                Log.runtime("间隔防抖，" + retryDelay + "ms后重试");
                executeDelayedTask(retryDelay);
                return;
            }

            String currentUid = UserMap.getCurrentUid();
            String targetUid = ApplicationHook.getUserId();
            if (targetUid == null) {
                Log.runtime("当前无登录用户，跳过自动登录");
                return;
            }
            if (!targetUid.equals(currentUid)) {
                Log.runtime("用户已切换，重新登录");
                LifecycleManager.reLogin();
                return;
            }

            Log.runtime("⚡ 开始执行");
            lastExecTime = currentTime;

            fansirsqi.xposed.sesame.task.CoroutineTaskRunner.runMainRoundBlocking(targetUid);
            if (!isShuttingDown.get() && !isStopped.get() && !isPaused.get()) {
                scheduleNextExecution(System.currentTimeMillis());
            }

        } catch (Exception e) {
            Log.runtime(TAG, "❌执行异常");
            Log.printStackTrace(TAG, e);
            if (!isShuttingDown.get() && !isStopped.get() && !isPaused.get()) {
                scheduleNextExecution(System.currentTimeMillis());
            }
        }
    }

    /**
     * 调度定时执行（线程安全版本）
     */
    private static void scheduleNextExecution(long execTime) {
        if (isShuttingDown.get() || isStopped.get()) {
            return;
        }
        // 防止重复调度
        if (!isScheduled.compareAndSet(false, true)) {
            return;
        }

        try {
            int checkInterval = BaseModel.getCheckInterval().getValue();
            long delayMillis = checkInterval;

            try {
                List<String> execAtTimeList = BaseModel.getExecAtTimeList().getValue();
                if (execAtTimeList != null && !execAtTimeList.isEmpty()) {
                    Calendar lastExecTimeCalendar = TimeUtil.getCalendarByTimeMillis(execTime);
                    Calendar nextExecTimeCalendar = TimeUtil.getCalendarByTimeMillis(execTime + checkInterval);

                    for (String execAtTime : execAtTimeList) {
                        Calendar execAtTimeCalendar = TimeUtil.getTodayCalendarByTimeStr(execAtTime);
                        if (execAtTimeCalendar != null
                                && lastExecTimeCalendar.compareTo(execAtTimeCalendar) < 0
                                && nextExecTimeCalendar.compareTo(execAtTimeCalendar) > 0) {
                            delayMillis = execAtTimeCalendar.getTimeInMillis() - execTime;
                            Log.runtime("设置定时执行:" + execAtTime);
                            break;
                        }
                    }
                }
            } catch (Exception e) {
                Log.runtime("execAtTime err：" + e.getMessage());
                Log.printStackTrace(TAG, e);
            }

            scheduleDelayedExecution(delayMillis);
        } catch (Exception e) {
            isScheduled.set(false);
            Log.runtime(TAG, "scheduleNextExecution err：" + e.getMessage());
            Log.printStackTrace(TAG, e);
        }
    }

    /**
     * 使用调度器延迟执行任务
     */
    private static void scheduleDelayedExecution(long delayMillis) {
        delayMillis = Math.max(delayMillis, 1000L);

        synchronized (schedulerLock) {
            try {
                if (scheduledTask != null && !scheduledTask.isDone()) {
                    scheduledTask.cancel(true);
                    scheduledTask = null;
                }

                ScheduledExecutorService sched = getScheduler();
                if (sched == null || sched.isShutdown()) {
                    isScheduled.set(false);
                    return;
                }

                final long finalDelay = delayMillis;
                scheduledTask = sched.schedule(() -> {
                    isScheduled.set(false);
                    executeTaskWrapper();
                }, delayMillis, TimeUnit.MILLISECONDS);

                try {
                    Notify.updateNextExecText(System.currentTimeMillis() + finalDelay);
                } catch (Exception e) {
                    Log.printStackTrace(e);
                }
            } catch (RejectedExecutionException e) {
                isScheduled.set(false);
            } catch (Exception e) {
                Log.printStackTrace(TAG, e);
                isScheduled.set(false);
            }
        }
    }

    /**
     * 包装执行主任务的方法，处理线程安全
     */
    private static void executeTaskWrapper() {
        if (isShuttingDown.get() || isStopped.get()) {
            return;
        }

        if (!isExecuting.compareAndSet(false, true)) {
            return;
        }

        ExecutorService executor = getTaskExecutor();
        if (executor == null || executor.isShutdown()) {
            isExecuting.set(false);
            return;
        }

        try {
            // 保存任务句柄供 shutdownExecutors() 立即中断；
            // 任务完成时不在 finally 中清空 executingTask（isExecuting 已用 CAS 串行化提交，
            // 陈旧引用只会被下一次提交覆盖或被 shutdown 的 isDone 判断无害化，避免误清新任务）
            executingTask = executor.submit(() -> {
                try {
                    executeMainTask();
                } finally {
                    isExecuting.set(false);
                }
            });
        } catch (RejectedExecutionException e) {
            isExecuting.set(false);
        }
    }

    /**
     * 执行任务（公共方法）
     */
    public static void executeTask() {
        executeTaskWrapper();
    }

    /**
     * 延迟执行任务（公共方法）
     */
    public static void executeDelayedTask(long delayMillis) {
        if (isShuttingDown.get() || isStopped.get()) {
            return;
        }

        delayMillis = Math.max(delayMillis, 1000L);

        synchronized (schedulerLock) {
            try {
                if (scheduledTask != null && !scheduledTask.isDone()) {
                    scheduledTask.cancel(true);
                    scheduledTask = null;
                }

                ScheduledExecutorService sched = getScheduler();
                if (sched == null || sched.isShutdown()) {
                    return;
                }

                isScheduled.set(true);
                final long finalDelay = delayMillis;
                scheduledTask = sched.schedule(() -> {
                    isScheduled.set(false);
                    executeTask();
                }, delayMillis, TimeUnit.MILLISECONDS);

                try {
                    Notify.updateNextExecText(System.currentTimeMillis() + finalDelay);
                } catch (Exception e) {
                    Log.printStackTrace(e);
                }
            } catch (RejectedExecutionException e) {
                isScheduled.set(false);
            } catch (Exception e) {
                Log.printStackTrace(TAG, e);
                isScheduled.set(false);
            }
        }
    }

    /**
     * 取消调度任务
     */
    public static void cancelScheduledTask() {
        synchronized (schedulerLock) {
            if (scheduledTask != null) {
                scheduledTask.cancel(true);
                scheduledTask = null;
            }
            isScheduled.set(false);
        }
    }

    /**
     * 检查是否正在执行
     */
    public static boolean isExecuting() {
        return isExecuting.get();
    }

    /**
     * 检查是否已调度
     */
    public static boolean isScheduled() {
        return isScheduled.get();
    }
}
