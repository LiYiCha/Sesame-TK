package fansirsqi.xposed.sesame.task.common

import android.net.Uri
import fansirsqi.xposed.sesame.hook.RequestManager
import org.json.JSONArray
import org.json.JSONObject
import androidx.core.net.toUri

enum class TaskRpcFailureType {
    TERMINAL_DONE,
    BUSINESS_LIMIT,
    UNSUPPORTED_NO_CLOSURE,
    NON_RETRYABLE_INVALID,
    RETRYABLE_RPC,
    UNKNOWN_NEEDS_REVIEW,
}

/** Captured game-center contract used by task flows that only require play duration. */
object GameCenterPlayRpcCall {
    private const val METHOD_SUBMIT_PLAY_DURATION =
        "com.alipay.gamecenteruprod.biz.rpc.v3.submitUserPlayDurationAction"
    private const val METHOD_FLOATING_BALL_CONSULT =
        "com.alipay.gamecenteruprod.biz.rpc.channeltask.floatingball.consult"
    private const val METHOD_FLOATING_BALL_COMPLETE =
        "com.alipay.gamecenteruprod.biz.rpc.channeltask.floatingball.complete"
    private const val METHOD_P2E_FLOATING_BALL_CONSULT =
        "com.alipay.gamecenteruprod.biz.rpc.p2e.gameP2eFloatingBallConsult"
    private const val METHOD_P2E_FLOATING_BALL_COMPLETE =
        "com.alipay.gamecenteruprod.biz.rpc.p2e.gameP2eFloatingBallComplete"
    private const val METHOD_P2E_QUERY_HOME_PAGE =
        "com.alipay.gamecenteruprod.biz.rpc.p2e.queryHomePage"
    private const val METHOD_P2E_QUERY_TASK_LIST =
        "com.alipay.gamecenteruprod.biz.rpc.p2e.queryTaskList"
    private const val METHOD_P2E_QUERY_FEEDS_GAME_LIST =
        "com.alipay.gamecenteruprod.biz.rpc.p2e.queryFeedsGameList"
    private const val METHOD_GAME_ENGINE_TYPE =
        "com.alipay.gamecenteruprod.biz.rpc.queryGameEngineType"
    private const val METHOD_GAME_USER_ACTION =
        "com.alipay.gamecenteruprod.biz.rpc.v3.submitUserAction"
    private const val METHOD_GAME_ASSISTANT_CONSULT =
        "com.alipay.gamecenteruprod.biz.rpc.facade.assistant.GameAssistantRpc.consult"
    private const val METHOD_GAME_COMPONENT_CONSULT =
        "com.alipay.gamecenteruprod.biz.rpc.consultGameComponent"
    private const val METHOD_GAME_COMPONENT_QUERY =
        "com.alipay.gamecenteruprod.biz.rpc.queryGameComponent"
    private const val METHOD_GAME_EVENT = "com.alipay.gameevent.biz.rpc.submitEvent"
    private const val METHOD_GAME_CACHE_CLEAR_QUERY = "com.alipay.gameflash.biz.rpc.cmdcleargamecache.query"
    private const val GAME_CENTER_GIT = "9e159d58cce04c13a"

    data class Contract(
        val gameAppId: String,
        val playTime: Int,
        val source: String,
    )

    /** A server-delivered game reward opportunity, independent from draw quota. */
    data class DeliveryBenefitCandidate(
        val appId: String,
        val taskId: String,
        val title: String,
        val taskStatus: String,
        val rightTimes: Int,
        val rightTimesLimit: Int,
        val rawGame: JSONObject,
        val rawBenefit: JSONObject,
    ) {
        val key: String
            get() = "$appId:$taskId"

        val snapshotKey: String
            get() = "$key:$taskStatus:$rightTimes:$rightTimesLimit"

        val hasPendingReward: Boolean
            get() = !taskStatus.equals("RECEIVED", ignoreCase = true) && rightTimes < rightTimesLimit

        val remainingRewards: Int
            get() = (rightTimesLimit - rightTimes).coerceAtLeast(0)
    }

    /**
     * A module-owned task decision. This object only exposes evidence from the server task
     * contract; modules retain ownership of click, finish, receive, and business RPCs.
     */
    enum class TaskAction {
        DIRECT_FINISH,
        CLICK_THEN_DURATION,
        DURATION_ONLY,
        LEGACY_EXTERNAL_REPORT,
        OWNER_BUSINESS,
        DEFERRED,
    }

    data class TaskActionDecision(
        val action: TaskAction,
        val contract: Contract? = null,
        val reason: String,
    )

    fun decideDurationAction(
        clickBeforeDuration: Boolean = false,
        vararg roots: JSONObject?,
    ): TaskActionDecision {
        val contract = resolveContract(*roots)
        return if (contract == null) {
            TaskActionDecision(
                action = TaskAction.DEFERRED,
                reason = "missing structured gameAppId/playTime/source contract",
            )
        } else {
            TaskActionDecision(
                action = if (clickBeforeDuration) TaskAction.CLICK_THEN_DURATION else TaskAction.DURATION_ONLY,
                contract = contract,
                reason = "structured gameAppId/playTime/source contract",
            )
        }
    }

    fun receiveLadderTaskPrize(task: JSONObject, mainActivityId: String, prizeId: String): FloatingBallAck =
        requestAck(
            "com.alipay.gamecenteruprod.biz.rpc.receiveLadderTaskPrize",
            JSONObject().put("activityId", task.getString("activityId"))
                .put("appId", task.getString("appId"))
                .put("mainActivityId", mainActivityId)
                .put("prizeId", prizeId)
                .put("taskIndex", task.getInt("taskIndex"))
                .put("taskModuleType", task.getString("taskModuleType")),
        )

