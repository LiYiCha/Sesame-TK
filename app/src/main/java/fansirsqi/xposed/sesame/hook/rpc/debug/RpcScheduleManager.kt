package fansirsqi.xposed.sesame.hook.rpc.debug

import android.content.Context
import fansirsqi.xposed.sesame.hook.resource.WakeLockManager
import fansirsqi.xposed.sesame.hook.scheduler.AlarmScheduler
import fansirsqi.xposed.sesame.hook.scheduler.TaskScheduler
import fansirsqi.xposed.sesame.task.reserve.ReserveRpcCall
import fansirsqi.xposed.sesame.util.Files
import fansirsqi.xposed.sesame.util.GlobalThreadPools
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.TimeUtil
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Collections
import java.util.UUID

/**
 * RPC 定时连发任务管理器：
 * - 任务配置持久化在 Files.CONFIG_DIR/rpc_schedule/tasks.json
 * - 排期与到点唤醒由 Hook 端（支付宝进程）AlarmScheduler + WakeLockManager + 线程池完成，
 *   不依赖 UI 进程或广播到点触发
 */
object RpcScheduleManager {
    private const val TAG = "RpcScheduleManager"
    const val ACTION_SYNC = "com.eg.android.AlipayGphone.sesame.rpcScheduleSync"
    const val ALARM_PREFIX = "rpc_sched_"
    private const val PRE_WAKE_OFFSET_MS = 10_000L
    private const val MAX_REPEAT_COUNT = 100
    private const val MAX_INTERVAL_MS = 10_000L

    private val fileLock = Any()
    private val scheduledAlarmIds = Collections.synchronizedSet(HashSet<String>())

    data class RpcScheduleTask(
        val id: String,
        val title: String,
        val method: String,
        val data: String,
        val triggerTimeMillis: Long,
        val repeatCount: Int = 1,
        val intervalMs: Long = 100L,
        val stopKeyword: String = "",
        val enabled: Boolean = true,
        val lastStatus: String = ""
    ) {
        fun toJson(): JSONObject = JSONObject().apply {
            put("id", id)
            put("title", title)
            put("method", method)
            put("data", data)
            put("triggerTimeMillis", triggerTimeMillis)
            put("repeatCount", repeatCount)
            put("intervalMs", intervalMs)
            put("stopKeyword", stopKeyword)
            put("enabled", enabled)
            put("lastStatus", lastStatus)
        }

        companion object {
            fun fromJson(jo: JSONObject): RpcScheduleTask? {
                val method = jo.optString("method").trim()
                if (method.isEmpty()) return null
                val id = jo.optString("id").ifBlank { UUID.randomUUID().toString() }
                return RpcScheduleTask(
                    id = id,
                    title = jo.optString("title").ifBlank { method },
                    method = method,
                    data = jo.optString("data"),
                    triggerTimeMillis = jo.optLong("triggerTimeMillis", 0L),
                    repeatCount = jo.optInt("repeatCount", 1).coerceIn(1, MAX_REPEAT_COUNT),
                    intervalMs = jo.optLong("intervalMs", 100L).coerceIn(0L, MAX_INTERVAL_MS),
                    stopKeyword = jo.optString("stopKeyword"),
                    enabled = jo.optBoolean("enabled", true),
                    lastStatus = jo.optString("lastStatus")
                )
            }
        }
    }

    @JvmStatic
    fun getTasksFile(): File {
        val dir = File(Files.CONFIG_DIR, "rpc_schedule")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return File(dir, "tasks.json")
    }

    @JvmStatic
    fun loadTasks(): List<RpcScheduleTask> {
        synchronized(fileLock) {
            val file = getTasksFile()
            if (!file.exists()) return emptyList()
            val content = runCatching { Files.readFromFile(file) }.getOrNull().orEmpty()
            if (content.isBlank()) return emptyList()
            return try {
                val arr = JSONArray(content)
                (0 until arr.length()).mapNotNull { i ->
                    arr.optJSONObject(i)?.let { RpcScheduleTask.fromJson(it) }
                }
            } catch (e: Exception) {
                Log.error(TAG, "读取定时RPC任务失败: ${e.message}")
                emptyList()
            }
        }
    }

    @JvmStatic
    fun saveTasks(tasks: List<RpcScheduleTask>) {
        synchronized(fileLock) {
            val file = getTasksFile()
            val arr = JSONArray()
            tasks.forEach { arr.put(it.toJson()) }
            Files.write2File(arr.toString(), file)
        }
    }

    private fun updateTaskStatus(taskId: String, status: String) {
        synchronized(fileLock) {
            val current = loadTasks()
            val updated = current.map {
                if (it.id == taskId) it.copy(lastStatus = status, enabled = false) else it
            }
            saveTasks(updated)
        }
    }

