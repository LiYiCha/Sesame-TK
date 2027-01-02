package fansirsqi.xposed.sesame.task

import fansirsqi.xposed.sesame.hook.ApplicationHook
import fansirsqi.xposed.sesame.hook.context.AppContext
import fansirsqi.xposed.sesame.hook.resource.WakeLockManager
import fansirsqi.xposed.sesame.hook.scheduler.TaskScheduler
import fansirsqi.xposed.sesame.model.BaseModel
import fansirsqi.xposed.sesame.model.Model
import fansirsqi.xposed.sesame.task.ModelTask.TaskExecutionOutcome
import fansirsqi.xposed.sesame.task.ancientTree.AncientTree
import fansirsqi.xposed.sesame.task.antCooperate.AntCooperate
import fansirsqi.xposed.sesame.task.antForest.AntForest
import fansirsqi.xposed.sesame.task.antSports.AntSports
import fansirsqi.xposed.sesame.task.reserve.Reserve
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.maps.UserMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * 统一协程任务编排器：
 * 1. 按独立业务线并行启动（仅保留森林前置软顺序：运动 -> 森林 -> 古树/合种/保护地），避免慢任务或息屏阻塞其他模块
 * 2. 错峰 120ms 启动各业务线，可选并发上限（默认 0 不限）
 * 3. 串联停止/暂停/离线/切号闸门、可选心跳超时及轮次汇总
 */
object CoroutineTaskRunner {

    private const val TAG = "CoroutineTaskRunner"
    private const val MAX_CONCURRENCY_LIMIT = 16
    private const val DEFAULT_IDLE_TIMEOUT_SEC = 0
    private const val ROUND_WAKELOCK_TIMEOUT_MS = 15 * 60_000L
    private const val STOP_WAIT_TIMEOUT_MS = 3_000L
    private const val MONITOR_SLICE_MS = 1_000L
    private const val LAUNCH_STAGGER_MS = 120L
    private const val SPORTS_SOFT_WAIT_MS = 30_000L

    private val activeRunJob = AtomicReference<Job?>(null)

    /**
     * 供 TaskScheduler 在单线程执行器上同步阻塞等待整轮编排完成。
     * 外层线程被 interrupt 时，runBlocking 会将取消信号传播到全部在途任务。
     */
    @JvmStatic
    fun runMainRoundBlocking(ownerUserId: String?): Boolean {
        return try {
            runBlocking(Dispatchers.Default) {
                val job = currentCoroutineContext()[Job]
                activeRunJob.set(job)
                try {
                    runRound(ownerUserId)
                } finally {
                    activeRunJob.compareAndSet(job, null)
                }
            }
        } catch (_: CancellationException) {
            Log.runtime(TAG, "⏸ 本轮任务编排已取消")
            false
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            Log.runtime(TAG, "⏸ 本轮任务编排被中断")
            false
        }
    }

    @JvmStatic
    fun cancelActiveRun() {
        activeRunJob.getAndSet(null)?.cancel()
    }

    internal data class LanePlan(
        val sportsTask: ModelTask?,
        val forestTask: ModelTask?,
        val forestConsumers: List<ModelTask>,
        val parallelTasks: List<ModelTask>
    ) {
        val totalCount: Int
            get() = (if (sportsTask != null) 1 else 0) +
                (if (forestTask != null) 1 else 0) +
                forestConsumers.size +
                parallelTasks.size
    }

