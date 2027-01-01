package fansirsqi.xposed.sesame.task.antFarm

import fansirsqi.xposed.sesame.data.Status
import fansirsqi.xposed.sesame.task.TaskStatus
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.RandomUtil
import fansirsqi.xposed.sesame.util.ResChecker
import fansirsqi.xposed.sesame.util.TaskBlacklist
import fansirsqi.xposed.sesame.util.TimeUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.json.JSONException
import org.json.JSONObject

/**
 * 庄园日常饲料任务执行、视频确认、签到与奖励领取执行器。
 */
internal class AntFarmTaskRunner(private val host: AntFarm) {

    suspend fun doFarmTasks() {
        try {
            val jo = JSONObject(AntFarmRpcCall.listFarmTask())
            if (!ResChecker.checkRes("$TAG[listFarmTask]", jo)) return
            val farmTaskList = jo.getJSONArray("farmTaskList")
            for (i in 0 until farmTaskList.length()) {
                val task = farmTaskList.getJSONObject(i)
                val title = task.optString("title", "未知任务")
                val taskStatus = task.getString("taskStatus")
                val bizKey = task.getString("bizKey")

                val titleInBlacklist = TaskBlacklist.isTaskInBlacklist(title)
                val bizKeyInBlacklist = TaskBlacklist.isTaskInBlacklist(bizKey)
                if (titleInBlacklist || bizKeyInBlacklist) {
                    continue
                }

                if (Status.hasFlagToday("farm::task::limit::$bizKey")) continue
                when (taskStatus) {
                    TaskStatus.TODO.name -> {
                        when (bizKey) {
                            "VIDEO_TASK" -> {
                                Log.runtime(TAG, "开始处理视频任务: $title ($bizKey)")
                                handleVideoTask(bizKey, title)
                            }
                            "ANSWER" -> {
                                if (!Status.hasFlagToday(AntFarm.CACHED_FLAG)) {
                                    AntFarmQuestionTask.answerQuestion("100")
                                }
                            }
                            else -> {
                                handleGeneralTask(bizKey, title)
                            }
                        }
                    }
                    TaskStatus.FINISHED.name, TaskStatus.RECEIVED.name -> {
                        if (bizKey != "ANSWER") {
                            delay(1500)
                            continue
                        }
                    }
                    else -> {
                        Log.runtime(TAG, "跳过非TODO任务: $title ($bizKey) 状态: $taskStatus")
                    }
                }
                if ("ANSWER" == bizKey && !Status.hasFlagToday(AntFarm.CACHED_FLAG)) {
                    AntFarmQuestionTask.answerQuestion("100")
                }
                delay(RandomUtil.nextInt(3000, 4001).toLong())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "doFarmTasks 错误:", t)
        }
    }

    private suspend fun handleVideoTask(bizKey: String, title: String) {
        val res = AntFarmRpcCall.queryTabVideoUrl()
        val jo = JSONObject(res)
        if (ResChecker.checkRes("$TAG[videoUrl]", jo)) {
            val videoUrl = jo.getString("videoUrl")
            try {
                val contentId = videoUrl.substring(
                    videoUrl.indexOf("&contentId=") + 11,
                    videoUrl.indexOf("&refer")
                )
                if (ResChecker.checkRes("$TAG[videoDeliver]", JSONObject(AntFarmRpcCall.videoDeliverModule(contentId)))) {
                    delay(15000L)
                    if (ResChecker.checkRes("$TAG[videoTrigger]", JSONObject(AntFarmRpcCall.videoTrigger(contentId)))) {
                        Log.farm("庄园视频任务确认成功🧾[$title]")
                    }
                }
            } catch (e: Exception) {
                Log.error(TAG, "解析视频ID失败: $title")
            }
        }
    }

