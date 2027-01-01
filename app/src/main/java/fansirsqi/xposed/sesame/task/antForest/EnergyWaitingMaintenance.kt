package fansirsqi.xposed.sesame.task.antForest

import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.TimeUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * 精确能量球蹲点任务的状态格式化、保护罩重校验与持久化恢复辅助类。
 */
internal object EnergyWaitingMaintenance {

    fun formatWaitingTasksStatus(waitingTasks: Map<String, EnergyWaitingManager.WaitingTask>): String {
        val currentTime = System.currentTimeMillis()
        if (waitingTasks.isEmpty()) {
            return "无蹲点任务"
        }

        val statusBuilder = StringBuilder()
        val sortedTasks = waitingTasks.values.sortedBy { it.produceTime }
        val displayCount = minOf(3, sortedTasks.size)

        sortedTasks.take(displayCount).forEach { task ->
            val status = EnergyWaitingFormatters.formatTimeStatus(currentTime, task.produceTime)
            val executeTime = TimeUtil.getCommonDate(task.produceTime)

            val protectionEndTime = task.getProtectionEndTime()
            val hasProtection = protectionEndTime > currentTime
            val protectionInfo = if (hasProtection) {
                val protectionStatus = EnergyWaitingFormatters.formatTimeStatus(currentTime, protectionEndTime)
                " (保护${protectionStatus.removePrefix("剩余")})"
            } else {
                ""
            }

            statusBuilder.append("  - [${task.userName}] 球[${task.bubbleId}] $status$protectionInfo → $executeTime\n")
        }

        if (sortedTasks.size > displayCount) {
            statusBuilder.append("  ... 还有${sortedTasks.size - displayCount}个任务")
        }

        return statusBuilder.toString().trimEnd()
    }

    fun revalidateAllWaitingTasks(
        tag: String,
        managerScope: CoroutineScope,
        taskMutex: Mutex,
        waitingTasks: ConcurrentHashMap<String, EnergyWaitingManager.WaitingTask>
    ) {
        managerScope.launch {
            taskMutex.withLock {
                if (waitingTasks.isEmpty()) return@withLock

                val tasksToRevalidate = waitingTasks.values.toList()
                val tasksToRemove = mutableListOf<String>()

                tasksToRevalidate.forEach { task ->
                    try {
                        if (task.isSelf()) {
                            Log.runtime(tag, "  ⭐️ 保留[${task.getUserTypeTag()}${task.userName}]球[${task.bubbleId}]：到时间直接收取")
                            return@forEach
                        }

                        val userHomeResponse = AntForestRpcCall.queryFriendHomePage(task.userId, task.fromTag)
                        if (userHomeResponse.isNullOrEmpty()) {
                            Log.runtime(tag, "  验证[${task.getUserTypeTag()}${task.userName}]：无法获取主页信息，保留任务")
                            return@forEach
                        }

                        val userHomeObj = JSONObject(userHomeResponse)
                        if (ForestUtil.shouldSkipWaitingDueToProtection(userHomeObj, task.produceTime)) {
                            val protectionEndTime = ForestUtil.getProtectionEndTime(userHomeObj)
                            val timeDifference = protectionEndTime - task.produceTime
                            val formattedTimeDifference = EnergyWaitingFormatters.formatTime(timeDifference)
                            Log.runtime(
                                tag,
                                "  ❌ 移除[${task.getUserTypeTag()}${task.userName}]球[${task.bubbleId}]：保护罩覆盖能量成熟期($formattedTimeDifference)"
                            )
                            tasksToRemove.add(task.taskId)
                        } else {
                            Log.runtime(tag, "  ✅ 保留[${task.getUserTypeTag()}${task.userName}]球[${task.bubbleId}]：可正常收取")
                        }

                        delay(200)
                    } catch (e: Exception) {
                        Log.runtime(tag, "  验证任务[${task.taskId}]时出错: ${e.message}，保留任务")
                    }
                }

                tasksToRemove.forEach { taskId -> waitingTasks.remove(taskId) }

                val validCount = tasksToRevalidate.size - tasksToRemove.size
                if (tasksToRemove.isNotEmpty()) {
                    Log.runtime(tag, "🧹 验证完成：移除${tasksToRemove.size}个无效任务，保留${validCount}个有效任务")
                    EnergyWaitingPersistence.saveTasks(waitingTasks)
                } else {
                    Log.runtime(tag, "✅ 验证完成：所有${validCount}个任务均有效")
                }
            }
        }
    }

    fun restoreTasksFromPersistence(
        tag: String,
        managerScope: CoroutineScope,
        taskMutex: Mutex,
        waitingTasks: ConcurrentHashMap<String, EnergyWaitingManager.WaitingTask>,
        startPreciseWaitingCoroutine: (EnergyWaitingManager.WaitingTask) -> Unit
    ) {
        managerScope.launch {
            try {
                delay(5000)
                val loadedTasks = EnergyWaitingPersistence.loadTasks()
                if (loadedTasks.isEmpty()) return@launch

                val restoredCount = EnergyWaitingPersistence.validateAndRestoreTasks(loadedTasks) { task ->
                    taskMutex.withLock {
                        try {
                            if (waitingTasks.containsKey(task.taskId)) {
                                return@withLock false
                            }
                            waitingTasks[task.taskId] = task
                            startPreciseWaitingCoroutine(task)
                            true
                        } catch (e: Exception) {
                            Log.error(tag, "恢复任务[${task.taskId}]失败: ${e.message}")
                            false
                        }
                    }
                }

                if (restoredCount > 0) {
                    EnergyWaitingPersistence.saveTasks(waitingTasks)
                }
            } catch (e: Exception) {
                Log.error(tag, "恢复蹲点任务失败: ${e.message}")
                Log.printStackTrace(tag, e)
            }
        }
    }
}
