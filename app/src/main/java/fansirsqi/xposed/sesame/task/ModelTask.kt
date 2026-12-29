package fansirsqi.xposed.sesame.task

import android.annotation.SuppressLint
import fansirsqi.xposed.sesame.hook.keepalive.SmartSchedulerManager
import fansirsqi.xposed.sesame.hook.core.ModuleScope
import fansirsqi.xposed.sesame.hook.scheduler.TaskScheduler
import fansirsqi.xposed.sesame.data.Status
import fansirsqi.xposed.sesame.model.BaseModel
import fansirsqi.xposed.sesame.model.Model
import fansirsqi.xposed.sesame.model.ModelFields
import fansirsqi.xposed.sesame.model.ModelType
import fansirsqi.xposed.sesame.task.antForest.AntForest
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.Notify.setStatusTextExec
import fansirsqi.xposed.sesame.util.Notify.updateNextExecText
import fansirsqi.xposed.sesame.util.StringUtil
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import lombok.Setter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * 基于协程的抽象任务模型类
 *
 * 这是Sesame-TK框架中的核心任务执行类，提供了以下功能：
 * 1. 基于Kotlin协程的任务生命周期管理（启动、停止、暂停）
 * 2. 协程子任务管理（添加、移除、执行）
 * 3. 任务执行统计和监控
 * 4. 统一的顺序、并行、多轮执行模式
 * 5. 协程调度器管理和任务调度
 * 6. 结构化并发和错误处理
 *
 * 主要组件：
 * - taskScope: 任务协程作用域
 * - childTaskMap: 子任务映射表
 * - executionMutex: 执行互斥锁
 * - runCents: 任务运行次数计数器
 *
 * 使用方式：
 * 继承此类并实现抽象方法：getName(), getFields(), check(), run()
 *
 * @author Sesame-TK Team
 */
abstract class ModelTask : Model() {
    /**
     * 任务单轮执行结果状态，供统一调度器统计与后续依赖判定使用
     */
    enum class TaskExecutionOutcome {
        SUCCESS,
        FAILED,
        SKIPPED,
        CANCELLED,
        TIMED_OUT
    }

    /** 任务协程作用域 */
    private var taskScope: CoroutineScope? = null

    /** 子任务映射表，存储当前任务的所有子任务 */
    private val childTaskMap: MutableMap<String, ChildModelTask> = ConcurrentHashMap()

    /** 执行互斥锁，防止重复执行 */
    private val executionMutex = Mutex()

    /** 任务运行次数计数器 */
    var runCents: Int = 0
        private set

    /** 任务是否正在运行 */
    @Volatile
    var isRunning = false
        protected set

    /**
     * 运行代数：每次 stopTask 或独立重启都会自增。
     * 旧协程结束时仅当代数未变化才清理状态，避免误清新协程设置的状态。
     */
    @Volatile
    private var runGeneration = 0

    /** 当前执行轮次的底层工作线程引用与完成标记，避免误中断已归还线程池的 IO 线程 */
    @Volatile
    private var activeWorkerThread: Thread? = null

    @Volatile
    private var activeWorkerDone: java.util.concurrent.atomic.AtomicBoolean? = null

    /** 最近一次活动时间（启动/RPC/休眠心跳），用于检测无响应假死 */
    @Volatile
    private var lastActivityAtMs: Long = 0L

    fun touchActivity() {
        lastActivityAtMs = System.currentTimeMillis()
    }

    fun idleDurationMs(nowMs: Long = System.currentTimeMillis()): Long {
        val last = lastActivityAtMs
        return if (last <= 0L) 0L else (nowMs - last).coerceAtLeast(0L)
    }

    /** 当前是否正在执行（供 Java 端读取） */
    fun isTaskRunning(): Boolean = isRunning

    /** 增加任务运行次数 */
    fun addRunCents() {
        this.runCents += 1
    }

    /**
     * 准备任务执行环境
     */
    override fun prepare() {
        if (taskScope == null) {
            taskScope = CoroutineScope(
                Dispatchers.Default +
                        SupervisorJob() +
                        CoroutineName("ModelTask-${getName()}")
            )
        }
    }

    /**
     * 确保协程作用域初始化
     */
    private fun ensureTaskScope() {
        if (taskScope == null || !taskScope!!.isActive) {
            taskScope =
                CoroutineScope(Dispatchers.Default + SupervisorJob() + CoroutineName("Task-$id"))
        }
    }