    private fun handleGeneralTask(bizKey: String, title: String) {
        val result = AntFarmRpcCall.doFarmTask(bizKey)
        if (result.isNullOrEmpty()) return

        val jo = JSONObject(result)
        if (ResChecker.checkRes("$TAG[doFarmTask]", jo)) {
            Log.farm("庄园任务完成🧾[$title]")
        } else {
            val resultCode = jo.optString("resultCode", "")
            if (resultCode == "309") {
                Status.setFlagToday("farm::task::limit::$bizKey")
                Log.runtime(TAG, "庄园任务[$title]已达上限")
            } else {
                val errorMsg = when {
                    jo.has("memo") -> jo.optString("memo")
                    jo.has("resultDesc") -> jo.optString("resultDesc")
                    jo.has("desc") -> jo.optString("desc")
                    else -> ""
                }
                Log.error("庄园任务失败：$title code:$resultCode msg:$errorMsg")
                TaskBlacklist.autoAddToBlacklist(bizKey, title, resultCode, errorMsg)
            }
        }
    }

    suspend fun receiveFarmAwards() {
        try {
            var doubleCheck: Boolean
            var isFeedFull = false
            do {
                doubleCheck = false
                val response = AntFarmRpcCall.listFarmTask()
                if (response.isNullOrEmpty()) {
                    Log.runtime(TAG, "receiveFarmAwards: 收到空响应，跳过本次执行")
                    return
                }
                val jo = JSONObject(response)
                if (ResChecker.checkRes(TAG + "查询庄园任务失败:", jo)) {
                    val farmTaskList = jo.getJSONArray("farmTaskList")
                    val signList = jo.getJSONObject("signList")
                    val needFarmGame = host.recordFarmGame!!.value && !Status.hasFlagToday("farm::farmGameFinished")

                    if (!Status.hasFlagToday("farm::signed")) {
                        host.syncAnimalStatus(host.ownerFarmId)
                        val timeReached = TimeUtil.isNowAfterOrCompareTimeStr("1400")
                        val foodSpace = AntFarm.foodStockLimit - AntFarm.foodStock
                        var awardCount = 180
                        try {
                            val jaFarmSignList = signList.optJSONArray("signList")
                            val currentSignKey = signList.optString("currentSignKey")
                            if (jaFarmSignList != null && !currentSignKey.isNullOrEmpty()) {
                                for (j in 0 until jaFarmSignList.length()) {
                                    val joSign = jaFarmSignList.getJSONObject(j)
                                    if (joSign.optString("signKey") == currentSignKey) {
                                        awardCount = joSign.optString("awardCount", "180").toIntOrNull() ?: 180
                                        break
                                    }
                                }
                            }
                        } catch (_: Exception) {
                        }

                        val haveEnoughSpace = if (needFarmGame) foodSpace > host.gameRewardMax!!.value else foodSpace >= awardCount
                        val shouldSign = host.signRegardless!!.value || timeReached || haveEnoughSpace

                        if (shouldSign) {
                            if (farmSign(signList) && foodSpace < awardCount) {
                                Log.farm("签到实际获得饲料: ${foodSpace}g (因饲料空间不足)")
                            }
                        } else {
                            val msg = if (needFarmGame) "预留游戏改分的饲料空间，庄园暂不执行签到" else "饲料空间不足${awardCount}g，庄园暂不签到"
                            Log.runtime(TAG, "${msg}。14点后会强制签到；如已签到请忽略")
                        }
                    }
                    for (i in 0..<farmTaskList.length()) {
                        val task = farmTaskList.getJSONObject(i)
                        val taskStatus = task.getString("taskStatus")
                        val taskTitle = task.optString("title", "未知任务")
                        val awardCount = task.optInt("awardCount", 0)
                        val taskId = task.optString("taskId")

                        if (TaskStatus.FINISHED.name == taskStatus) {
                            host.syncAnimalStatus(host.ownerFarmId)

                            val foodStockAfter = AntFarm.foodStock + awardCount
                            val isNight = TimeUtil.isNowAfterOrCompareTimeStr("2000")
                            val foodStockLeft = AntFarm.foodStockLimit - AntFarm.foodStock
                            if ("ALLPURPOSE" == task.optString("awardType")) {
                                if (AntFarm.foodStock >= AntFarm.foodStockLimit) {
                                    Log.runtime(TAG, "饲料[已满],暂不领取")
                                    host.unreceiveTaskAward++
                                    isFeedFull = true
                                    break
                                }
                                if (!host.ignoreAcceLimit!!.value && (needFarmGame && AntFarm.foodStock >= (AntFarm.foodStockLimit - host.gameRewardMax!!.value))) {
                                    host.unreceiveTaskAward++
                                    Log.runtime("当日游戏改分未完成，预留最多${host.gameRewardMax!!.value}饲料空间，现有饲料${AntFarm.foodStock}g")
                                    isFeedFull = true
                                    break
                                }
                                if (awardCount > foodStockLeft) {
                                    if (!isNight) {
                                        if (awardCount > 90 && foodStockLeft >= 90) {
                                            host.unreceiveTaskAward++
                                            continue
                                        }
                                        if (!host.tryMakeSnackForSpace(awardCount)) {
                                            Log.runtime(TAG, "领取任务：${taskTitle} 的饲料奖励 ${awardCount}g后将超过[${AntFarm.foodStockLimit}g]上限!终止领取。现有饲料${AntFarm.foodStock}g")
                                            host.unreceiveTaskAward++
                                            isFeedFull = true
                                            break
                                        }
                                    } else {
                                        Log.runtime("20点后领取任务：${taskTitle} 的饲料奖励 ${awardCount}g后饲料将超过上限，现有饲料${AntFarm.foodStock}g，溢出${awardCount - foodStockLeft}g")
                                    }
                                }
                            }
                            val receiveTaskAwardjo = JSONObject(AntFarmRpcCall.receiveFarmTaskAward(taskId))
                            if (ResChecker.checkRes(TAG + "领取庄园任务奖励失败:", receiveTaskAwardjo)) {
                                host.add2FoodStock(awardCount)
                                Log.farm("收取庄园任务奖励[$taskTitle] # ${awardCount}g (剩余容量: ${AntFarm.foodStockLimit - AntFarm.foodStock}g)")
                                if (foodStockAfter >= AntFarm.foodStockLimit) {
                                    Log.farm("领取饲料后饲料[已满]" + AntFarm.foodStock + "g，停止后续领取")
                                    isFeedFull = true
                                    break
                                }
                                doubleCheck = true
                                if (host.unreceiveTaskAward > 0) host.unreceiveTaskAward--
                            } else {
                                val resultCode = receiveTaskAwardjo.optString("resultCode", "")
                                val memo = receiveTaskAwardjo.optString("memo", "")
                                if ("331" == resultCode || memo.contains("饲料槽已满")) {
                                    Log.runtime(TAG, "领取失败：饲料槽已满，停止后续领取")
                                    isFeedFull = true
                                    break
                                } else {
                                    Log.error(TAG, "领取庄园任务奖励失败：$receiveTaskAwardjo")
                                }
                            }
                        }
                        delay(1000)
                    }
                }
            } while (doubleCheck && !isFeedFull)
        } catch (e: CancellationException) {
            Log.runtime(TAG, "receiveFarmAwards 协程被取消")
            throw e
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "receiveFarmAwards 错误:", t)
        }
    }

    private fun farmSign(signList: JSONObject): Boolean {
        try {
            val flag = "farm::signed"
            if (Status.hasFlagToday(flag)) return false
            val jaFarmSignList = signList.getJSONArray("signList") ?: return false
            val currentSignKey = signList.getString("currentSignKey")
            for (i in 0..<jaFarmSignList.length()) {
                val jo = jaFarmSignList.getJSONObject(i)
                val signKey = jo.getString("signKey")
                val signed = jo.getBoolean("signed")
                val awardCount = jo.getString("awardCount")
                val currentContinuousCount = jo.getInt("currentContinuousCount")
                if (currentSignKey == signKey) {
                    if (!signed) {
                        val signResponse = AntFarmRpcCall.sign()
                        if (ResChecker.checkRes("$TAG[farmSign]", signResponse)) {
                            Log.farm("庄园签到📅获得饲料${awardCount}g,签到天数${currentContinuousCount}")
                            Status.setFlagToday(flag)
                            return true
                        } else {
                            Log.farm("签到失败")
                            return false
                        }
                    } else {
                        Log.runtime(TAG, "今日已经签到了")
                        Status.setFlagToday(flag)
                        return false
                    }
                }
            }
        } catch (e: JSONException) {
            Log.printStackTrace(TAG, "庄园签到 JSON解析错误:", e)
        }
        return false
    }

    companion object {
        private val TAG: String = AntFarm.TAG
    }
}
