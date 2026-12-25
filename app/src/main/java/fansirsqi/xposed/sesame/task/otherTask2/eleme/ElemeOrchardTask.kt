package fansirsqi.xposed.sesame.task.otherTask2.eleme

import fansirsqi.xposed.sesame.util.Log
import org.json.JSONArray
import org.json.JSONObject

/**
 * 饿了么果园独立任务：
 * 1. 查询果园主页（获取水滴余额、roleId）
 * 2. 每日签到 + 明日水滴领取
 * 3. 果园任务（PAGEVIEW 浏览打点 + TIMESIGNIN 餐点水滴领奖；跳过 ORDER/P2P/THIRD）
 * 4. 自动浇水（按保留水滴阈值控制，支持触发进度阶段奖励领取）
 */
object ElemeOrchardTask {
    private const val TAG = "饿了么"
    private const val SUB_TAG = "[果园]"
    private const val WATER_COST_PER_ACTION = 10
    private const val MAX_WATER_TIMES_PER_RUN = 50

    private data class OrchardContext(
        val roleId: String,
        var waterBalance: Int
    )

    @JvmOverloads
    fun handle(preValidatedCookie: String? = null) {
        val cookie = preValidatedCookie?.takeIf { it.isNotEmpty() }
            ?: ElemeAuth.resolveValidatedCookie(SUB_TAG)
            ?: return
        val initialCtx = queryOrchardContext(cookie) ?: return
        val initialWater = initialCtx.waterBalance

        handleSignIn(cookie)
        handleFutureWater(cookie)
        handleOrchardMissions(cookie)

        val latestCtx = queryOrchardContext(cookie) ?: initialCtx
        val beforeWater = latestCtx.waterBalance

        if (ElemeTask.elemeOrchardWater.value) {
            val wateredCount = handleWatering(cookie, latestCtx)
            if (wateredCount > 0) {
                val finalWater = queryOrchardContext(cookie)?.waterBalance ?: latestCtx.waterBalance
                Log.other(TAG, "$SUB_TAG 💧 浇水 $wateredCount 次 | 水滴: 原始 ${initialWater}g → 浇水前 ${beforeWater}g → 当前 ${finalWater}g")
            } else {
                Log.other(TAG, "$SUB_TAG 💧 未触发浇水 | 水滴: 原始 ${initialWater}g → 当前 ${beforeWater}g")
            }
        } else {
            Log.other(TAG, "$SUB_TAG 💧 水滴: 原始 ${initialWater}g → 当前 ${beforeWater}g")
        }
    }