    val id: String
        /** 获取任务ID，默认使用toString()方法  */
        get() = toString()

    /** 获取模型类型，固定返回TASK  */
    override fun getType(): ModelType {
        return ModelType.TASK
    }

    /** 获取任务名称，子类必须实现  */
    abstract override fun getName(): String?

    /** 获取任务字段配置，子类必须实现  */
    abstract override fun getFields(): ModelFields?

    /** 检查任务是否可以执行  */
    open fun check(): Boolean {
        TaskCommon.update()

        // 只有蚂蚁森林启用且当前不是蚂蚁森林任务时，才拦截能量时间
        if (getName() != "蚂蚁森林") {
            val antForest = getModel(AntForest::class.java)
            if (antForest != null && antForest.isEnable) {
                if (TaskCommon.IS_ENERGY_TIME) {
                    Log.runtime(getName() ?: "Task", "⏸ 当前为只收能量时间【${BaseModel.energyTime.value}】，停止执行${getName()}任务！")
                    return false
                }
            }
        }

        // 模块休眠检查
        if (TaskCommon.IS_MODULE_SLEEP_TIME) {
            Log.runtime(getName() ?: "Task", "💤 模块休眠时间【${BaseModel.modelSleepTime.value}】停止执行${getName()}任务！")
            return false
        }
        return true
    }

    /**
     * 执行任务的具体逻辑（协程版本）
     * Kotlin子类应该覆盖此方法
     */
    protected open suspend fun runSuspend() {
        // 使用 runInterruptibly 运行 Java 兼容的 run 方法，以保证协程取消时能自动中断阻塞线程中的 Thread.sleep()
        runInterruptible {
            runJava()
        }
    }

    /**
     * 执行任务的具体逻辑（Java兼容版本）
     * Java子类应该覆盖此方法
     */
    protected open fun runJava() {
        // 子类必须覆盖 runSuspend() 或 runJava() 之一
        throw NotImplementedError("子类必须实现 runSuspend() 或 runJava() 方法")
    }

    /**
     * 最终调用的run方法
     * 子类不应该直接覆盖此方法
     */
    suspend fun run() {
        runSuspend()
    }

    /** 检查是否存在指定ID的子任务 */
    fun hasChildTask(childId: String): Boolean {
        return childTaskMap.containsKey(childId)
    }

    /**
     * 添加子任务（协程版本，内部使用）
     * @param childTask 要添加的子任务
     */
    private suspend fun addChildTaskSuspend(childTask: ChildModelTask) {
        ensureTaskScope()
        val childId = childTask.id

        // 取消已存在的同ID任务
        childTaskMap[childId]?.cancel()

        // 设置父任务引用
        childTask.modelTask = this
        childTaskMap[childTask.id] = childTask

        // 在协程作用域中启动子任务
        val job = CoroutineScope(currentCoroutineContext()).launch {
            try {
                childTask.run()
            } catch (e: Exception) {
                val taskName = getName() ?: "未知任务"
                // 检查是否是协程取消相关的异常
                if (e.javaClass.name.contains("CancellationException") ||
                    e.message?.contains("cancelled") == true ||
                    e.message?.contains("StandaloneCoroutine") == true) {
                    Log.runtime("子任务协程被取消: $taskName-$childId - ${e.message}")
                    // 协程取消是正常现象，不需要打印堆栈
                } else {
                    Log.printStackTrace("addChildTaskSuspend 子任务执行异常1: $taskName-$childId", e)
                }
            } finally {
//                childTaskMap.remove(childId)
                childTaskMap.remove(childTask.id, childTask)


            }
        }

        childTask.job = job
        job.join() // 挂起直到子任务完成
    }

    /**
     * 添加子任务（Java/Kotlin通用入口）
     *
     * **示例用法：**
     * ```kotlin
     * // Kotlin挂起函数
     * addChildTask(ChildModelTask("task1", "GROUP") {
     *     delay(1000)
     *     Log.runtime("执行成功")
     * }, execTime = System.currentTimeMillis() + 5000)
     *
     * // Java Runnable
     * addChildTask(new ChildModelTask("task2", "GROUP", () -> {
     *     Log.runtime("Java任务");
     * }, System.currentTimeMillis() + 3000))
     * ```
     *
     * @return 任务已被用户停止时返回 false，否则返回 true
     */
    fun addChildTask(childTask: ChildModelTask): Boolean {
        // 停止状态下拒绝子任务，防止已停止/取消的任务通过子任务复活
        if (TaskScheduler.isStopped()) {
            Log.runtime(TAG, "⏸ 任务已被用户停止，拒绝添加子任务: ${childTask.id}")
            return false
        }
        ensureTaskScope()
        taskScope!!.launch(start = CoroutineStart.UNDISPATCHED) {
            addChildTaskSuspend(childTask)
        }
        return true
    }