    /**
     * 解析非时长游戏任务的动作码与剩余执行次数（支持 UNIFY 任务与顶层进度字段）
     */
    fun nonDurationAction(task: JSONObject, appId: String, singleDefaultAction: String = ""): Pair<String, Int>? {
        if (task.optString("appId").let { it.isNotBlank() && it != appId } ||
            task.optString("taskType") == "GAME_PAY"
        ) {
            return null
        }
        if (appId == "2021005109675436" &&
            listOf(task.optString("bizKey"), task.optString("taskType"), task.optString("taskId"))
                .contains("AI_KITCHEN_GAME_MSQYJ")
        ) {
            return "iapmsqyj_game_hecheng_every_10" to
                if (task.optString("taskStatus") in setOf("FINISHED", "RECEIVED")) 0 else 3
        }
        val taskId = task.optString("taskId")
        val countedId = taskId.contains("__")
        val parts = taskId.split(if (countedId) "__" else "#")
        val action = task.optString("actionCode").ifBlank {
            when {
                parts.size == 3 && parts[0] == appId -> parts[1]
                !countedId && parts.size == 2 && parts[0] != appId -> parts[0]
                taskId.split("@").let { it.size == 4 && it[0] == "UNIFY" && it[2] == appId } ->
                    singleDefaultAction
                else -> ""
            }
        }
        if (action.isBlank()) return null
        val progress = task.optJSONObject("taskProgressVO")
        val total = progress?.optInt("totalProgress", -1) ?: task.optInt("targetProgress", -1)
        val current = progress?.optInt("currentProgress", -1) ?: task.optInt("currentProgress", -1)
        val remaining = when {
            task.optString("taskStatus") in setOf("FINISHED", "RECEIVED", "COMPLETED") -> 0
            total >= 0 && current >= 0 -> (total - current).coerceAtLeast(0)
            else -> 1
        }
        return action to remaining
    }

    fun directFinishDecision(reason: String): TaskActionDecision =
        TaskActionDecision(TaskAction.DIRECT_FINISH, reason = reason)

    fun legacyExternalReportDecision(reason: String): TaskActionDecision =
        TaskActionDecision(TaskAction.LEGACY_EXTERNAL_REPORT, reason = reason)

    fun ownerBusinessDecision(reason: String): TaskActionDecision =
        TaskActionDecision(TaskAction.OWNER_BUSINESS, reason = reason)

    fun auditDetail(
        decision: TaskActionDecision,
        taskId: String,
        appId: String,
        sceneCode: String,
        rightTimes: Int,
        rightTimesLimit: Int,
    ): String =
        "taskId=$taskId appId=$appId sceneCode=$sceneCode source=${decision.contract?.source.orEmpty()} " +
            "rightTimes=$rightTimes/$rightTimesLimit action=${decision.action} reason=${decision.reason}"

    /**
     * Recursively extracts IEP delivery benefits from a game-center response. The returned
     * candidate preserves the task payload so each module can select its own completion contract.
     */
    fun collectDeliveryBenefitCandidates(source: Any?): List<DeliveryBenefitCandidate> {
        val candidates = linkedMapOf<String, DeliveryBenefitCandidate>()
        appendDeliveryBenefitCandidates(source, candidates)
        return candidates.values.toList()
    }

    private fun appendDeliveryBenefitCandidates(
        source: Any?,
        candidates: MutableMap<String, DeliveryBenefitCandidate>,
    ) {
        when (source) {
            is JSONObject -> {
                val appId = source.optString("appId")
                val title = source.optString("title").ifBlank { appId }
                val benefits = source.optJSONArray("deliveryBenefitList")
                if (appId.isNotBlank() && benefits != null) {
                    for (index in 0 until benefits.length()) {
                        val benefit = benefits.optJSONObject(index) ?: continue
                        if (!benefit.optString("benefitType").equals("IEP_REQUEST", ignoreCase = true)) {
                            continue
                        }
                        val tracer = benefit.optString("iepTaskTracer")
                        val taskId = benefit.optString("iepTaskId")
                            .ifBlank { extractTracerField(tracer, "taskType") }
                        val rightTimesLimit = benefit.optInt("rightTimesLimit", 0)
                        if (taskId.isBlank() || rightTimesLimit <= 0) {
                            continue
                        }
                        val taskStatus = benefit.optString("taskStatus")
                            .ifBlank { extractTracerField(tracer, "taskStatus") }
                        val candidate =
                            DeliveryBenefitCandidate(
                                appId = appId,
                                taskId = taskId,
                                title = title,
                                taskStatus = taskStatus,
                                rightTimes = benefit.optInt("rightTimes", 0).coerceAtLeast(0),
                                rightTimesLimit = rightTimesLimit,
                                rawGame = source,
                                rawBenefit = benefit,
                            )
                        candidates.putIfAbsent(candidate.key, candidate)
                    }
                }
                val keys = source.keys()
                while (keys.hasNext()) {
                    appendDeliveryBenefitCandidates(source.opt(keys.next()), candidates)
                }
            }

            is JSONArray -> {
                for (index in 0 until source.length()) {
                    appendDeliveryBenefitCandidates(source.opt(index), candidates)
                }
            }
        }
    }

    private fun extractTracerField(tracer: String, field: String): String =
        tracer.split('~')
            .firstOrNull { it.startsWith("$field:") }
            ?.substringAfter(':')
            .orEmpty()

