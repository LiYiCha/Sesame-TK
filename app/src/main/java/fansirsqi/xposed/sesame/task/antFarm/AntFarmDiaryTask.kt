package fansirsqi.xposed.sesame.task.antFarm

import fansirsqi.xposed.sesame.task.antFarm.AntFarm.collectChickenDiaryType
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.ResChecker
import fansirsqi.xposed.sesame.util.StringUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.time.LocalDate
import java.time.YearMonth

/**
 * 蚂蚁庄园小鸡日记子任务（贴贴小鸡与点赞日记）。
 */
internal object AntFarmDiaryTask {

    private const val TAG = "AntFarm"

    suspend fun run(diaryTietieEnabled: Boolean, collectMode: Int) {
        if (diaryTietieEnabled) {
            diaryTietze("")
        }

        var dateStr: String? = null
        var yearMonth = YearMonth.now()
        var previous = false
        try {
            if (collectMode >= collectChickenDiaryType.ONCE) {
                delay(300)
                dateStr = collectChickenDiary("")
            }
            if (collectMode >= collectChickenDiaryType.MONTH) {
                if (dateStr == null) {
                    Log.error(TAG, "小鸡日记点赞-dateStr为空，使用当前日期")
                } else {
                    yearMonth = YearMonth.from(LocalDate.parse(dateStr))
                }
                delay(300)
                previous = queryChickenDiaryList(yearMonth.toString()) { queryDayStr ->
                    collectChickenDiary(queryDayStr)
                }
            }
            if (collectMode >= collectChickenDiaryType.ALL) {
                while (previous) {
                    delay(300)
                    yearMonth = yearMonth.minusMonths(1)
                    previous = queryChickenDiaryList(yearMonth.toString()) { queryDayStr ->
                        collectChickenDiary(queryDayStr)
                    }
                }
            }
        } catch (e: CancellationException) {
            Log.runtime(TAG, "doChickenDiary 协程被取消")
            throw e
        } catch (e: Exception) {
            Log.printStackTrace(TAG, "doChickenDiary err:", e)
        }
    }

    private fun diaryTietze(queryDayStr: String?) {
        val diaryDateStr: String?
        try {
            var jo = JSONObject(AntFarmRpcCall.queryChickenDiary(queryDayStr))
            if (ResChecker.checkRes("$TAG[queryChickenDiary]", jo)) {
                val data = jo.getJSONObject("data")
                val chickenDiary = data.getJSONObject("chickenDiary")
                diaryDateStr = chickenDiary.getString("diaryDateStr")
                if (data.has("hasTietie") && !data.optBoolean("hasTietie", true)) {
                    jo = JSONObject(AntFarmRpcCall.diaryTietie(diaryDateStr, "NEW"))
                    if (ResChecker.checkRes("$TAG[diaryTietie]", jo)) {
                        val prizeType = jo.getString("prizeType")
                        val prizeNum = jo.optInt("prizeNum", 0)
                        Log.farm("[$diaryDateStr]贴贴小鸡💞[$prizeType*$prizeNum]")
                    } else {
                        Log.runtime(TAG, "贴贴小鸡失败:")
                        Log.runtime(jo.getString("memo"), jo.toString())
                    }
                    if (!chickenDiary.has("statisticsList")) return
                    val statisticsList = chickenDiary.getJSONArray("statisticsList")
                    if (statisticsList.length() > 0) {
                        for (i in 0..<statisticsList.length()) {
                            val tietieStatus = statisticsList.getJSONObject(i)
                            val tietieRoleId = tietieStatus.getString("tietieRoleId")
                            jo = JSONObject(AntFarmRpcCall.diaryTietie(diaryDateStr, tietieRoleId))
                            if (ResChecker.checkRes("$TAG[diaryTietieList]", jo)) {
                                val prizeType = jo.getString("prizeType")
                                val prizeNum = jo.optInt("prizeNum", 0)
                                Log.farm("[$diaryDateStr]贴贴小鸡💞[$prizeType*$prizeNum]")
                            } else {
                                Log.runtime(TAG, "贴贴小鸡失败:")
                                Log.runtime(jo.getString("memo"), jo.toString())
                            }
                        }
                    }
                }
            } else {
                Log.runtime(TAG, "贴贴小鸡-获取小鸡日记详情 err:")
                Log.runtime(jo.getString("resultDesc"), jo.toString())
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "queryChickenDiary err:", t)
        }
    }

    private fun collectChickenDiary(queryDayStr: String?): String? {
        var diaryDateStr: String? = null
        try {
            var jo = JSONObject(AntFarmRpcCall.queryChickenDiary(queryDayStr))
            if (ResChecker.checkRes("$TAG[queryDiaryCollect]", jo)) {
                val data = jo.getJSONObject("data")
                val chickenDiary = data.getJSONObject("chickenDiary")
                diaryDateStr = chickenDiary.getString("diaryDateStr")
                if (!chickenDiary.optBoolean("collectStatus", true)) {
                    val diaryId = chickenDiary.getString("diaryId")
                    jo = JSONObject(AntFarmRpcCall.collectChickenDiary(diaryId))
                    if (jo.optBoolean("success", true)) {
                        Log.farm("[$diaryDateStr]点赞小鸡日记💞成功")
                    }
                }
            } else {
                Log.runtime(TAG, "日记点赞-获取小鸡日记详情 err:")
                Log.runtime(jo.getString("resultDesc"), jo.toString())
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "queryChickenDiary err:", t)
        }
        return diaryDateStr
    }

    private suspend fun queryChickenDiaryList(
        queryMonthStr: String?,
        onDay: (String?) -> String?
    ): Boolean {
        var hasPreviousMore = false
        try {
            var jo: JSONObject?
            jo = if (StringUtil.isEmpty(queryMonthStr)) {
                JSONObject(AntFarmRpcCall.queryChickenDiaryList())
            } else {
                JSONObject(AntFarmRpcCall.queryChickenDiaryList(queryMonthStr))
            }
            if (ResChecker.checkRes("$TAG[diaryList]", jo)) {
                jo = jo.getJSONObject("data")
                hasPreviousMore = jo.optBoolean("hasPreviousMore", false)
                val chickenDiaryBriefList = jo.optJSONArray("chickenDiaryBriefList")
                if (chickenDiaryBriefList != null && chickenDiaryBriefList.length() > 0) {
                    for (i in chickenDiaryBriefList.length() - 1 downTo 0) {
                        jo = chickenDiaryBriefList.getJSONObject(i)
                        if (!jo.optBoolean("read", true) || !jo.optBoolean("collectStatus")) {
                            val dateStr = jo.getString("dateStr")
                            onDay(dateStr)
                            delay(300)
                        }
                    }
                }
            } else {
                Log.runtime(jo.getString("resultDesc"), jo.toString())
            }
        } catch (e: CancellationException) {
            Log.runtime(TAG, "queryChickenDiaryList 协程被取消")
            throw e
        } catch (t: Throwable) {
            hasPreviousMore = false
            Log.printStackTrace(TAG, "queryChickenDiaryList err:", t)
        }
        return hasPreviousMore
    }
}