    /**
     * 启动任务（协程版本）
     * @param force 是否强制重启
     * @param rounds 执行轮数，默认1轮
     */
    fun startTask(
        force: Boolean = false,
        rounds: Int = 1
    ): Job {
        // 统一停止闸门：停止状态下拒绝任何任务启动（堵住 stopAllTask 与主任务线程
        // 并发执行时 startAllTask 晚到重建 taskScope 的竞态窗口）
        if (TaskScheduler.isStopped()) {
            Log.runtime(TAG, "⏸ 任务已被用户停止，拒绝启动: ${getName()}")
            return Job() // 返回已完成的 Job，表示不会执行
        }
        ensureTaskScope()

        return taskScope!!.launch {
            executionMutex.withLock {
                if (isRunning && !force) {
                    Log.runtime(TAG, "任务 ${getName()} 正在运行，跳过启动")
                    return@withLock
                }
                if (isRunning && force) {
                    Log.runtime(TAG, "强制重启任务 ${getName()}")
                    stopTask()
                }
                if (!isEnable || check() != true) {
                    Log.runtime(TAG, "任务 ${getName()} 不满足执行条件")
                    return@withLock
                }
                val generation = runGeneration
                try {
                    isRunning = true
                    touchActivity()
                    addRunCents()
                    setStatusTextExec(getName())
                    withContext(activeTaskThreadLocal.asContextElement(this@ModelTask)) {
                        executeMultiRoundTask(rounds)
                    }
                } catch (_: CancellationException) {
                    // 协程取消属于正常控制流程（如停止任务/切换用户），不视为错误
                    Log.runtime(TAG, "任务被取消: ${getName()}")
                } catch (e: Exception) {
                    Log.printStackTrace("startTask err: ${getName()}", e)
                } finally {
                    // 仅当期间没有发生停止/独立重启时才清理状态，防止旧协程误清新协程
                    if (generation == runGeneration) {
                        isRunning = false
                        updateNextExecText(-1)
                        try {
                            Status.save(java.util.Calendar.getInstance(), true)
                        } catch (t: Throwable) {
                            Log.printStackTrace("保存状态异常", t)
                        }
                    }
                }
            }
        }
    }

    /**
     * 供统一编排器调用的单轮执行入口：带互斥保护、活动心跳与精确结果返回。
     * 不因网络抖动或息屏异常自动暂挂模块，避免后台受限场景误停业务。
     */
    suspend fun runRoundForRunner(): TaskExecutionOutcome {
        if (TaskScheduler.isStopped()) {
            return TaskExecutionOutcome.CANCELLED
        }
        return executionMutex.withLock {
            if (TaskScheduler.isStopped()) {
                return@withLock TaskExecutionOutcome.CANCELLED
            }
            if (isRunning) {
                Log.runtime(TAG, "任务 ${getName()} 正在运行，跳过本轮重复调度")
                return@withLock TaskExecutionOutcome.SKIPPED
            }
            if (!isEnable || check() != true) {
                return@withLock TaskExecutionOutcome.SKIPPED
            }
            val generation = runGeneration
            try {
                isRunning = true
                touchActivity()
                addRunCents()
                setStatusTextExec(getName())
                withContext(activeTaskThreadLocal.asContextElement(this@ModelTask)) {
                    executeMultiRoundTask(1)
                }
                TaskExecutionOutcome.SUCCESS
            } catch (_: CancellationException) {
                Log.runtime(TAG, "任务被取消: ${getName()}")
                TaskExecutionOutcome.CANCELLED
            } catch (e: Throwable) {
                Log.printStackTrace("runRoundForRunner err: ${getName()}", e)
                TaskExecutionOutcome.FAILED
            } finally {
                if (generation == runGeneration) {
                    isRunning = false
                    updateNextExecText(-1)
                    try {
                        Status.save(java.util.Calendar.getInstance(), true)
                    } catch (t: Throwable) {
                        Log.printStackTrace("保存状态异常", t)
                    }
                }
            }
        }
    }

