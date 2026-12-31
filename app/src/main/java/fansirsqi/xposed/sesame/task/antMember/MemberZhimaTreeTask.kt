package fansirsqi.xposed.sesame.task.antMember

import fansirsqi.xposed.sesame.util.CoroutineUtils
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.ResChecker
import fansirsqi.xposed.sesame.task.antOrchard.UrlUtil
import fansirsqi.xposed.sesame.util.maps.UserMap
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.util.regex.Pattern
import kotlin.math.max

/**
 * 芝麻树子任务（首页任务、赚净化值列表、广告浏览任务与区域净化）。
 */
internal object MemberZhimaTreeTask {

    private const val TAG = "AntMember"

    private data class AdTaskRef(
        val title: String,
        val rewardText: String,
        val bizId: String,
        val spaceCode: String
    )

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
            doHomeTasks()
            doRentGreenTasks()
            doPurification()
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, t)
        }
    }

    private suspend fun doHomeTasks(): Unit = CoroutineUtils.run {
        try {
            val res = AntMemberRpcCall.zhimaTreeHomePage() ?: return@run
            val json = JSONObject(res)
            if (ResChecker.checkRes(TAG, json)) {
                val result = json.optJSONObject("extInfo") ?: return@run
                val queryResult = result.optJSONObject("zhimaTreeHomePageQueryResult") ?: return@run

                val adList = queryResult.optJSONArray("homeSpaceResultList")
                if (adList != null) {
                    val baselineScore = queryResult.optLong("purificationScore", -1L)
                    if (baselineScore < 0) {
                        Log.runtime(TAG, "芝麻树🌳[广告任务暂缓] 首页净化值未确认")
                    } else {
                        processAdList(adList, "home.homeSpaceResultList", baselineScore)
                    }
                }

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
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, e)
        }
    }

    private suspend fun doRentGreenTasks(): Unit = CoroutineUtils.run {
        try {
            val res = AntMemberRpcCall.queryRentGreenTaskList() ?: return@run
            val json = JSONObject(res)
            if (ResChecker.checkRes(TAG, json)) {
                val extInfo = json.optJSONObject("extInfo") ?: return@run
                val taskDetailListObj = extInfo.optJSONObject("taskDetailList") ?: return@run

                val adList = taskDetailListObj.optJSONArray("spaceResultList")
                if (adList != null) {
                    processAdList(adList, "rent.spaceResultList", -1L)
                }

                val tasks = taskDetailListObj.optJSONArray("taskDetailList") ?: return@run
                for (i in 0..<tasks.length()) {
                    processSingleTask(tasks.getJSONObject(i), "rent.taskDetailList")
                }
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, e)
        }
    }

    private suspend fun processAdList(spaceResultList: JSONArray, sourceName: String, baselineScore: Long) {
        val seenBizIds = mutableSetOf<String>()
        for (i in 0..<spaceResultList.length()) {
            val spaceResult = spaceResultList.optJSONObject(i) ?: continue
            val listSpaceCode = spaceResult.optString("spaceCode")
            val spaceObjectList = spaceResult.optJSONArray("spaceObjectList") ?: continue
            for (j in 0..<spaceObjectList.length()) {
                val spaceObject = spaceObjectList.optJSONObject(j) ?: continue
                val adTask = extractAdTaskContent(spaceObject)
                val ref = buildAdTaskRef(adTask, listSpaceCode) ?: continue
                if (!seenBizIds.add(ref.bizId)) continue
                finishAdTask(ref, sourceName, baselineScore)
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
        return AdTaskRef(title, rewardText, bizId, spaceCode)
    }

    private suspend fun finishAdTask(ref: AdTaskRef, sourceName: String, baselineScore: Long) {
        try {
            if (ref.spaceCode.isEmpty()) {
                Log.error(TAG, "芝麻树🌳[广告任务缺少浏览配置] ${ref.title} - bizId=${ref.bizId}")
                return
            }
            val layerRes = AntMemberRpcCall.adTaskApplayerQuery(ref.spaceCode) ?: return
            val layerJo = JSONObject(layerRes)
            if (!ResChecker.checkRes(TAG, layerJo) && "0" != layerJo.optString("errCode")) {
                if (MemberAdSupport.isAdTaskRetryable(layerJo)) {
                    Log.runtime(TAG, "芝麻树🌳[广告浏览配置暂时不可用] ${ref.title} - $layerRes")
                } else {
                    Log.error(TAG, "芝麻树🌳[广告浏览配置失败] ${ref.title} - $layerRes")
                }
                return
            }
            delay(8000)
            val finishRes = AntMemberRpcCall.taskFinish(ref.bizId, false) ?: return
            val finishJo = JSONObject(finishRes)
            when {
                MemberAdSupport.isAdTaskFinishSuccess(TAG, finishJo) -> {
                    Log.other("芝麻树🌳[广告任务完成] ${ref.title} #${ref.rewardText}")
                    if (sourceName == "home.homeSpaceResultList") {
                        confirmAdReward(ref, baselineScore)
                    }
                }
                MemberAdSupport.isAdTaskAlreadyFinished(finishJo) ->
                    Log.runtime(TAG, "芝麻树🌳[广告任务已完成] ${ref.title}")
                MemberAdSupport.isAdTaskRetryable(finishJo) ->
                    Log.runtime(TAG, "芝麻树🌳[广告任务暂时未完成] ${ref.title} - $finishRes")
                else ->
                    Log.error(TAG, "芝麻树🌳[广告任务上报失败] ${ref.title} - $finishRes")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, t)
        }
    }

    private suspend fun confirmAdReward(ref: AdTaskRef, baselineScore: Long) {
        if (baselineScore < 0) return
        delay(5000)
        val rewardNum = MemberAdSupport.extractAdRenderConfigValue(ref.spaceCode, "rewardNum").toIntOrNull() ?: 0
        val res = AntMemberRpcCall.zhimaTreeHomePage() ?: return
        val json = JSONObject(res)
        if (!ResChecker.checkRes(TAG, json)) return
        val score = json.optJSONObject("extInfo")
            ?.optJSONObject("zhimaTreeHomePageQueryResult")
            ?.optLong("purificationScore", -1L) ?: -1L
        if (score < 0) return
        if (rewardNum > 0 && score >= baselineScore + rewardNum) {
            Log.other("芝麻树🌳[广告奖励到账] ${ref.title} 净化值=$score")
        } else {
            Log.runtime(TAG, "芝麻树🌳[广告奖励待回查] ${ref.title} 净化值=$score 基线=$baselineScore 奖励=$rewardNum")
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
                        val p = Pattern.compile("(森林)?能量(\\d+g?)")
                        val m = p.matcher(rawName)
                        prizeName = if (m.find()) m.group(0) ?: "" else rawName
                    } else if (rawName.contains("净化值")) {
                        val p = Pattern.compile("(\\d+净化值|净化值\\d+)")
                        val m = p.matcher(rawName)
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
            if (clearAreas.isEmpty()) {
                Log.runtime("芝麻树🌳[净化区域缺失] 服务端返回可点击 $clicks 次，但未返回clearArea，保留后续重试机会")
                return@run
            }

            val targetAreas = clearAreas.take(clicks)
            Log.runtime("芝麻树🌳[开始净化] 可点击 $clicks 次，待清理 ${targetAreas.size} 处")

            for ((index, area) in targetAreas.withIndex()) {
                val res = AntMemberRpcCall.zhimaTreeCleanAndPush(treeCode, area.clearArea) ?: break
                val json = JSONObject(res)
                if (!ResChecker.checkRes(TAG, json)) break

                val ext = json.optJSONObject("extInfo") ?: continue
                val cleanResult = ext.optJSONObject("zhimaTreeCleanAndPushResult")
                var newScore = cleanResult?.optInt("purificationScore", -1) ?: -1
                if (newScore == -1) {
                    newScore = ext.optInt("purificationScore", score - (index + 1) * 100)
                }

                val currentTreeInfo = cleanResult?.optJSONObject("currentTreeInfo")
                val growth = currentTreeInfo?.optInt("scoreSummary", -1) ?: -1
                val remainClicks = currentTreeInfo?.optInt("remainPurificationClickNum", -1) ?: -1

                var log = "芝麻树🌳[净化]第" + (index + 1) + "次#" + area.clearArea + " | 剩:" + newScore + "g"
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