    data class P2eFloatingBallContract(
        val sceneId: String,
        val taskId: String,
        val moduleId: String,
        val guideType: String,
        val gameAppId: String,
        val gameId: String,
        val gameModuleId: String,
        val source: String,
        val oriChInfo: String,
        val trafficDriverId: String,
        val floatingBallTypeList: List<String>,
        val componentChannel: String,
        val componentScene: String,
        val durationSeconds: Int = 0,
        val gameVersion: String,
    )

    /**
     * The three request objects are captured from the current P2E task entry. They are replayed
     * unchanged so a task flow never fabricates page-session or identity parameters.
     */
    data class P2ePageRequests(
        val homePage: JSONObject,
        val taskList: JSONObject,
        val feedsGameList: JSONObject,
    )

    data class P2ePageSession(
        val contract: P2eFloatingBallContract,
        val homePageResponse: JSONObject,
        val taskListResponse: JSONObject,
        val feedsGameListResponse: JSONObject,
    )

    data class P2ePageSessionResolution(
        val raw: String,
        val response: JSONObject?,
        val session: P2ePageSession?,
        val missingFields: List<String>,
        val requestsAccepted: Boolean,
        val failureType: TaskRpcFailureType,
    )

    /** The duration endpoint only acknowledges the report; it never proves task completion. */
    data class DurationAck(
        val raw: String,
        val response: JSONObject?,
        val accepted: Boolean,
        val failureType: TaskRpcFailureType,
    )

    data class FloatingBallConsultAck(
        val raw: String,
        val response: JSONObject?,
        val timeSeconds: Int?,
        val accepted: Boolean,
        val failureType: TaskRpcFailureType,
    )

    data class P2eFloatingBallConsultAck(
        val raw: String,
        val response: JSONObject?,
        val timeSeconds: Int?,
        val gameEngineType: String?,
        val accepted: Boolean,
        val failureType: TaskRpcFailureType,
    )

    data class DurationBatchAck(
        val raw: String,
        val acknowledgements: List<DurationAck>,
        val totalChunks: Int,
        val acceptedChunks: Int,
        val accepted: Boolean,
        val failureType: TaskRpcFailureType,
    )

    data class FloatingBallAck(
        val raw: String,
        val response: JSONObject?,
        val accepted: Boolean,
        val failureType: TaskRpcFailureType,
    )

    /**
     * Resolves the captured duration-report contract from server task objects.
     * Module adapters remain responsible for deciding the action after the ACK.
     */
    fun resolveContract(vararg roots: JSONObject?): Contract? {
        val objects = mutableListOf<JSONObject>()
        fun addObject(value: JSONObject?) {
            if (value != null && objects.none { it === value }) {
                objects.add(value)
            }
        }
        fun parseObject(value: Any?): JSONObject? =
            when (value) {
                is JSONObject -> value
                is String -> value.takeIf { it.isNotBlank() }?.let { runCatching { JSONObject(it) }.getOrNull() }
                else -> null
            }

        roots.forEach(::addObject)
        var currentIndex = 0
        while (currentIndex < objects.size) {
            val current = objects[currentIndex++]
            listOf(
                "prodPlayParam",
                "taskDisplayConfig",
                "floatBallConfig",
                "task",
                "bizInfo",
                "taskCategorization",
                "categorizationParamModel",
                "taskExtProps",
                "TASK_MORPHO_DETAIL",
                "originalMap",
                "extInfo",
                "simpleTaskConfig",
                "taskConfigInfo",
            ).forEach { key ->
                addObject(parseObject(current.opt(key)))
            }
        }

        val urlQueue = mutableListOf<String>()
        objects.forEach { value ->
            listOf("targetUrl", "actionUrl", "jumpUrl", "pageUrl", "taskJumpUrl", "taskGotoUrl")
                .map { key -> value.optString(key) }
                .filterTo(urlQueue) { it.isNotBlank() }
        }
        val visitedUrls = linkedSetOf<String>()
        val uris = mutableListOf<Uri>()
        var urlIndex = 0
        while (urlIndex < urlQueue.size) {
            val url = urlQueue[urlIndex++]
            if (!visitedUrls.add(url)) continue
            val uri = runCatching { url.toUri() }.getOrNull() ?: continue
            uris.add(uri)
            listOf("url", "sourceUrl", "schema").forEach { key ->
                runCatching { uri.getQueryParameter(key) }
                    .getOrNull()
                    ?.takeIf { it.isNotBlank() && it !in visitedUrls }
                    ?.let(urlQueue::add)
            }
            runCatching { uri.getQueryParameter("cdpQueryParams") }
                .getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?.let { cdpParams ->
                    val syntheticUrl = "https://dummy?$cdpParams"
                    if (syntheticUrl !in visitedUrls) {
                        urlQueue.add(syntheticUrl)
                    }
                }
            runCatching { uri.getQueryParameter("originalMap") }
                .getOrNull()
                ?.let(::parseObject)
                ?.let(::addObject)
        }

        val nestedFirstUris = uris.asReversed()
        val categorization = objects.asSequence()
            .mapNotNull { it.optJSONObject("taskCategorization") }
            .firstOrNull { it.optString("categorizationSecondLevel").equals("Game", ignoreCase = true) }
        val gameAppId = sequenceOf(
            categorization?.optJSONObject("categorizationParamModel")?.optString("game_id"),
            *objects.map { it.optString("game_id") }.toTypedArray(),
            *objects.map { it.optString("gameAppId") }.toTypedArray(),
            *objects.map { it.optString("appId") }.toTypedArray(),
            *nestedFirstUris.map { it.getQueryParameter("gameAppId") }.toTypedArray(),
            *nestedFirstUris.map { it.getQueryParameter("appId") }.toTypedArray(),
        ).firstOrNull { !it.isNullOrBlank() }.orEmpty()
        val source = sequenceOf(
            *objects.map { it.optString("chInfo") }.toTypedArray(),
            *objects.map { it.optString("source") }.toTypedArray(),
            *objects.map { it.optString("oriChInfo") }.toTypedArray(),
            *objects.map { it.optString("alipayFarmSource") }.toTypedArray(),
            *nestedFirstUris.map { it.getQueryParameter("chInfo") }.toTypedArray(),
            *nestedFirstUris.map { it.getQueryParameter("source") }.toTypedArray(),
            *nestedFirstUris.map { it.getQueryParameter("oriChInfo") }.toTypedArray(),
            *nestedFirstUris.map { it.getQueryParameter("alipayFarmSource") }.toTypedArray(),
        ).firstOrNull { !it.isNullOrBlank() }.orEmpty()
        val seconds = objects.asSequence().flatMap { value ->
            sequenceOf(
                value.optInt("playTime", 0),
                value.optInt("timeCount", 0),
                value.optInt("floatBallDuration", 0),
                value.optInt("requiredDuration", 0),
                value.optInt("duration", 0),
            )
        }.firstOrNull { it > 0 }
        val playTime = seconds ?: objects.asSequence()
            .map { it.optLong("vstTime", 0L) }
            .firstOrNull { it > 0L }
            ?.let { durationMillis ->
                ((durationMillis + 999L) / 1000L + 1L)
                    .takeIf { it <= Int.MAX_VALUE.toLong() }
                    ?.toInt()
            }
            ?: return null
        if (gameAppId.isBlank() || source.isBlank()) {
            return null
        }
        return Contract(gameAppId, playTime, source)
    }

