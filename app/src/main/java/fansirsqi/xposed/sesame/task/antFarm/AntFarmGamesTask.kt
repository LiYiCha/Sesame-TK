package fansirsqi.xposed.sesame.task.antFarm

import fansirsqi.xposed.sesame.data.Status
import fansirsqi.xposed.sesame.task.TaskStatus
import fansirsqi.xposed.sesame.task.antForest.TaskTimeChecker
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.ResChecker
import fansirsqi.xposed.sesame.util.TimeUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.json.JSONObject

/**
 * 庄园小游戏与抽抽乐调度执行器。
 */
internal class AntFarmGamesTask(private val host: AntFarm) {

    suspend fun recordFarmGame(gameType: AntFarm.GameType) {
        try {
            while (true) {
                val initRes = AntFarmRpcCall.initFarmGame(gameType.name)
                val joInit = JSONObject(initRes)
                if (!ResChecker.checkRes("$TAG[initFarmGame]", joInit)) break

                val gameAward = joInit.optJSONObject("gameAward")
                if (gameAward?.optBoolean("level3Get") == true) {
                    Log.runtime(TAG, "庄园游戏🎮[${gameType.gameName()}]#今日奖励已领满")
                    break
                }

                val remainingCount = joInit.optInt("remainingGameCount", 1)
                if (remainingCount > 0) {
                    val recordResult = AntFarmRpcCall.recordFarmGame(gameType.name)
                    val joRecord = JSONObject(recordResult)
                    if (ResChecker.checkRes("$TAG[recordFarmGame]", joRecord)) {
                        val awardStr = AntFarmHelpers.parseGameAward(joRecord)
                        Log.farm("庄园游戏🎮[${gameType.gameName()}]#$awardStr")

                        if (joRecord.optInt("remainingGameCount", 0) > 0) {
                            delay(3000)
                            continue
                        }
                    } else {
                        Log.runtime(TAG, "庄园游戏提交失败: $joRecord")
                    }
                }

                if (handleGameTasks(gameType)) {
                    delay(3000)
                    continue
                }

                break
            }
        } catch (e: CancellationException) {
            Log.runtime(TAG, "recordFarmGame 协程被取消")
            throw e
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "recordFarmGame err:", t)
        }
    }

    private fun handleGameTasks(gameType: AntFarm.GameType): Boolean {
        val listResponse = when (gameType) {
            AntFarm.GameType.flyGame -> AntFarmRpcCall.FlyGameListFarmTask()
            AntFarm.GameType.hitGame -> AntFarmRpcCall.HitGameListFarmTask()
            else -> return false
        }

        if (listResponse.isNullOrEmpty()) return false
        val taskJo = JSONObject(listResponse)
        val farmTaskList = taskJo.optJSONArray("farmTaskList") ?: return false

        for (i in 0 until farmTaskList.length()) {
            val task = farmTaskList.getJSONObject(i)
            val taskStatus = task.optString("taskStatus")
            val taskId = task.optString("taskId")
            val bizKey = task.optString("bizKey")

            if (TaskStatus.RECEIVED.name == taskStatus) continue

            if (TaskStatus.FINISHED.name == taskStatus) {
                AntFarmRpcCall.receiveFarmTaskAward(taskId)
                return true
            }

            if (TaskStatus.TODO.name == taskStatus) {
                val outBizNo = "${bizKey}_${System.currentTimeMillis()}_${Integer.toHexString((Math.random() * 0xFFFFFF).toInt())}"
                AntFarmRpcCall.finishTask(bizKey, "ANTFARM_GAME_TIMES_TASK", outBizNo)
                return true
            }
        }
        return false
    }

    suspend fun playAllFarmGames() {
        recordFarmGame(AntFarm.GameType.flyGame)
        recordFarmGame(AntFarm.GameType.hitGame)
        recordFarmGame(AntFarm.GameType.starGame)
        recordFarmGame(AntFarm.GameType.jumpGame)
        Status.setFlagToday("farm::farmGameFinished")
        Log.farm("今日庄园游戏改分已完成")
    }

    suspend fun handleFarmGameLogic() {
        if (Status.hasFlagToday("farm::farmGameFinished")) {
            Log.runtime("今日庄园游戏改分已完成")
            return
        }
        val isAccelEnabled = host.useAccelerateTool!!.value
        val isAccelLimitReached = Status.hasFlagToday("farm::accelerateLimit") || !Status.canUseAccelerateTool()
        val isInsideTimeRange = host.farmGameTime!!.value.any { TimeUtil.checkNowInTimeRange(it) }
        val ignoreAcceLimitMode = !isAccelEnabled || host.ignoreAcceLimit!!.value

        when {
            ignoreAcceLimitMode -> {
                if (isInsideTimeRange) {
                    if (Status.hasFlagToday("farm::farmTaskFinished")) {
                        host.receiveFarmAwards()
                    }
                    playAllFarmGames()
                } else {
                    Log.runtime("当前处于按时游戏改分模式，未到设定时间，跳过")
                }
            }

            isAccelEnabled && (isAccelLimitReached || host.accelerateToolCount <= 0) -> {
                host.syncAnimalStatus(host.ownerFarmId)
                val foodStockThreshold = AntFarm.foodStockLimit - host.gameRewardMax!!.value
                if (AntFarm.foodStock < foodStockThreshold) {
                    host.receiveFarmAwards()
                }
                val isSatisfied = AntFarm.foodStock >= foodStockThreshold
                val isTaskEnabled = host.doFarmTask?.value == true
                val isTaskFinished = Status.hasFlagToday("farm::farmTaskFinished")

                when {
                    isSatisfied -> playAllFarmGames()

                    !isTaskEnabled -> {
                        Log.runtime("未开启饲料任务，虽然尝试领取了奖励，但饲料缺口仍超过${host.gameRewardMax!!.value}g，直接执行游戏")
                        playAllFarmGames()
                    }

                    isTaskFinished -> {
                        Log.runtime(
                            "已开启饲料任务且今日已完成，但领取奖励后缺口仍超过${host.gameRewardMax!!.value}g，暂不执行游戏改分。" +
                                "请确认饲料奖励完成情况，可以关闭设置里的“做饲料任务”选项直接进行游戏改分"
                        )
                    }

                    else -> {
                        Log.runtime("已开启饲料任务但尚未完成，现有饲料缺口超过${host.gameRewardMax!!.value}g，等待任务完成后再执行")
                    }
                }
            }

            isAccelEnabled && host.accelerateToolCount > 0 -> {
                Log.runtime(
                    "加速卡有${host.accelerateToolCount}张，已使用${Status.INSTANCE.useAccelerateToolCount}张，" +
                        "尚未达到今日使用上限，等待加速完成后再改分"
                )
            }
        }
    }

    fun playChouChouLe() {
        val ccl = ChouChouLe()
        if (ccl.chouchoule()) {
            Status.setFlagToday("farm::chouChouLeFinished")
            Log.farm("今日抽抽乐已完成")
        } else {
            Log.runtime(TAG, "抽抽乐尚有未完成项（请检查是否需要验证）")
        }
    }

    fun handleChouChouLeLogic() {
        if (Status.hasFlagToday("farm::chouChouLeFinished")) {
            return
        }
        val isGameFinished = Status.hasFlagToday("farm::farmGameFinished")
        val isGameEnabled = host.recordFarmGame!!.value
        val isTimeReached = TaskTimeChecker.isTimeReached(host.enableChouchouleTime?.value, "0900")
        val ignoreAcceLimitMode = !isGameEnabled || host.ignoreAcceLimit!!.value

        when {
            ignoreAcceLimitMode -> {
                if (isTimeReached) {
                    playChouChouLe()
                } else {
                    Log.runtime(TAG, "当前处于按时抽抽乐模式，未到设定时间，跳过")
                }
            }

            isGameFinished -> {
                playChouChouLe()
            }

            isGameEnabled && !isGameFinished -> {
                Log.runtime("游戏改分还没有完成，暂不执行抽抽乐")
            }
        }
    }

    companion object {
        private val TAG: String = AntFarm.TAG
    }
}