    internal fun buildLanePlan(
        tasks: List<ModelTask>,
        energyOnlyMode: Boolean
    ): LanePlan {
        val enabledTasks = tasks.filter { it.isEnable == true }
        if (enabledTasks.isEmpty()) {
            return LanePlan(null, null, emptyList(), emptyList())
        }
        if (energyOnlyMode) {
            return LanePlan(
                sportsTask = null,
                forestTask = enabledTasks.firstOrNull { it is AntForest },
                forestConsumers = emptyList(),
                parallelTasks = emptyList()
            )
        }
        val sports = enabledTasks.firstOrNull { it is AntSports }
        val forest = enabledTasks.firstOrNull { it is AntForest }
        val consumers = enabledTasks.filter { it is AncientTree || it is AntCooperate || it is Reserve }
        val reserved = buildSet<ModelTask> {
            if (sports != null) add(sports)
            if (forest != null) add(forest)
            addAll(consumers)
        }
        val parallel = enabledTasks.filter { it !in reserved }
        return LanePlan(sports, forest, consumers, parallel)
    }

    suspend fun runRound(ownerUserId: String?): Boolean = coroutineScope {
        val roundStartAt = monotonicMillis()
        TaskCommon.update()
        val energyOnlyMode = TaskCommon.IS_ENERGY_TIME == true

        val allTasks = Model.modelArray.filterIsInstance<ModelTask>()
        val plan = buildLanePlan(allTasks, energyOnlyMode)
        if (plan.totalCount == 0) {
            Log.runtime(TAG, if (energyOnlyMode) "⏸ 当前为只收能量时间且未启用蚂蚁森林，跳过本轮" else "ℹ 本轮无已启用任务")
            return@coroutineScope !shouldAbort(ownerUserId)
        }

        val maxConcurrency = resolveParallelLimit()
        val idleTimeoutMs = resolveIdleTimeoutMs()
        val limiter = if (maxConcurrency > 0) Semaphore(maxConcurrency) else null

        val successCount = AtomicInteger(0)
        val failedCount = AtomicInteger(0)
        val skippedCount = AtomicInteger(0)
        val cancelledCount = AtomicInteger(0)
        val timedOutCount = AtomicInteger(0)

        if (energyOnlyMode) {
            Log.runtime(TAG, "⏸ 当前为只收能量时间【${BaseModel.energyTime.value}】，本轮仅保留蚂蚁森林")
        }
        val limitText = if (maxConcurrency > 0) "上限 $maxConcurrency" else "不限"
        Log.runtime(TAG, "🚀 开始轮次编排: 共 ${plan.totalCount} 个任务，并发$limitText")

        val allJobs = mutableListOf<Job>()
        var abortedByControl = false
        val wakeLease = acquireRoundWakeLock()

        try {
            // 1. 森林业务线：运动 -> (最多软等 30s) -> 森林 -> 古树/合种/保护地
            if (plan.sportsTask != null || plan.forestTask != null || plan.forestConsumers.isNotEmpty()) {
                allJobs += async {
                    var sportsJob: Job? = null
                    if (plan.sportsTask != null && !shouldAbort(ownerUserId)) {
                        sportsJob = launchGuardedTask(
                            plan.sportsTask, ownerUserId, limiter, idleTimeoutMs,
                            successCount, failedCount, skippedCount, cancelledCount, timedOutCount
                        )
                    }
                    if (plan.forestTask != null) {
                        if (sportsJob != null) {
                            withTimeoutOrNull(SPORTS_SOFT_WAIT_MS) { sportsJob.join() }
                        }
                        if (!shouldAbort(ownerUserId)) {
                            val forestJob = launchGuardedTask(
                                plan.forestTask, ownerUserId, limiter, idleTimeoutMs,
                                successCount, failedCount, skippedCount, cancelledCount, timedOutCount
                            )
                            forestJob.join()
                        }
                    }
                    if (plan.forestConsumers.isNotEmpty() && !shouldAbort(ownerUserId)) {
                        val consumerJobs = plan.forestConsumers.map { consumer ->
                            launchGuardedTask(
                                consumer, ownerUserId, limiter, idleTimeoutMs,
                                successCount, failedCount, skippedCount, cancelledCount, timedOutCount
                            )
                        }
                        consumerJobs.forEach { it.join() }
                    }
                    sportsJob?.join()
                }
            }

            // 2. 其余模块全部立即错峰启动，绝不被森林或单个慢任务饿死
            for (task in plan.parallelTasks) {
                currentCoroutineContext().ensureActive()
                if (shouldAbort(ownerUserId)) {
                    abortedByControl = true
                    break
                }
                delay(LAUNCH_STAGGER_MS)
                allJobs += launchGuardedTask(
                    task, ownerUserId, limiter, idleTimeoutMs,
                    successCount, failedCount, skippedCount, cancelledCount, timedOutCount
                )
            }

            if (abortedByControl && allJobs.isNotEmpty()) {
                withContext(NonCancellable) {
                    allJobs.forEach { it.cancel() }
                    withTimeoutOrNull(STOP_WAIT_TIMEOUT_MS) {
                        allJobs.forEach { it.join() }
                    }
                }
            } else {
                allJobs.forEach { it.join() }
            }
        } catch (ce: CancellationException) {
            abortedByControl = true
            withContext(NonCancellable) {
                allJobs.forEach { it.cancel() }
                withTimeoutOrNull(STOP_WAIT_TIMEOUT_MS) {
                    allJobs.forEach { it.join() }
                }
            }
            throw ce
        } finally {
            runCatching { wakeLease?.close() }
        }

        val elapsedMs = monotonicMillis() - roundStartAt
        Log.runtime(
            TAG,
            "📊 轮次结束 (${elapsedMs}ms) | 成功 ${successCount.get()} | 失败 ${failedCount.get()} | " +
                "跳过 ${skippedCount.get()} | 中断 ${cancelledCount.get()} | 超时 ${timedOutCount.get()}"
        )
        return@coroutineScope !abortedByControl && !shouldAbort(ownerUserId)
    }