    /** 从任务标题/描述文本中解析游戏时长（支持 秒/s/分钟） */
    fun parseDurationSeconds(text: String?): Int? {
        if (text.isNullOrBlank()) return null
        Regex("(\\d+)\\s*(?:秒|s|S)").find(text)?.groupValues?.get(1)?.toIntOrNull()?.let {
            if (it > 0) return it
        }
        Regex("(\\d+)\\s*分钟").find(text)?.groupValues?.get(1)?.toIntOrNull()?.let {
            if (it > 0) return it * 60
        }
        return null
    }

    fun submit(contract: Contract): String =
        RequestManager.requestString(
            METHOD_SUBMIT_PLAY_DURATION,
            JSONArray().put(
                JSONObject()
                    .put("gameAppId", contract.gameAppId)
                    .put("playTime", contract.playTime)
                    .put("source", contract.source)
                    .put("statisticTag", ""),
            ).toString(),
        )

    fun submitForAck(contract: Contract): DurationAck {
        val raw = submit(contract)
        val response = runCatching { JSONObject(raw) }.getOrNull()
        return DurationAck(
            raw = raw,
            response = response,
            accepted = response?.let(::isAccepted) == true,
            failureType = classifyResponse(raw, response),
        )
    }

    /**
     * 金豆页小游戏会话：按真机抓包顺序补发进游戏埋点、组件咨询与游戏内事件。
     * 各跳之间无业务依赖，单跳失败不中断后续上报。
     */
    fun submitGoldenBeanGameEntry(gameAppId: String, source: String, playTimeSeconds: Int) {
        var eventSeq = 0
        fun eventAck(eventId: String, sourceTag: String, extra: (JSONObject.() -> Unit)? = null): FloatingBallAck =
            requestAck(
                METHOD_GAME_EVENT,
                JSONObject()
                    .put("appId", gameAppId)
                    .put(
                        "eventAttrMap",
                        JSONObject()
                            .put("CH_INFO", source)
                            .put("CPS_ID", "unknown")
                            .put("GAME_VERSION", "480.0.22")
                            .put("PALADINX_VERSION", "2.2.11")
                            .put("PLAY_SCENE", "NORMAL")
                            .put("SCENE_ID", "goldenbean")
                            .apply { extra?.invoke(this) },
                    )
                    .put("eventId", eventId)
                    .put(
                        "idempotentNo",
                        "platform_${System.currentTimeMillis()}_${(0..Long.MAX_VALUE).random()}_${eventSeq++}",
                    )
                    .put("source", sourceTag),
            )

        val hops: List<() -> FloatingBallAck> = listOf(
            // GAME_FIRST_FRAME 抓包 source 为 paladinx_auto，其余事件带 my.report* 归因
            { eventAck("GAME_FIRST_FRAME", "paladinx_auto") { put("ALIVE_ENTER", "0") } },
            {
                requestAck(
                    METHOD_GAME_USER_ACTION,
                    JSONObject()
                        .put("actionCode", "enterGame")
                        .put("gameId", gameAppId)
                        .put("paladinxVersion", "2.2.11")
                        .put("source", "gameFramework"),
                )
            },
            {
                requestAck(
                    METHOD_GAME_COMPONENT_CONSULT,
                    JSONObject()
                        .put("appId", gameAppId)
                        .put("channel", "goldenbean")
                        .put("scene", "GAME_TASK")
                        .put("source", source),
                )
            },
            {
                requestAck(
                    METHOD_GAME_ASSISTANT_CONSULT,
                    JSONObject()
                        .put("appId", gameAppId)
                        .put("assistantVersion", "3.0.0")
                        .put("deviceLevel", "high")
                        .put("sceneCode", "GAME_MSG")
                        .put("source", source),
                )
            },
            {
                requestAck(
                    METHOD_GAME_COMPONENT_QUERY,
                    JSONObject()
                        .put("appId", gameAppId)
                        .put("chInfo", source)
                        .put("channel", "goldenbean")
                        .put("closeAd", false)
                        .put("closeCntMap", JSONObject())
                        .put("dayAdViewCnt", 0)
                        .put("deviceLevel", "high")
                        .put("monthAdViewCnt", 0)
                        .put("notUnityDeviceLevel", "high")
                        .put(
                            "panelLaunchableCheckMap",
                            JSONObject()
                                .put("SET_HEAD_TASK", false)
                                .put("SUBSCRIBE_TASK", true)
                                .put("THIRD_PARTY_GAME_ADD_DESKTOP", true),
                        )
                        .put("reqType", "START_APP_FIRST_REQ")
                        .put("setHead", true)
                        .put("sourceTab", "buoy")
                        .put("unityDeviceLevel", "high")
                        .put("virtualActivity", false),
                )
            },
            { eventAck("authorized", "my.reportAuthorized") },
            {
                requestAck(
                    METHOD_GAME_CACHE_CLEAR_QUERY,
                    JSONObject()
                        .put("appId", gameAppId)
                        .put("cleared", false)
                        .put("minigameVersion", "480.0.22"),
                )
            },
            { eventAck("loading_completed", "my.reportLoadingCompleted") },
            {
                eventAck("game_character_created", "my.reportGameCharacterCreated") {
                    put("INIT_CREATE_CHARACTER", true)
                }
            },
            {
                eventAck("game_play", "my.reportGamePlay") {
                    put("GAME_ELAPASED_TIME", playTimeSeconds * 1000L)
                }
            },
        )
        for ((index, hop) in hops.withIndex()) {
            if (index > 0) {
                Thread.sleep(400 + (0..300).random().toLong())
            }
            runCatching { hop() }
        }
    }