    @JvmStatic
    fun syncTasks(context: Context) {
        try {
            // 先清理此前注册过的闹钟，避免旧任务残留
            val oldIds = synchronized(scheduledAlarmIds) {
                scheduledAlarmIds.toList().also { scheduledAlarmIds.clear() }
            }
            oldIds.forEach { AlarmScheduler.cancelExactAlarm(it) }

            val now = System.currentTimeMillis()
            val tasks = loadTasks()
            if (tasks.isEmpty()) return

            var changed = false
            val kept = mutableListOf<RpcScheduleTask>()
            for (task in tasks) {
                if (task.enabled && task.triggerTimeMillis <= now) {
                    kept.add(task.copy(enabled = false, lastStatus = "已过期未执行"))
                    changed = true
                    continue
                }
                kept.add(task)
                if (task.enabled && task.triggerTimeMillis > now) {
                    val alarmId = "$ALARM_PREFIX${task.id}"
                    val wakeAt = maxOf(now + 200L, task.triggerTimeMillis - PRE_WAKE_OFFSET_MS)
                    val ok = AlarmScheduler.scheduleExactAlarm(alarmId, wakeAt) {
                        executeTaskById(context, alarmId)
                    }
                    if (ok == true) {
                        scheduledAlarmIds.add(alarmId)
                        Log.runtime(
                            TAG,
                            "⏰ 已排期定时RPC [${task.title}]，将于 ${TimeUtil.getCommonDate(task.triggerTimeMillis)} 执行（连发${task.repeatCount}次）"
                        )
                    }
                }
            }
            if (changed) {
                saveTasks(kept)
            }
        } catch (e: Exception) {
            Log.error(TAG, "同步定时RPC任务失败: ${e.message}")
        }
    }

    @JvmStatic
    fun executeTaskById(context: Context, alarmTaskId: String) {
        val taskId = alarmTaskId.removePrefix(ALARM_PREFIX)
        scheduledAlarmIds.remove(alarmTaskId)
        if (TaskScheduler.isStopped()) {
            Log.runtime(TAG, "⏸ 全局任务已停止，跳过定时RPC: $taskId")
            return
        }
        val task = loadTasks().firstOrNull { it.id == taskId && it.enabled } ?: return

        GlobalThreadPools.execute {
            val waitMs = (task.triggerTimeMillis - System.currentTimeMillis()).coerceAtLeast(0L)
            val burstMaxMs = task.repeatCount * (task.intervalMs + 5_000L)
            val wakeTimeout = waitMs + burstMaxMs + 30_000L
            WakeLockManager.acquire(context, wakeTimeout, "RpcSchedule:$taskId").use {
                try {
                    if (!waitUntilTarget(task.triggerTimeMillis)) {
                        Log.runtime(TAG, "⏸ 等待期间任务被停止，取消执行: ${task.title}")
                        return@execute
                    }

                    var lastPreview = ""
                    var hitStop = false
                    var sentCount = 0
                    for (i in 1..task.repeatCount) {
                        if (TaskScheduler.isStopped()) {
                            Log.runtime(TAG, "⏸ 全局任务已停止，中止定时RPC连发: ${task.title}")
                            break
                        }
                        val resp = runCatching {
                            ReserveRpcCall.queryPost(task.method, task.data)
                        }.getOrElse { "异常: ${it.message}" }
                        sentCount = i
                        lastPreview = resp.take(200)
                        Log.debugForce("⏰ 定时RPC [${task.title}] 第 $i/${task.repeatCount} 次结果: $resp")

                        if (task.stopKeyword.isNotBlank() && resp.contains(task.stopKeyword)) {
                            hitStop = true
                            Log.runtime(TAG, "🎯 定时RPC [${task.title}] 命中停发关键词「${task.stopKeyword}」，第 $i 次后停止")
                            break
                        }
                        if (i < task.repeatCount && task.intervalMs > 0L) {
                            Thread.sleep(task.intervalMs)
                        }
                    }
                    val summary = if (hitStop) {
                        "已执行${sentCount}次(命中停发): $lastPreview"
                    } else {
                        "已执行${sentCount}次: $lastPreview"
                    }
                    updateTaskStatus(taskId, summary)
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    updateTaskStatus(taskId, "执行被中断")
                } catch (e: Exception) {
                    Log.printStackTrace(TAG, e)
                    updateTaskStatus(taskId, "执行异常: ${e.message}")
                }
            }
        }
    }

    private fun waitUntilTarget(targetMillis: Long): Boolean {
        while (true) {
            if (TaskScheduler.isStopped()) return false
            val remain = targetMillis - System.currentTimeMillis()
            if (remain <= 0L) return true
            if (remain > 50L) {
                Thread.sleep((remain - 20L).coerceAtMost(1_000L))
            } else if (remain > 2L) {
                Thread.sleep(1L)
            }
        }
    }
}