    /**
     * 独立重启任务（配置热更新「运行变更」使用）。
     *
     * startTask(force=true) 的问题：在任务自身作用域内调用 stopTask() 会取消当前协程，
     * 且旧协程的 finally 会无条件清理 isRunning。此方法改为：
     * 1. 记录旧 Job 并停止旧协程；
     * 2. 在新作用域中先等待旧 Job 真正退出（含最长 10s 的强制中断等待）；
     * 3. 用新的运行代数启动，旧协程无法再覆盖新状态。
     *
     * @return 新任务的 Job；任务被停止或本次启动被更新的重启覆盖时返回已完成的 Job
     */
    fun safeRestartTask(rounds: Int = 1): Job {
        if (TaskScheduler.isStopped()) {
            Log.runtime(TAG, "⏸ 任务已被用户停止，拒绝重启: ${getName()}")
            return Job()
        }
        val oldJob = taskScope?.coroutineContext?.get(Job)
        stopTask()

        val restartScope = CoroutineScope(
            Dispatchers.Default + SupervisorJob() + CoroutineName("ModelTask-${getName()}-restart")
        )
        taskScope = restartScope
        val generation = ++runGeneration

        return restartScope.launch {
            try {
                oldJob?.join()
            } catch (_: CancellationException) {
                // 旧任务被取消是预期行为
            }
            executionMutex.withLock {
                if (generation != runGeneration) {
                    return@withLock
                }
                if (TaskScheduler.isStopped()) {
                    return@withLock
                }
                if (isRunning) {
                    Log.runtime(TAG, "任务 ${getName()} 已被其他调度启动，跳过独立重启")
                    return@withLock
                }
                if (!isEnable || check() != true) {
                    Log.runtime(TAG, "任务 ${getName()} 不满足执行条件")
                    return@withLock
                }
                // 旧协程已退出，同步清理遗留的子任务记录，防止旧清理协程误清新一轮
                childTaskMap.values.forEach { childTask ->
                    try {
                        childTask.cancel()
                    } catch (e: Exception) {
                        Log.printStackTrace("safeRestartTask err", e)
                    }
                }
                childTaskMap.clear()
                try {
                    isRunning = true
                    touchActivity()
                    addRunCents()
                    setStatusTextExec(getName())
                    withContext(activeTaskThreadLocal.asContextElement(this@ModelTask)) {
                        executeMultiRoundTask(rounds)
                    }
                } catch (_: CancellationException) {
                    Log.runtime(TAG, "任务被取消: ${getName()}")
                } catch (e: Exception) {
                    Log.printStackTrace("safeRestartTask err: ${getName()}", e)
                } finally {
                    if (generation == runGeneration) {
                        isRunning = false
                        updateNextExecText(-1)
                        try {
                            Status.save(java.util.Calendar.getInstance(), true)
                        } catch (t: Throwable) {
                            Log.printStackTrace("保存状态异常", t)
                        }
                    }
                }
            }
        }
    }

    /**
     * 执行多轮任务
     */
    private suspend fun executeMultiRoundTask(rounds: Int) {
//        val startTime = System.currentTimeMillis()
        val stats = TaskExecutionStats()

        for (round in 1..rounds) {
//            if (getName() != "MAIN_TASK") {
//                Log.runtime(TAG, "开始执行第${round}轮任务: ${getName()}")
//            }
            // 无论什么模式，都使用顺序执行
            executeSequential(round, stats)

            // 轮次间延迟
            if (round < rounds) {
                delay(1000) // 1秒间隔
            }
        }

//        val endTime = System.currentTimeMillis()
        // 完成统计，补充结束时间
        stats.complete()
//        if (getName() != "MAIN_TASK") {
//            Log.runtime(TAG, "任务 ${getName()} 完成，总耗时: ${endTime - startTime}ms")
//            Log.runtime(TAG, stats.summary)
//        }
    }

