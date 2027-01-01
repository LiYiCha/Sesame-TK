package fansirsqi.xposed.sesame.task.antMember

import fansirsqi.xposed.sesame.data.Status.Companion.hasFlagToday
import fansirsqi.xposed.sesame.data.Status.Companion.setFlagToday
import fansirsqi.xposed.sesame.data.StatusFlags
import fansirsqi.xposed.sesame.task.antOrchard.XLightRpcCall
import fansirsqi.xposed.sesame.task.common.MemberFloatingBallSupport
import fansirsqi.xposed.sesame.util.CoroutineUtils
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.ResChecker
import kotlinx.coroutines.delay
import org.json.JSONObject

/**
 * 会员签到浮球（视频与宝箱）、XLight 广告互动与游戏入口查询执行器。
 */
internal object MemberFloatingBallTask {

    private val TAG: String = AntMember.TAG

    suspend fun doSignFloatingBall() = CoroutineUtils.run {
        try {
            if (hasFlagToday(StatusFlags.FLAG_ANTMEMBER_MEMBER_FLOATING_BALL_FAILED_TODAY)) {
                Log.runtime(TAG, "会员浮球今日已停止请求")
                return@run
            }
            val ballObjects = mutableListOf<JSONObject>()
            val seenBallKeys = HashSet<String>()

            val resp = AntMemberRpcCall.querySignFloatingBall()
            val jo = runCatching { JSONObject(resp) }.getOrNull()
            if (fansirsqi.xposed.sesame.task.common.MemberFloatingBallSupport.isRateLimited(jo, resp)) {
                Log.runtime(TAG, "会员浮球查询触发限流，跳过后续金刚位请求")
                return@run
            }
            if (jo != null && ResChecker.checkRes(TAG, jo)) {
                fansirsqi.xposed.sesame.task.common.MemberFloatingBallSupport.collectCandidate(jo, ballObjects, seenBallKeys)
            }
            // 补充查询金刚位浮球列表，确保同时存在“开宝箱”与“看视频”时两者都能被发现
            val vajraRaw = AntMemberRpcCall.queryEarnPointVajraPositionInfo()
            val vajraJo = runCatching { JSONObject(vajraRaw) }.getOrNull()
            if (vajraJo != null && ResChecker.checkRes(TAG, vajraJo)) {
                fansirsqi.xposed.sesame.task.common.MemberFloatingBallSupport.collectVajraCandidates(vajraJo, ballObjects, seenBallKeys)
            }
            if (ballObjects.isEmpty()) {
                if (jo != null && !ResChecker.checkRes(TAG, jo)) {
                    setFlagToday(StatusFlags.FLAG_ANTMEMBER_MEMBER_FLOATING_BALL_FAILED_TODAY)
                }
                return@run
            }
            for (ball in ballObjects) {
                delay(500)
                processSingleFloatingBall(ball)
            }
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            Log.printStackTrace(TAG, "doSignFloatingBall err:", t)
        }
    }

