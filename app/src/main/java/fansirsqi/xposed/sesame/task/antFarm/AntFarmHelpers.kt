package fansirsqi.xposed.sesame.task.antFarm

import fansirsqi.xposed.sesame.task.antFarm.AntFarm.AnimalFeedStatus
import org.json.JSONObject

/**
 * 蚂蚁庄园无状态状态映射与奖励解析工具。
 */
internal object AntFarmHelpers {

    fun toFeedStatusName(status: String?): String = when (status) {
        AnimalFeedStatus.HUNGRY.name -> "饥饿"
        AnimalFeedStatus.EATING.name -> "进食中"
        AnimalFeedStatus.SLEEPY.name -> "睡觉中"
        else -> status ?: "未知"
    }

    fun parseGameAward(jo: JSONObject): String {
        val award = StringBuilder()
        val awardInfos = jo.optJSONArray("awardInfos")
        if (awardInfos != null) {
            for (i in 0 until awardInfos.length()) {
                val info = awardInfos.optJSONObject(i) ?: continue
                if (award.isNotEmpty()) award.append(",")
                award.append(info.optString("awardName")).append("*").append(info.optInt("awardCount"))
            }
        }
        val foodCount = jo.optString("receiveFoodCount", "")
        if (foodCount.isNotEmpty()) {
            if (award.isNotEmpty()) award.append(";")
            award.append("饲料*").append(foodCount)
        }
        return award.toString()
    }
}
