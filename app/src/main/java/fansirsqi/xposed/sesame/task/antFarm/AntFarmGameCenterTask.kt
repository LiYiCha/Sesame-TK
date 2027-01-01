package fansirsqi.xposed.sesame.task.antFarm

import fansirsqi.xposed.sesame.task.TaskStatus
import fansirsqi.xposed.sesame.task.other.game.GameTask
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.ResChecker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.json.JSONObject

/**
 * 蚂蚁庄园 NPC 小鸡加速任务（芝麻大表鸽/黄金小鸡/肥料鸡）与游戏中心宝箱/乐园日常任务。
 */
internal object AntFarmGameCenterTask {

    private const val TAG = "AntFarm"

    private data class FarmDrawRights(
        val canUse: Int,
        val limit: Int,
        val used: Int
    ) {
        val remain: Int get() = (limit - used).coerceAtLeast(0)
    }

    fun handleZhimaPigeonTasks() {
        try {
            val s = AntFarmRpcCall.listZhimaNpcFarmTask()
            val jo = JSONObject(s)
            if (ResChecker.checkRes("$TAG[listZhimaTask]", jo)) {
                val taskList = jo.optJSONArray("farmTaskList") ?: return
                for (i in 0 until taskList.length()) {
                    val task = taskList.getJSONObject(i)
                    val taskId = task.optString("taskId")
                    val title = task.optString("title")
                    val taskStatus = task.optString("taskStatus")
                    if (TaskStatus.FINISHED.name == taskStatus) {
                        val awardRes = AntFarmRpcCall.receiveZhimaNpcFarmTaskAward(taskId)
                        val awardJo = JSONObject(awardRes)
                        if (ResChecker.checkRes("$TAG[receiveZhimaAward]", awardJo)) {
                            val awardCount = task.optInt("awardCount", 0)
                            Log.farm("NPC任务🤖[完成: $title, 奖励: $awardCount 芝麻粒]")
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, "handleZhimaPigeonTasks err", e)
        }
    }

    suspend fun handleGoldChickenTasks() {
        try {
            val s = AntFarmRpcCall.listGoldChickenFarmTask()
            val jo = JSONObject(s)
            if (ResChecker.checkRes("$TAG[listGoldTask]", jo)) {
                val taskList = jo.optJSONArray("farmTaskList") ?: return
                for (i in 0 until taskList.length()) {
                    val task = taskList.getJSONObject(i)
                    val taskId = task.optString("taskId")
                    val title = task.optString("title")
                    val taskStatus = task.optString("taskStatus")
                    val bizKey = task.optString("bizKey")
                    val taskMode = task.optString("taskMode")

                    if (TaskStatus.FINISHED.name == taskStatus) {
                        val awardRes = AntFarmRpcCall.receiveGoldChickenTaskAward(taskId)
                        val awardJo = JSONObject(awardRes)
                        if (ResChecker.checkRes("$TAG[receiveGoldAward]", awardJo)) {
                            val awardCount = task.optInt("awardCount", 0)
                            Log.farm("NPC任务🤖[完成: $title, 奖励: $awardCount 黄金票]")
                        }
                    } else if (TaskStatus.TODO.name == taskStatus) {
                        AntFarmRpcCall.doNpcChickenTask(bizKey, "ANTFARM_CAIFU_NPC_TASK")
                    } else if (TaskStatus.TODO.name == taskStatus && taskMode == "TRIGGER") {
                        AntFarmRpcCall.doFarmTask(bizKey)
                        if ("CAIFU_NPC_FUND_TASK" == bizKey) {
                            Log.runtime(TAG, "NPC任务🤖[处理体验金任务: $title]")
                            AntFarmRpcCall.lctyj2025PromoIndex()
                            delay(1000)
                            val openRes = AntFarmRpcCall.lctyj2025OpenPlan()
                            val openJo = JSONObject(openRes)
                            if (openJo.optBoolean("success")) {
                                Log.farm("NPC任务🤖[体验金计划开启成功]")
                            }
                        } else if ("CAIFU_NPC_SAVE_TASK" == bizKey) {
                            Log.runtime(TAG, "NPC任务🤖[浏览攒黄金页面: $title]")
                            AntFarmRpcCall.queryGoldCollectionV2()
                        }
                        Log.farm("NPC任务🤖[触发: $title]")
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.printStackTrace(TAG, "handleGoldChickenTasks err", e)
        }
    }

    fun handleFarmChickenTasks() {
        try {
            val s = AntFarmRpcCall.listFarmChickenFarmTask()
            val jo = JSONObject(s)
            if (ResChecker.checkRes("$TAG[listFarmChickenTask]", jo)) {
                val taskList = jo.optJSONArray("farmTaskList") ?: return
                for (i in 0 until taskList.length()) {
                    val task = taskList.getJSONObject(i)
                    val taskId = task.optString("taskId")
                    val title = task.optString("title")
                    val taskStatus = task.optString("taskStatus")
                    if (TaskStatus.FINISHED.name == taskStatus) {
                        val awardRes = AntFarmRpcCall.receiveFarmChickenTaskAward(taskId)
                        val awardJo = JSONObject(awardRes)
                        if (ResChecker.checkRes("$TAG[receiveFarmChickenAward]", awardJo)) {
                            val awardCount = task.optInt("awardCount", 0)
                            Log.farm("NPC任务🤖[完成: $title, 奖励: $awardCount 肥料]")
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, "handleFarmChickenTasks err", e)
        }
    }

    suspend fun drawGameCenterAward() {
        try {
            var round = 0
            while (round < 3) {
                round++
                var rights = queryFarmDrawRights() ?: return

                if (rights.canUse > 0) {
                    Log.runtime(TAG, "当前有 ${rights.canUse} 个宝箱待开启...")
                    val opened = openFarmGameCenterBoxes(rights.canUse)
                    if (opened <= 0) {
                        Log.runtime(TAG, "宝箱开启无进展，结束本轮补齐")
                        break
                    }
                    rights = queryFarmDrawRights() ?: rights
                }

                if (rights.canUse == 0) {
                    val remainToTask = rights.remain
                    if (remainToTask > 0) {
                        Log.runtime(TAG, "宝箱进度: ${rights.used}/${rights.limit}，开始自动刷任务补齐...")
                        GameTask.Farm_ddply.report(remainToTask)
                        delay(2000)
                        val refreshed = queryFarmDrawRights() ?: break
                        if (refreshed.canUse > 0) {
                            Log.runtime(TAG, "上报后领取 ${refreshed.canUse} 个宝箱...")
                            val openedAfterReport = openFarmGameCenterBoxes(refreshed.canUse)
                            if (openedAfterReport <= 0) break
                        } else {
                            break
                        }
                    } else {
                        Log.runtime(TAG, "今日 ${rights.limit} 个金蛋任务已全部满额")
                        break
                    }
                }
            }

            handleLeyuanDailyTasks()
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "drawGameCenterAward 流程异常", t)
        }
    }

    private fun queryFarmDrawRights(): FarmDrawRights? {
        val jo = JSONObject(AntFarmRpcCall.queryGameList())
        if (!jo.optBoolean("success")) {
            Log.runtime(TAG, "queryGameList 失败: $jo")
            return null
        }
        val drawRights = jo.optJSONObject("gameCenterDrawRights") ?: return null
        val perTime = drawRights.optInt("quotaPerTime", 1).coerceAtLeast(1)
        return FarmDrawRights(
            canUse = drawRights.optInt("quotaCanUse", 0) / perTime,
            limit = drawRights.optInt("quotaLimit", 0) / perTime,
            used = drawRights.optInt("usedQuota", 0) / perTime
        )
    }

    private suspend fun openFarmGameCenterBoxes(count: Int): Int {
        if (count <= 0) return 0
        val batchRes = JSONObject(AntFarmRpcCall.drawGameCenterAward(count))
        if (batchRes.optBoolean("success")) {
            return logFarmGameCenterAwards(batchRes)
        }
        Log.runtime(TAG, "批量开启宝箱失败(${batchRes.optString("desc")})，回退逐个开启")
        var opened = 0
        var left = count
        while (left > 0) {
            val res = JSONObject(AntFarmRpcCall.drawGameCenterAward(1))
            if (!res.optBoolean("success")) {
                Log.runtime(TAG, "开启宝箱失败: ${res.optString("desc")}")
                break
            }
            opened += logFarmGameCenterAwards(res)
            delay(1500)
            left--
        }
        return opened
    }

    private fun logFarmGameCenterAwards(drawRes: JSONObject): Int {
        val awardList = drawRes.optJSONArray("gameCenterDrawAwardList")
        val awardStrings = mutableListOf<String>()
        if (awardList != null) {
            for (i in 0 until awardList.length()) {
                val item = awardList.getJSONObject(i)
                awardStrings.add("${item.optString("awardName")}*${item.optInt("awardCount")}")
            }
        }
        Log.farm("庄园小鸡🎁[获得奖品: ${awardStrings.joinToString(",")}]")
        return awardList?.length() ?: 0
    }

    private suspend fun handleLeyuanDailyTasks() {
        try {
            val queryRes = AntFarmRpcCall.queryOptionalPlay()
            if (queryRes.isBlank()) {
                Log.runtime(TAG, "queryOptionalPlay 无响应（接口不可用），跳过乐园日常任务")
                return
            }
            val jo = try {
                JSONObject(queryRes)
            } catch (e: Exception) {
                Log.runtime(TAG, "queryOptionalPlay 响应解析失败，跳过乐园日常任务: $queryRes")
                return
            }
            if (!jo.optBoolean("success")) {
                Log.runtime(TAG, "queryOptionalPlay 失败: $queryRes")
                return
            }
            val taskTriggerPlayInfo = jo.optJSONObject("taskTriggerPlayInfo") ?: return
            val taskList = taskTriggerPlayInfo.optJSONArray("taskList") ?: return
            for (i in 0 until taskList.length()) {
                val task = taskList.getJSONObject(i)
                val taskType = task.optString("taskType")
                var taskStatus = task.optString("taskStatus")
                val title = task.optString("title")
                val awardCount = task.optInt("awardCount", 0)

                if (taskStatus == "TODO" && taskType == "2026cc_lyqd") {
                    val outBizNo = "${taskType}_${System.currentTimeMillis()}_${(100000..999999).random()}"
                    Log.runtime(TAG, "正在尝试完成庄园乐园每日签到...")
                    val finishRes = AntFarmRpcCall.finishTask(taskType, "ANTFARM_LEYUAN_DAILY_TASK", outBizNo)
                    val finishJo = JSONObject(finishRes)
                    if (finishJo.optBoolean("success")) {
                        Log.runtime(TAG, "庄园乐园每日签到完成成功")
                        taskStatus = "FINISHED"
                    } else {
                        Log.runtime(TAG, "庄园乐园每日签到完成失败: ${finishJo.optString("desc")}")
                    }
                    delay(2000)
                }

                if (taskStatus == "FINISHED") {
                    Log.runtime(TAG, "发现可领取的乐园任务奖励: $title, 额度: $awardCount")
                    val claimRes = AntFarmRpcCall.receiveTaskAwardantfarm(taskType, awardCount)
                    val claimJo = JSONObject(claimRes)
                    if (claimJo.optBoolean("success")) {
                        Log.farm("庄园乐园🎁[领取任务奖励: $title 成功，获得 ${claimJo.optInt("incAwardCount", awardCount)} 乐园币]")
                    } else {
                        Log.runtime(TAG, "领取乐园任务奖励失败: ${claimJo.optString("desc")}")
                    }
                    delay(2000)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "handleLeyuanDailyTasks 流程异常", t)
        }
    }
}
