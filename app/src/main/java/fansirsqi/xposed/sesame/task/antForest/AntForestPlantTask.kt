package fansirsqi.xposed.sesame.task.antForest

import fansirsqi.xposed.sesame.data.Status
import fansirsqi.xposed.sesame.task.TaskCommon
import fansirsqi.xposed.sesame.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

/**
 * 蚂蚁森林会员绿植浇水与浏览任务。
 */
internal object AntForestPlantTask {

    private const val TAG = "AntForest"

    suspend fun waterMemberPlant() {
        try {
            val firstRaw = AntForestRpcCall.memberForestSignin()
            if (firstRaw.isNullOrEmpty()) return
            var response = JSONObject(firstRaw)
            for (step in 1..50) {
                if (TaskCommon.IS_ENERGY_TIME || TaskCommon.IS_MODULE_SLEEP_TIME) break
                if (!response.optBoolean("success") || response.optString("resultCode") != "SUCCESS") {
                    Log.error(TAG, "绿植状态查询失败: $response")
                    break
                }
                val data = response.optJSONObject("resultData") ?: break
                if (data.optJSONObject("plantChannelResponse")?.optBoolean("access") != true) break
                val plant = data.optJSONObject("plantInfo") ?: break
                if (plant.optString("status") != "in_progress") break
                val info = plant.optJSONObject("plantInfoMap") ?: break
                val water = info.optJSONObject("WATER") ?: break
                val pot = info.optJSONObject("WATERING_POT") ?: break
                val ext = pot.optJSONObject("extInfo") ?: break
                val available = runCatching { JSONArray(ext.optString("availablePots").ifBlank { "[]" }) }.getOrNull() ?: JSONArray()
                val speeds = (0 until available.length()).map { available.optString(it) }
                val costPerWater = ext.optLong("costPerWater", 0L)
                val balance = water.optLong("value", 0L)
                val speed = when {
                    "five" in speeds && costPerWater > 0 && balance >= costPerWater * 5L -> "five"
                    "one" in speeds && costPerWater > 0 && balance >= costPerWater -> "one"
                    else -> break
                }
                val progress = info.optJSONObject("PLANT_PROGRESS_V2")?.optJSONObject("extInfo")
                val beforeTotal = progress?.optLong("totalWaterG", -1L) ?: -1L
                val beforeBar = progress?.optLong("currentBarProgressG", -1L) ?: -1L
                if (beforeTotal < 0L) {
                    Log.error(TAG, "绿植缺少累计浇水进度: $response")
                    break
                }
                val awardRaw = AntForestRpcCall.plantAward(speed)
                val awardJo = runCatching { JSONObject(awardRaw) }.getOrNull()
                if (awardJo == null || !awardJo.optBoolean("success") || awardJo.optString("resultCode") != "SUCCESS") {
                    Log.error(TAG, "绿植浇水失败(speed=$speed): $awardRaw")
                    break
                }
                delay(800)
                val nextRaw = AntForestRpcCall.memberForestSignin(water.optString("darwinVersion", "plant_black_v2"))
                if (nextRaw.isNullOrEmpty()) break
                response = runCatching { JSONObject(nextRaw) }.getOrNull() ?: break
                val afterInfo = response.optJSONObject("resultData")?.optJSONObject("plantInfo")?.optJSONObject("plantInfoMap")
                val afterProgress = afterInfo?.optJSONObject("PLANT_PROGRESS_V2")?.optJSONObject("extInfo")
                val afterTotal = afterProgress?.optLong("totalWaterG", -1L) ?: -1L
                val afterBalance = afterInfo?.optJSONObject("WATER")?.optLong("value", -1L) ?: -1L
                if (!response.optBoolean("success") || afterTotal <= beforeTotal || afterBalance < 0L || afterBalance >= balance) {
                    Log.error(TAG, "绿植浇水进度未确认 before=$beforeTotal/$balance raw=$nextRaw")
                    break
                }
                Log.forest("绿植浇水🌱累计${beforeTotal}→${afterTotal}，水滴${balance}→${afterBalance}，段进度${beforeBar}→${afterProgress?.optLong("currentBarProgressG")}")
            }
        } catch (t: Throwable) {
            if (t is CancellationException || t is InterruptedException) throw t
            Log.printStackTrace(TAG, "waterMemberPlant err:", t)
        }
    }

    suspend fun runMemberPlantTasks() {
        try {
            if (Status.hasFlagToday("forest::plantBrowseDone")) return
            val listRaw = AntForestRpcCall.queryPlantTaskList()
            if (listRaw.isNullOrEmpty()) return
            val listJo = runCatching { JSONObject(listRaw) }.getOrNull() ?: return
            if (!listJo.optBoolean("success") && listJo.optString("resultCode") != "SUCCESS") return
            val taskList = listJo.optJSONArray("taskList") ?: return
            var guangTask: JSONObject? = null
            for (i in 0 until taskList.length()) {
                val item = taskList.optJSONObject(i) ?: continue
                if (item.optString("taskCode") == "GUANG_TASK") {
                    guangTask = item
                    break
                }
            }
            if (guangTask == null) return
            if (guangTask.optBoolean("completed")) {
                Status.setFlagToday("forest::plantBrowseDone")
                return
            }

            val page2Raw = AntForestRpcCall.queryPlantFeeds(2)
            val page2Jo = runCatching { JSONObject(page2Raw) }.getOrNull() ?: return
            val items2 = page2Jo.optJSONArray("itemDTOList")
            if (items2 == null || items2.length() == 0) return

            delay(7_000L)
            AntForestRpcCall.queryPlantFeeds(3)
            delay(28_500L)

            val awardRaw = AntForestRpcCall.receivePlantTaskAward("GUANG_TASK")
            val awardJo = runCatching { JSONObject(awardRaw) }.getOrNull()
            if (awardJo == null || (!awardJo.optBoolean("success") && awardJo.optString("resultCode") != "SUCCESS")) {
                Log.error(TAG, "绿植浏览领奖失败: $awardRaw")
                return
            }
            delay(500)
            val checkRaw = AntForestRpcCall.queryPlantTaskList()
            val checkJo = runCatching { JSONObject(checkRaw) }.getOrNull()
            val checkList = checkJo?.optJSONArray("taskList")
            var confirmed = false
            if (checkList != null) {
                for (i in 0 until checkList.length()) {
                    val item = checkList.optJSONObject(i) ?: continue
                    if (item.optString("taskCode") == "GUANG_TASK" && item.optBoolean("completed")) {
                        confirmed = true
                        break
                    }
                }
            }
            if (confirmed) {
                Status.setFlagToday("forest::plantBrowseDone")
                Log.forest("绿植浏览🌱完成并已确认领奖")
            } else {
                Log.forest("绿植浏览🌱已提交领奖，等待状态刷新")
            }
        } catch (t: Throwable) {
            if (t is CancellationException || t is InterruptedException) throw t
            Log.printStackTrace(TAG, "runMemberPlantTasks err:", t)
        }
    }
}
