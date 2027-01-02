package fansirsqi.xposed.sesame.task.antMember

import fansirsqi.xposed.sesame.task.antOrchard.UrlUtil
import fansirsqi.xposed.sesame.task.antOrchard.XLightRpcCall
import fansirsqi.xposed.sesame.util.CoroutineUtils
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.ResChecker
import fansirsqi.xposed.sesame.util.maps.UserMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.regex.Pattern
import kotlin.math.max
import kotlin.math.min

/**
 * 芝麻树子任务（首页任务、赚净化值列表、循环广告任务与区域净化）。
 */
internal object MemberZhimaTreeTask {

    private const val TAG = "AntMember"
    private const val MAX_ZHIMA_TREE_AD_TASKS_PER_RUN = 20
    private const val MAX_ZHIMA_TREE_DIRECT_PURIFY_CLICKS = 10

    private data class AdTaskRef(
        val title: String,
        val rewardText: String,
        val bizId: String,
        val spaceCode: String,
        val taskType: String,
        val pageFullUrl: String,
        val referToken: String,
        val diversionSpaceCode: String,
        val defaultDurationSeconds: Int
    )

    private enum class AdOutcome {
        COMPLETED,
        ALREADY_DONE,
        FAILED_RETRYABLE,
        FAILED_FATAL,
        VIDEO_UNAVAILABLE
    }

    private data class ActionContext(
        val chInfo: String,
        val refer: String,
        val playInfo: String,
        val appId: String,
        val taskChannel: String,
        val sourceName: String
    )

    private data class ClearArea(val clearArea: String, val sort: Int)