    private fun CoroutineScope.launchGuardedTask(
        task: ModelTask,
        ownerUserId: String?,
        limiter: Semaphore?,
        idleTimeoutMs: Long,
        successCount: AtomicInteger,
        failedCount: AtomicInteger,
        skippedCount: AtomicInteger,
        cancelledCount: AtomicInteger,
        timedOutCount: AtomicInteger
    ): Job = async {
        var slotHeld = false
        var timedOut = false
        var execJob: Deferred<TaskExecutionOutcome>? = null
        val taskName = task.getName() ?: task.javaClass.simpleName
        val startAt = monotonicMillis()
        try {
            if (limiter != null) {
                limiter.acquire()
                slotHeld = true
            }

            if (shouldAbort(ownerUserId)) {
                cancelledCount.incrementAndGet()
                return@async
            }
            fansirsqi.xposed.sesame.util.RuntimeHooks.awaitIfPausedSuspend()
            if (shouldAbort(ownerUserId)) {
                cancelledCount.incrementAndGet()
                return@async
            }

            val deferred = async { task.runRoundForRunner() }
            execJob = deferred
            val outcome = awaitWithHeartbeat(task, deferred, taskName, ownerUserId, idleTimeoutMs)
            val costMs = monotonicMillis() - startAt
            when (outcome) {
                TaskExecutionOutcome.SUCCESS -> {
                    successCount.incrementAndGet()
                    Log.runtime(TAG, "✅ 完成 [$taskName] (${costMs}ms)")
                }
                TaskExecutionOutcome.FAILED -> {
                    failedCount.incrementAndGet()
                    Log.runtime(TAG, "❌ 失败 [$taskName] (${costMs}ms)")
                }
                TaskExecutionOutcome.SKIPPED -> {
                    skippedCount.incrementAndGet()
                }
                TaskExecutionOutcome.CANCELLED -> {
                    cancelledCount.incrementAndGet()
                    Log.runtime(TAG, "⏸ 中断 [$taskName] (${costMs}ms)")
                }
                TaskExecutionOutcome.TIMED_OUT -> {
                    timedOut = true
                    timedOutCount.incrementAndGet()
                    Log.runtime(TAG, "⏱ 无响应超时已中止 [$taskName] (${costMs}ms)")
                }
            }
        } catch (ce: CancellationException) {
            cancelledCount.incrementAndGet()
            throw ce
        } finally {
            withContext(NonCancellable) {
                execJob?.let {
                    if (!it.isCompleted) {
                        it.cancel()
                        if (timedOut) {
                            task.interruptCurrentRoundWorker(STOP_WAIT_TIMEOUT_MS)
                        } else {
                            task.stopTaskAndWait(STOP_WAIT_TIMEOUT_MS)
                        }
                        runCatching { it.join() }
                    }
                }
            }
            if (slotHeld && limiter != null) {
                limiter.release()
                slotHeld = false
            }
        }
    }