    /**
     * 顺序执行
     *
     * run() 在独立协程（独立 SupervisorJob，不阻塞本协程的取消响应）中于 IO 线程执行：
     * - Kotlin 协程型任务：取消信号通过 job.cancel() 原生传播，delay 等挂起点立即生效；
     * - 阻塞型 Java 任务：取消时持续反复中断其执行线程——任务代码普遍会吞掉
     *   InterruptedException 并清除中断标志，单次中断无法保证任务停止。
     */
    private suspend fun executeSequential(round: Int, stats: TaskExecutionStats) {
        stats.recordTaskStart("${getName()}-Round$round")

        val workerThread = AtomicReference<Thread?>(null)
        val workerDone = java.util.concurrent.atomic.AtomicBoolean(false)
        val outcome = CompletableDeferred<Throwable?>()
        // 独立 SupervisorJob：不挂在当前协程下，避免当前协程完成时被未退出的子任务卡住；
        // 取消时由本方法显式 cancel() 并配合持续中断强制终止
        val childJob = SupervisorJob()

        try {
            CoroutineScope(Dispatchers.IO + childJob).launch {
                val currentThread = Thread.currentThread()
                workerThread.set(currentThread)
                activeWorkerDone = workerDone
                activeWorkerThread = currentThread
                touchActivity()
                try {
                    run()
                    outcome.complete(null)
                } catch (e: CancellationException) {
                    outcome.complete(e)
                } catch (t: Throwable) {
                    outcome.complete(t)
                } finally {
                    workerDone.set(true)
                    if (activeWorkerThread === currentThread) {
                        activeWorkerThread = null
                        activeWorkerDone = null
                    }
                    // 清除残留中断标志，避免污染复用的 Dispatchers.IO 线程池线程
                    Thread.interrupted()
                }
            }

            when (val error = outcome.await()) {
                null -> stats.recordTaskEnd("${getName()}-Round$round", true)
                is CancellationException -> throw error
                else -> {
                    stats.recordTaskEnd("${getName()}-Round$round", false)
                    throw error
                }
            }
        } catch (e: CancellationException) {
            // 本轮被取消（用户停止或协程取消），记录为跳过而非失败
            stats.recordSkipped("${getName()}-Round$round")
            Log.runtime(TAG, "任务本轮被取消: ${getName()}-Round$round")
            // 先向 run() 子协程发取消信号（产生第一次中断），再持续中断直至任务退出
            childJob.cancel()
            withContext(NonCancellable) {
                forceStopWorker(workerThread.get(), workerDone)
            }
            throw CancellationException("任务已停止: ${getName()}")
        } catch (e: Throwable) {
            stats.recordTaskEnd("${getName()}-Round$round", false)
            throw e
        } finally {
            childJob.cancel()
        }
    }

    /**
     * 强制停止任务执行线程：反复中断直到线程退出。
     * 每次中断都会让任务体内后续的 Thread.sleep/阻塞调用抛出 InterruptedException，
     * 即使任务吞掉某次中断，也无法跨过下一次中断继续推进。
     */
    private suspend fun forceStopWorker(
        worker: Thread?,
        workerDone: java.util.concurrent.atomic.AtomicBoolean
    ) {
        if (worker == null || workerDone.get() || !worker.isAlive) return
        val deadline = System.currentTimeMillis() + FORCE_STOP_TIMEOUT_MS
        while (!workerDone.get() && worker.isAlive && System.currentTimeMillis() < deadline) {
            worker.interrupt()
            delay(CANCEL_CHECK_INTERVAL_MS)
        }
        if (!workerDone.get() && worker.isAlive) {
            Log.runtime(TAG, "⚠ 任务线程持续未响应中断，剩余部分将随该线程自行结束: ${getName()}")
        }
    }

    /**
     * 取消本任务并有界等待工作线程退出（全局停止/暂停时使用）
     */
    suspend fun stopTaskAndWait(timeoutMs: Long = 3_000L): Boolean {
        stopTask()
        return awaitWorkerExit(timeoutMs)
    }

    /**
     * 仅中断当前轮次工作线程而不销毁 taskScope，保留已调度的延迟子任务（如蹲点收取）
     */
    suspend fun interruptCurrentRoundWorker(timeoutMs: Long = 3_000L): Boolean {
        runGeneration++
        isRunning = false
        return awaitWorkerExit(timeoutMs)
    }

    private suspend fun awaitWorkerExit(timeoutMs: Long): Boolean {
        val worker = activeWorkerThread ?: return true
        val workerDone = activeWorkerDone ?: return true
        if (workerDone.get() || !worker.isAlive) return true
        val deadline = System.currentTimeMillis() + timeoutMs.coerceAtLeast(200L)
        withContext(NonCancellable) {
            while (!workerDone.get() && worker.isAlive && System.currentTimeMillis() < deadline) {
                worker.interrupt()
                delay(CANCEL_CHECK_INTERVAL_MS)
            }
        }
        return workerDone.get() || !worker.isAlive
    }