    private fun queryOrchardContext(cookie: String): OrchardContext? {
        val res = ElemeOrchardRpcCall.queryIndexBatch(cookie)
        if (!res.isSuccess) {
            Log.other(TAG, "$SUB_TAG ❌ 主页查询失败: ${res.errorMsg} | ${res.rawJson}")
            return null
        }
        val dataRoot = res.data ?: return null
        val blockMap = dataRoot.optJSONObject("data")?.optJSONObject("603040_6723057310")
            ?.optJSONObject("blockData") ?: run {
            Log.other(TAG, "$SUB_TAG ⚠️ 主页返回缺少 blockData: ${res.rawJson}")
            return null
        }

        // 解析水滴数量（templateId=462）
        var water = 0
        val assetsData = blockMap.optJSONObject("assets")?.optJSONArray("tagData")
        if (assetsData != null) {
            for (i in 0 until assetsData.length()) {
                val totalProps = assetsData.optJSONObject(i)?.optJSONArray("totalProps") ?: continue
                for (j in 0 until totalProps.length()) {
                    val prop = totalProps.optJSONObject(j) ?: continue
                    if (prop.optString("templateId") == ElemeOrchardRpcCall.PROP_TEMPLATE_WATER) {
                        water = prop.optString("value").toIntOrNull() ?: 0
                        break
                    }
                }
            }
        }

        // 解析 roleId 与待领取的阶段奖励
        var roleId = ""
        val roleData = blockMap.optJSONObject("role")?.optJSONArray("tagData")
        if (roleData != null && roleData.length() > 0) {
            val resultArr = roleData.optJSONObject(0)?.optJSONArray("result")
            val firstRoleObj = resultArr?.optJSONObject(0)?.optJSONArray("roleInfoDtoList")?.optJSONObject(0)
            roleId = firstRoleObj?.optJSONObject("roleBaseInfoDto")?.optString("roleId").orEmpty()
            val showObj = firstRoleObj?.optJSONObject("processRewardDTO")?.optJSONObject("processRewardShow")
            if (roleId.isNotEmpty() && showObj != null && showObj.optBoolean("openFlag", false)) {
                val pendingRewardId = showObj.optString("rewardId")
                if (pendingRewardId.isNotEmpty()) {
                    val prRes = ElemeOrchardRpcCall.receiveProcessReward(cookie, roleId, pendingRewardId)
                    if (prRes.isSuccess) {
                        val (rewardDesc, gainedWater) = parseProcessRewardSummary(prRes.data)
                        water += gainedWater
                        val detail = if (rewardDesc.isNotEmpty()) "$rewardDesc " else ""
                        Log.other(TAG, "$SUB_TAG 🎁 领取已有浇水进度奖励成功: ${detail}(rewardId=$pendingRewardId)")
                    }
                }
            }
        }

        if (roleId.isEmpty()) {
            Log.other(TAG, "$SUB_TAG ⚠️ 未解析到果园 roleId，请先手动进入一次果园初始化")
            return null
        }
        Log.runtime(TAG, "$SUB_TAG 主页状态: roleId=$roleId, 当前水滴=${water}g")
        return OrchardContext(roleId = roleId, waterBalance = water)
    }

    private fun handleSignIn(cookie: String) {
        if (Thread.currentThread().isInterrupted) return
        val res = ElemeOrchardRpcCall.querySignInfo(cookie)
        if (!res.isSuccess) {
            Log.other(TAG, "$SUB_TAG ⚠️ 查询签到失败: ${res.errorMsg} | ${res.rawJson}")
            return
        }
        val signData = res.data?.optJSONObject("data") ?: return
        val prizeList = signData.optJSONArray("signInPrizeList") ?: return
        for (i in 0 until prizeList.length()) {
            val dayObj = prizeList.optJSONObject(i) ?: continue
            val isToday = dayObj.optInt("today", 0) == 1 || dayObj.optBoolean("today", false)
            if (!isToday) continue
            val signInDate = dayObj.optString("date")
            val dayNo = dayObj.optString("dayNo")
            val daySignedIn = dayObj.optBoolean("signIn", signData.optBoolean("signIn", false))
            val awardInfo = dayObj.optJSONObject("ext")?.optJSONArray("awardInfo") ?: continue

            val claimedSummaries = mutableListOf<String>()
            val claimedIds = mutableListOf<String>()
            val statusList = mutableListOf<String>()
            var lastRespJson: JSONObject? = null
            for (j in 0 until awardInfo.length()) {
                val award = awardInfo.optJSONObject(j) ?: continue
                val prizeNumId = award.optString("prizeNumId")
                val status = award.optString("status")
                statusList.add("$prizeNumId:$status")
                if (status == "TODO_RECEIVE") {
                    if (prizeNumId.isEmpty()) continue
                    val recRes = ElemeOrchardRpcCall.receiveSignInAward(cookie, prizeNumId, signInDate)
                    lastRespJson = recRes.rawJson
                    val innerSuccess = recRes.data?.optJSONObject("data")?.opt("success") != false
                    if (recRes.isSuccess && innerSuccess) {
                        val rewardDesc = parseSignInRewardSummary(recRes.data)
                        claimedIds.add(prizeNumId)
                        claimedSummaries.add(if (rewardDesc.isNotEmpty()) rewardDesc else "prizeNumId=$prizeNumId")
                    } else {
                        Log.other(TAG, "$SUB_TAG ⚠️ 签到领奖失败 (prizeNumId=$prizeNumId): ${recRes.errorMsg} | ${recRes.rawJson}")
                    }
                }
            }

            if (claimedIds.isNotEmpty()) {
                sleepInterruptibly(300L)
                val verifyRes = ElemeOrchardRpcCall.querySignInfo(cookie)
                val summaryText = claimedSummaries.joinToString("、")
                if (!verifyRes.isSuccess) {
                    Log.other(TAG, "$SUB_TAG ✅ 每日签到领奖成功 [第${dayNo}天]: $summaryText (状态回查失败: ${verifyRes.errorMsg})")
                } else {
                    val verifiedStatuses = extractTodaySignAwardStatuses(verifyRes.data)
                    val allConfirmed = verifiedStatuses.isNotEmpty() && claimedIds.all { id ->
                        val st = verifiedStatuses[id].orEmpty()
                        st == "HAS_RECIVE" || st == "HAS_RECEIVE" || st == "RECEIVED"
                    }
                    if (allConfirmed) {
                        Log.other(TAG, "$SUB_TAG ✅ 每日签到领奖成功 [第${dayNo}天]: $summaryText")
                    } else {
                        Log.other(
                            TAG,
                            "$SUB_TAG ⚠️ 每日签到领奖返回成功但回查状态未确认 [第${dayNo}天]: $summaryText | 回查=${verifiedStatuses.ifEmpty { statusList }} | 末次响应=$lastRespJson"
                        )
                    }
                }
            } else if (!daySignedIn) {
                Log.other(TAG, "$SUB_TAG ⚠️ 今日尚未签到，无法自动领取 [第${dayNo}天 $signInDate] ($statusList)")
            } else {
                Log.runtime(TAG, "$SUB_TAG 今日签到奖励已领完 [第${dayNo}天] ($statusList)")
            }
        }
    }

