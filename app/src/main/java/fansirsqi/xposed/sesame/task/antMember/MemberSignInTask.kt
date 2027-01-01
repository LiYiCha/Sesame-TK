package fansirsqi.xposed.sesame.task.antMember

import fansirsqi.xposed.sesame.data.Status.Companion.canMemberSignInToday
import fansirsqi.xposed.sesame.data.Status.Companion.hasFlagToday
import fansirsqi.xposed.sesame.data.Status.Companion.memberSignInToday
import fansirsqi.xposed.sesame.data.Status.Companion.setFlagToday
import fansirsqi.xposed.sesame.util.CoroutineUtils
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.ResChecker
import fansirsqi.xposed.sesame.util.TaskBlacklist
import fansirsqi.xposed.sesame.util.maps.UserMap
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

/**
 * 会员签到、连续签到加赠、可用任务汇总与广告任务墙执行器。
 */
internal object MemberSignInTask {

    private val TAG: String = AntMember.TAG

    suspend fun doMemberSign(): Unit = CoroutineUtils.run {
        var signDoneToday = hasFlagToday("antMember::memberSign")
        try {
            val uid = UserMap.currentUid
            if (!signDoneToday || !hasFlagToday("antMember::signAddRewardChecked")) {
                if (!canMemberSignInToday(uid)) {
                    signDoneToday = true
                }
                val s = AntMemberRpcCall.queryMemberSigninCalendar(!signDoneToday)
                delay(500)
                val jo = runCatching { JSONObject(s) }.getOrNull()
                if (jo != null && ResChecker.checkRes(TAG, jo)) {
                    if (!signDoneToday) {
                        val currentSigned = jo.optBoolean("currentSigninStatus") || jo.optBoolean("autoSignInSuccess")
                        if (currentSigned) {
                            val signPoint = jo.optString("signinPoint", "0")
                            val signDays = jo.optString("signinSumDay", "-")
                            val signStatus = if (jo.optBoolean("autoSignInSuccess")) "签到成功" else "已签到"
                            Log.other("会员签到📅[${signPoint}积分]#$signStatus${signDays}天")
                            memberSignInToday(uid)
                            signDoneToday = true
                        } else {
                            Log.other("会员签到📅[今日未自动签到]#$s")
                        }
                    }
                    if (claimContinuousSignAddRewards(jo)) {
                        setFlagToday("antMember::signAddRewardChecked")
                    }
                } else if (jo != null && !signDoneToday) {
                    val resultDesc = jo.optString("resultDesc", "")
                    if (resultDesc.contains("已签到") || resultDesc.contains("成功")) {
                        memberSignInToday(uid)
                        signDoneToday = true
                    }
                    Log.other("会员签到📅[$resultDesc]")
                    Log.runtime(s)
                }
            }
            AntMember.queryPointCert(1, 8)
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            Log.printStackTrace(TAG, "doMemberSign err:", t)
        } finally {
            if (signDoneToday) {
                setFlagToday("antMember::memberSign")
            }
        }
    }

    /**
     * 解析并领取连续签到限时加赠阶段奖励；返回 true 表示无可领项或全部领取成功
     */
    private suspend fun claimContinuousSignAddRewards(calendarJo: JSONObject): Boolean {
        try {
            val taskVo = calendarJo.optJSONObject("conditionSignAddRewardsInfo")
                ?.optJSONObject("userTaskProcessVO") ?: return true
            val taskProcessId = taskVo.optString("taskProcessId")
            val currentCount = taskVo.optInt("currentCount", 0)
            val stages = taskVo.optJSONArray("stageProcessList") ?: return true
            if (taskProcessId.isEmpty()) return true

            var allHandled = true
            for (i in 0 until stages.length()) {
                val stage = stages.optJSONObject(i) ?: continue
                val status = stage.optString("stageStatus").uppercase()
                if (status == "AWARDED") continue
                val targetCount = stage.optInt("stageTargetCount", 0)
                val outBizNo = stage.optString("awardRelatedOutBizNo")
                if (outBizNo.isEmpty()) continue
                val ready = status in setOf("FINISHED", "COMPLETED", "WAIT_AWARD", "CAN_AWARD") ||
                    (targetCount > 0 && currentCount >= targetCount)
                if (!ready) continue

                val awardTips = stage.optString("awardTips")
                    .ifEmpty { stage.optJSONObject("materialMap")?.optString("awardPoint").orEmpty() + "积分" }
                delay(300)
                val resp = AntMemberRpcCall.awardMemberTaskProcess(outBizNo, taskProcessId)
                val awardJo = runCatching { JSONObject(resp) }.getOrNull()
                if (awardJo != null && ResChecker.checkRes(TAG, awardJo)) {
                    Log.other("会员签到🎁[连续${targetCount}天加赠领取成功]#$awardTips")
                } else {
                    allHandled = false
                    Log.error(TAG, "会员签到加赠领取失败[stage=$targetCount]: $resp")
                }
            }
            return allHandled
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            Log.printStackTrace(TAG, "claimContinuousSignAddRewards err:", t)
            return false
        }
    }

