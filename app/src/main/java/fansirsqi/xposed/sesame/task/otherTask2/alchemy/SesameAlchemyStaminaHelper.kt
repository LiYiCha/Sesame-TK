package fansirsqi.xposed.sesame.task.otherTask2.alchemy

import fansirsqi.xposed.sesame.task.antMember.memberNew.MemberNewRpcCall

import android.net.Uri
import fansirsqi.xposed.sesame.task.common.GameCenterPlayRpcCall
import fansirsqi.xposed.sesame.util.GlobalThreadPools.sleepCompat
import fansirsqi.xposed.sesame.util.Log
import org.json.JSONArray
import org.json.JSONObject

/**
 * 芝麻炼金体力药水检查、游戏时长上报与恢复辅助类。
 */
internal class SesameAlchemyStaminaHelper(private val host: SesameAlchemy) {

    /** 检查背包并使用体力药水 */
    fun useStaminaFromBag(beforeStamina: Int? = null): Boolean {
        try {
            val itemsRes = MemberNewRpcCall.Zmxy.Alchemy.queryAvailableItems()
            val itemsJo = JSONObject(itemsRes)
            if (itemsJo.optBoolean("success")) {
                val data = itemsJo.optJSONObject("data") ?: return false
                val items = data.optJSONArray("items") ?: return false
                val beforeCount = countBottleItems(items)
                val nowMs = System.currentTimeMillis()
                for (i in 0 until items.length()) {
                    val item = items.optJSONObject(i) ?: continue
                    if (item.optString("itemType") != "BOTTLE") continue
                    val expireTime = item.optLong("expireTime", 0L)
                    if (expireTime > 0L && expireTime <= nowMs) continue
                    val itemId = item.optString("itemId")
                    if (itemId.isEmpty()) continue
                    val useRes = MemberNewRpcCall.Zmxy.Alchemy.useItem(itemId, "BOTTLE")
                    val useJo = JSONObject(useRes)
                    val isSuccess = (useJo.optBoolean("success") || useJo.optString("resultCode") == "SUCCESS" || useJo.optString("resultView") == "成功") &&
                            (useJo.optJSONObject("data")?.optBoolean("success", true) != false)
                    if (isSuccess) {
                        sleepCompat(1500)
                        if (!confirmBottleConsumedAndRecovered(itemId, beforeCount, beforeStamina)) {
                            Log.runtime(host.TAG, "体力药水使用后未确认恢复，停止继续消费")
                            return false
                        }
                        Log.other("芝麻炼金⚗️[使用体力药水成功]#恢复体力🚀")
                        return true
                    } else {
                        Log.runtime(host.TAG, "使用体力药水失败: ${useJo.optString("resultView")}")
                        sleepCompat(1000)
                    }
                }
            }
        } catch (e: Exception) {
            Log.error(host.TAG, "useStaminaFromBag: $e")
        }
        return false
    }

