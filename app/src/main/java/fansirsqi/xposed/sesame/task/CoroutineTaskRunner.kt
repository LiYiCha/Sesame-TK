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
import fansirsqi.xposed.sesame.task.antDodo.AntDodo
import fansirsqi.xposed.sesame.task.antFarm.AntFarm
import fansirsqi.xposed.sesame.task.antForest.AntForest
import fansirsqi.xposed.sesame.task.antMember.AntMember
import fansirsqi.xposed.sesame.task.antOcean.AntOcean
import fansirsqi.xposed.sesame.task.antOrchard.AntOrchard
import fansirsqi.xposed.sesame.task.antSports.AntSports
import fansirsqi.xposed.sesame.task.otherTask.OtherTask
import fansirsqi.xposed.sesame.task.otherTask2.OtherTask2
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
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * 统一协程任务编排器：
 * 1. 按模块依赖划分为有序批次，前序批次完成后再启动后续依赖模块
 * 2. 通过 Semaphore 限制最大并发数，独立任务可跨批补位利用空闲槽位
 * 3. 基于活动心跳执行无响应超时保护，并串联停止/暂停/离线/切号闸门
 */
object CoroutineTaskRunner {

    private const val TAG = "CoroutineTaskRunner"
    private const val DEFAULT_MAX_CONCURRENCY = 2
    private const val MIN_CONCURRENCY = 1
    private const val MAX_CONCURRENCY = 4
    private const val DEFAULT_IDLE_TIMEOUT_SEC = 0
    private const val ROUND_WAKELOCK_TIMEOUT_MS = 15 * 60_000L
    private const val STOP_WAIT_TIMEOUT_MS = 3_000L
    private const val MONITOR_SLICE_MS = 1_000L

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

    internal data class BatchPlan(
        val batches: List<List<ModelTask>>,
        val independentTasks: Set<ModelTask>
    )

    internal fun buildBatchPlan(
        tasks: List<ModelTask>,
        energyOnlyMode: Boolean
    ): BatchPlan {
        val enabledTasks = tasks.filter { it.isEnable == true }
        if (enabledTasks.isEmpty()) {
            return BatchPlan(emptyList(), emptySet())
        }

        if (energyOnlyMode) {
            val forestOnly = enabledTasks.filterIsInstance<AntForest>()
            return BatchPlan(
                batches = if (forestOnly.isEmpty()) emptyList() else listOf(forestOnly),
                independentTasks = emptySet()
            )
        }

        val remaining = enabledTasks.toMutableList()
        fun takeBatch(predicate: (ModelTask) -> Boolean): List<ModelTask> {
            val matched = remaining.filter(predicate)
            if (matched.isNotEmpty()) {
                remaining.removeAll(matched)
            }
            return matched
        }

        val batches = buildList<List<ModelTask>> {
            // 1. 运动优先同步步数及森林道具兑换
            takeBatch { it is AntSports }.takeIf { it.isNotEmpty() }?.let(::add)
            // 2. 蚂蚁森林收能量（后续古树/合种/保护地共享能量前置）
            takeBatch { it is AntForest }.takeIf { it.isNotEmpty() }?.let(::add)
            // 3. 森林能量关联消费模块
            takeBatch { it is AncientTree || it is AntCooperate || it is Reserve }
                .takeIf { it.isNotEmpty() }?.let(::add)
            // 4. 海洋模块
            takeBatch { it is AntOcean }.takeIf { it.isNotEmpty() }?.let(::add)
            // 5. 农场与庄园模块
            takeBatch { it is AntOrchard || it is AntFarm }.takeIf { it.isNotEmpty() }?.let(::add)
            // 6. 会员积分与权益任务
            takeBatch { it is AntMember }.takeIf { it.isNotEmpty() }?.let(::add)
            // 7. 神奇物种（依赖森林/会员部分补兑链路）
            takeBatch { it is AntDodo }.takeIf { it.isNotEmpty() }?.let(::add)
            // 8. 其余相互独立的任务模块（可跨批补位占用空闲槽位）
            if (remaining.isNotEmpty()) {
                add(remaining.toList())
            }
        }

        val independentSet = if (batches.isNotEmpty() && remaining.isNotEmpty()) {
            // OtherTask/OtherTask2 内部会运行金豆/会员/炼金子任务，不提前跨批插队
            batches.last().filter { it in remaining && it !is OtherTask && it !is OtherTask2 }.toSet()
        } else {
            emptySet()
        }
        return BatchPlan(batches, independentSet)
    }