    suspend fun run(): Unit = CoroutineUtils.run {
        try {
            val homeResult = doHomeTasks()
            val baselineScore = homeResult?.optLong("purificationScore", -1L) ?: -1L
            val rentTaskDetailObj = doRentGreenTasks()
            doAdTasks(homeResult, rentTaskDetailObj, baselineScore)
            doPurification()
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, t)
        }
    }

    private suspend fun doHomeTasks(): JSONObject? {
        try {
            val res = AntMemberRpcCall.zhimaTreeHomePage() ?: return null
            val json = JSONObject(res)
            if (ResChecker.checkRes(TAG, json)) {
                val result = json.optJSONObject("extInfo") ?: return null
                val queryResult = result.optJSONObject("zhimaTreeHomePageQueryResult") ?: return null

                val browseList = queryResult.optJSONArray("browseTaskList")
                if (browseList != null) {
                    for (i in 0..<browseList.length()) {
                        processSingleTask(browseList.getJSONObject(i), "home.browseTaskList")
                    }
                }

                val statusList = queryResult.optJSONArray("taskStatusList")
                if (statusList != null) {
                    for (i in 0..<statusList.length()) {
                        processSingleTask(statusList.getJSONObject(i), "home.taskStatusList")
                    }
                }
                return queryResult
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, e)
        }
        return null
    }

    private suspend fun doRentGreenTasks(): JSONObject? {
        try {
            val res = AntMemberRpcCall.queryRentGreenTaskList() ?: return null
            val json = JSONObject(res)
            if (ResChecker.checkRes(TAG, json)) {
                val extInfo = json.optJSONObject("extInfo") ?: return null
                val taskDetailListObj = extInfo.optJSONObject("taskDetailList") ?: return null

                val tasks = taskDetailListObj.optJSONArray("taskDetailList")
                if (tasks != null) {
                    for (i in 0..<tasks.length()) {
                        processSingleTask(tasks.getJSONObject(i), "rent.taskDetailList")
                    }
                }
                return taskDetailListObj
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, e)
        }
        return null
    }

    private suspend fun doAdTasks(
        initialHomeResult: JSONObject?,
        initialRentTaskDetailObj: JSONObject?,
        baselineScore: Long
    ) {
        val seenBizIds = mutableSetOf<String>()
        var currentRent = initialRentTaskDetailObj
        var currentHome = initialHomeResult
        var completedCount = 0
        var consecutiveFailures = 0
        var videoDisabled = false

        while (completedCount < MAX_ZHIMA_TREE_AD_TASKS_PER_RUN && consecutiveFailures < 2) {
            val candidates = collectAdRefs(currentRent, currentHome, seenBizIds, videoDisabled)
            val ref = candidates.firstOrNull() ?: break
            seenBizIds.add(ref.bizId)

            when (finishAdTask(ref)) {
                AdOutcome.COMPLETED -> {
                    completedCount++
                    consecutiveFailures = 0
                }
                AdOutcome.ALREADY_DONE -> {
                    consecutiveFailures = 0
                }
                AdOutcome.VIDEO_UNAVAILABLE -> {
                    videoDisabled = true
                    continue
                }
                AdOutcome.FAILED_RETRYABLE,
                AdOutcome.FAILED_FATAL -> {
                    consecutiveFailures++
                }
            }

            if (completedCount >= MAX_ZHIMA_TREE_AD_TASKS_PER_RUN || consecutiveFailures >= 2) {
                break
            }
            delay(1000)
            currentRent = queryRentTaskDetailObjOrNull()
            currentHome = if (currentRent == null) queryHomeResultOrNull() else null
        }

        if (completedCount > 0 && baselineScore >= 0) {
            val finalScore = queryHomeResultOrNull()?.optLong("purificationScore", -1L) ?: -1L
            if (finalScore >= 0) {
                val gained = finalScore - baselineScore
                Log.other("芝麻树🌳[广告任务汇总] 本轮完成${completedCount}次 净化值=$finalScore (${if (gained >= 0) "+$gained" else "$gained"})")
            } else {
                Log.other("芝麻树🌳[广告任务汇总] 本轮完成${completedCount}次")
            }
        }
    }

    private fun queryRentTaskDetailObjOrNull(): JSONObject? = try {
        val res = AntMemberRpcCall.queryRentGreenTaskList() ?: return null
        val json = JSONObject(res)
        if (ResChecker.checkRes(TAG, json)) {
            json.optJSONObject("extInfo")?.optJSONObject("taskDetailList")
        } else {
            null
        }
    } catch (t: Throwable) {
        Log.printStackTrace(TAG, t)
        null
    }

    private fun queryHomeResultOrNull(): JSONObject? = try {
        val res = AntMemberRpcCall.zhimaTreeHomePage() ?: return null
        val json = JSONObject(res)
        if (ResChecker.checkRes(TAG, json)) {
            json.optJSONObject("extInfo")?.optJSONObject("zhimaTreeHomePageQueryResult")
        } else {
            null
        }
    } catch (t: Throwable) {
        Log.printStackTrace(TAG, t)
        null
    }

    private fun collectAdRefs(
        rentTaskDetailObj: JSONObject?,
        homeResult: JSONObject?,
        seenBizIds: Set<String>,
        skipVideo: Boolean
    ): List<AdTaskRef> {
        val results = mutableListOf<AdTaskRef>()
        val localSeen = mutableSetOf<String>()
        fun appendFrom(spaceResultList: JSONArray?) {
            if (spaceResultList == null) return
            for (i in 0..<spaceResultList.length()) {
                val spaceResult = spaceResultList.optJSONObject(i) ?: continue
                val listSpaceCode = spaceResult.optString("spaceCode")
                val spaceObjectList = spaceResult.optJSONArray("spaceObjectList") ?: continue
                for (j in 0..<spaceObjectList.length()) {
                    val spaceObject = spaceObjectList.optJSONObject(j) ?: continue
                    val adTask = extractAdTaskContent(spaceObject)
                    val ref = buildAdTaskRef(adTask, listSpaceCode) ?: continue
                    if (skipVideo && ref.taskType == "400000") continue
                    if (ref.bizId in seenBizIds || !localSeen.add(ref.bizId)) continue
                    results.add(ref)
                }
            }
        }
        appendFrom(rentTaskDetailObj?.optJSONArray("spaceResultList"))
        if (results.isEmpty()) {
            appendFrom(homeResult?.optJSONArray("homeSpaceResultList"))
        }
        return results.sortedBy {
            when (it.taskType) {
                "280000" -> 0
                "280001" -> 1
                "400000" -> 2
                else -> 3
            }
        }
    }

    private fun extractAdTaskContent(spaceObject: JSONObject): JSONObject =
        when (val content = spaceObject.opt("content")) {
            is JSONObject -> content
            is String -> MemberAdSupport.parseJsonObjectOrNull(content) ?: spaceObject
            else -> spaceObject
        }

    private fun buildAdTaskRef(adTask: JSONObject, listSpaceCode: String): AdTaskRef? {
        val logExtMap = adTask.optJSONObject("logExtMap")
        val schemaJson = MemberAdSupport.parseJsonObjectOrNull(adTask.optString("schemaJson"))
        val clickThroughUrl = adTask.optString("clickThroughUrl")
            .ifBlank { schemaJson?.optString("url").orEmpty() }
        val taskType = logExtMap?.optString("taskType").orEmpty()
            .ifBlank { schemaJson?.optString("adTaskType").orEmpty() }
        val rewardAmount = schemaJson?.optString("taskRewardAmount").orEmpty()
            .ifBlank { adTask.optString("rewardNum") }
            .ifBlank { logExtMap?.optString("rewardNum").orEmpty() }
        val spaceCode = MemberAdSupport.resolveAdTaskSpaceCode(logExtMap, clickThroughUrl, listSpaceCode, rewardAmount).orEmpty()
        val bizId = logExtMap?.optString("bizId").orEmpty()
            .ifBlank { adTask.optString("xlightBizId") }
            .ifBlank { adTask.optString("bizId") }
            .ifBlank { schemaJson?.optString("adBizId").orEmpty() }
            .ifBlank { MemberAdSupport.extractQueryParam(clickThroughUrl, "bizId").orEmpty() }
            .ifBlank { MemberAdSupport.extractAdRenderConfigValue(spaceCode, "bizId") }
        if (bizId.isEmpty()) return null
        val title = schemaJson?.optString("taskMainTitle").orEmpty()
            .ifBlank { schemaJson?.optString("title").orEmpty() }
            .ifBlank { adTask.optString("title") }
            .ifBlank { "芝麻树广告浏览任务" }
        val renderRewardAmount = rewardAmount.ifBlank { MemberAdSupport.extractAdRenderConfigValue(spaceCode, "rewardNum") }
        val rewardText = when {
            renderRewardAmount.isEmpty() -> "奖励已领取"
            renderRewardAmount.contains("净化") || renderRewardAmount.contains("能量") -> renderRewardAmount
            else -> renderRewardAmount + "净化值"
        }
        val nestedPageUrl = MemberAdSupport.extractRawQueryParam(clickThroughUrl, "url")
            ?.let { MemberAdSupport.decodeOncePreservingPlus(it) }
            .orEmpty()
        val diversionSpaceCode = logExtMap?.optString("diversion_space_code").orEmpty()
            .ifBlank {
                MemberAdSupport.extractRawQueryParam(nestedPageUrl, "spaceCode")
                    ?.let { MemberAdSupport.decodeOncePreservingPlus(it) }.orEmpty()
            }
            .ifBlank { MemberAdSupport.extractQueryParam(clickThroughUrl, "spaceCode").orEmpty() }
        val referToken = MemberAdSupport.extractRawQueryParam(nestedPageUrl, "referToken")
            ?.let { MemberAdSupport.decodeOncePreservingPlus(it) }
            .orEmpty()
            .ifBlank {
                MemberAdSupport.extractRawQueryParam(clickThroughUrl, "referToken")
                    ?.let { MemberAdSupport.decodeOncePreservingPlus(MemberAdSupport.decodeOncePreservingPlus(it)) }
                    .orEmpty()
            }
        val durationFromSpaceCode = extractDurationFromSpaceCode(spaceCode)
        val defaultDurationSeconds = when {
            durationFromSpaceCode > 0 -> durationFromSpaceCode
            taskType == "280000" -> 5
            taskType == "280001" || taskType == "400000" -> 15
            else -> 8
        }
        return AdTaskRef(
            title = title,
            rewardText = rewardText,
            bizId = bizId,
            spaceCode = spaceCode,
            taskType = taskType,
            pageFullUrl = nestedPageUrl,
            referToken = referToken,
            diversionSpaceCode = diversionSpaceCode,
            defaultDurationSeconds = defaultDurationSeconds
        )
    }

    private fun extractDurationFromSpaceCode(spaceCode: String): Int {
        val fromHash = MemberAdSupport.extractAdRenderConfigValue(spaceCode, "duration").toIntOrNull()
        if (fromHash != null && fromHash > 0) return fromHash
        val marker = "_duration="
        val idx = spaceCode.indexOf(marker)
        if (idx >= 0) {
            val raw = spaceCode.substring(idx + marker.length).takeWhile { it.isDigit() }
            raw.toIntOrNull()?.takeIf { it > 0 }?.let { return it }
        }
        return 0
    }

    private suspend fun finishAdTask(ref: AdTaskRef): AdOutcome {
        return try {
            if (ref.taskType == "400000") {
                return finishVideoAdTask(ref)
            }
            if (ref.spaceCode.isEmpty()) {
                Log.error(TAG, "芝麻树🌳[广告任务缺少浏览配置] ${ref.title} - bizId=${ref.bizId}")
                return AdOutcome.FAILED_FATAL
            }
            val layerRes = AntMemberRpcCall.adTaskApplayerQuery(ref.spaceCode)
                ?: return AdOutcome.FAILED_RETRYABLE
            val layerJo = JSONObject(layerRes)
            if (!MemberAdSupport.isAdRpcSuccess(layerJo)) {
                if (MemberAdSupport.isAdTaskRetryable(layerJo)) {
                    Log.runtime(TAG, "芝麻树🌳[广告浏览配置暂时不可用] ${ref.title} - $layerRes")
                    return AdOutcome.FAILED_RETRYABLE
                }
                Log.error(TAG, "芝麻树🌳[广告浏览配置失败] ${ref.title} - $layerRes")
                return AdOutcome.FAILED_FATAL
            }
            val durationSeconds = layerJo.optJSONObject("resultData")
                ?.optInt("duration", 0)
                ?.takeIf { it > 0 } ?: ref.defaultDurationSeconds
            delay(durationSeconds * 1000L + 600L)
            val finishRes = AntMemberRpcCall.taskFinish(ref.bizId, true)
                ?: return AdOutcome.FAILED_RETRYABLE
            handleAdTaskFinishResult(ref, finishRes)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, t)
            AdOutcome.FAILED_RETRYABLE
        }
    }

    private suspend fun finishVideoAdTask(ref: AdTaskRef): AdOutcome {
        val spaceCode = ref.diversionSpaceCode.ifBlank { "COMMON_INCENTIVE_VIDEO_DIVERSION" }
        val sourceId = "2021002135657012"
        val pageFrom = "ch_appid-$sourceId"
        val pageFullUrl = ref.pageFullUrl.ifBlank {
            "https://render.alipay.com/p/yuyan/180020010001256918/rewarded-ad.html?a=b&spaceCode=$spaceCode"
        }

        val (playBizId, rewardTime) = fetchVideoPlayInfo(
            spaceCode, ref.referToken, pageFullUrl, sourceId, pageFrom
        )
        if (playBizId.isEmpty()) {
            Log.runtime(TAG, "芝麻树🌳[激励视频跳过] 未获取到 playBizId: ${ref.title}")
            return AdOutcome.VIDEO_UNAVAILABLE
        }
        val waitSeconds = if (rewardTime > 0) rewardTime else ref.defaultDurationSeconds
        delay(waitSeconds * 1000L + 700L)

        val interactRes = AntMemberRpcCall.adTaskInteractionFinish(playBizId, "browseComponent")
        val interactJo = MemberAdSupport.parseJsonObjectOrNull(interactRes)
        if (interactJo == null || !MemberAdSupport.isAdRpcSuccess(interactJo)) {
            Log.runtime(TAG, "芝麻树🌳[激励视频互动上报未成功] ${ref.title} - $interactRes")
        }
        val finishRes = AntMemberRpcCall.taskFinish(ref.bizId, false)
            ?: return AdOutcome.FAILED_RETRYABLE
        return handleAdTaskFinishResult(ref, finishRes)
    }

    private fun fetchVideoPlayInfo(
        spaceCode: String,
        referToken: String,
        pageFullUrl: String,
        sourceId: String,
        pageFrom: String
    ): Pair<String, Int> {
        val directRaw = XLightRpcCall.xlightDirectPlugin(spaceCode, referToken, pageFullUrl, sourceId, pageFrom)
        parseXlightPlayInfo(directRaw)?.let { return it }
        Log.debug(TAG, "芝麻树🌳[激励视频] xlightDirectPlugin 未返回 playBizId: ${directRaw.take(240)}")

        val session = UUID.randomUUID().toString()
        val fallbackRaw = XLightRpcCall.xlightPlugin(
            pageUrl = pageFullUrl,
            pageFrom = pageFrom,
            session = session,
            spaceCode = spaceCode,
            adComponentType = "REWARDED",
            referToken = referToken.takeIf { it.isNotEmpty() }
        )
        return parseXlightPlayInfo(fallbackRaw) ?: run {
            Log.debug(TAG, "芝麻树🌳[激励视频] xlightPlugin 未返回 playBizId: ${fallbackRaw.take(240)}")
            "" to 0
        }
    }

    private fun parseXlightPlayInfo(raw: String?): Pair<String, Int>? {
        val jo = MemberAdSupport.parseJsonObjectOrNull(raw) ?: return null
        val playingResult = jo.optJSONObject("resData")?.optJSONObject("playingResult")
            ?: jo.optJSONObject("playingResult")
        val playingBizId = playingResult?.optString("playingBizId").orEmpty()
        if (playingBizId.isNotEmpty()) {
            return playingBizId to 15
        }
        val spaceInfoList = jo.optJSONArray("spaceInfoResult") ?: return null
        for (i in 0..<spaceInfoList.length()) {
            val spaceInfo = spaceInfoList.optJSONObject(i) ?: continue
            var rewardTime = 0
            val extEntries = spaceInfo.optJSONObject("extInfo")?.optJSONArray("entries")
            if (extEntries != null) {
                for (k in 0..<extEntries.length()) {
                    val entry = extEntries.optJSONObject(k) ?: continue
                    if ("rewardTime" == entry.optString("key")) {
                        rewardTime = entry.optString("value").toIntOrNull() ?: 0
                    }
                }
            }
            val objects = spaceInfo.optJSONArray("spaceObjectList") ?: continue
            for (j in 0..<objects.length()) {
                val obj = objects.optJSONObject(j) ?: continue
                val content = extractAdTaskContent(obj)
                val playBizId = content.optJSONObject("bizExtMap")?.optString("xlightPlayBizId").orEmpty()
                if (playBizId.isNotEmpty()) {
                    return playBizId to rewardTime
                }
            }
        }
        return null
    }

    private fun handleAdTaskFinishResult(ref: AdTaskRef, finishRes: String): AdOutcome {
        val finishJo = MemberAdSupport.parseJsonObjectOrNull(finishRes) ?: run {
            Log.error(TAG, "芝麻树🌳[广告任务响应解析失败] ${ref.title} - $finishRes")
            return AdOutcome.FAILED_RETRYABLE
        }
        return when {
            MemberAdSupport.isAdTaskAlreadyFinished(finishJo) -> {
                Log.runtime(TAG, "芝麻树🌳[广告任务已完成] ${ref.title}")
                AdOutcome.ALREADY_DONE
            }
            MemberAdSupport.isAdRpcSuccess(finishJo) -> {
                val rewardAmt = finishJo.optJSONObject("extendInfo")
                    ?.optJSONObject("rewardInfo")
                    ?.optString("rewardAmount").orEmpty()
                val rewardText = if (rewardAmt.isNotEmpty()) "${rewardAmt}净化值" else ref.rewardText
                Log.other("芝麻树🌳[广告任务完成] ${ref.title} #$rewardText")
                AdOutcome.COMPLETED
            }
            MemberAdSupport.isAdTaskRetryable(finishJo) -> {
                Log.runtime(TAG, "芝麻树🌳[广告任务暂时未完成] ${ref.title} - $finishRes")
                AdOutcome.FAILED_RETRYABLE
            }
            else -> {
                Log.error(TAG, "芝麻树🌳[广告任务上报失败] ${ref.title} - $finishRes")
                AdOutcome.FAILED_FATAL
            }
        }
    }

    private fun resolveActionContext(task: JSONObject, sourceName: String): ActionContext {
        val taskBaseInfo = task.optJSONObject("taskBaseInfo") ?: JSONObject()
        val taskMaterial = task.optJSONObject("taskMaterial")
        val morphoDetail = task.optJSONObject("taskExtProps")?.opt("TASK_MORPHO_DETAIL")?.let { detail ->
            when (detail) {
                is JSONObject -> detail
                is String -> MemberAdSupport.parseJsonObjectOrNull(detail)
                else -> null
            }
        }

        val urlCandidates = linkedSetOf<String>()
        sequenceOf(
            taskMaterial?.optString("jumpUrl").orEmpty(),
            morphoDetail?.optString("jumpUrl").orEmpty(),
            task.optString("actionUrl"),
            task.optString("targetUrl").ifBlank { taskMaterial?.optString("targetUrl").orEmpty() },
            task.optString("schema").ifBlank { taskMaterial?.optString("schema").orEmpty() },
            taskBaseInfo.optString("appletSchema")
        ).map { it.trim() }.filter { it.isNotBlank() }.forEach { urlCandidates.add(it) }

        val explicitChInfo = sequenceOf(
            task.optString("chInfo"),
            taskBaseInfo.optString("chInfo"),
            taskMaterial?.optString("chInfo").orEmpty(),
            morphoDetail?.optString("chInfo").orEmpty(),
            task.optJSONObject("taskParticipateExtInfo")?.optString("chInfo").orEmpty()
        ).map { it.trim() }.firstOrNull { it.isNotBlank() } ?: ""
        val derivedChInfo = urlCandidates.asSequence()
            .mapNotNull { MemberAdSupport.extractQueryParam(it, "chInfo") }
            .map { it.trim() }
            .firstOrNull { it.isNotBlank() && (it.startsWith("ch_url-") || it.startsWith("ch_appid-")) } ?: ""
        val chInfo = explicitChInfo.ifBlank { derivedChInfo }.ifBlank { AntMemberRpcCall.ZHIMATREE_CH_INFO }

        val refer = sequenceOf(
            task.optString("refer"),
            taskBaseInfo.optString("refer"),
            taskMaterial?.optString("refer").orEmpty(),
            morphoDetail?.optString("refer").orEmpty(),
            task.optJSONObject("taskParticipateExtInfo")?.optString("refer").orEmpty()
        ).map { it.trim() }.firstOrNull { it.isNotBlank() }
            ?: buildReferFromChInfo(chInfo)

        val playInfo = sequenceOf(
            task.optString("playInfo"),
            taskBaseInfo.optString("playInfo"),
            taskMaterial?.optString("playInfo").orEmpty(),
            morphoDetail?.optString("playInfo").orEmpty(),
            task.optJSONObject("taskParticipateExtInfo")?.optString("playInfo").orEmpty()
        ).map { it.trim() }.firstOrNull { it.isNotBlank() }
            ?: AntMemberRpcCall.ZHIMATREE_PLAY_INFO

        val appId = sequenceOf(
            taskBaseInfo.optString("appId"),
            task.optString("appId"),
            taskMaterial?.optString("appId").orEmpty(),
            morphoDetail?.optString("appId").orEmpty(),
            extractSesameAppId(chInfo)
        ).map { it.trim() }.firstOrNull { it.isNotBlank() }
            ?: urlCandidates.asSequence().map { extractSesameAppId(it) }
                .map { it.trim() }.firstOrNull { it.isNotBlank() }
            ?: ""

        val taskChannel = task.optString("taskChannel").trim()
            .ifBlank { taskBaseInfo.optString("taskChannel").trim() }
            .ifBlank { taskMaterial?.optString("taskChannel").orEmpty().trim() }
            .ifBlank { morphoDetail?.optString("taskChannel").orEmpty().trim() }

        return ActionContext(chInfo, refer, playInfo, appId, taskChannel, sourceName)
    }

    internal fun buildReferFromChInfo(chInfo: String): String {
        if (chInfo.isEmpty() || chInfo.contains("://") || chInfo.contains("caprMode=") || chInfo.startsWith("alipays://")) {
            return AntMemberRpcCall.ZHIMATREE_REFER
        }
        return "https://render.alipay.com/p/yuyan/180020010001288004/zmTree.html?caprMode=sync&chInfo=$chInfo"
    }

    internal fun extractSesameAppId(text: String): String {
        val rawText = text.trim()
        if (rawText.isEmpty()) return ""
        if (rawText.all { it.isDigit() }) return rawText
        UrlUtil.getParamValue(rawText, "appId")?.trim()
            ?.takeIf { it.isNotBlank() && it.all(Char::isDigit) }?.let { return it }
        val hostSuffix = ".hybrid.alipay-eco.com"
        val hostIndex = rawText.indexOf(hostSuffix)
        if (hostIndex <= 0) return ""
        val schemeIndex = rawText.lastIndexOf("://", hostIndex)
        val hostStart = if (schemeIndex >= 0) schemeIndex + 3 else 0
        val host = rawText.substring(hostStart, hostIndex).trim()
        return host.takeIf { it.isNotBlank() && it.all(Char::isDigit) } ?: ""
    }

    private suspend fun processSingleTask(task: JSONObject, sourceName: String) {
        try {
            val sendCampTriggerType = task.optString("sendCampTriggerType")
            if ("EVENT_TRIGGER" == sendCampTriggerType) {
                return
            }

            val taskBaseInfo = task.optJSONObject("taskBaseInfo") ?: return
            var taskId = taskBaseInfo.optString("appletId")
            if (taskId == null || taskId.isEmpty()) {
                taskId = task.optString("taskId")
            }

            var title = taskBaseInfo.optString("appletName")
            if (title.isEmpty()) title = taskBaseInfo.optString("title", taskId)

            val status = task.optString("taskProcessStatus")
            if (title.contains("邀请") || title.contains("下单") || title.contains("开通")) {
                return
            }

            val prizeName = getPrizeName(task)
            val context = resolveActionContext(task, sourceName)

            if ("NOT_DONE" == status || "SIGNUP_COMPLETE" == status) {
                Log.runtime("芝麻树🌳[开始任务] " + title + (if (prizeName.isEmpty()) "" else " ($prizeName)"))
                performTask(taskId, title, prizeName, context)
            } else if ("TO_RECEIVE" == status) {
                if (doTaskAction(taskId, "receive", context)) {
                    val logMsg = "芝麻树🌳[领取奖励] " + title + " #" + (prizeName.ifEmpty { "奖励已领取" })
                    Log.forest(logMsg)
                }
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, e)
        }
    }

    private suspend fun performTask(taskId: String?, title: String, prizeName: String, context: ActionContext): Boolean {
        return try {
            if (doTaskAction(taskId, "send", context)) {
                delay(16000L)
                if (doTaskAction(taskId, "receive", context)) {
                    val logMsg = "芝麻树🌳[完成任务] " + title + " #" + (prizeName.ifEmpty { "奖励已领取" })
                    Log.forest(logMsg)
                    return true
                }
            }
            false
        } catch (e: Exception) {
            Log.printStackTrace(TAG, e)
            false
        }
    }

    private val ENERGY_PRIZE_PATTERN: Pattern = Pattern.compile("(森林)?能量(\\d+g?)")
    private val PURIFY_PRIZE_PATTERN: Pattern = Pattern.compile("(\\d+净化值|净化值\\d+)")

    private fun getPrizeName(task: JSONObject): String {
        var prizeName = ""
        try {
            var prizes = task.optJSONArray("validPrizeDetailDTO")
            if (prizes == null || prizes.length() == 0) {
                prizes = task.optJSONArray("prizeDetailDTOList")
            }

            if (prizes != null && prizes.length() > 0) {
                val prizeBase = prizes.getJSONObject(0).optJSONObject("prizeBaseInfoDTO")
                if (prizeBase != null) {
                    val rawName = prizeBase.optString("prizeName", "")
                    if (rawName.contains("能量")) {
                        val m = ENERGY_PRIZE_PATTERN.matcher(rawName)
                        prizeName = if (m.find()) m.group(0) ?: "" else rawName
                    } else if (rawName.contains("净化值")) {
                        val m = PURIFY_PRIZE_PATTERN.matcher(rawName)
                        prizeName = if (m.find()) m.group(1) ?: "" else rawName
                    } else {
                        prizeName = rawName
                    }
                }
            }

            if (prizeName.isEmpty()) {
                val taskExtProps = task.optJSONObject("taskExtProps")
                if (taskExtProps != null && taskExtProps.has("TASK_MORPHO_DETAIL")) {
                    val detail = JSONObject(taskExtProps.getString("TASK_MORPHO_DETAIL"))
                    val value = detail.optString("finishOneTaskGetPurificationValue", "")
                    if (value.isNotEmpty() && "0" != value) {
                        prizeName = value + "净化值"
                    }
                }
            }
        } catch (_: Exception) {
        }
        return prizeName
    }

    private fun doTaskAction(taskId: String?, stageCode: String?, context: ActionContext?): Boolean {
        try {
            val carryRentContext = context != null &&
                context.sourceName == "rent.taskDetailList" &&
                context.taskChannel.equals("RENT", ignoreCase = true)
            val chInfo = context?.chInfo ?: AntMemberRpcCall.ZHIMATREE_CH_INFO
            val refer = context?.refer ?: AntMemberRpcCall.ZHIMATREE_REFER
            val playInfo = context?.playInfo ?: AntMemberRpcCall.ZHIMATREE_PLAY_INFO
            val appletId = if (carryRentContext) context?.appId ?: "" else ""
            val userId = if (carryRentContext) UserMap.currentUid ?: "" else ""
            val s = AntMemberRpcCall.rentGreenTaskFinish(taskId, stageCode, chInfo, refer, playInfo, appletId, userId)
                ?: return false
            val json = JSONObject(s)
            return ResChecker.checkRes(TAG, json)
        } catch (e: Exception) {
            Log.printStackTrace(TAG, e)
            return false
        }
    }

    private fun extractClearAreas(homeResult: JSONObject): List<ClearArea> {
        val garbageMap = homeResult.optJSONObject("garbageMap") ?: return emptyList()
        val areas = mutableListOf<ClearArea>()
        val seenAreas = linkedSetOf<String>()
        fun add(clearArea: String, sort: Int) {
            if (clearArea.isBlank() || !seenAreas.add(clearArea)) return
            areas.add(ClearArea(clearArea, sort))
        }
        val typeKeys = garbageMap.keys()
        while (typeKeys.hasNext()) {
            val typeList = garbageMap.optJSONArray(typeKeys.next()) ?: continue
            for (typeIndex in 0 until typeList.length()) {
                val group = typeList.optJSONObject(typeIndex) ?: continue
                val groupArea = group.optString("subType")
                val groupSort = group.optInt("subShowSort", Int.MAX_VALUE)
                val garbageSubList = group.optJSONArray("garbageSubList")
                if (garbageSubList == null || garbageSubList.length() == 0) {
                    add(groupArea, groupSort)
                    continue
                }
                for (subIndex in 0 until garbageSubList.length()) {
                    val garbage = garbageSubList.optJSONObject(subIndex) ?: continue
                    val clearArea = garbage.optString("trashSubType").ifBlank { groupArea }
                    val sort = garbage.optInt("trashClearSort", garbage.optInt("trashSubShowSort", groupSort))
                    add(clearArea, sort)
                }
            }
        }
        return areas.sortedWith(compareBy<ClearArea> { it.sort }.thenBy { it.clearArea })
    }

    private suspend fun doPurification(): Unit = CoroutineUtils.run {
        try {
            val homeRes = AntMemberRpcCall.zhimaTreeHomePage() ?: return@run
            val homeJson = JSONObject(homeRes)
            if (!ResChecker.checkRes(TAG, homeJson)) return@run

            val result = homeJson.optJSONObject("extInfo")?.optJSONObject("zhimaTreeHomePageQueryResult") ?: return@run
            val score = result.optInt("purificationScore", result.optInt("currentCleanNum", 0))
            var treeCode = "ZHIMA_TREE"
            var clicks = score / 100
            if (result.has("trees") && result.getJSONArray("trees").length() > 0) {
                val tree = result.getJSONArray("trees").getJSONObject(0)
                treeCode = tree.optString("treeCode", "ZHIMA_TREE")
                if (tree.has("remainPurificationClickNum")) {
                    clicks = max(0, tree.optInt("remainPurificationClickNum", clicks))
                }
            }

            if (clicks <= 0) {
                Log.runtime("芝麻树🌳[无需净化] 净化值不足（当前: " + score + "g，可点击: " + clicks + "次）")
                return@run
            }

            val clearAreas = extractClearAreas(result)
            val targetAreas = if (clearAreas.isNotEmpty()) {
                clearAreas.take(clicks)
            } else {
                List(min(clicks, MAX_ZHIMA_TREE_DIRECT_PURIFY_CLICKS)) {
                    ClearArea("", it)
                }
            }
            Log.runtime("芝麻树🌳[开始净化] 可点击 $clicks 次，本轮执行 ${targetAreas.size} 次")

            for ((index, area) in targetAreas.withIndex()) {
                val res = AntMemberRpcCall.zhimaTreeCleanAndPush(treeCode, area.clearArea) ?: break
                val json = JSONObject(res)
                if (!ResChecker.checkRes(TAG, json)) break

                val ext = json.optJSONObject("extInfo") ?: continue
                val cleanResult = ext.optJSONObject("zhimaTreeCleanAndPushResult")
                var newScore = cleanResult?.optInt("purificationScore", -1) ?: -1
                if (newScore == -1) {
                    newScore = ext.optInt("purificationScore", score - (index + 1) * 50)
                }

                val currentTreeInfo = cleanResult?.optJSONObject("currentTreeInfo")
                val growth = currentTreeInfo?.optInt("scoreSummary", -1) ?: -1
                val remainClicks = currentTreeInfo?.optInt("remainPurificationClickNum", -1) ?: -1

                val areaSuffix = if (area.clearArea.isNotEmpty()) "#${area.clearArea}" else ""
                var log = "芝麻树🌳[净化]第" + (index + 1) + "次" + areaSuffix + " | 剩:" + newScore + "g"
                if (growth != -1) log += "|成长:$growth"
                if (remainClicks != -1) log += "|剩余次数:$remainClicks"
                Log.forest("$log ✅")

                if (remainClicks == 0) {
                    break
                }
                delay(1500)
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, e)
        }
    }
}