    /**
     * 停止任务（协程版本）
     * 注意：此方法是非阻塞的，会异步取消任务
     */
    @OptIn(DelicateCoroutinesApi::class)
    open fun stopTask() {
        // 运行代数自增：旧协程的 finally 不再清理/覆盖后续新运行的状态
        runGeneration++
        val stopGeneration = runGeneration
        // 立即标记为非运行状态
        isRunning = false

        // 取消协程作用域（这会自动取消所有子协程）
        taskScope?.cancel()
        taskScope = null

        // 使用 ModuleScope 确保清理逻辑能够完成，即使父作用域已被取消；
        // 若期间已开始新一轮运行（独立重启），则跳过清理，避免误清新一轮的子任务
        ModuleScope.launch(Dispatchers.Default) {
            if (stopGeneration != runGeneration) {
                return@launch
            }
            try {
                childTaskMap.values.forEach { childTask ->
                    try {
                        childTask.cancel()
                    } catch (e: Exception) {
                        Log.printStackTrace("stopTask err", e)
                    }
                }
                childTaskMap.clear()
            } catch (e: Exception) {
                Log.printStackTrace("stopTask err", e)
            }
        }
    }

    /**
     * 任务执行模式（仅支持顺序执行）
     */
    enum class TaskExecutionMode {
        SEQUENTIAL  // 顺序执行（唯一支持的模式）
    }

    /**
     * 任务执行统计类
     */
    class TaskExecutionStats {
        private val startTime: Long = System.currentTimeMillis()
        private var endTime: Long = 0
        private val taskExecutionTimes: ConcurrentHashMap<String, Long> =
            ConcurrentHashMap<String, Long>()
        private val successCount = AtomicInteger(0)
        private val failureCount = AtomicInteger(0)
        private val skippedCount = AtomicInteger(0)

        fun recordTaskStart(taskName: String?) {
            taskName?.let { taskExecutionTimes.put(it, System.currentTimeMillis()) }
        }

        fun recordTaskEnd(taskName: String?, success: Boolean) {
            val startTime = taskExecutionTimes[taskName]
            if (startTime != null) {
                val executionTime = System.currentTimeMillis() - startTime
                if (success) {
                    successCount.incrementAndGet()
                   // Log.debug("任务[" + taskName + "]执行成功，耗时: " + executionTime + "ms")
                } else {
                    failureCount.incrementAndGet()
                    Log.error("任务[" + taskName + "]执行失败，耗时: " + executionTime + "ms")
                }
            }
        }

        fun recordSkipped(taskName: String?) {
            skippedCount.incrementAndGet()
            //Log.debug("任务[$taskName]被跳过")
        }

        fun complete() {
            this.endTime = System.currentTimeMillis()
        }

        @get:SuppressLint("DefaultLocale")
        val summary: String
            get() {
                val totalTime = endTime - startTime
                return String.format(
                    "任务执行统计 - 总耗时: %dms, 成功: %d, 失败: %d, 跳过: %d",
                    totalTime, successCount.get(), failureCount.get(), skippedCount.get()
                )
            }
    }

    open fun getTaskName(): String = id