    private fun extractTodaySignAwardStatuses(resData: JSONObject?): Map<String, String> {
        val signData = resData?.optJSONObject("data") ?: return emptyMap()
        val prizeList = signData.optJSONArray("signInPrizeList") ?: return emptyMap()
        val map = linkedMapOf<String, String>()
        for (i in 0 until prizeList.length()) {
            val dayObj = prizeList.optJSONObject(i) ?: continue
            val isToday = dayObj.optInt("today", 0) == 1 || dayObj.optBoolean("today", false)
            if (!isToday) continue
            val awardInfo = dayObj.optJSONObject("ext")?.optJSONArray("awardInfo") ?: continue
            for (j in 0 until awardInfo.length()) {
                val award = awardInfo.optJSONObject(j) ?: continue
                val id = award.optString("prizeNumId")
                if (id.isNotEmpty()) map[id] = award.optString("status")
            }
        }
        return map
    }

    private fun parseSignInRewardSummary(resData: JSONObject?): String {
        val inner = resData?.optJSONObject("data") ?: return ""
        val stageRewards = inner.optJSONArray("stageReward")
        if (stageRewards != null && stageRewards.length() > 0) {
            val parts = mutableListOf<String>()
            for (i in 0 until stageRewards.length()) {
                val item = stageRewards.optJSONObject(i) ?: continue
                val title = item.optJSONObject("rightMaterialInfoDTO")?.optString("title").orEmpty()
                val valStr = item.optString("prizeValue")
                val label = title.ifBlank { if (valStr.isNotEmpty()) "${valStr}g水滴" else "" }
                if (label.isNotEmpty()) parts.add(label)
            }
            if (parts.isNotEmpty()) return parts.joinToString("+")
        }
        val upp = inner.optJSONObject("ext")?.optJSONArray("uppSendResult")
        if (upp != null && upp.length() > 0) {
            val parts = mutableListOf<String>()
            for (i in 0 until upp.length()) {
                val item = upp.optJSONObject(i) ?: continue
                val title = item.optJSONObject("materialInfo")?.optString("title").orEmpty()
                if (title.isNotEmpty()) parts.add(title)
            }
            if (parts.isNotEmpty()) return parts.joinToString("+")
        }
        return ""
    }