    fun submitP2eDurationForAck(contract: P2eFloatingBallContract): DurationBatchAck {
        val totalSeconds = (contract.durationSeconds.toLong() + 1L)
            .coerceIn(1L, Int.MAX_VALUE.toLong())
            .toInt()
        val chunks = mutableListOf<Int>()
        var remaining = totalSeconds
        var firstChunk = true
        while (remaining > 0) {
            val chunk = minOf(if (firstChunk) 31 else 30, remaining)
            chunks += chunk
            remaining -= chunk
            firstChunk = false
        }

        val acknowledgements = mutableListOf<DurationAck>()
        for (chunk in chunks) {
            val acknowledgement = submitP2eChunkForAck(
                Contract(
                    gameAppId = contract.gameAppId,
                    playTime = chunk,
                    source = contract.source,
                )
            )
            acknowledgements += acknowledgement
            if (!acknowledgement.accepted) {
                break
            }
        }
        val failedAcknowledgement = acknowledgements.firstOrNull { !it.accepted }
        return DurationBatchAck(
            raw = acknowledgements.joinToString(" | ") { it.raw },
            acknowledgements = acknowledgements,
            totalChunks = chunks.size,
            acceptedChunks = acknowledgements.count { it.accepted },
            accepted = acknowledgements.size == chunks.size && acknowledgements.all { it.accepted },
            failureType = failedAcknowledgement?.failureType ?: TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
        )
    }

    private fun submitP2eChunkForAck(contract: Contract): DurationAck {
        val raw = submit(contract)
        val response = runCatching { JSONObject(raw) }.getOrNull()
        return DurationAck(
            raw = raw,
            response = response,
            accepted = response?.optBoolean("success", false) == true,
            failureType = classifyResponse(raw, response),
        )
    }

    fun consultP2eFloatingBall(contract: P2eFloatingBallContract): P2eFloatingBallConsultAck {
        val raw = requestRaw(
            METHOD_P2E_FLOATING_BALL_CONSULT,
            JSONObject()
                .put("__git", GAME_CENTER_GIT)
                .put("gameId", contract.gameId)
                .put("gameModuleId", contract.gameModuleId)
                .put("source", contract.source)
                .put("trafficDriverId", contract.trafficDriverId),
        )
        val response = runCatching { JSONObject(raw) }.getOrNull()
        val timeSeconds = response?.let(::extractTimeSeconds)?.takeIf { it > 0 }
        val gameEngineType = response?.let(::extractGameEngineType)
        return P2eFloatingBallConsultAck(
            raw = raw,
            response = response,
            timeSeconds = timeSeconds,
            gameEngineType = gameEngineType,
            accepted = response?.optBoolean("success", false) == true && timeSeconds != null,
            failureType = classifyResponse(raw, response),
        )
    }

    fun completeP2eFloatingBall(contract: P2eFloatingBallContract): FloatingBallAck {
        val raw = requestRaw(
            METHOD_P2E_FLOATING_BALL_COMPLETE,
            JSONObject()
                .put("floatingBallTypeList", JSONArray().apply {
                    contract.floatingBallTypeList.filter { it.isNotBlank() }.forEach(::put)
                })
                .put("gameId", contract.gameId)
                .put("gameModuleId", contract.gameModuleId)
                .put("oriChInfo", contract.oriChInfo)
                .put("source", contract.source)
                .put("trafficDriverId", contract.trafficDriverId),
        )
        val response = runCatching { JSONObject(raw) }.getOrNull()
        return FloatingBallAck(
            raw = raw,
            response = response,
            accepted = response?.optBoolean("success", false) == true,
            failureType = classifyResponse(raw, response),
        )
    }