    /**
     * 会员任务-逛一逛
     * 单次执行 1
     */
    suspend fun doAllMemberAvailableTask(host: AntMember): Unit = CoroutineUtils.run {
        try {
            val str = AntMemberRpcCall.queryAllStatusTaskList()
            delay(500)
            val jsonObject = JSONObject(str)
            if (!ResChecker.checkRes(TAG, jsonObject)) {
                Log.error(
                    "$TAG.doAllMemberAvailableTask", "会员任务响应失败: " + jsonObject.optString("resultDesc")
                )
                return@run
            }
            val taskList = collectMemberAvailableTasks(jsonObject)
            val seenAdBizIds = HashSet<String>()
            for (task in taskList) {
                if (task.optJSONObject("lightsAdExtMap") != null) {
                    completeMemberAdTaskItem(task, seenAdBizIds)
                } else {
                    host.processTask(task, seenAdBizIds)
                }
            }
            claimPendingMemberTaskAwards()
            doSignPageAdTasks(seenAdBizIds)
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "doAllMemberAvailableTask err:", t)
        }
    }

    internal fun collectMemberAvailableTasks(root: JSONObject): List<JSONObject> {
        val result = mutableListOf<JSONObject>()
        fun appendArray(arr: JSONArray?) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let(result::add)
            }
        }
        appendArray(root.optJSONArray("availableTaskList"))
        appendArray(root.optJSONArray("availableTaskProcessList"))
        val resultData = root.optJSONObject("resultData") ?: root
        appendArray(resultData.optJSONArray("availableTaskList"))
        appendArray(resultData.optJSONArray("taskProcessVOList"))
        appendArray(resultData.optJSONArray("pureTaskList"))
        appendArray(resultData.optJSONArray("adTaskList"))
        appendArray(resultData.optJSONArray("alipayGrowthTaskList"))
        for (catKey in listOf("categoryTaskList", "categoryTaskVOList")) {
            val cats = resultData.optJSONArray(catKey) ?: continue
            for (i in 0 until cats.length()) {
                appendArray(cats.optJSONObject(i)?.optJSONArray("taskProcessVOList"))
            }
        }
        return result
    }

    private suspend fun claimPendingMemberTaskAwards() {
        try {
            delay(800)
            val processResp = AntMemberRpcCall.queryMemberTaskProcessList()
            val processJo = runCatching { JSONObject(processResp) }.getOrNull() ?: return
            if (!ResChecker.checkRes(TAG, processJo)) return

            val accumulateList = processJo.optJSONArray("availableTaskProcessList")
            if (accumulateList != null) {
                for (i in 0 until accumulateList.length()) {
                    val proc = accumulateList.optJSONObject(i) ?: continue
                    val processId = proc.optString("taskProcessId").ifEmpty { proc.optString("processId") }
                    val stages = proc.optJSONArray("stageProcessList") ?: continue
                    if (processId.isEmpty()) continue
                    for (s in 0 until stages.length()) {
                        val stage = stages.optJSONObject(s) ?: continue
                        val status = stage.optString("stageStatus").uppercase()
                        if (status !in setOf("COMPLETE", "FINISHED", "COMPLETED", "WAIT_AWARD", "CAN_AWARD")) continue
                        val outBizNo = stage.optString("awardRelatedOutBizNo")
                        if (outBizNo.isEmpty()) continue
                        delay(500)
                        val awardJo = runCatching { JSONObject(AntMemberRpcCall.awardMemberTaskProcess(outBizNo, processId)) }.getOrNull()
                        if (awardJo != null && ResChecker.checkRes(TAG, awardJo)) {
                            val awardPoint = stage.optString("awardPoint")
                            Log.other("会员任务V2领奖[阶段奖励]#${awardPoint}积分")
                        }
                    }
                }
            }

            val processList = processJo.optJSONArray("taskProcessList")
            if (processList != null) {
                for (k in 0 until processList.length()) {
                    val proc = processList.optJSONObject(k) ?: continue
                    if (proc.optInt("awardStatus", 0) == 1) {
                        val processId = proc.optString("taskProcessId")
                        val outBizNo = proc.optString("awardRelatedOutBizNo")
                        val taskName = proc.optJSONObject("taskConfigInfo")?.optString("taskName", "未知") ?: "未知"
                        if (processId.isNotEmpty() && outBizNo.isNotEmpty()) {
                            delay(500)
                            val awardJo = runCatching { JSONObject(AntMemberRpcCall.awardMemberTaskProcess(outBizNo, processId)) }.getOrNull()
                            if (awardJo != null && ResChecker.checkRes(TAG, awardJo)) {
                                Log.other(TAG, "会员任务V2领奖[$taskName]成功")
                            }
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            Log.printStackTrace(TAG, "批量领奖 err:", t)
        }
    }

    /**
     * 执行单条广告/短剧任务项（任务墙与新版任务列表复用）
     */
    internal suspend fun completeMemberAdTaskItem(
        item: JSONObject,
        seenAdBizIds: MutableSet<String>
    ): Boolean {
        val extInfo = item.optJSONObject("extInfo")
        val configObj = item.optJSONObject("simpleTaskConfig") ?: item.optJSONObject("taskConfigInfo")
        val adExt = item.optJSONObject("lightsAdExtMap") ?: configObj?.optJSONObject("lightsAdExtMap") ?: return false
        val adId = extInfo?.optString("AD_ID").orEmpty().ifEmpty { adExt.optString("adId") }
        val adBizId = extInfo?.optString("ad_biz_id").orEmpty().ifEmpty { adExt.optString("bizId") }
        if (adBizId.isEmpty() || !seenAdBizIds.add(adBizId)) return false

        val periodCur = extInfo?.optString("PERIOD_CURRENT_COUNT")?.toIntOrNull() ?: 0
        val periodTarget = extInfo?.optString("PERIOD_TARGET_COUNT")?.toIntOrNull() ?: 1
        val taskStatus = item.optString("taskStatus").ifEmpty { item.optString("status") }.uppercase()
        if (taskStatus in setOf("FINISHED", "AWARDED", "SUCCESS", "EXPIRED") || periodCur >= periodTarget) {
            return false
        }

        val title = item.optString("title")
            .ifEmpty { configObj?.optString("title").orEmpty() }
            .ifEmpty { configObj?.optString("name").orEmpty() }
            .ifEmpty { adExt.optString("taskTitle", "会员广告任务#$adId") }
        if (adId.isNotEmpty() && hasFlagToday("antMember::adTask::$adId")) return false
        if (TaskBlacklist.isTaskInBlacklist(title)) return false

        val awardNum = item.optInt("awardNum", adExt.optInt("rewardNum", 15))
        val spaceCode = adExt.optString("spaceCode").ifEmpty { "ant_member_xlight_task" }
        val applyRaw = AntMemberRpcCall.applyAdTask(
            adBizId,
            adBizId,
            adId,
            awardNum,
            adExt,
            "TASK_WALL",
            "",
            spaceCode
        )
        val applyJo = runCatching { JSONObject(applyRaw) }.getOrNull()
        if (applyJo == null || !ResChecker.checkRes(TAG, applyJo)) {
            Log.error(TAG, "会员广告任务报名失败[$title]: $applyRaw")
            return false
        }

        val actionType = adExt.optString("actionType")
        val isDramaOrLong = actionType in setOf("215", "240") ||
            title.contains("短剧") || title.contains("5分钟") || title.contains("3集")
        val waitMs = if (isDramaOrLong) {
            val adPosId = adExt.optString("adPositionId", "2020081722100003449")
            val applayerSpaceCode = "adPosId#$adPosId##duration#300##queryTask#true##taskType#280005##useCDCache#true##sceneCode#null##mediaScene#21##rewardNum#$awardNum##video_status_sync#false##bizId#$adBizId##spaceCode#$spaceCode##expCode#SHORT_DRAMA_EPISODE_TASK"
            AntMemberRpcCall.adTaskApplayerQuery(applayerSpaceCode)
            val ms = fansirsqi.xposed.sesame.util.RandomUtil.nextLong(30_000L, 45_000L)
            Log.other(TAG, "会员短剧📺[$title] 已报名，等待${ms / 1000}秒后结算...")
            ms
        } else {
            16_000L
        }

        delay(waitMs)
        MemberFloatingBallTask.tryCompleteXlightInteraction(adExt)
        val finishRaw = AntMemberRpcCall.taskFinish(adBizId, true)
        val finishJo = runCatching { JSONObject(finishRaw) }.getOrNull()
        if (finishJo != null && (finishJo.optBoolean("success") || finishJo.optString("errCode") == "0")) {
            val rewardAmt = finishJo.optJSONObject("extendInfo")
                ?.optJSONObject("rewardInfo")?.optString("rewardAmount")
                ?.ifEmpty { awardNum.toString() } ?: awardNum.toString()
            Log.other("会员任务🎖️[$title]#获得积分$rewardAmt")
            if (adId.isNotEmpty()) setFlagToday("antMember::adTask::$adId")
            AntMemberRpcCall.querySingleTaskProcessDetail(adBizId, adId, spaceCode)
            delay(1000)
            return true
        }
        Log.error(TAG, "会员广告任务结算失败[$title]: $finishRaw")
        delay(1000)
        return false
    }

    /**
     * 执行会员新版任务墙任务（广告浏览、视频及短剧5分钟任务）
     */
    suspend fun doSignPageAdTasks(seenAdBizIds: MutableSet<String> = HashSet()) {
        try {
            AntMemberRpcCall.querySimpleIndex()
            val session = java.util.UUID.randomUUID().toString()
            var consecutiveNoNewPages = 0
            var completedCount = 0
            for (pageNo in 1..10) {
                if (completedCount >= 20) break
                val resp = AntMemberRpcCall.signPageTaskList(pageNo, session)
                if (resp.isNullOrEmpty()) break
                val jo = runCatching { JSONObject(resp) }.getOrNull() ?: break
                if (!ResChecker.checkRes(TAG, jo)) break
                val resultData = jo.optJSONObject("fetchedData")?.optJSONObject("resultData")
                    ?: jo.optJSONObject("resultData")
                    ?: break

                val candidates = mutableListOf<JSONObject>()
                val categories = resultData.optJSONArray("categoryTaskList")
                if (categories != null) {
                    for (c in 0 until categories.length()) {
                        val list = categories.optJSONObject(c)?.optJSONArray("taskProcessVOList") ?: continue
                        for (j in 0 until list.length()) {
                            list.optJSONObject(j)?.let { candidates.add(it) }
                        }
                    }
                }
                for (key in listOf("adTaskList", "pureTaskList", "taskProcessVOList")) {
                    val arr = resultData.optJSONArray(key) ?: continue
                    for (j in 0 until arr.length()) {
                        arr.optJSONObject(j)?.let { candidates.add(it) }
                    }
                }
                if (candidates.isEmpty()) break

                val exposureIdList = mutableListOf<String>()
                for (item in candidates) {
                    val cfgId = item.optJSONObject("extInfo")?.optString("AD_ID")
                        ?.ifEmpty { item.optJSONObject("lightsAdExtMap")?.optString("adId").orEmpty() }
                        .orEmpty()
                    if (cfgId.isNotEmpty()) exposureIdList.add(cfgId)
                }
                for (chunk in exposureIdList.chunked(8)) {
                    AntMemberRpcCall.reportMemberTaskExposure(JSONArray(chunk))
                }

                val beforeCount = seenAdBizIds.size
                for (item in candidates) {
                    if (completedCount >= 20) break
                    if (completeMemberAdTaskItem(item, seenAdBizIds)) {
                        completedCount++
                    }
                }
                if (seenAdBizIds.size == beforeCount) {
                    consecutiveNoNewPages++
                    if (consecutiveNoNewPages >= 2) break
                } else {
                    consecutiveNoNewPages = 0
                }
            }
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            Log.printStackTrace(TAG, "doSignPageAdTasks err:", t)
        }
    }
}
