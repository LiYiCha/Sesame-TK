package fansirsqi.xposed.sesame.task.antMember

import fansirsqi.xposed.sesame.util.ResChecker
import org.json.JSONObject
import java.net.URLDecoder

/**
 * 会员/芝麻粒广告任务无状态参数解析、完成态判断与奖励格式化工具。
 */
internal object MemberAdSupport {

    fun decodeUrlComponentRepeated(value: String?, maxRounds: Int = 3): String {
        var current = value?.trim().orEmpty()
        if (current.isEmpty()) return ""
        repeat(maxRounds) {
            val decoded = try {
                URLDecoder.decode(current, "UTF-8")
            } catch (_: Throwable) {
                return current
            }
            if (decoded == current) return current
            current = decoded
        }
        return current
    }

    fun parseJsonObjectOrNull(raw: String?): JSONObject? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty() || !value.startsWith("{")) return null
        return try {
            JSONObject(value)
        } catch (_: Throwable) {
            null
        }
    }

    private val queryParamRegexCache = java.util.concurrent.ConcurrentHashMap<String, Regex>()

    fun extractRawQueryParam(rawUrl: String?, name: String): String? {
        val url = rawUrl?.takeIf { it.isNotBlank() } ?: return null
        val queryStart = url.indexOf('?')
        if (queryStart < 0) return null
        val regex = queryParamRegexCache.getOrPut(name) {
            Regex("(?:^|&)" + Regex.escape(name) + "=([^&]*)")
        }
        return regex.find(url.substring(queryStart + 1))
            ?.groupValues?.getOrNull(1)
            ?.takeIf { it.isNotEmpty() }
    }

    fun decodeOncePreservingPlus(raw: String): String {
        return try {
            URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8")
        } catch (_: Throwable) {
            raw
        }
    }

    fun isAdRpcSuccess(response: JSONObject): Boolean =
        response.optBoolean("success") ||
            response.optBoolean("isSuccess") ||
            "0" == response.optString("errCode") ||
            "SUCCESS".equals(response.optString("resultCode"), true) ||
            "SUCCESS".equals(response.optString("errorCode"), true) ||
            "SUCCESS".equals(response.optString("memo"), true) ||
            (response.opt("resultCode") as? Int == 200)

    fun extractQueryParam(rawUrl: String?, name: String): String? {
        val url = rawUrl?.takeIf { it.isNotBlank() } ?: return null
        val marker = "$name="
        for (candidate in listOf(url, decodeUrlComponentRepeated(url))) {
            val startIndex = candidate.indexOf(marker)
            if (startIndex < 0) continue
            val valueStart = startIndex + marker.length
            val valueEnd = candidate.indexOf('&', valueStart).takeIf { it >= 0 } ?: candidate.length
            val decodedValue = decodeUrlComponentRepeated(candidate.substring(valueStart, valueEnd))
            if (decodedValue.isNotBlank()) return decodedValue
        }
        return null
    }

    fun buildAdTaskSpaceCodeFromRenderConfigKey(rawRenderConfigKey: String?): String? {
        val decoded = decodeUrlComponentRepeated(rawRenderConfigKey)
        if (decoded.isEmpty()) return null
        return decoded.takeIf { it.contains("adPosId#") || it.contains("_duration=") }
    }

    fun extractAdRenderConfigValue(rawRenderConfigKey: String?, key: String): String {
        val renderConfigKey = buildAdTaskSpaceCodeFromRenderConfigKey(rawRenderConfigKey)
            ?: decodeUrlComponentRepeated(rawRenderConfigKey)
        if (renderConfigKey.isEmpty()) return ""
        val prefix = "$key#"
        return renderConfigKey.split("##")
            .firstOrNull { it.startsWith(prefix) }
            ?.substring(prefix.length) ?: ""
    }

    fun extractAdTaskSpaceCodeFromCdpQueryParams(rawUrl: String?): String? {
        val rawParams = extractQueryParam(rawUrl, "cdpQueryParams")
            ?: extractQueryParam(rawUrl, "useCdpQueryParams")
            ?: return null
        val params = parseJsonObjectOrNull(rawParams) ?: return null
        return buildAdTaskSpaceCodeFromRenderConfigKey(params.optString("spaceCode"))
            ?: buildAdTaskSpaceCodeFromRenderConfigKey(params.optString("renderConfigKey"))
    }

    fun buildAdTaskSpaceCodeFromLogExtMap(
        logExtMap: JSONObject?,
        fallbackSpaceCode: String?,
        fallbackRewardNum: String?
    ): String? {
        if (logExtMap == null) return null
        val adPositionId = logExtMap.optString("adPositionId")
        val taskType = logExtMap.optString("taskType")
        val mediaScene = logExtMap.optString("mediaScene").ifBlank { logExtMap.optString("ch") }
        val rewardNum = logExtMap.optString("rewardNum").ifBlank { fallbackRewardNum.orEmpty() }
        val spaceCode = logExtMap.optString("spaceCode").ifBlank { fallbackSpaceCode.orEmpty() }
        if (adPositionId.isEmpty() || taskType.isEmpty() || mediaScene.isEmpty() ||
            rewardNum.isEmpty() || spaceCode.isEmpty()
        ) {
            return null
        }
        val sceneCode = logExtMap.optString("sceneCode").ifBlank { "null" }
        val expCode = logExtMap.optString("expCode").ifBlank { "null" }
        val durationSegment = if (taskType == "280001") "##duration#15" else ""
        return "adPosId#$adPositionId$durationSegment##taskType#$taskType##sceneCode#$sceneCode" +
            "##mediaScene#$mediaScene##rewardNum#$rewardNum##spaceCode#$spaceCode##expCode#$expCode"
    }

    fun resolveAdTaskSpaceCode(
        logExtMap: JSONObject?,
        actionUrl: String?,
        fallbackSpaceCode: String?,
        fallbackRewardNum: String?
    ): String? {
        val candidates = listOf(
            logExtMap?.optString("renderConfigKey"),
            extractQueryParam(actionUrl, "renderConfigKey"),
            extractAdTaskSpaceCodeFromCdpQueryParams(actionUrl),
            logExtMap?.optString("spaceCode"),
            fallbackSpaceCode
        )
        for (candidate in candidates) {
            buildAdTaskSpaceCodeFromRenderConfigKey(candidate)?.let { return it }
        }
        return buildAdTaskSpaceCodeFromLogExtMap(logExtMap, fallbackSpaceCode, fallbackRewardNum)
    }

    fun resolveSesameAdTaskSpaceCode(task: JSONObject, logExtMap: JSONObject): String? {
        if ("LJCS" == task.optString("rewardType")) {
            val ch = logExtMap.optString("ch")
            val adPositionId = logExtMap.optString("adPositionId")
            if (ch.isNotBlank() && adPositionId.isNotBlank()) {
                return "${ch}_${adPositionId}_duration=5"
            }
        }
        return resolveAdTaskSpaceCode(
            logExtMap,
            task.optString("actionUrl"),
            null,
            task.optString("rewardAmount")
        )
    }

    fun isAdTaskFinishSuccess(tag: String, response: JSONObject): Boolean =
        ResChecker.checkRes(tag, response) ||
            "0" == response.optString("errCode") ||
            "SUCCESS".equals(response.optString("resultCode"), true) ||
            "SUCCESS".equals(response.optString("errorCode"), true)

    fun isAdTaskAlreadyFinished(response: JSONObject): Boolean {
        val resultCode = response.optString(
            "resultCode", response.optString("errorCode", response.optString("errCode", ""))
        )
        return resultCode in setOf(
            "TASK_ALREADY_FINISHED", "TASK_HAS_FINISHED", "REPEAT_FINISH", "REPEAT_REWARD"
        )
    }

    fun isAdTaskRetryable(response: JSONObject): Boolean {
        val code = response.optString(
            "errorCode", response.optString("resultCode", response.optString("errCode", ""))
        )
        var explicit: Boolean? = null
        for (key in listOf("retryable", "retriable", "canRetry", "needRetry")) {
            if (response.has(key) && !response.isNull(key)) {
                explicit = response.optBoolean(key, false)
                break
            }
        }
        if (explicit == null) {
            explicit = response.optJSONObject("resData")?.let { nested ->
                for (key in listOf("retryable", "retriable", "canRetry", "needRetry")) {
                    if (nested.has(key) && !nested.isNull(key)) {
                        return@let nested.optBoolean(key, false)
                    }
                }
                null
            }
        }
        if (explicit == true) return true
        return code in setOf(
            "OP_REPEAT_CHECK", "SYSTEM_BUSY", "NETWORK_ERROR", "COLLECT_CREDIT_FEEDBACK_FAILED"
        )
    }

    fun formatSesameAdTaskReward(task: JSONObject): String {
        val rewardAmount = task.optInt("rewardAmount", 0)
        return when (task.optString("rewardType", "ZML")) {
            "LJCS" -> "${rewardAmount}次炼金次数"
            "ZML" -> "${rewardAmount}粒"
            else -> {
                val rewardType = task.optString("rewardType")
                if (rewardType.isEmpty()) "${rewardAmount}粒" else "$rewardAmount$rewardType"
            }
        }
    }
}