    private fun handleFutureWater(cookie: String) {
        if (Thread.currentThread().isInterrupted) return
        val res = ElemeOrchardRpcCall.queryFutureWater(cookie)
        if (!res.isSuccess) {
            Log.other(TAG, "$SUB_TAG ⚠️ 查询明日水滴失败: ${res.errorMsg} | ${res.rawJson}")
            return
        }
        val d = res.data?.optJSONObject("data") ?: return
        if (d.optBoolean("canReceive", false)) {
            val recRes = ElemeOrchardRpcCall.receiveFutureWater(cookie)
            if (recRes.isSuccess) {
                val received = recRes.data?.optJSONObject("data")?.optInt("receiveWater", 0) ?: 0
                Log.other(TAG, "$SUB_TAG ✅ 领取明日水滴: +${received}g")
            } else {
                Log.other(TAG, "$SUB_TAG ⚠️ 领取明日水滴失败: ${recRes.errorMsg} | ${recRes.rawJson}")
            }
        }
    }

    private fun handleOrchardMissions(cookie: String) {
        if (Thread.currentThread().isInterrupted) return
        val firstRes = ElemeOrchardRpcCall.queryOrchardTasks(cookie)
        if (!firstRes.isSuccess) {
            Log.other(TAG, "$SUB_TAG ⚠️ 查询果园任务失败: ${firstRes.errorMsg} | ${firstRes.rawJson}")
            return
        }
        val firstTasks = extractMissionList(firstRes.data)
        if (firstTasks.length() == 0) return

        var didPageView = false
        for (i in 0 until firstTasks.length()) {
            if (Thread.currentThread().isInterrupted) return
            val task = firstTasks.optJSONObject(i) ?: continue
            val actionType = task.optJSONObject("actionConfig")?.optString("actionType").orEmpty()
            val missionId = task.optString("missionDefId").ifEmpty { task.optString("missionId") }
            val missionXId = task.optString("missionXId")
            val title = resolveTaskTitle(task, missionId)
            if (missionId.isEmpty()) continue
            if (actionType == "ORDER" || actionType == "P2P" || actionType == "THIRD") continue

            // 若已有可领取奖励（如已完成未领奖的 PAGEVIEW 或已到点的 TIMESIGNIN），先直接领奖
            if (LuckyStarRpcCall.isTaskRewardable(task)) {
                claimTaskStages(cookie, task, title)
                continue
            }

            val status = task.optString("status")
            if (status == "FINISH" || status == "FINISHED") continue

            when (actionType) {
                "PAGEVIEW" -> {
                    val costSec = task.optInt("costTime", 5).coerceIn(1, 15)
                    val pvRes = ElemeOrchardRpcCall.reportOrchardPageView(cookie, missionId, missionXId, costSec.toString())
                    if (pvRes.isSuccess) {
                        didPageView = true
                        Log.runtime(TAG, "$SUB_TAG 浏览打点成功: $title")
                    } else {
                        Log.other(TAG, "$SUB_TAG ⚠️ 浏览打点失败 [$title]: ${pvRes.errorMsg} | ${pvRes.rawJson}")
                    }
                    sleepInterruptibly(800L)
                }
                "TIMESIGNIN" -> {
                    if (!isWithinTimeSignInWindow(task)) continue
                    val instanceId = task.optString("instanceId")
                    val recRes = ElemeOrchardRpcCall.receiveOrchardTaskPrize(cookie, missionId, missionXId, instanceId)
                    if (recRes.isSuccess) {
                        Log.other(TAG, "$SUB_TAG ✅ 餐点领水滴成功: $title")
                    } else {
                        Log.runtime(TAG, "$SUB_TAG 餐点领水滴未可领 [$title]: ${recRes.errorMsg}")
                    }
                }
            }
        }

        if (didPageView && !Thread.currentThread().isInterrupted) {
            sleepInterruptibly(2500L)
            val secondRes = ElemeOrchardRpcCall.queryOrchardTasks(cookie)
            if (!secondRes.isSuccess) {
                Log.other(TAG, "$SUB_TAG ⚠️ 重查果园任务失败: ${secondRes.errorMsg} | ${secondRes.rawJson}")
                return
            }
            val secondTasks = extractMissionList(secondRes.data)
            for (i in 0 until secondTasks.length()) {
                if (Thread.currentThread().isInterrupted) return
                val task = secondTasks.optJSONObject(i) ?: continue
                val actionType = task.optJSONObject("actionConfig")?.optString("actionType").orEmpty()
                if (actionType != "PAGEVIEW") continue
                val missionId = task.optString("missionDefId").ifEmpty { task.optString("missionId") }
                val title = resolveTaskTitle(task, missionId)
                if (LuckyStarRpcCall.isTaskRewardable(task)) {
                    claimTaskStages(cookie, task, title)
                    sleepInterruptibly(500L)
                }
            }
        }
    }

