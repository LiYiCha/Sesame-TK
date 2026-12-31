package fansirsqi.xposed.sesame.task.common

import org.json.JSONObject

/**
 * 会员浮球/宝箱/视频候选提取与限流判断共享工具。
 * 统一 AntMember 与 MemberNew 的浮球去重键优先级及金刚位列表解析逻辑。
 */
object MemberFloatingBallSupport {

    @JvmStatic
    fun isRateLimited(jo: JSONObject?, raw: String?): Boolean {
        if (jo != null && jo.optInt("error", 0) == 1009) {
            return true
        }
        return raw != null && (raw.contains("1009") || raw.contains("人气太旺"))
    }

    @JvmStatic
    fun extractCandidateKey(candidate: JSONObject?): String {
        if (candidate == null) return ""
        val data = candidate.optJSONObject("data")
        val effective = if (data != null && (data.has("currentTaskInfo") || data.has("playType") || data.has("bizNo"))) {
            data
        } else {
            candidate
        }
        val cur = effective.optJSONObject("currentTaskInfo")
        val nxt = effective.optJSONObject("nextTaskInfo")
        val vid = effective.optJSONObject("currentVideoTaskInfo") ?: effective.optJSONObject("videoTaskInfo")
        return sequenceOf(
            cur?.optString("bizNo"),
            vid?.optString("bizNo"),
            effective.optString("bizNo"),
            candidate.optString("bizNo"),
            nxt?.optString("bizNo")
        ).firstOrNull { !it.isNullOrBlank() }.orEmpty()
    }

    @JvmStatic
    fun collectCandidate(
        candidate: JSONObject?,
        target: MutableList<JSONObject>,
        seenKeys: MutableSet<String>
    ): Boolean {
        if (candidate == null) return false
        val key = extractCandidateKey(candidate)
        if (key.isNotEmpty() && seenKeys.add(key)) {
            target.add(candidate)
            return true
        }
        return false
    }

    @JvmStatic
    fun collectVajraCandidates(
        vajraJo: JSONObject?,
        target: MutableList<JSONObject>,
        seenKeys: MutableSet<String>
    ) {
        val infoList = vajraJo?.optJSONArray("infoList") ?: return
        for (i in 0 until infoList.length()) {
            val ballInfo = infoList.optJSONObject(i)?.optJSONObject("floatingBallInfo") ?: continue
            collectCandidate(ballInfo, target, seenKeys)
        }
    }

    /**
     * 按服务端字段解析浮球广告任务类型（对齐显式 adType / adTaskType / playType / openGuessPrice）。
     */
    @JvmStatic
    fun resolveAdType(
        rootJo: JSONObject?,
        dataJo: JSONObject?,
        activeTaskInfo: JSONObject?
    ): String {
        val explicit = sequenceOf(
            activeTaskInfo?.optString("adType"),
            activeTaskInfo?.optString("adTaskType"),
            dataJo?.optString("adType"),
            dataJo?.optString("adTaskType"),
            rootJo?.optString("adType"),
            rootJo?.optString("adTaskType")
        ).firstOrNull { !it.isNullOrBlank() }
        if (!explicit.isNullOrBlank()) return explicit.trim()
        val playType = dataJo?.optString("playType").orEmpty()
            .ifEmpty { rootJo?.optString("playType").orEmpty() }
        return when (playType.lowercase()) {
            "treasure" -> "AD_MIXED_TASK"
            "video" -> "AD_VIDEO_TASK"
            else -> if (dataJo?.optBoolean("openGuessPrice", false) == true ||
                rootJo?.optBoolean("openGuessPrice", false) == true
            ) {
                "AD_MIXED_TASK"
            } else {
                "AD_VIDEO_TASK"
            }
        }
    }
}