    private suspend fun processSingleFloatingBall(jo: JSONObject) {
        if (jo.optBoolean("allTaskCompleted", false)) return
        val data = jo.optJSONObject("data")
        if (data?.optBoolean("allTaskCompleted", false) == true) return

        val currentTaskInfo = data?.optJSONObject("currentTaskInfo") ?: jo.optJSONObject("currentTaskInfo")
        val nextTaskInfo = data?.optJSONObject("nextTaskInfo") ?: jo.optJSONObject("nextTaskInfo")
        val currentVideoTaskInfo = data?.optJSONObject("currentVideoTaskInfo")
            ?: jo.optJSONObject("currentVideoTaskInfo")
            ?: data?.optJSONObject("videoTaskInfo")
            ?: jo.optJSONObject("videoTaskInfo")
        val playType = (data?.optString("playType").orEmpty()).ifEmpty { jo.optString("playType") }
        val topTaskType = (data?.optString("taskType").orEmpty()).ifEmpty { jo.optString("taskType") }

        val finishedStates = setOf("SUCCESS", "FINISHED", "RECEIVED")
        val inProgressStates = setOf("PROCESSING", "RUNNING", "IN_PROGRESS", "PENDING", "WAITING", "WAIT_COMPLETE")

        val isVideoBall = playType.equals("video", ignoreCase = true) ||
            topTaskType.equals("AD_VIDEO_TASK", ignoreCase = true) ||
            (currentVideoTaskInfo != null && !playType.equals("treasure", ignoreCase = true))

        if (isVideoBall) {
            val videoEndDt = currentVideoTaskInfo?.optLong("endDt", 0L) ?: 0L
            if (videoEndDt > System.currentTimeMillis()) {
                Log.runtime(TAG, "会员视频浮球倒计时未结束，跳过提前触发")
                return
            }
            var currentBizNo = sequenceOf(
                currentVideoTaskInfo?.optString("bizNo"),
                currentTaskInfo?.optString("bizNo"),
                jo.optString("bizNo"),
                data?.optString("bizNo")
            ).firstOrNull { !it.isNullOrBlank() }.orEmpty()
            val visitedBizNos = HashSet<String>()
            for (round in 1..20) {
                if (currentBizNo.isEmpty() || !visitedBizNos.add(currentBizNo)) break
                val adRaw = AntMemberRpcCall.querySignFloatingBallAdTask(currentBizNo, "AD_VIDEO_TASK")
                val adJo = runCatching { JSONObject(adRaw) }.getOrNull() ?: break
                if (!ResChecker.checkRes(TAG, adJo)) break
                if (adJo.optBoolean("allTaskCompleted", false)) {
                    Log.runtime(TAG, "会员视频浮球任务今日已全部完成")
                    break
                }

                val adTask = adJo.optJSONObject("adTask")
                val adExt = adTask?.optJSONObject("lightsAdExtMap")
                val extInfo = adTask?.optJSONObject("extInfo")
                val adBizId = sequenceOf(
                    extInfo?.optString("ad_biz_id"),
                    adExt?.optString("bizId"),
                    adTask?.optString("adBizId")
                ).firstOrNull { !it.isNullOrBlank() }.orEmpty()

                val subTaskInfo = adJo.optJSONObject("videoTaskInfo")
                    ?: adJo.optJSONObject("currentVideoTaskInfo")
                    ?: adJo.optJSONObject("taskInfo")
                    ?: adJo.optJSONObject("currentTaskInfo")
                    ?: adJo.optJSONObject("nextTaskInfo")
                val subBizNo = subTaskInfo?.optString("bizNo").orEmpty()
                val subStatus = subTaskInfo?.optString("taskStatus").orEmpty().uppercase()

                if (adBizId.isNotEmpty() && adExt != null) {
                    val adId = sequenceOf(extInfo?.optString("AD_ID"), adExt.optString("adId"))
                        .firstOrNull { !it.isNullOrBlank() }.orEmpty()
                    val awardNum = adTask.optInt("awardNum", 8)
                    val spaceCode = adExt.optString("spaceCode").ifEmpty { "ant_member_xlight_task" }
                    val applyRaw = AntMemberRpcCall.applyAdTask(
                        adBizId, adBizId, adId, awardNum, adExt, "TASK_WALL", "", spaceCode
                    )
                    val applyJo = runCatching { JSONObject(applyRaw) }.getOrNull()
                    if (applyJo == null || !ResChecker.checkRes(TAG, applyJo)) break
                    delay(16000)
                    tryCompleteXlightInteraction(adExt)
                    AntMemberRpcCall.taskFinish(adBizId, true)
                } else if (subStatus in inProgressStates || subStatus in finishedStates || subBizNo.isEmpty()) {
                    // video 浮球下发 videoTaskInfo(PROCESSING) 需客户端激励视频SDK(xlightDirectPlugin)播放，不可直接触发领取
                    Log.runtime(TAG, "会员视频浮球广告处于${subStatus.ifEmpty { "未就绪" }}状态，跳过直接触发")
                    break
                }

                val triggerBizNo = if (subBizNo.isNotEmpty()) subBizNo else currentBizNo
                val triggerRaw = AntMemberRpcCall.triggerSignFloatingBallByType(triggerBizNo, "AD_VIDEO_TASK")
                val triggerJo = runCatching { JSONObject(triggerRaw) }.getOrNull()
                if (triggerJo == null || !ResChecker.checkRes(TAG, triggerJo)) {
                    Log.error(TAG, "会员视频浮球触发失败(round=$round): $triggerRaw")
                    break
                }
                val curInfo = triggerJo.optJSONObject("currentVideoTaskInfo") ?: triggerJo.optJSONObject("currentTaskInfo")
                val awardNum = curInfo?.optInt("awardNum", 8) ?: 8
                if (curInfo?.optString("taskStatus") == "SUCCESS" || triggerJo.optBoolean("success")) {
                    Log.other("会员视频🎬[第${round}轮领取成功]#${awardNum}积分")
                }
                val nextInfo = triggerJo.optJSONObject("nextVideoTaskInfo") ?: triggerJo.optJSONObject("nextTaskInfo")
                val nextBizNo = nextInfo?.optString("bizNo").orEmpty()
                val nextStatus = nextInfo?.optString("taskStatus").orEmpty().uppercase()
                if (nextBizNo.isNotEmpty() && nextStatus !in finishedStates) {
                    currentBizNo = nextBizNo
                    delay(1500)
                } else {
                    break
                }
            }
            // video 入口外层也带 MULTIPLE_TIMER_TASK / currentTaskInfo，不能继续走宝箱分支
            return
        }

        // 宝箱/多阶段定时浮窗：仅在存在未完成且倒计时已结束的 activeTaskInfo 时触发
        val activeTaskInfo = when {
            currentTaskInfo == null -> nextTaskInfo
            currentTaskInfo.optString("taskStatus").uppercase() in finishedStates &&
                nextTaskInfo != null &&
                nextTaskInfo.optString("taskStatus").uppercase() !in finishedStates -> nextTaskInfo
            else -> currentTaskInfo
        }
        val chestStatus = activeTaskInfo?.optString("taskStatus").orEmpty().uppercase()
        val chestEndDt = activeTaskInfo?.optLong("endDt", 0L) ?: 0L
        if (activeTaskInfo == null || chestStatus in finishedStates) {
            return
        }
        val chestBizNo = sequenceOf(
            activeTaskInfo.optString("bizNo"),
            jo.optString("bizNo"),
            data?.optString("bizNo"),
            data?.optString("templateId")
        ).firstOrNull { !it.isNullOrBlank() }.orEmpty()
        if (chestBizNo.isEmpty()) return
        if (chestEndDt > System.currentTimeMillis()) {
            Log.runtime(TAG, "会员宝箱浮窗倒计时未结束，跳过提前触发")
            return
        }
        val effectiveTaskType = topTaskType.ifEmpty { "MULTIPLE_TIMER_TASK" }
        val chestAdType = MemberFloatingBallSupport.resolveAdType(jo, data, activeTaskInfo)
        val triggerResp = AntMemberRpcCall.triggerSignFloatingBallByType(chestBizNo, effectiveTaskType)
        val triggerJo = runCatching { JSONObject(triggerResp) }.getOrNull()
        if (triggerJo != null && ResChecker.checkRes(TAG, triggerJo)) {
            val completedTask = triggerJo.optJSONObject("currentTaskInfo")
            val chestAward = completedTask?.optInt("awardNum", activeTaskInfo.optInt("awardNum", 1))
                ?: activeTaskInfo.optInt("awardNum", 1)
            Log.other("会员积分💎开宝箱✅#${chestAward}积分")
            val visitedChestAdBizIds = HashSet<String>()
            for (chestRound in 1..10) {
                delay(500)
                val adResp = AntMemberRpcCall.querySignFloatingBallAdTask(chestBizNo, chestAdType)
                val adJo = runCatching { JSONObject(adResp) }.getOrNull() ?: break
                if (!ResChecker.checkRes(TAG, adJo)) break
                if (adJo.optBoolean("allTaskCompleted", false)) {
                    Log.runtime(TAG, "会员宝箱浮窗广告任务今日已全部完成")
                    break
                }
                val adTask = adJo.optJSONObject("adTask") ?: break
                val adExt = adTask.optJSONObject("lightsAdExtMap")
                val extInfo = adTask.optJSONObject("extInfo")
                val adBizId = sequenceOf(
                    extInfo?.optString("ad_biz_id"),
                    adExt?.optString("bizId"),
                    adTask.optString("adBizId")
                ).firstOrNull { !it.isNullOrBlank() }.orEmpty()
                if (adBizId.isEmpty() || adExt == null || !visitedChestAdBizIds.add(adBizId)) break
                val adId = sequenceOf(
                    extInfo?.optString("AD_ID"),
                    adExt.optString("adId")
                ).firstOrNull { !it.isNullOrBlank() }.orEmpty()
                val awardNum = adTask.optInt("awardNum", 8)
                val spaceCode = adExt.optString("spaceCode").ifEmpty { "HYBXCJG_REWARD_LIST_20260413155741" }
                val applyRaw = AntMemberRpcCall.applyAdTask(
                    adBizId, adBizId, adId, awardNum, adExt, "TASK_WALL", "", spaceCode
                )
                val applyJo = runCatching { JSONObject(applyRaw) }.getOrNull()
                if (applyJo != null && ResChecker.checkRes(TAG, applyJo)) {
                    delay(16000)
                    tryCompleteXlightInteraction(adExt)
                    val finishRaw = AntMemberRpcCall.taskFinish(adBizId, true)
                    val finishJo = runCatching { JSONObject(finishRaw) }.getOrNull()
                    if (finishJo != null && (finishJo.optBoolean("success") || finishJo.optString("errCode") == "0")) {
                        val rewardAmt = finishJo.optJSONObject("extendInfo")
                            ?.optJSONObject("rewardInfo")?.optString("rewardAmount")
                            ?.ifEmpty { awardNum.toString() } ?: awardNum.toString()
                        Log.other("会员积分💎开宝箱[第${chestRound}轮完成]#${rewardAmt}积分")
                        AntMemberRpcCall.querySingleTaskProcessDetail(adBizId, adId, spaceCode)
                    } else {
                        Log.error(TAG, "会员宝箱任务完成上报失败(round=$chestRound): $finishRaw")
                        break
                    }
                } else {
                    Log.error(TAG, "会员宝箱广告报名失败(round=$chestRound): $applyRaw")
                    break
                }
            }
        } else {
            val resultCode = triggerJo?.optString("resultCode").orEmpty()
            if (resultCode != "PARAM_ILLEGAL") {
                setFlagToday(StatusFlags.FLAG_ANTMEMBER_MEMBER_FLOATING_BALL_FAILED_TODAY)
            }
            Log.error(TAG, "会员浮窗触发失败: $triggerResp")
        }
    }

