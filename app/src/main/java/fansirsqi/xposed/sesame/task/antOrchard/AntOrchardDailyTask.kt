package fansirsqi.xposed.sesame.task.antOrchard

import androidx.core.net.toUri
import fansirsqi.xposed.sesame.data.Status
import fansirsqi.xposed.sesame.data.StatusFlags
import fansirsqi.xposed.sesame.task.common.GameCenterPlayRpcCall
import fansirsqi.xposed.sesame.util.CoroutineUtils
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.ResChecker
import fansirsqi.xposed.sesame.util.TaskBlacklist
import org.json.JSONArray
import org.json.JSONObject

/**
 * 农场日常任务、签到、砸金蛋、领奖与回访奖励执行器。
 */
internal class AntOrchardDailyTask(private val host: AntOrchard) {

    private val TAG: String = AntOrchard.TAG

    fun doOrchardDailyTask(userId: String) {
        try {
            val response = AntOrchardRpcCall.orchardListTask()
            val responseJson = JSONObject(response)

            if (responseJson.optString("resultCode") != "100") {
                Log.error("doOrchardDailyTask响应异常", response)
                return
            }

            val inTeam = responseJson.optBoolean("inTeam", false)
            Log.runtime(TAG, if (inTeam) "当前为农场 team 模式（合种/帮帮种已开启）" else "当前为普通单人农场模式")

            if (responseJson.has("signTaskInfo")) {
                val signTaskInfo = responseJson.getJSONObject("signTaskInfo")
                orchardSign(signTaskInfo)
            }

            val taskList = responseJson.getJSONArray("taskList")
            AntOrchardActivityTask.enrichMultiStageAntiepTasks(taskList)
            for (i in 0 until taskList.length()) {
                val task = taskList.getJSONObject(i)
                val taskStatus = task.optString("taskStatus")
                if (taskStatus != "TODO" && taskStatus != "FINISHED") continue

                val actionType = task.optString("actionType")
                val sceneCode = task.optString("sceneCode")
                val taskId = task.optString("taskId")
                task.optString("groupId")

                var title = if (task.has("taskDisplayConfig")) {
                    task.getJSONObject("taskDisplayConfig").optString("title", "未知任务")
                } else {
                    "未知任务"
                }

                if (TaskBlacklist.isTaskInBlacklist(taskId) || TaskBlacklist.isTaskInBlacklist(title)) {
                    continue
                }

                if (actionType == "VISIT" || actionType == "XLIGHT") {
                    val rightsTimes = task.optInt("rightsTimes", 0)
                    var rightsTimesLimit = task.optInt("rightsTimesLimit", 0)

                    val extend = task.optJSONObject("extend")
                    if (extend != null && rightsTimesLimit <= 0) {
                        val limitStr = extend.optString("rightsTimesLimit", "")
                        if (limitStr.isNotEmpty()) {
                            try {
                                rightsTimesLimit = limitStr.toInt()
                            } catch (ignored: Throwable) {
                            }
                        }
                    }

                    val timesToDo = if (rightsTimesLimit > 0) {
                        val remaining = rightsTimesLimit - rightsTimes
                        if (remaining <= 0) continue else remaining
                    } else {
                        1
                    }

                    val taskSource = if (taskId in setOf(AntOrchard.TASK_JINDOU_TREASURE, AntOrchard.TASK_FORTUNE_TREE)) "ch_appcenter__chsub_9patch" else "ch_appcenter__chsub_commonapp"
                    for (cnt in 0 until timesToDo) {
                        val finishResponse = JSONObject(AntOrchardRpcCall.finishTask(userId, sceneCode, taskId, taskSource))
                        val success = finishResponse.optBoolean("success", false)
                        if (success) {
                            Log.farm("农场广告任务📺[$title] 第${rightsTimes + cnt + 1}次")
                        } else {
                            val errorCode = finishResponse.optString("code", "")
                            val errorDesc = finishResponse.optString("desc", "")
                            if (errorCode == "400000040" || errorCode == "400000001" || errorDesc.contains("不支持rpc") || errorDesc.contains("配置不存在")) {
                                TaskBlacklist.autoAddToBlacklist(taskId, title, errorCode, errorDesc)
                            } else {
                                Log.error(TAG, "农场广告任务[$title] 完成失败: $finishResponse")
                            }
                            break
                        }
                        CoroutineUtils.sleepCompat(host.executeIntervalInt.toLong())
                    }
                    continue
                }

                if (actionType == "TRIGGER" || actionType == "ADD_HOME" || actionType == "PUSH_SUBSCRIBE") {
                    val taskSource = if (taskId in setOf(AntOrchard.TASK_JINDOU_TREASURE, AntOrchard.TASK_FORTUNE_TREE)) "ch_appcenter__chsub_9patch" else "ch_appcenter__chsub_commonapp"
                    val finishResponse = JSONObject(AntOrchardRpcCall.finishTask(userId, sceneCode, taskId, taskSource))
                    if (ResChecker.checkRes("$TAG[finishTask]", finishResponse)) {
                        Log.farm("农场任务🧾[$title]")
                    } else {
                        val errorCode = finishResponse.optString("code", "")
                        val errorDesc = finishResponse.optString("desc", "")
                        // 过滤不支持rpc和任务全局配置不存在
                        if (errorCode.equals("400000040")||errorCode.equals("400000001")) {
                            TaskBlacklist.autoAddToBlacklist(taskId, title, errorCode, errorDesc)
                        }
                        Log.error(TAG, "农场任务🧾[$title]${finishResponse.optString("desc")}")
                    }
                    continue
                }

                // 农场乐园及小游戏时长类任务
                val gameContract = orchardGamePlayContract(task)
                if (gameContract != null) {
                    if (taskStatus == "FINISHED") {
                        val taskPlantType = task.optString("taskPlantType", "ANTIEP")
                        runCatching {
                            val joClaim = JSONObject(AntOrchardRpcCall.triggerTbTask(taskId, taskPlantType))
                            if (ResChecker.checkRes("$TAG[triggerTbTask][$title]", joClaim)) {
                                val incAward = joClaim.optInt("incAwardCount", 0)
                                Log.farm("农场乐园任务🎮[$title] 领取 +${incAward}g肥料")
                            }
                        }.onFailure { Log.error(TAG, "农场乐园任务🎮[$title] 领奖异常: $it") }
                        continue
                    }
                    Log.farm("检测到农场乐园任务🎮[$title]，开始上报时长(${gameContract.playTime}s)...")
                    val ack = GameCenterPlayRpcCall.submitForAck(gameContract)
                    if (ack.accepted) {
                        Log.farm("农场乐园任务🎮[$title] 时长上报已接受")
                    } else {
                        Log.runtime(TAG, "农场乐园任务🎮[$title] 时长响应: ${ack.raw}")
                    }
                    CoroutineUtils.sleepCompat(1500)
                    val taskSource = if (taskId in setOf(AntOrchard.TASK_JINDOU_TREASURE, AntOrchard.TASK_FORTUNE_TREE)) "ch_appcenter__chsub_9patch" else "ch_appcenter__chsub_commonapp"
                    runCatching {
                        val finishResponse = JSONObject(AntOrchardRpcCall.finishTask(userId, sceneCode, taskId, taskSource))
                        if (ResChecker.checkRes("$TAG[finishGameTask][$title]", finishResponse)) {
                            CoroutineUtils.sleepCompat(1000)
                            val taskPlantType = task.optString("taskPlantType", "ANTIEP")
                            val joClaim = JSONObject(AntOrchardRpcCall.triggerTbTask(taskId, taskPlantType))
                            val incAward = joClaim.optInt("incAwardCount", 0)
                            Log.farm("农场乐园任务🎮[$title] 完成并领取 +${incAward}g肥料")
                        } else {
                            Log.error(TAG, "农场乐园任务🎮[$title] 完成失败: ${finishResponse.optString("desc")}")
                        }
                    }.onFailure { Log.error(TAG, "农场乐园任务🎮[$title] 完成或领奖异常: $it") }
                    continue
                }

                if (actionType == "MULTI_STAGE") {
                    val taskPlantType = task.optString("taskPlantType", "ANTIEP")

                    // 1. 若任务状态已经是 FINISHED（说明该阶段试玩已达标，可以直接领奖）：
                    // 跳过提交时长和 finishTask 步骤，直接调用 triggerTbTask 领取奖励！
                    if (taskStatus == "FINISHED") {
                        val joClaim = JSONObject(AntOrchardRpcCall.triggerTbTask(taskId, taskPlantType))
                        if (ResChecker.checkRes("$TAG[triggerTbTask][$title]", joClaim)) {
                            val incAward = joClaim.optInt("incAwardCount", 0)
                            Log.farm("农场试玩任务🎮[$title] 领取 +${incAward}g肥料")
                        } else {
                            Log.error(TAG, "农场试玩任务🎮[$title] 领取已达标奖励失败: ${joClaim.optString("resultDesc")}")
                        }
                        continue
                    }

                    val rightsTimes = task.optInt("rightsTimes", 0)
                    val rightsTimesLimit = task.optInt("rightsTimesLimit", 1)
                    val displayConfig = task.optJSONObject("taskDisplayConfig")
                    val targetUrl = displayConfig?.optString("targetUrl", "") ?: ""

                    var gameAppId = ""
                    var chInfo = "bbnc_mc_xbioen04"
                    if (targetUrl.isNotEmpty()) {
                        try {
                            val uri = targetUrl.toUri()
                            gameAppId = uri.getQueryParameter("appId") ?: ""
                            val ch = uri.getQueryParameter("chInfo")
                            if (!ch.isNullOrEmpty()) {
                                chInfo = ch
                            }
                        } catch (ignored: Throwable) {
                        }
                    }

                    // 动态提取梯队配置列表：从 queryOptionalPlay 的 FLOATING_BALL 配置获取
                    // floatingBallPlayInfo.taskList[].multiStageVisitFloatBallParams（各梯队 timeCount）
                    var stageList: JSONArray? = null
                    if (gameAppId.isNotEmpty()) {
                        try {
                            val optionalRes = AntOrchardRpcCall.queryOptionalPlayFloatingBall(gameAppId, chInfo)
                            val optionalJson = JSONObject(optionalRes)
                            val optionalTaskList = optionalJson.optJSONObject("floatingBallPlayInfo")?.optJSONArray("taskList")
                            if (optionalTaskList != null) {
                                for (k in 0 until optionalTaskList.length()) {
                                    val optionalTask = optionalTaskList.optJSONObject(k) ?: continue
                                    if (optionalTask.optString("taskType") == taskId ||
                                        optionalTask.optJSONObject("bizInfo")?.optString("algTaskId") == taskId
                                    ) {
                                        stageList = optionalTask.optJSONArray("multiStageVisitFloatBallParams")
                                        // taskDisplayConfig 缺 title 时（如 FLOATBALL1），用 bizInfo.title 兜底
                                        if (title == "未知任务") {
                                            val bizTitle = optionalTask.optJSONObject("bizInfo")?.optString("title", "")
                                            bizTitle?.let {
                                                if (it.isNotEmpty()) {
                                                    title = bizTitle
                                                }
                                            }
                                        }
                                        break
                                    }
                                }
                            }
                        } catch (t: Throwable) {
                            // ignore
                        }
                    }

                    var hasNextStage = true
                    var currentRightsTimes = rightsTimes

                    while (hasNextStage && currentRightsTimes < rightsTimesLimit) {
                        if (gameAppId.isNotEmpty()) {
                            val stageConfig = stageList?.optJSONObject(currentRightsTimes)
                            val stageTimeCount = stageConfig?.optInt("timeCount", 30) ?: (if (currentRightsTimes >= 1) 30 else 0)
                            val hbCount = if (stageTimeCount <= 0) 0 else ((stageTimeCount + 29) / 30)

                            if (hbCount > 0) {
                                var heartBeatOk = true
                                for (hb in 1..hbCount) {
                                    val durationRes = AntOrchardRpcCall.submitUserPlayDurationAction(gameAppId, 30, chInfo)
                                    if (!ResChecker.checkRes("$TAG[submitTime][$title]", durationRes)) {
                                        Log.error(TAG, "农场试玩任务🎮[$title] 时长提交失败，终止处理")
                                        heartBeatOk = false
                                        break
                                    }
                                    if (hb < hbCount) CoroutineUtils.sleepCompat(3000)
                                }
                                if (!heartBeatOk) break
                                CoroutineUtils.sleepCompat(1000)
                            }
                        }

                        // 时长发够后以 H5 方式提交 AntiEP 阶段试玩完成 (自动生成最新唯一时间戳 outBizNo)
                        val finishResponse = JSONObject(AntOrchardRpcCall.finishTaskH5(sceneCode, taskId))
                        if (ResChecker.checkRes("$TAG[finishStage][$title]", finishResponse)) {
                            val awardVO = finishResponse.optJSONObject("finishAwardResultVO")
                            val delta = awardVO?.optInt("deltaAwardCount") ?: 0
                            val currentStage = awardVO?.optInt("stage") ?: (currentRightsTimes + 1)
                            
                            // 动态读取服务端返回的 hasNextStage 标记，并结合 delta 和 limit 防死循环
                            val serverHasNext = awardVO?.optBoolean("hasNextStage") ?: false
                            hasNextStage = serverHasNext && (currentRightsTimes + 1 < rightsTimesLimit)

                            // 触发农场领取本阶段肥料奖励
                            val joClaim = JSONObject(AntOrchardRpcCall.triggerTbTask(taskId, taskPlantType))
                            val incAward = joClaim.optInt("incAwardCount", delta)
                            Log.farm("农场试玩任务🎮[$title] 第${currentStage}阶段 +${if (incAward > 0) incAward else delta}g肥料")
                            currentRightsTimes++
                        } else {
                            val errorDesc = finishResponse.optString("desc", finishResponse.optString("memo", "阶段未完成"))
                            Log.error(TAG, "农场试玩任务🎮[$title] 阶段处理结束: $errorDesc")
                            break
                        }
                        CoroutineUtils.sleepCompat(host.executeIntervalInt.toLong())
                    }
                    continue
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "doOrchardDailyTask err:", t)
        }
    }

    private fun orchardGamePlayContract(task: JSONObject): GameCenterPlayRpcCall.Contract? {
        val display = task.optJSONObject("taskDisplayConfig")
        val isOrchardGame = display?.optString("type")?.trim() == "nongchangleyuan" ||
                task.optString("actionType") == "GAME_PLAY"
        val contract = GameCenterPlayRpcCall.resolveContract(task, display) ?: return null
        if (!isOrchardGame && contract.playTime <= 0) return null
        val duration = display?.optJSONObject("floatBallConfig")?.optInt("floatBallDuration", 0) ?: contract.playTime
        val finalPlayTime = if (duration > 0) duration.coerceAtMost(Int.MAX_VALUE - 1) + 1 else contract.playTime
        return contract.copy(playTime = finalPlayTime)
    }

    private fun orchardSign(signTaskInfo: JSONObject) {
        try {
            val currentSignItem = signTaskInfo.getJSONObject("currentSignItem")
            if (!currentSignItem.getBoolean("signed")) {
                val joSign = JSONObject(AntOrchardRpcCall.orchardSign())
                if (joSign.getString("resultCode") == "100") {
                    val awardCount = joSign.getJSONObject("signTaskInfo")
                        .getJSONObject("currentSignItem")
                        .getInt("awardCount")
                    Log.farm("农场签到📅[获得肥料]#${awardCount}g")
                } else {
                    Log.runtime(TAG, joSign.toString())
                }

                // 访问金豆夺宝
                val joBean = JSONObject(AntOrchardRpcCall.orchardToGoldenBeanIndex())
                if (!joBean.optBoolean("success")){
                    Log.error(TAG,"农场访问金豆夺宝失败:[$joBean]")
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "orchardSign err:", t)
        }
    }

    fun smashedGoldenEgg(count: Int) {
        if (count <= 0) return
        try {
            val response = AntOrchardRpcCall.smashedGoldenEgg(count)
            val jo = JSONObject(response)
            val resultCode = jo.optString("resultCode")
            val resultDesc = jo.optString("resultDesc")
            if (resultCode == "G01" || resultDesc.contains("没有可砸蛋机会")) {
                Log.runtime(TAG, "暂无可砸蛋机会")
                return
            }

            if (ResChecker.checkRes("$TAG[smashEgg]", jo)) {
                val batchSmashedList = jo.getJSONArray("batchSmashedList")
                for (i in 0 until batchSmashedList.length()) {
                    val smashedItem = batchSmashedList.getJSONObject(i)
                    val manureCount = smashedItem.optInt("manureCount", 0)
                    val jackpot = smashedItem.optBoolean("jackpot", false)
                    Log.farm("砸出肥料 🎖️: $manureCount g" + if (jackpot) "（触发大奖）" else "")
                }
            } else {
                Log.runtime(TAG, jo.optString("resultDesc", "未知错误"))
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "smashedGoldenEgg err:", t)
        }
    }

    fun triggerTbTask() {
        try {
            val response = AntOrchardRpcCall.orchardListTask()
            val jo = JSONObject(response)

            if (jo.getString("resultCode") == "100") {
                val jaTaskList = jo.getJSONArray("taskList")
                for (i in 0 until jaTaskList.length()) {
                    val jo2 = jaTaskList.getJSONObject(i)
                    if (jo2.getString("taskStatus") != "FINISHED") continue

                    val title = jo2.getJSONObject("taskDisplayConfig").getString("title")
                    val awardCount = jo2.optInt("awardCount", 0)
                    val taskId = jo2.getString("taskId")
                    val taskPlantType = jo2.getString("taskPlantType")

                    val jo3 = JSONObject(AntOrchardRpcCall.triggerTbTask(taskId, taskPlantType))
                    if (jo3.getString("resultCode") == "100") {
                        Log.farm("领取奖励🎖️[$title]#${awardCount}g肥料")
                    } else {
                        Log.runtime(TAG, jo3.toString())
                    }
                }
            } else {
                Log.runtime(TAG, jo.getString("resultDesc"))
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "triggerTbTask err:", t)
        }
    }

    fun receiveOrchardVisitAward() {
        try {
            val awardSources = listOf(
                Pair("tmall", "upgrade_tmall_exchange_task"),
                Pair("antfarm", "ANTFARM_ORCHARD_PLUS"),
                Pair("widget", "widget_shoufei")
            )
            var hasAwardReceived = false

            for ((diversionSource, source) in awardSources) {
                val response = AntOrchardRpcCall.receiveOrchardVisitAward(diversionSource, source)
                val jo = JSONObject(response)

                if (!ResChecker.checkRes("$TAG[visitAward]", response)) {
                    continue
                }

                val awardList = jo.optJSONArray("orchardVisitAwardList")
                if (awardList == null || awardList.length() == 0) {
                    continue
                }

                for (i in 0 until awardList.length()) {
                    val awardObj = awardList.optJSONObject(i) ?: continue
                    val awardCount = awardObj.optInt("awardCount", 0)
                    val awardDesc = awardObj.optString("awardDesc", "")
                    Log.farm("回访奖励[$awardDesc] $awardCount g肥料")
                    hasAwardReceived = true
                }
            }

            if (hasAwardReceived) {
                Status.setFlagToday(StatusFlags.FLAG_ANTORCHARD_WIDGET_DAILY_AWARD)
                Log.runtime(TAG, "回访奖励领取完成")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "receiveOrchardVisitAward err:", t)
        }
    }
}