    fun initializeP2eFloatingBallGame(contract: P2eFloatingBallContract): FloatingBallAck {
        var ack = requestAck(
            METHOD_GAME_EVENT,
            JSONObject()
                .put("appId", contract.gameAppId)
                .put("eventAttrMap", JSONObject()
                    .put("ALIVE_ENTER", "0")
                    .put("CH_INFO", contract.source)
                    .put("CPS_ID", "unknown")
                    .put("GAME_VERSION", contract.gameVersion)
                    .put("PALADINX_VERSION", "2.2.5")
                    .put("PLAY_SCENE", "NORMAL")
                    .put("SCENE_ID", contract.componentChannel))
                .put("eventId", "GAME_FIRST_FRAME")
                .put("idempotentNo", "platform_${System.currentTimeMillis()}_${contract.gameAppId}_first_frame")
                .put("source", contract.source),
        )
        if (!ack.accepted) return ack
        ack = requestAck(
            METHOD_GAME_USER_ACTION,
            JSONObject()
                .put("actionCode", "enterGame")
                .put("gameId", contract.gameAppId)
                .put("paladinxVersion", "2.2.5")
                .put("source", "gameFramework"),
        )
        if (!ack.accepted) return ack
        ack = requestAck(
            METHOD_GAME_ASSISTANT_CONSULT,
            JSONObject()
                .put("appId", contract.gameAppId)
                .put("assistantVersion", "3.0.0")
                .put("deviceLevel", "high")
                .put("sceneCode", "GAME_MSG")
                .put("source", contract.source),
        )
        if (!ack.accepted) return ack
        ack = requestAck(
            METHOD_GAME_COMPONENT_CONSULT,
            JSONObject()
                .put("appId", contract.gameAppId)
                .put("channel", contract.componentChannel)
                .put("scene", contract.componentScene)
                .put("source", contract.source),
        )
        if (!ack.accepted) return ack
        ack = queryGameComponent(
            contract.gameAppId,
            contract.source,
            channel = contract.componentChannel,
            scene = contract.componentScene,
            setHead = false,
        )
        if (!ack.accepted) return ack
        return queryGameComponent(
            contract.gameAppId,
            contract.source,
            channel = contract.componentChannel,
            scene = contract.componentScene,
            setHead = true,
        )
    }

    fun submitGameLoadingCompletedEvent(contract: P2eFloatingBallContract): FloatingBallAck =
        requestAck(
            METHOD_GAME_EVENT,
            JSONObject()
                .put("appId", contract.gameAppId)
                .put("eventAttrMap", JSONObject()
                    .put("ALIVE_ENTER", "0")
                    .put("CH_INFO", contract.source)
                    .put("CPS_ID", "unknown")
                    .put("GAME_VERSION", contract.gameVersion)
                    .put("PALADINX_VERSION", "2.2.5")
                    .put("PLAY_SCENE", "NORMAL")
                    .put("SCENE_ID", contract.componentChannel))
                .put("eventId", "loading_completed")
                .put("idempotentNo", "platform_${System.currentTimeMillis()}_${contract.gameAppId}_1")
                .put("source", contract.source),
        )

    fun resolveP2ePageSession(
        entrance: P2eFloatingBallContract,
        requests: P2ePageRequests,
    ): P2ePageSessionResolution {
        val requestFieldErrors = mutableListOf<String>()
        listOf(
            "homePage" to requests.homePage,
            "taskList" to requests.taskList,
            "feedsGameList" to requests.feedsGameList,
        ).forEach { (name, request) ->
            val requestSource = request.optString("source").trim()
            if (requestSource.isBlank()) {
                requestFieldErrors += "$name.source"
            } else if (requestSource != entrance.source) {
                requestFieldErrors += "$name.source_mismatch"
            }
        }
        if (requestFieldErrors.isNotEmpty()) {
            return P2ePageSessionResolution(
                raw = "",
                response = null,
                session = null,
                missingFields = requestFieldErrors,
                requestsAccepted = false,
                failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
            )
        }

        val acknowledgements = listOf(
            METHOD_P2E_QUERY_HOME_PAGE to requestAck(METHOD_P2E_QUERY_HOME_PAGE, JSONObject(requests.homePage.toString())),
            METHOD_P2E_QUERY_TASK_LIST to requestAck(METHOD_P2E_QUERY_TASK_LIST, JSONObject(requests.taskList.toString())),
            METHOD_P2E_QUERY_FEEDS_GAME_LIST to requestAck(METHOD_P2E_QUERY_FEEDS_GAME_LIST, JSONObject(requests.feedsGameList.toString())),
        )
        val raw = acknowledgements.joinToString(" | ") { (method, ack) -> "$method=${ack.raw}" }
        val failed = acknowledgements.firstOrNull { (_, ack) -> !ack.accepted }
        if (failed != null) {
            val (method, ack) = failed
            return P2ePageSessionResolution(
                raw = raw,
                response = ack.response,
                session = null,
                missingFields = listOf(method),
                requestsAccepted = false,
                failureType = ack.failureType,
            )
        }
        val responses = acknowledgements.mapNotNull { (_, ack) -> ack.response }
        val resolvedContract = resolveP2ePageContract(entrance, responses)
        val missingFields = missingP2eCompletionFields(resolvedContract)
        return P2ePageSessionResolution(
            raw = raw,
            response = responses.lastOrNull(),
            session = resolvedContract.takeIf { missingFields.isEmpty() }?.let { contract ->
                P2ePageSession(
                    contract = contract,
                    homePageResponse = responses[0],
                    taskListResponse = responses[1],
                    feedsGameListResponse = responses[2],
                )
            },
            missingFields = missingFields,
            requestsAccepted = true,
            failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
        )
    }