    private fun resolveTaskTitle(task: JSONObject, fallback: String): String {
        val showTitle = if (task.isNull("showTitle")) "" else task.optString("showTitle")
        if (showTitle.isNotBlank()) return showTitle
        val extVal = task.optJSONObject("ext")?.optJSONObject("extValue")
        val extTitle = extVal?.optString("taskTitle").orEmpty().ifBlank { extVal?.optString("taskDesc").orEmpty() }
        return extTitle.ifBlank { fallback }
    }

    private fun isWithinTimeSignInWindow(task: JSONObject): Boolean {
        val validList = task.optJSONObject("actionConfig")
            ?.optJSONObject("actionValue")
            ?.optJSONArray("validTimeList")
            ?: return true
        if (validList.length() == 0) return true
        val cal = java.util.Calendar.getInstance()
        val nowMinutes = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)
        for (i in 0 until validList.length()) {
            val range = validList.optString(i)
            val parts = range.split("-")
            if (parts.size != 2) continue
            val start = parseMinutesOfDay(parts[0]) ?: continue
            val end = parseMinutesOfDay(parts[1]) ?: continue
            if (nowMinutes in start..end) return true
        }
        return false
    }

    private fun parseMinutesOfDay(hhmm: String): Int? {
        val parts = hhmm.trim().split(":")
        if (parts.size != 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        return h * 60 + m
    }

    private fun claimTaskStages(cookie: String, task: JSONObject, title: String) {
        val missionId = task.optString("missionDefId").ifEmpty { task.optString("missionId") }
        if (missionId.isEmpty()) return
        val missionXId = task.optString("missionXId")
        val instanceId = task.optString("instanceId")
        val collectionId = task.optString("missionCollectionId")
            .ifEmpty { task.optString("missionCollectId", ElemeOrchardRpcCall.COLLECTION_ID_ORCHARD) }
        val stages = LuckyStarRpcCall.getRewardStages(task)
        val targets: List<JSONObject?> = if (stages.isNotEmpty()) stages else listOf(null)
        for (stage in targets) {
            if (Thread.currentThread().isInterrupted) return
            val count = stage?.optInt("stageCount", 0)?.takeIf { it > 0 }
                ?: task.optJSONObject("actionConfig")?.optJSONObject("actionValue")?.optInt("finalStageCount", 0)?.takeIf { it > 0 }
                ?: 1
            val stageSum = if (stage != null && stage.has("stageSum")) stage.opt("stageSum") else null
            val recRes = ElemeOrchardRpcCall.receiveOrchardTaskPrize(
                cookie = cookie,
                missionId = missionId,
                missionXId = missionXId,
                instanceId = instanceId,
                count = count,
                collectionId = collectionId,
                stageSum = stageSum
            )
            if (recRes.isSuccess) {
                Log.other(TAG, "$SUB_TAG ✅ 领取任务奖励成功: $title")
            } else {
                Log.runtime(TAG, "$SUB_TAG 任务领奖结果 [$title]: ${recRes.errorMsg}")
            }
        }
    }

    private fun handleWatering(cookie: String, ctx: OrchardContext): Int {
        val keepWater = (ElemeTask.elemeOrchardKeepWater.value ?: 0).coerceAtLeast(0)
        var wateredCount = 0
        while (wateredCount < MAX_WATER_TIMES_PER_RUN && !Thread.currentThread().isInterrupted) {
            if (ctx.waterBalance - WATER_COST_PER_ACTION < keepWater) {
                Log.runtime(TAG, "$SUB_TAG 当前水滴 ${ctx.waterBalance}g，按保留阈值 ${keepWater}g 停止浇水")
                break
            }
            val res = ElemeOrchardRpcCall.useWaterProp(cookie, ctx.roleId)
            if (!res.isSuccess) {
                Log.other(TAG, "$SUB_TAG ⚠️ 浇水失败: ${res.errorMsg} | ${res.rawJson}")
                break
            }
            wateredCount++
            ctx.waterBalance -= WATER_COST_PER_ACTION

            // 若返回浇水阶段进度奖励（data.roleInfoDTO.processRewardDTO.processRewardShow），尝试领取
            val respData = res.data?.optJSONObject("data")
            val rewardShow = respData?.optJSONObject("roleInfoDTO")
                ?.optJSONObject("processRewardDTO")
                ?.optJSONObject("processRewardShow")
            val rewardId = if (rewardShow?.optBoolean("openFlag", false) == true) {
                rewardShow.optString("rewardId")
            } else {
                ""
            }
            if (rewardId.isNotEmpty()) {
                val prRes = ElemeOrchardRpcCall.receiveProcessReward(cookie, ctx.roleId, rewardId)
                if (prRes.isSuccess) {
                    val (rewardDesc, gainedWater) = parseProcessRewardSummary(prRes.data)
                    ctx.waterBalance += gainedWater
                    val detail = if (rewardDesc.isNotEmpty()) "$rewardDesc " else ""
                    Log.other(TAG, "$SUB_TAG 🎁 领取浇水进度奖励成功: ${detail}(rewardId=$rewardId)")
                } else {
                    Log.other(TAG, "$SUB_TAG ⚠️ 浇水进度领奖失败: ${prRes.errorMsg} | ${prRes.rawJson}")
                }
            }
            sleepInterruptibly(600L)
        }
        return wateredCount
    }

    private fun parseProcessRewardSummary(resData: JSONObject?): Pair<String, Int> {
        val rightSendList = resData?.optJSONObject("data")
            ?.optJSONObject("lotteryResultDTO")
            ?.optJSONArray("rightSendDTOS")
            ?: return "" to 0
        val parts = mutableListOf<String>()
        var gainedWater = 0
        for (i in 0 until rightSendList.length()) {
            val item = rightSendList.optJSONObject(i) ?: continue
            val title = item.optJSONObject("materialInfo")?.optString("title").orEmpty()
            val amount = item.optJSONObject("discountInfo")?.optInt("amount", 0) ?: 0
            if (item.optString("outTemplateId") == ElemeOrchardRpcCall.PROP_TEMPLATE_WATER && amount > 0) {
                gainedWater += amount
            }
            if (title.isNotEmpty()) {
                parts.add(title)
            } else if (amount > 0) {
                parts.add("+${amount}")
            }
        }
        return parts.joinToString("+") to gainedWater
    }

    private fun extractMissionList(data: JSONObject?): JSONArray {
        if (data == null) return JSONArray()
        return data.optJSONArray("mlist")
            ?: data.optJSONArray("missions")
            ?: data.optJSONArray("missionList")
            ?: JSONArray()
    }

    private fun sleepInterruptibly(ms: Long) {
        try {
            Thread.sleep(ms)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }
}