    /**
     * 尝试通过 XLightRpcCall 拉取广告互动并完成 interaction.finish
     */
    fun tryCompleteXlightInteraction(adExt: JSONObject?) {
        if (adExt == null) return
        try {
            val diversionSpaceCode = adExt.optString("diversion_space_code")
            if (diversionSpaceCode.isEmpty()) return
            val pageUrl = "https://render.alipay.com/p/yuyan/180020010001256918/rewarded-ad-v2.html?caprMode=sync&spaceCode=$diversionSpaceCode"
            val pageFrom = "ch_url-https://render.alipay.com/p/yuyan/180020380000000023/home-page.html"
            val session = java.util.UUID.randomUUID().toString()
            val xlightRaw = XLightRpcCall.xlightPlugin(pageUrl, pageFrom, session, diversionSpaceCode)
            val xlightJo = runCatching { JSONObject(xlightRaw) }.getOrNull() ?: return
            val playingResult = xlightJo.optJSONObject("resData")?.optJSONObject("playingResult")
                ?: xlightJo.optJSONObject("playingResult") ?: return
            val playingBizId = playingResult.optString("playingBizId")
            if (playingBizId.isEmpty()) return
            val eventInfo = playingResult.optJSONObject("eventRewardDetail")
                ?.optJSONArray("eventRewardInfoList")?.optJSONObject(0)
            if (eventInfo != null) {
                XLightRpcCall.finishTask(playingBizId, eventInfo, "TASK_WALL", "AD_TASK")
            } else {
                AntMemberRpcCall.adTaskInteractionFinish(playingBizId, "browseComponent")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "tryCompleteXlightInteraction err:", t)
        }
    }

    /**
     * 查询游戏中心入口
     */
    fun doQueryGameEntrance() {
        try {
            val resp = AntMemberRpcCall.queryGameEntranceInfo()
            val jo = JSONObject(resp)
            if (ResChecker.checkRes(TAG, jo)) {
                val hasGame = jo.optJSONObject("data")?.optBoolean("hasGameEntrance", false) ?: false
                if (hasGame) {
                    //Log.runtime(TAG, "会员🎮V2游戏中心入口可用")
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "doQueryGameEntrance err:", t)
        }
    }
}