    private fun resolveP2ePageContract(
        entrance: P2eFloatingBallContract,
        responses: List<JSONObject>,
    ): P2eFloatingBallContract {
        val candidates = responses
            .flatMap(::extractP2ePageGameCandidates)
            .filter { candidate ->
                (entrance.gameAppId.isBlank() || candidate.gameAppId == entrance.gameAppId) &&
                    (entrance.gameId.isBlank() || candidate.gameId == entrance.gameId) &&
                    (entrance.gameModuleId.isBlank() || candidate.gameModuleId.isBlank() || candidate.gameModuleId == entrance.gameModuleId)
            }
            .distinctBy { candidate ->
                "${candidate.gameAppId}|${candidate.gameId}|${candidate.gameModuleId}|${candidate.gameVersion}"
            }
        val candidate = candidates.singleOrNull()
        return entrance.copy(
            gameAppId = entrance.gameAppId.ifBlank { candidate?.gameAppId.orEmpty() },
            gameId = entrance.gameId.ifBlank { candidate?.gameId.orEmpty() },
            gameModuleId = entrance.gameModuleId.ifBlank { candidate?.gameModuleId.orEmpty() },
            gameVersion = entrance.gameVersion.ifBlank { candidate?.gameVersion.orEmpty() },
        )
    }

    private fun missingP2eCompletionFields(contract: P2eFloatingBallContract): List<String> =
        buildList {
            if (contract.sceneId.isBlank()) add("sceneId")
            if (contract.taskId.isBlank()) add("taskId")
            if (contract.moduleId.isBlank()) add("moduleId")
            if (contract.guideType.isBlank()) add("guideType")
            if (contract.source.isBlank()) add("source")
            if (contract.gameAppId.isBlank()) add("gameAppId")
            if (contract.gameId.isBlank()) add("gameId")
            if (contract.gameModuleId.isBlank()) add("gameModuleId")
            if (contract.gameVersion.isBlank()) add("gameVersion")
            if (contract.componentChannel.isBlank()) add("componentChannel")
            if (contract.componentScene.isBlank()) add("componentScene")
            if (contract.oriChInfo.isBlank()) add("oriChInfo")
            if (contract.trafficDriverId.isBlank()) add("trafficDriverId")
            if (contract.floatingBallTypeList.none { it.isNotBlank() }) add("floatingBallTypeList")
        }

    fun initializeFloatingBallGame(
        sceneId: String,
        source: String,
        gameAppId: String,
    ): FloatingBallAck {
        var ack =
            requestAck(
                METHOD_GAME_ENGINE_TYPE,
                JSONObject()
                    .put("__git", GAME_CENTER_GIT)
                    .put("appId", gameAppId)
                    .put("sceneId", sceneId),
            )
        if (!ack.accepted) return ack
        ack =
            requestAck(
                METHOD_GAME_USER_ACTION,
                JSONObject()
                    .put("actionCode", "enterGame")
                    .put("gameId", gameAppId)
                    .put("paladinxVersion", "2.2.5")
                    .put("source", "gameFramework"),
            )
        if (!ack.accepted) return ack
        ack =
            requestAck(
                METHOD_GAME_ASSISTANT_CONSULT,
                JSONObject()
                    .put("appId", gameAppId)
                    .put("assistantVersion", "3.0.0")
                    .put("deviceLevel", "high")
                    .put("sceneCode", "GAME_MSG")
                    .put("source", source),
            )
        if (!ack.accepted) return ack
        ack =
            requestAck(
                METHOD_GAME_COMPONENT_CONSULT,
                JSONObject()
                    .put("appId", gameAppId)
                    .put("channel", sceneId)
                    .put("scene", sceneId)
                    .put("source", source),
            )
        if (!ack.accepted) return ack
        ack = queryGameComponent(
            gameAppId,
            source,
            channel = sceneId,
            scene = sceneId,
            setHead = false,
        )
        if (!ack.accepted) return ack
        return queryGameComponent(
            gameAppId,
            source,
            channel = sceneId,
            scene = sceneId,
            setHead = true,
        )
    }

    private data class P2ePageGameCandidate(
        val gameAppId: String,
        val gameId: String,
        val gameModuleId: String,
        val gameVersion: String,
    )

    private fun extractP2ePageGameCandidates(response: JSONObject): List<P2ePageGameCandidate> {
        val objects = mutableListOf<JSONObject>()
        fun collect(value: Any?) {
            when (value) {
                is JSONObject -> {
                    objects += value
                    val keys = value.keys()
                    while (keys.hasNext()) {
                        collect(value.opt(keys.next()))
                    }
                }
                is JSONArray -> {
                    for (index in 0 until value.length()) {
                        collect(value.opt(index))
                    }
                }
            }
        }
        collect(response)
        return objects.mapNotNull { value ->
            fun firstValue(vararg keys: String): String =
                keys.asSequence()
                    .map { key -> value.optString(key).trim() }
                    .firstOrNull { it.isNotBlank() }
                    .orEmpty()
            val gameAppId = firstValue("gameAppId", "appId", "game_id")
            val gameId = firstValue("gameId", "gid")
            if (gameAppId.isBlank() || gameId.isBlank()) {
                return@mapNotNull null
            }
            P2ePageGameCandidate(
                gameAppId = gameAppId,
                gameId = gameId,
                gameModuleId = firstValue("gameModuleId", "moduleId"),
                gameVersion = firstValue("gameVersion", "gameVer", "version"),
            )
        }
    }