    private fun countBottleItems(items: JSONArray): Int {
        var total = 0
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            if (item.optString("itemType") == "BOTTLE") {
                total++
            }
        }
        return total
    }

    private fun confirmBottleConsumedAndRecovered(
        usedItemId: String,
        beforeCount: Int,
        beforeStamina: Int?
    ): Boolean {
        val afterItemsJo = runCatching {
            JSONObject(MemberNewRpcCall.Zmxy.Alchemy.queryAvailableItems())
        }.getOrNull() ?: return false
        if (!afterItemsJo.optBoolean("success")) return false
        val afterData = afterItemsJo.optJSONObject("data") ?: return false
        if (afterData.opt("success") == false) return false
        val afterItems = if (afterData.has("items")) {
            afterData.optJSONArray("items") ?: return false
        } else {
            JSONArray()
        }
        val afterCount = countBottleItems(afterItems)
        val stillExists = (0 until afterItems.length()).any { idx ->
            val it = afterItems.optJSONObject(idx)
            it?.optString("itemType") == "BOTTLE" && it.optString("itemId") == usedItemId
        }
        if (stillExists || afterCount >= beforeCount) {
            return false
        }

        val homeJo = runCatching {
            JSONObject(MemberNewRpcCall.Zmxy.Alchemy.alchemyQueryHome())
        }.getOrNull() ?: return false
        if (!homeJo.optBoolean("success")) return false
        val homeData = homeJo.optJSONObject("data") ?: return false
        if (homeData.optBoolean("staminaExhausted")) return false
        val afterStamina = homeData.optInt("staminaCurrent", -1)
        val staminaMax = homeData.optInt("staminaMax", -1)
        val staminaRecovered = when {
            homeData.optString("staminaVersion") == "V2" -> homeData.optString("staminaStatus") == "ACCELERATED"
            afterStamina < 0 -> false
            beforeStamina != null -> afterStamina > beforeStamina || (staminaMax > 0 && afterStamina >= staminaMax)
            else -> afterStamina > 0
        }
        return staminaRecovered
    }

    /** 若为小游戏或时长类任务，上报游戏时长并等待满足时长 */
    fun reportGameDurationIfNeeded(task: JSONObject, taskTitle: String) {
        var gameContract = GameCenterPlayRpcCall.resolveContract(task)
        if (gameContract == null) {
            val isPassOrConversionTask = taskTitle.contains("通关") || taskTitle.contains("通过") ||
                taskTitle.contains("充值") || taskTitle.contains("首充")
            val parsedDuration = if (isPassOrConversionTask) null else listOf(
                taskTitle,
                task.optString("subTitle"),
                task.optString("subtitle"),
                task.optString("taskDesc"),
                task.optString("desc"),
            ).firstNotNullOfOrNull { GameCenterPlayRpcCall.parseDurationSeconds(it) }
            val isGameTask = !isPassOrConversionTask &&
                (taskTitle.contains("玩") || taskTitle.contains("游戏")) &&
                (parsedDuration != null || taskTitle.contains("秒") || taskTitle.contains("分钟"))
            if (isGameTask) {
                val playTime = parsedDuration ?: 30
                val actionUrl = task.optString("actionUrl")
                val targetUrl = task.optString("targetUrl")
                val gameAppId = sequenceOf(
                    task.optString("appId"),
                    task.optString("gameAppId"),
                    task.optString("game_id"),
                    runCatching { Uri.parse(actionUrl).getQueryParameter("appId") }.getOrNull(),
                    runCatching { Uri.parse(actionUrl).getQueryParameter("gameAppId") }.getOrNull(),
                    runCatching { Uri.parse(actionUrl).getQueryParameter("game_id") }.getOrNull(),
                    runCatching { Uri.parse(targetUrl).getQueryParameter("appId") }.getOrNull(),
                    runCatching { Uri.parse(targetUrl).getQueryParameter("gameAppId") }.getOrNull(),
                    runCatching { Uri.parse(targetUrl).getQueryParameter("game_id") }.getOrNull(),
                ).firstOrNull { !it.isNullOrBlank() }.orEmpty()

                val source = sequenceOf(
                    task.optString("source"),
                    task.optString("chInfo"),
                    task.optString("oriChInfo"),
                    runCatching { Uri.parse(actionUrl).getQueryParameter("source") }.getOrNull(),
                    runCatching { Uri.parse(actionUrl).getQueryParameter("chInfo") }.getOrNull(),
                    runCatching { Uri.parse(targetUrl).getQueryParameter("source") }.getOrNull(),
                ).firstOrNull { !it.isNullOrBlank() } ?: "zfbhy_mc_wkenoz66"

                if (gameAppId.isNotBlank()) {
                    gameContract = GameCenterPlayRpcCall.Contract(gameAppId, playTime, source)
                }
            }
        }

        if (gameContract != null) {
            Log.other(host.TAG, "芝麻炼金⚗️[上报游戏时长]#$taskTitle 时长: ${gameContract.playTime}秒, appId: ${gameContract.gameAppId}")
            try {
                val ack = GameCenterPlayRpcCall.submitForAck(gameContract)
                if (ack.accepted) {
                    Log.other(host.TAG, "芝麻炼金⚗️[时长上报已接受]#$taskTitle")
                }
            } catch (e: Throwable) {
                Log.error(host.TAG, "芝麻炼金⚗️上报游戏时长失败: $e")
            }
            val waitSeconds = (gameContract.playTime + 1).coerceAtLeast(31)
            Log.runtime(host.TAG, "芝麻炼金⚗️等待${waitSeconds}秒以满足游戏时长校验[$taskTitle]...")
            sleepCompat(waitSeconds * 1000L)
        }
    }

    /**
     * 确保拥有体力：
     * 1. 优先使用背包中现有的体力药水
     * 2. 若背包无药水且有配额，做任务获取体力药水并使用
     */
    fun ensureStamina(hasBottleQuota: Boolean = true, beforeStamina: Int? = null): Boolean {
        try {
            // 1. 先检查背包现有药水
            if (useStaminaFromBag(beforeStamina)) {
                return true
            }

            // 2. 如果背包无药水，检查是否有兑换药水配额（退出原因由调用方记录）
            if (!hasBottleQuota) {
                return false
            }

            val listRes = MemberNewRpcCall.Zmxy.Alchemy.queryListV3()
            val listJo = JSONObject(listRes)
            if (!listJo.optBoolean("success")) {
                Log.error(host.TAG, "queryListV3 失败: $listRes")
                return false
            }

            val data = listJo.optJSONObject("data") ?: return false
            val toCompleteVOS = data.optJSONArray("toCompleteVOS") ?: return false

            for (i in 0 until toCompleteVOS.length()) {
                val task = toCompleteVOS.optJSONObject(i) ?: continue
                val bizType = task.optString("bizType")
                val title = task.optString("title")
                val templateId = task.optString("templateId")

                if (host.skipTaskList.contains(title)) continue
                if (task.optBoolean("shareAssist", false)) continue

                if (bizType == "LIFE_RECORD") {
                    val recordId = host.joinActivity(templateId, title)
                    if (recordId.isEmpty()) continue

                    reportGameDurationIfNeeded(task, title)
                    sleepCompat(9000 + (Math.random() * 1000).toLong())
                    host.feedbackTask(templateId, "BOTTLE")
                    sleepCompat(6000 + (Math.random() * 1000).toLong())
                    val (pushSuccess, pushErr) = host.pushActivity(recordId, title)
                    if (pushSuccess) {
                        host.handleTaskSuccess(title)
                        sleepCompat(1500)
                        if (useStaminaFromBag(beforeStamina)) {
                            return true
                        }
                    } else {
                        host.handleTaskFailure(title, pushErr)
                    }
                }
            }
        } catch (e: Exception) {
            Log.error(host.TAG, "ensureStamina: $e")
        }
        return false
    }
}