    suspend fun runRound(ownerUserId: String?): Boolean = coroutineScope {
        val roundStartAt = monotonicMillis()
        TaskCommon.update()
        val energyOnlyMode = TaskCommon.IS_ENERGY_TIME == true

        val allTasks = Model.modelArray.filterIsInstance<ModelTask>()
        val plan = buildBatchPlan(allTasks, energyOnlyMode)
        if (plan.batches.isEmpty()) {
            Log.runtime(TAG, if (energyOnlyMode) "⏸ 当前为只收能量时间且未启用蚂蚁森林，跳过本轮" else "ℹ 本轮无已启用任务")
            return@coroutineScope !shouldAbort(ownerUserId)
        }

        val maxConcurrency = resolveMaxConcurrency()
        val idleTimeoutMs = resolveIdleTimeoutMs()
        val limiter = Semaphore(maxConcurrency)

        val successCount = AtomicInteger(0)
        val failedCount = AtomicInteger(0)
        val skippedCount = AtomicInteger(0)
        val cancelledCount = AtomicInteger(0)
        val timedOutCount = AtomicInteger(0)

        val totalTasks = plan.batches.sumOf { it.size }
        if (energyOnlyMode) {
            Log.runtime(TAG, "⏸ 当前为只收能量时间【${BaseModel.energyTime.value}】，本轮仅保留蚂蚁森林")
        }
        Log.runtime(TAG, "🚀 开始轮次编排: 共 $totalTasks 个任务，${plan.batches.size} 个批次，并发上限 $maxConcurrency")

        val pending = plan.batches.flatten().toMutableSet()
        val runningJobs = mutableMapOf<ModelTask, Job>()
        var batchIndex = 0
        var abortedByControl = false
        val wakeLease = acquireRoundWakeLock()

        try {
            while (batchIndex < plan.batches.size) {
                currentCoroutineContext().ensureActive()
                if (shouldAbort(ownerUserId)) {
                    abortedByControl = true
                    break
                }

                runningJobs.entries.removeAll { it.value.isCompleted }
                while (batchIndex < plan.batches.size &&
                    plan.batches[batchIndex].none { it in pending || it in runningJobs }
                ) {
                    batchIndex++
                }
                if (batchIndex >= plan.batches.size) break

                for (readyBatchIdx in batchIndex until plan.batches.size) {
                    val freeSlots = maxConcurrency - runningJobs.size
                    if (freeSlots <= 0) break
                    val candidates = plan.batches[readyBatchIdx].filter { task ->
                        task in pending && (readyBatchIdx == batchIndex || task in plan.independentTasks)
                    }.take(freeSlots)

                    for (task in candidates) {
                        if (shouldAbort(ownerUserId)) {
                            abortedByControl = true
                            break
                        }
                        pending.remove(task)
                        val job = launchGuardedTask(
                            task = task,
                            ownerUserId = ownerUserId,
                            limiter = limiter,
                            idleTimeoutMs = idleTimeoutMs,
                            successCount = successCount,
                            failedCount = failedCount,
                            skippedCount = skippedCount,
                            cancelledCount = cancelledCount,
                            timedOutCount = timedOutCount
                        )
                        runningJobs[task] = job
                    }
                    if (abortedByControl) break
                }

                if (abortedByControl) break
                if (runningJobs.isNotEmpty()) {
                    select<Unit> {
                        runningJobs.values.forEach { job -> job.onJoin {} }
                    }
                }
            }

            if (abortedByControl && runningJobs.isNotEmpty()) {
                withContext(NonCancellable) {
                    runningJobs.forEach { (task, job) ->
                        if (!job.isCompleted) {
                            job.cancel()
                            task.stopTaskAndWait(STOP_WAIT_TIMEOUT_MS)
                        }
                    }
                }
            } else {
                runningJobs.values.forEach { it.join() }
            }
        } catch (ce: CancellationException) {
            abortedByControl = true
            withContext(NonCancellable) {
                runningJobs.forEach { (task, job) ->
                    if (!job.isCompleted) {
                        job.cancel()
                        task.stopTaskAndWait(STOP_WAIT_TIMEOUT_MS)
                    }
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
        limiter: Semaphore,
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
            limiter.acquire()
            slotHeld = true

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
            if (slotHeld) {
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
        if (TaskScheduler.isStopped() || TaskScheduler.isPaused() || ApplicationHook.isOffline()) {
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

    private fun resolveMaxConcurrency(): Int = runCatching {
        (BaseModel.taskMaxConcurrency.value ?: DEFAULT_MAX_CONCURRENCY)
            .coerceIn(MIN_CONCURRENCY, MAX_CONCURRENCY)
    }.getOrDefault(DEFAULT_MAX_CONCURRENCY)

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