    private fun queryGameComponent(
        gameAppId: String,
        source: String,
        channel: String,
        scene: String,
        setHead: Boolean,
    ): FloatingBallAck =
        requestAck(
            METHOD_GAME_COMPONENT_QUERY,
            JSONObject()
                .put("appId", gameAppId)
                .put("chInfo", source)
                .put("channel", channel)
                .put("closeAd", false)
                .put("closeCntMap", JSONObject())
                .put("dayAdViewCnt", 0)
                .put("deviceLevel", "high")
                .put("monthAdViewCnt", 0)
                .put("notUnityDeviceLevel", "high")
                .apply {
                    if (!setHead) {
                        put(
                            "panelLaunchableCheckMap",
                            JSONObject()
                                .put("SET_HEAD_TASK", true)
                                .put("SUBSCRIBE_TASK", false)
                                .put("THIRD_PARTY_GAME_ADD_DESKTOP", true),
                        )
                    }
                }
                .put("reqType", if (setHead) "" else "START_APP_FIRST_REQ")
                .put("scene", scene)
                .put("setHead", setHead)
                .put("sourceTab", "buoy")
                .put("unityDeviceLevel", "high")
                .put("virtualActivity", false),
        )

    fun consultFloatingBall(
        passThrough: String,
        source: String,
    ): FloatingBallConsultAck {
        val raw =
            RequestManager.requestString(
                METHOD_FLOATING_BALL_CONSULT,
                JSONArray().put(
                    JSONObject()
                        .put("__git", GAME_CENTER_GIT)
                        .put("passThrough", passThrough)
                        .put("source", source),
                ).toString(),
            )
        val response = runCatching { JSONObject(raw) }.getOrNull()
        val timeSeconds = response?.let(::extractTimeSeconds)?.takeIf { it > 0 }
        return FloatingBallConsultAck(
            raw = raw,
            response = response,
            timeSeconds = timeSeconds,
            accepted = response?.let(::isAccepted) == true && timeSeconds != null,
            failureType = classifyResponse(raw, response),
        )
    }

    fun completeFloatingBall(
        passThrough: String,
        sceneId: String,
    ): FloatingBallAck {
        val raw =
            RequestManager.requestString(
                METHOD_FLOATING_BALL_COMPLETE,
                JSONArray().put(
                    JSONObject()
                        .put("passThrough", passThrough)
                        .put("sceneId", sceneId),
                ).toString(),
            )
        val response = runCatching { JSONObject(raw) }.getOrNull()
        return FloatingBallAck(
            raw = raw,
            response = response,
            accepted = response?.let(::isAccepted) == true,
            failureType = classifyResponse(raw, response),
        )
    }

    private fun extractTimeSeconds(response: JSONObject): Int =
        sequenceOf(
            response.optInt("timeSeconds", 0),
            response.optJSONObject("data")?.optInt("timeSeconds", 0) ?: 0,
            response.optJSONObject("data")?.optJSONObject("floatingBallVO")?.optInt("timeSeconds", 0) ?: 0,
            response.optJSONObject("resData")?.optInt("timeSeconds", 0) ?: 0,
            response.optJSONObject("resData")?.optJSONObject("data")?.optInt("timeSeconds", 0) ?: 0,
            response.optJSONObject("resData")?.optJSONObject("data")?.optJSONObject("floatingBallVO")?.optInt("timeSeconds", 0) ?: 0,
        ).firstOrNull { it > 0 } ?: 0

    private fun extractGameEngineType(response: JSONObject): String? =
        sequenceOf(
            response.optString("gameEngineType"),
            response.optJSONObject("data")?.optString("gameEngineType").orEmpty(),
            response.optJSONObject("data")?.optJSONObject("floatingBallVO")?.optString("gameEngineType").orEmpty(),
            response.optJSONObject("resData")?.optString("gameEngineType").orEmpty(),
            response.optJSONObject("resData")?.optJSONObject("data")?.optString("gameEngineType").orEmpty(),
            response.optJSONObject("resData")?.optJSONObject("data")?.optJSONObject("floatingBallVO")?.optString("gameEngineType").orEmpty(),
        ).firstOrNull { it.isNotBlank() }

    private fun requestRaw(
        method: String,
        request: JSONObject,
    ): String = RequestManager.requestString(method, JSONArray().put(request).toString())

    private fun requestAck(
        method: String,
        request: JSONObject,
    ): FloatingBallAck {
        val raw = requestRaw(method, request)
        val response = runCatching { JSONObject(raw) }.getOrNull()
        return FloatingBallAck(
            raw = raw,
            response = response,
            accepted = response?.let(::isAccepted) == true,
            failureType = classifyResponse(raw, response),
        )
    }

    private fun classifyResponse(
        raw: String,
        response: JSONObject?,
    ): TaskRpcFailureType =
        if (response == null) TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW else classify(raw)

    fun classify(raw: String): TaskRpcFailureType =
        runCatching {
            val response = JSONObject(raw)
            when {
                response.optBoolean("success") || response.optBoolean("isSuccess") -> TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW
                response.optString("resultCode") == "400000040" -> TaskRpcFailureType.UNSUPPORTED_NO_CLOSURE
                response.optBoolean("retryable") || response.optBoolean("retriable") -> TaskRpcFailureType.RETRYABLE_RPC
                response.optString("resultCode") == "OP_REPEAT_CHECK" -> TaskRpcFailureType.RETRYABLE_RPC
                else -> TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW
            }
        }.getOrDefault(TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW)

    fun isAccepted(response: JSONObject): Boolean =
        response.optBoolean("success") ||
            response.optBoolean("isSuccess") ||
            response.optString("resultCode").equals("100", ignoreCase = true) ||
            response.optString("resultCode").equals("200", ignoreCase = true) ||
            response.optString("resultCode").equals("SUCCESS", ignoreCase = true) ||
            response.optString("code").equals("100000000", ignoreCase = true)
}
