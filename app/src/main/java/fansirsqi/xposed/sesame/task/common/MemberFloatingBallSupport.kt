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
}