    /**
     * 协程子任务类
     */
    open class ChildModelTask(
        val id: String,
        val group: String = "DEFAULT",
        private val suspendRunnable: (suspend () -> Unit)? = null,
        val execTime: Long = 0L,
        // 任务结束时的回调（isSuccess 代表是否正常执行完）
        var onCompleted: ((isSuccess: Boolean) -> Unit)? = null,
        var useSmartScheduler: Boolean = true
    ) {
        @Setter
        var modelTask: ModelTask? = null

        /** 协程任务Job */
        var job: Job? = null

        /** 是否已取消 */
        @Volatile
        var isCancelled: Boolean = false
            private set

        /** 外部调度器ID (SmartSchedulerManager) */
        private var schedulerId: Int = -1

        companion object {
            /** 统计当前正在等待（delay中）的子任务数量 */
            private val waitingCount = AtomicInteger(0)
            /** 存储当前正在等待（delay中）的子任务 */
            private val waitingTasks = ConcurrentHashMap<String, ChildModelTask>()


            /** 获取当前等待中的任务总数 */
            @JvmStatic
            fun getWaitingCount(): Int = waitingTasks.size
            /** 获取当前所有正在等待的任务列表 */
            @JvmStatic
            fun getWaitingTasks(): List<ChildModelTask> = waitingTasks.values.toList()

        }

        // 兼容构造函数
        constructor(id: String, runnable: Runnable?) : this(
            id = if (StringUtil.isEmpty(id)) "task-${System.currentTimeMillis()}" else id,
            group = "DEFAULT",
            suspendRunnable = runnable?.let { r -> { r.run() } },
            execTime = 0L
        )

        constructor(id: String, execTime: Long) : this(
            id = if (StringUtil.isEmpty(id)) "task-${System.currentTimeMillis()}" else id,
            group = "DEFAULT",
            suspendRunnable = null,
            execTime = execTime
        )

        // Java完全兼容的构造函数
        constructor(id: String, group: String, runnable: Runnable, execTime: Long) : this(
            id = if (StringUtil.isEmpty(id)) "task-${System.currentTimeMillis()}" else id,
            group = if (StringUtil.isEmpty(group)) "DEFAULT" else group,
            suspendRunnable = { runnable.run() },
            execTime = execTime
        )

        /**
         * 执行子任务
         */
        suspend fun run() {
            if (isCancelled) return
            var isSuccess = false
            val delayTime = execTime - System.currentTimeMillis()
            var isCounted = false // 标记是否已计入统计
            try {
                if (delayTime > 0) {
                    // 进入等待状态，增加统计
                    waitingCount.incrementAndGet()
                    waitingTasks[id] = this
                    isCounted = true

                    // 增加 WakeLock 保底方案：注册一个空的调度任务，利用其 WakeLock 能力确保 CPU 活跃
                    if (useSmartScheduler) {
                        schedulerId = SmartSchedulerManager.schedule(delayTime, "WakeLock:$id") {}
                    }

                    delay(delayTime)

                    // 等待结束，减少统计
                    waitingCount.decrementAndGet()
                    waitingTasks.remove(id)
                    isCounted = false
                }

                if (isCancelled) return

                // 执行任务逻辑
                suspendRunnable?.invoke() ?: defaultRun()
                isSuccess = true // 标记为成功执行
            } catch (_: CancellationException) {
                // 任务被取消是正常的协程控制流程，记录日志但不需要打印堆栈
                isCancelled = true
                val parentTaskName = modelTask?.getName() ?: "未知任务"
                Log.runtime("子任务被取消: $parentTaskName-$id")
                // 不重新抛出异常，让任务正常结束
                return
            } catch (e: Exception) {
                val parentTaskName = modelTask?.getName() ?: "未知任务"
                // 检查是否是协程取消相关的异常
                if (e.javaClass.name.contains("CancellationException") ||
                    e.message?.contains("cancelled") == true ||
                    e.message?.contains("StandaloneCoroutine") == true) {
                    isCancelled = true
                    Log.runtime("子任务协程被取消: $parentTaskName-$id - ${e.message}")
                    // 协程取消是正常现象，不需要打印堆栈
                    return
                } else {
                    Log.printStackTrace("run err: $parentTaskName-$id", e)
                    throw e
                }
            } finally {
                // 【关键】确保无论发生什么情况，只要加了计数就必须减掉
                if (isCounted) {
                    waitingCount.decrementAndGet()
                    waitingTasks.remove(id, this)
                }
                if (schedulerId != -1) {
                    SmartSchedulerManager.cancelTask(schedulerId)
                    schedulerId = -1
                }
                // 仅在成功执行完或明确被取消时回调，失败时不提示“已取消”
                if (isSuccess || isCancelled) {
                    onCompleted?.invoke(isSuccess)
                }
            }
        }

        /**
         * 默认执行逻辑
         *
         * 当子任务没有提供suspendRunnable时调用此方法。
         * 子类可以重写此方法来提供自定义的任务执行逻辑。
         *
         * 设计模式：模板方法模式
         * - 基类定义算法骨架
         * - 子类可以重写特定步骤
         *
         * 示例用法:
         * ```
         * class MyTask(id: String) : ChildModelTask(id) {
         *     override suspend fun defaultRun() {
         *         // 自定义任务逻辑
         *         Log.runtime("执行自定义任务: $id")
         *         delay(1000)
         *         // 执行业务逻辑...
         *     }
         * }
         * ```
         */
        protected open suspend fun defaultRun() {
            // 默认空实现
            //Log.debug("子任务[$id]使用默认空实现运行")
        }

        /**
         * 取消子任务
         */
        fun cancel() {
            isCancelled = true
            job?.cancel()
            // 如果存在外部调度任务，一并取消
            if (schedulerId != -1) {
                SmartSchedulerManager.cancelTask(schedulerId)
                schedulerId = -1
            }
        }
    }