    private suspend fun awaitWithHeartbeat(
        task: ModelTask,
        deferred: Deferred<TaskExecutionOutcome>,
        taskName: String,
        ownerUserId: String?,
        idleTimeoutMs: Long
    ): TaskExecutionOutcome {
        while (!deferred.isCompleted) {
            currentCoroutineContext().ensureActive()
            if (shouldAbort(ownerUserId)) {
                if (!deferred.isCompleted) {
                    deferred.cancel()
                    task.stopTaskAndWait(STOP_WAIT_TIMEOUT_MS)
                }
                return TaskExecutionOutcome.CANCELLED
            }
            if (TaskScheduler.isPaused()) {
                // 软暂停期间冻结空闲看门狗，避免长时间挂起被误判超时
                task.touchActivity()
                withTimeoutOrNull(MONITOR_SLICE_MS) {
                    deferred.join()
                }
                continue
            }
            if (idleTimeoutMs > 0L && task.idleDurationMs() >= idleTimeoutMs) {
                if (!deferred.isCompleted) {
                    Log.runtime(TAG, "⚠ [$taskName] 连续 ${idleTimeoutMs / 1000L}s 无活动心跳，仅中止本轮等待")
                    deferred.cancel()
                    task.interruptCurrentRoundWorker(STOP_WAIT_TIMEOUT_MS)
                }
                return TaskExecutionOutcome.TIMED_OUT
            }
            withTimeoutOrNull(MONITOR_SLICE_MS) {
                deferred.join()
            }
        }
        return try {
            deferred.await()
        } catch (_: CancellationException) {
            TaskExecutionOutcome.CANCELLED
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "任务执行异常: $taskName", t)
            TaskExecutionOutcome.FAILED
        }
    }

    private fun shouldAbort(ownerUserId: String?): Boolean {
        if (TaskScheduler.isStopped() || ApplicationHook.isOffline()) {
            return true
        }
        if (!ownerUserId.isNullOrEmpty()) {
            val currentUid = UserMap.currentUid
            if (currentUid != null && currentUid != ownerUserId) {
                return true
            }
        }
        return false
    }

    private fun monotonicMillis(): Long = System.nanoTime() / 1_000_000L

    private fun resolveParallelLimit(): Int = runCatching {
        val raw = BaseModel.taskParallelLimit.value ?: 0
        if (raw <= 0) 0 else raw.coerceIn(1, MAX_CONCURRENCY_LIMIT)
    }.getOrDefault(0)

    private fun resolveIdleTimeoutMs(): Long = runCatching {
        val sec = BaseModel.taskIdleTimeoutSec.value ?: DEFAULT_IDLE_TIMEOUT_SEC
        if (sec <= 0) 0L else sec.coerceIn(30, 1800) * 1000L
    }.getOrDefault(0L)

    private fun acquireRoundWakeLock(): WakeLockManager.WakeLockLease? = runCatching {
        if (BaseModel.stayAwake.value != true) return null
        val ctx = AppContext.getContext() ?: return null
        WakeLockManager.acquire(ctx, ROUND_WAKELOCK_TIMEOUT_MS, "TaskRound")
    }.getOrNull()
}
