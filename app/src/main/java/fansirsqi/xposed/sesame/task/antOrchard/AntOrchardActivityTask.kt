package fansirsqi.xposed.sesame.task.antOrchard

import android.util.Base64
import fansirsqi.xposed.sesame.data.Status
import fansirsqi.xposed.sesame.hook.internal.SecurityBodyHelper
import fansirsqi.xposed.sesame.util.CoroutineUtils
import fansirsqi.xposed.sesame.util.GlobalThreadPools
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.RandomUtil
import fansirsqi.xposed.sesame.util.ResChecker
import fansirsqi.xposed.sesame.util.maps.UserMap
import org.json.JSONArray
import org.json.JSONObject

/**
 * 农场限时挑战、许愿、营地接管、乐园任务与好友助力执行器。
 */
internal object AntOrchardActivityTask {

    private val TAG: String = AntOrchard.TAG

    fun limitedTimeChallenge(host: AntOrchard) {
        try {
            val wua = SecurityBodyHelper.getSecurityBodyData(4).toString()
            val response = AntOrchardRpcCall.orchardSyncIndexCommonApp(wua)
            val root = JSONObject(response)
            if (!ResChecker.checkRes("$TAG[syncIndex]", root)) return

            val challenge = root.optJSONObject("limitedTimeChallenge") ?: return
            val currentRound = challenge.optInt("currentRound", 0)
            if (currentRound <= 0) return

            val taskArray = challenge.optJSONArray("limitedTimeChallengeTasks") ?: return
            val targetIdx = currentRound - 1
            if (targetIdx !in 0 until taskArray.length()) return

            val roundTask = taskArray.optJSONObject(targetIdx) ?: return
            val ongoing = roundTask.optBoolean("ongoing", false)
            val MtaskStatus = roundTask.optString("taskStatus")
            val MtaskId = roundTask.optString("taskId")
            val MawardCount = roundTask.optInt("awardCount", 0)

            if (MtaskStatus == "FINISHED" && ongoing) {
                val awardResp = AntOrchardRpcCall.receiveTaskAward("ORCHARD_LIMITED_TIME_CHALLENGE", MtaskId)
                val joo = JSONObject(awardResp)
                if (ResChecker.checkRes("$TAG[receiveAward]", joo)) {
                    Log.farm("第 $currentRound 轮 限时任务🎁[肥料 * $MawardCount]")
                }
                return
            }

            if (roundTask.optString("taskStatus") != "TODO") return
            val childTasks = roundTask.optJSONArray("childTaskList") ?: return

            for (i in 0 until childTasks.length()) {
                val child = childTasks.optJSONObject(i) ?: continue
                child.optString("taskId", "未知ID")
                val actionType = child.optString("actionType")
                val groupId = child.optString("groupId")
                val taskStatus = child.optString("taskStatus")
                val sceneCode = child.optString("sceneCode")
                val taskRequire = child.optInt("taskRequire", 0)
                val taskProgress = child.optInt("taskProgress", 0)

                if (taskStatus != "TODO") continue
                if (groupId == "GROUP_1_STEP_3_GAME_WZZT_30s") continue
                if (groupId == "GROUP_1_STEP_2_GAME_WZZT_30s") continue

                when (actionType) {
                    "SPREAD_MANURE" -> {
                        val need = taskRequire - taskProgress
                        if (need > 0) {
                            repeat(need) {
                                val w = SecurityBodyHelper.getSecurityBodyData(4).toString()
                                val r = AntOrchardRpcCall.orchardSpreadManure(w, "ch_appcenter__chsub_9patch")
                                if (JSONObject(r).optString("resultCode") != "100") return
                            }
                        }
                    }
                    "GAME_CENTER" -> {
                        val r = AntOrchardRpcCall.noticeGame("2021004165643274")
                        if (ResChecker.checkRes("$TAG[noticeGame]", JSONObject(r))) {
                            Log.runtime(TAG, "游戏任务触发成功")
                        }
                    }
                    "VISIT" -> {
                        val displayCfg = child.optJSONObject("taskDisplayConfig") ?: continue
                        val targetUrl = displayCfg.optString("targetUrl", "")
                        if (targetUrl.isEmpty()) continue

                        val finalUrl = UrlUtil.getFullNestedUrl(targetUrl, "url") ?: ""
                        val spaceCodeFeeds = if (finalUrl.isNotEmpty()) UrlUtil.extractParamFromUrl(finalUrl, "spaceCodeFeeds") else null
                        val finalSpaceCode = spaceCodeFeeds ?: UrlUtil.getParamValue(targetUrl, "spaceCodeFeeds") ?: ""
                        if (finalSpaceCode.isEmpty()) continue

                        val pageFrom = "ch_url-https://render.alipay.com/p/yuyan/180020010001263018/game.html"
                        val session = "u_41ba1_2f33e"
                        val r = XLightRpcCall.xlightPlugin(finalUrl, pageFrom, session, finalSpaceCode)
                        val jr = JSONObject(r)

                        val playingResult = jr.optJSONObject("resData")?.optJSONObject("playingResult") ?: jr.optJSONObject("playingResult")
                        if (playingResult == null) continue

                        val playingBizId = playingResult.optString("playingBizId", "")
                        val eventRewardDetail = playingResult.optJSONObject("eventRewardDetail")
                        val infoListArray = eventRewardDetail?.optJSONArray("eventRewardInfoList")
                        if (infoListArray == null || infoListArray.length() == 0) continue

                        val playEventInfo = infoListArray.getJSONObject(0)
                        val finishResult = XLightRpcCall.finishTask(playingBizId, playEventInfo, sceneCode, groupId)
                        if (ResChecker.checkRes("$TAG[finishVisit]", JSONObject(finishResult))) {
                            Log.runtime(TAG, "浏览广告任务完成")
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "limitedTimeChallenge err:", t)
        }
    }

    fun querySubplotsActivity(host: AntOrchard, taskRequire: Int) {
        try {
            val response = AntOrchardRpcCall.querySubplotsActivity(host.treeLevel!!)
            val jo = JSONObject(response)

            if (jo.getString("resultCode") == "100") {
                val subplotsActivityList = jo.getJSONArray("subplotsActivityList")
                for (i in 0 until subplotsActivityList.length()) {
                    val jo2 = subplotsActivityList.getJSONObject(i)
                    if (jo2.getString("activityType") != "WISH") continue

                    val activityId = jo2.getString("activityId")
                    when (jo2.getString("status")) {
                        "NOT_STARTED" -> {
                            val extend = jo2.getString("extend")
                            val jo3 = JSONObject(extend)
                            val wishActivityOptionList = jo3.getJSONArray("wishActivityOptionList")
                            var optionKey: String? = null

                            for (j in 0 until wishActivityOptionList.length()) {
                                val jo4 = wishActivityOptionList.getJSONObject(j)
                                if (taskRequire == jo4.getInt("taskRequire")) {
                                    optionKey = jo4.getString("optionKey")
                                    break
                                }
                            }

                            if (optionKey != null) {
                                val jo5 = JSONObject(AntOrchardRpcCall.triggerSubplotsActivity(activityId, "WISH", optionKey))
                                if (jo5.getString("resultCode") == "100") {
                                    Log.farm("农场许愿✨[每日施肥$taskRequire 次]")
                                } else {
                                    Log.runtime(TAG, jo5.getString("resultDesc"))
                                }
                            }
                        }
                        "FINISHED" -> {
                            val jo3 = JSONObject(AntOrchardRpcCall.receiveOrchardRights(activityId, "WISH"))
                            if (jo3.getString("resultCode") == "100") {
                                Log.farm("许愿奖励✨[肥料${jo3.getInt("amount")}g]")
                                querySubplotsActivity(host, taskRequire)
                                return
                            } else {
                                Log.runtime(TAG, jo3.getString("resultDesc"))
                            }
                        }
                    }
                }
            } else {
                Log.runtime(TAG, jo.getString("resultDesc"))
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "querySubplotsActivity err:", t)
        }
    }

    // 农场营地接管：活动处于待选奖状态时选择肥料奖励
    suspend fun runCampTakeover(host: AntOrchard) {
        val level = host.treeLevel?.takeIf { it.isNotBlank() && it != "0" } ?: return
        try {
            val resp = JSONObject(AntOrchardRpcCall.querySubplotsActivity(level))
            if (!ResChecker.checkRes(TAG, resp)) return
            val activities = resp.optJSONArray("subplotsActivityList") ?: return
            for (i in 0 until activities.length()) {
                val activity = activities.optJSONObject(i) ?: continue
                if (activity.optString("activityType") != "CAMP_TAKEOVER") continue
                var extend = activity.optJSONObject("extend")
                if (extend == null || extend.length() == 0) {
                    val extStr = activity.optString("extend")
                    if (extStr.isNotBlank()) {
                        runCatching { JSONObject(extStr) }.getOrNull()?.let { extend = it }
                    }
                }
                val current = extend?.optJSONObject("currentActivityInfo") ?: continue
                if (current.optString("activityStatus") != "TO_DO_TASK") {
                    chooseCampTakeoverPrize(current, level)
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "农场营地接管失败", t)
        }
    }

    private suspend fun chooseCampTakeoverPrize(current: JSONObject, level: String) {
        try {
            val prizes = current.optJSONArray("recommendPrizeList") ?: return
            for (i in 0 until prizes.length()) {
                val prize = prizes.optJSONObject(i) ?: continue
                if (prize.optString("prizeType") != "FEILIAO") continue
                val sendOrderId = prize.optString("sendOrderId")
                if (sendOrderId.isBlank()) return
                val resp = JSONObject(AntOrchardRpcCall.choosePrize(sendOrderId))
                if (ResChecker.checkRes(TAG, resp)) {
                    Log.farm("农场营地接管🎁[已选择肥料奖励]")
                    GlobalThreadPools.sleepCompat(1500)
                    val again = JSONObject(AntOrchardRpcCall.querySubplotsActivity(level))
                    val activities = again.optJSONArray("subplotsActivityList")
                    var confirmed = false
                    for (j in 0 until (activities?.length() ?: 0)) {
                        val a = activities?.optJSONObject(j) ?: continue
                        if (a.optString("activityType") != "CAMP_TAKEOVER") continue
                        var ext = a.optJSONObject("extend")
                        if (ext == null) {
                            val extStr = a.optString("extend")
                            if (extStr.isNotBlank()) {
                                runCatching { JSONObject(extStr) }.getOrNull()?.let { ext = it }
                            }
                        }
                        val cur = ext?.optJSONObject("currentActivityInfo") ?: continue
                        val list = cur.optJSONArray("recommendPrizeList")
                        var stillPending = false
                        for (k in 0 until (list?.length() ?: 0)) {
                            if (list?.optJSONObject(k)?.optString("sendOrderId") == sendOrderId) stillPending = true
                        }
                        if (!stillPending) confirmed = true
                    }
                    if (!confirmed) Log.runtime(TAG, "营地接管选肥回查未确认，下轮重试")
                }
                return
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "营地接管选肥失败", t)
        }
    }

    suspend fun handleLeyuanDailyTasks() {
        try {
            val queryRes = AntOrchardRpcCall.queryOptionalPlay()
            val jo = JSONObject(queryRes)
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

                // 自动签到任务完成逻辑
                if (taskStatus == "TODO" && taskType == "DAILY_LEYUAN_QIANDAO") {
                    val outBizNo = "${taskType}_${System.currentTimeMillis()}_${(100000..999999).random()}"
                    Log.runtime(TAG, "正在尝试完成农场乐园每日签到...")
                    val finishRes = AntOrchardRpcCall.finishTaskLeyuan(taskType, "ANTORCHARD_LEYUAN_DAILY_TASK", outBizNo)
                    val finishJo = JSONObject(finishRes)
                    if (finishJo.optBoolean("success")) {
                        Log.runtime(TAG, "农场乐园每日签到完成成功")
                        taskStatus = "FINISHED"
                    } else {
                        Log.runtime(TAG, "农场乐园每日签到完成失败: ${finishJo.optString("desc")}")
                    }
                    CoroutineUtils.sleepCompat(2000)
                }

                if (taskStatus == "FINISHED") {
                    Log.runtime(TAG, "发现可领取的农场乐园任务奖励: $title, 额度: $awardCount")
                    val claimRes = AntOrchardRpcCall.receiveTaskAwardantorchard(taskType, awardCount)
                    val claimJo = JSONObject(claimRes)
                    if (claimJo.optBoolean("success")) {
                        Log.farm("农场乐园🎁[领取任务奖励: $title 成功，获得 ${claimJo.optInt("incAwardCount", awardCount)} 肥料]")
                    } else {
                        Log.runtime(TAG, "领取农场乐园任务奖励失败: ${claimJo.optString("desc")}")
                    }
                    CoroutineUtils.sleepCompat(2000)
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "handleLeyuanDailyTasks 流程异常", t)
        }
    }

    fun orchardAssistFriend(host: AntOrchard) {
        try {
            if (!Status.canAntOrchardAssistFriendToday()) {
                Log.runtime(TAG, "今日已助力，跳过农场助力")
                return
            }

            val friendSet = host.assistFriendList.value
            for (uid in friendSet) {
                val shareId = Base64.encodeToString(
                    ("$uid-${RandomUtil.getRandomInt(5)}ANTFARM_ORCHARD_SHARE_P2P").toByteArray(),
                    Base64.NO_WRAP
                )
                val str = AntOrchardRpcCall.achieveBeShareP2P(shareId)
                val jsonObject = JSONObject(str)
                CoroutineUtils.sleepCompat(800)
                val name = UserMap.getMaskName(uid)

                if (!ResChecker.checkRes("$TAG[assistP2P]", str)) {
                    val code = jsonObject.getString("code")
                    if (code == "600000027") {
                        Log.runtime(TAG, "农场助力💪今日助力他人次数上限")
                        Status.antOrchardAssistFriendToday()
                        return
                    }
                    Log.error(TAG, "农场助力😔失败[$name]${jsonObject.optString("desc")}")
                    continue
                }
                Log.farm("农场助力💪[助力:$name]")
            }
            Status.antOrchardAssistFriendToday()
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "orchardAssistFriend err:", t)
        }
    }

    /**
     * 按场景补查 ANTIEP 多阶段任务详情并回填至原任务列表，确保状态与阶段配置完整
     */
    fun enrichMultiStageAntiepTasks(taskList: JSONArray) {
        try {
            val grouped = LinkedHashMap<String, MutableList<JSONObject>>()
            for (i in 0 until taskList.length()) {
                val task = taskList.optJSONObject(i) ?: continue
                if (task.optString("actionType") == "MULTI_STAGE" && task.optString("taskPlantType") == "ANTIEP") {
                    val scene = task.optString("sceneCode")
                    if (scene.isNotEmpty()) {
                        grouped.getOrPut(scene) { mutableListOf() }.add(task)
                    }
                }
            }
            if (grouped.isEmpty()) return

            for ((scene, entries) in grouped) {
                val ids = entries.mapNotNull { it.optString("taskId").takeIf { id -> id.isNotEmpty() } }
                if (ids.isEmpty()) continue
                val detailStr = AntOrchardRpcCall.listTaskByIds(ids, scene)
                if (detailStr.isEmpty()) continue
                val detailJson = JSONObject(detailStr)
                if (!ResChecker.checkRes("$TAG[listTaskByIds][$scene]", detailJson)) continue
                val detailArr = detailJson.optJSONArray("taskList") ?: continue
                val detailMap = LinkedHashMap<String, JSONObject>()
                for (j in 0 until detailArr.length()) {
                    val d = detailArr.optJSONObject(j) ?: continue
                    val id = d.optString("taskId")
                    if (id.isNotEmpty()) detailMap[id] = d
                }
                for (orig in entries) {
                    val detail = detailMap[orig.optString("taskId")] ?: continue
                    val keys = detail.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        orig.put(k, detail.opt(k))
                    }
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "补查 ANTIEP 多阶段任务详情异常:", t)
        }
    }
}