    companion object {
        /** 日志标签 */
        private const val TAG = "ModelTask"

        /** 取消检查/中断重试间隔（毫秒） */
        private const val CANCEL_CHECK_INTERVAL_MS = 200L

        /** 强制停止工作线程的最长等待时间（毫秒） */
        private const val FORCE_STOP_TIMEOUT_MS = 10_000L

        /** 跨协程/线程传播的当前执行任务，供 RPC 与休眠更新活动心跳 */
        private val activeTaskThreadLocal = ThreadLocal<ModelTask?>()

        @JvmStatic
        fun touchCurrentActivity() {
            activeTaskThreadLocal.get()?.touchActivity()
        }

        /** 全局任务管理器协程作用域 */
        private val globalTaskScope = CoroutineScope(
            Dispatchers.Default + SupervisorJob() + CoroutineName("GlobalTaskManager")
        )

        /** 批量启动锁：保护 startAllJob 的读写 */
        private val startAllLock = Any()

        /** 当前批量启动协程：保存以便停止时取消，杜绝"停止后继续启动后续模块"的竞态 */
        @Volatile
        private var startAllJob: Job? = null

        /**
         * 启动所有任务（协程版本）
         *
         * 遍历所有已注册的模型，启动所有 ModelTask 类型的任务。
         * 批量启动协程被保存到 startAllJob，stopAllTask() 会先取消它，
         * 防止"任务 A 被停止后，批量协程继续启动 B/C/D"的竞态。
         *
         * @param force 是否强制重启任务（即使任务已在运行）
         */
        @JvmStatic
        @JvmOverloads
        fun startAllTask(force: Boolean = false) {
            val oldJob = synchronized(startAllLock) {
                startAllJob.also {
                    startAllJob = null
                }
            }
            // 取消上一次尚未完成的批量启动流程（快速重启场景）
            oldJob?.cancel()

            val newJob = globalTaskScope.launch(start = CoroutineStart.LAZY) {
                try {
                    // 设置状态文本为"执行中"
                    setStatusTextExec()

                    for (model in modelArray) {
                        currentCoroutineContext().ensureActive()

                        // 停止闸门：批量启动过程中收到停止信号则立即终止，不再启动后续模块
                        if (TaskScheduler.isStopped()) {
                            Log.runtime(TAG, "⏸ 任务已被用户停止，终止批量启动")
                            return@launch
                        }

                        if (model !is ModelTask) {
                            continue
                        }

                        try {
                            currentCoroutineContext().ensureActive()
                            model.startTask(force)
                            // 任务之间延迟10ms，避免资源竞争
                            delay(10)
                        } catch (e: CancellationException) {
                            // 必须重新抛出，不能吞掉取消信号
                            throw e
                        } catch (e: Exception) {
                            Log.printStackTrace("启动任务异常: ${model.getName()}", e)
                        }
                    }
                } catch (_: CancellationException) {
                    Log.runtime(TAG, "批量启动任务已取消")
                } catch (e: Exception) {
                    Log.printStackTrace(TAG, "startAllTask err", e)
                } finally {
                    val currentJob = currentCoroutineContext()[Job]
                    synchronized(startAllLock) {
                        if (startAllJob === currentJob) {
                            startAllJob = null
                        }
                    }
                }
            }

            synchronized(startAllLock) {
                startAllJob = newJob
            }

            newJob.start()
        }

        /**
         * 停止所有任务（同步执行，确保调用后任务立即停止）
         *
         * 顺序：先取消批量启动协程（防止继续启动后续模块），再停止已启动的 ModelTask。
         */
        @JvmStatic
        fun stopAllTask() {
            val startupJob = synchronized(startAllLock) {
                startAllJob.also {
                    startAllJob = null
                }
            }
            startupJob?.cancel()
            CoroutineTaskRunner.cancelActiveRun()

            for (model in modelArray) {
                if (model is ModelTask) {
                    try {
                        model.stopTask()
                    } catch (e: Exception) {
                        Log.printStackTrace("停止任务异常: ${model.getName()}", e)
                    }
                }
            }
        }

    }
}