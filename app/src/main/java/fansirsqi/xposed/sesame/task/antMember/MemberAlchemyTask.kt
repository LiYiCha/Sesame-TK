package fansirsqi.xposed.sesame.task.antMember

import fansirsqi.xposed.sesame.data.Status.Companion.hasFlagToday
import fansirsqi.xposed.sesame.data.Status.Companion.setFlagToday
import fansirsqi.xposed.sesame.util.CoroutineUtils
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.ResChecker
import fansirsqi.xposed.sesame.util.TaskBlacklist
import fansirsqi.xposed.sesame.util.TaskBlacklist.autoAddToBlacklist
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * 芝麻炼金（体力恢复、炼金执行、宝箱“得到更多”、满级提现与任务处理）执行器。
 */
internal object MemberAlchemyTask {

    private val TAG: String = AntMember.TAG

    private enum class StaminaBagResult {
        USED,
        AT_MAX,
        NOT_FOUND,
        FAILED
    }

    /**
     * 芝麻炼金 - 检查背包并使用体力药水
     */
    private suspend fun useStaminaFromBag(): StaminaBagResult = CoroutineUtils.run {
        try {
            val itemsRes = AntMemberRpcCall.Zmxy.Alchemy.queryAvailableItems()
            val itemsJo = JSONObject(itemsRes)
            if (!ResChecker.checkRes(TAG, itemsJo)) return@run StaminaBagResult.FAILED
            val data = itemsJo.optJSONObject("data") ?: return@run StaminaBagResult.NOT_FOUND
            val items = data.optJSONArray("items") ?: return@run StaminaBagResult.NOT_FOUND
            val nowMs = System.currentTimeMillis()
            var sawValidBottle = false
            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i) ?: continue
                val itemId = item.optString("itemId")
                val itemType = item.optString("itemType")
                if (itemType != "BOTTLE" || itemId.isEmpty()) continue
                val expireTime = item.optLong("expireTime", 0L)
                if (expireTime > 0L && expireTime <= nowMs) continue
                sawValidBottle = true
                val useRes = AntMemberRpcCall.Zmxy.Alchemy.useItem(itemId, itemType)
                val useJo = JSONObject(useRes)
                val resultCode = useJo.optString("resultCode")
                val failReason = useJo.optJSONObject("data")?.optString("failReason").orEmpty()
                val isSuccess = (ResChecker.checkRes(TAG, useJo) || useJo.optBoolean("success") ||
                        resultCode == "SUCCESS" || useJo.optString("resultView") == "成功") &&
                        (useJo.optJSONObject("data")?.optBoolean("success", true) != false)
                if (isSuccess) {
                    Log.other("芝麻炼金⚗️[使用体力药水成功]#恢复体力🚀")
                    delay(1500)
                    return@run StaminaBagResult.USED
                }
                when (failReason) {
                    "EFFECT_ALREADY_AT_MAX" -> {
                        Log.other("芝麻炼金⚗️[体力药水效果已达上限]#跳过使用药水")
                        return@run StaminaBagResult.AT_MAX
                    }
                    "NO_AVAILABLE_ITEM" -> {
                        Log.other("芝麻炼金⚗️[背包暂无可用体力药水]#跳过使用药水")
                        return@run StaminaBagResult.NOT_FOUND
                    }
                    else -> {
                        Log.error(TAG, "芝麻炼金⚗️使用体力药水失败: $useRes")
                        if (resultCode == "SYSTEM_FAILURE") {
                            return@run StaminaBagResult.FAILED
                        }
                        delay(1000)
                    }
                }
            }
            return@run if (sawValidBottle) StaminaBagResult.FAILED else StaminaBagResult.NOT_FOUND
        } catch (t: Throwable) {
            Log.printStackTrace("$TAG.useStaminaFromBag", t)
            return@run StaminaBagResult.FAILED
        }
    }

    /** 按服务端版本判断精力是否已耗尽或需要补充 */
    private fun needsStaminaRecovery(homeData: JSONObject): Boolean {
        val status = homeData.optString("staminaStatus", "")
        if (homeData.optString("staminaVersion") == "V2" || (!homeData.has("staminaCurrent") && status.isNotEmpty())) {
            return status == "EXHAUSTED" || homeData.optBoolean("staminaExhausted", false)
        }
        if (homeData.optBoolean("staminaExhausted", false)) return true
        val cur = homeData.optInt("staminaCurrent", -1)
        return cur in 0..70
    }

    /**
     * 芝麻炼金 - 检查并使用体力药水（兼容保留）
     */
    private suspend fun checkAndUseStamina(): Unit = CoroutineUtils.run {
        useStaminaFromBag()
    }

    /**
     * 芝麻炼金 - 确保拥有体力（背包优先，仅 NOT_FOUND 且有配额时最多尝试 3 个不重复任务，防死循环）
     */
    private suspend fun ensureStamina(hasBottleQuota: Boolean = true): Boolean = CoroutineUtils.run {
        try {
            // 1. 先检查背包现有药水
            when (useStaminaFromBag()) {
                StaminaBagResult.USED -> return@run true
                StaminaBagResult.AT_MAX -> return@run true
                StaminaBagResult.FAILED -> return@run false
                StaminaBagResult.NOT_FOUND -> Unit
            }

            // 2. 仅当背包确实无药水且有兑换药水配额时，尝试做任务获取
            if (!hasBottleQuota) {
                return@run false
            }

            val listRes = AntMemberRpcCall.Zmxy.Alchemy.alchemyQueryListV3()
            val listJo = JSONObject(listRes)
            if (!ResChecker.checkRes(TAG, listJo)) return@run false

            val data = listJo.optJSONObject("data") ?: return@run false
            val toCompleteVOS = data.optJSONArray("toCompleteVOS") ?: return@run false

            val attemptedIds = HashSet<String>()
            var attempts = 0
            for (i in 0 until toCompleteVOS.length()) {
                if (attempts >= 3) break
                val task = toCompleteVOS.optJSONObject(i) ?: continue
                val bizType = task.optString("bizType")
                val title = task.optString("title")
                val templateId = task.optString("templateId")

                if (templateId.isEmpty() || !attemptedIds.add(templateId)) continue
                if (TaskBlacklist.isTaskInBlacklist(title)) continue
                if (task.optBoolean("shareAssist", false)) continue

                if (bizType == "LIFE_RECORD") {
                    attempts++
                    val recordId = joinSesameTask(templateId, title)
                    if (recordId.isEmpty()) continue

                    AntMember.reportGameDurationIfNeeded(task, title)
                    delay(9000 + (Math.random() * 1000).toLong())
                    AntMemberRpcCall.Zmxy.Alchemy.taskFeedback(templateId, "BOTTLE")
                    delay(6000 + (Math.random() * 1000).toLong())
                    val finishRes = AntMemberRpcCall.Zmxy.Alchemy.pushActivity(recordId)
                    val finishJo = JSONObject(finishRes)
                    if (finishJo.optBoolean("success") || finishJo.optBoolean("isSuccess")) {
                        delay(1500)
                        when (useStaminaFromBag()) {
                            StaminaBagResult.USED, StaminaBagResult.AT_MAX -> return@run true
                            StaminaBagResult.FAILED -> return@run false
                            StaminaBagResult.NOT_FOUND -> continue
                        }
                    } else {
                        val errCode = finishJo.optString("resultCode", finishJo.optString("errorCode", ""))
                        val errMsg = finishJo.optString("resultView", finishJo.optString("errorMsg", ""))
                        Log.error(TAG, "芝麻炼金⚗️获取体力任务失败: $title - $finishRes")
                        if (errMsg.contains("操作太频繁")) break
                        if (errCode == "ILLEGAL_ARGUMENT" || errMsg.contains("promiseActivityExtCheck")) {
                            autoAddToBlacklist(title.ifEmpty { templateId }, title, errCode, errMsg)
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace("$TAG.ensureStamina", t)
        }
        return@run false
    }

    /**
     * 领取生活记录任务。
     *
     * 返回 PROMISE_HAS_PROCESSING_TEMPLATE / "存在进行中的生活记录" 表示该任务已有在途记录，
     * 属于不可自动恢复状态：加入黑名单并安静跳过，不再让 ResChecker 打 Check failed 错误日志。
     */
    private fun joinSesameTask(templateId: String, title: String = ""): String {
        try {
            val joinRes = AntMemberRpcCall.Zmxy.Alchemy.joinActivity(templateId)
            val joinJo = JSONObject(joinRes)
            if (joinJo.optBoolean("success") || joinJo.optBoolean("isSuccess")) {
                return joinJo.optJSONObject("data")?.optString("recordId", "") ?: ""
            }
            val errorCode = joinJo.optString("resultCode", joinJo.optString("errorCode", ""))
            val errorMsg = joinJo.optString("resultView", joinJo.optString("errorMsg", ""))
            if (errorCode == "PROMISE_HAS_PROCESSING_TEMPLATE" || errorMsg.contains("进行中的生活记录")) {
                autoAddToBlacklist(title.ifEmpty { templateId }, title, errorCode, errorMsg)
                return ""
            }
            Log.error(TAG, "领取任务失败[$templateId]: $joinRes")
        } catch (e: Exception) {
            Log.error(TAG, "joinSesameTask: $e")
        }
        return ""
    }

    /**
     * 芝麻炼金 - 开启宝箱（含“得到更多”任务与二次开箱）
     */
    private suspend fun openTreasureBox(): Unit = CoroutineUtils.run {
        try {
            val queryRes = AntMemberRpcCall.Zmxy.Alchemy.queryTreasureBox()
            val queryJo = JSONObject(queryRes)
            if (ResChecker.checkRes(TAG, queryJo)) {
                val data = queryJo.optJSONObject("data") ?: return@run
                val hasBox = data.optBoolean("hasBox", false)
                val rewardAmountStr = data.optString("rewardAmount", "0")
                val rewardAmount = rewardAmountStr.toIntOrNull() ?: data.optInt("rewardAmount", 0)
                if (hasBox && rewardAmount > 0) {
                    val openRes = AntMemberRpcCall.Zmxy.Alchemy.openTreasureBox()
                    val openJo = JSONObject(openRes)
                    if (ResChecker.checkRes(TAG, openJo)) {
                        val openData = openJo.optJSONObject("data")
                        val got = openData?.optInt("rewardAmount", rewardAmount) ?: rewardAmount
                        Log.other("芝麻炼金⚗️[开启宝箱成功]#获得芝麻粒 +$got")

                        // 开启宝箱后处理“得到更多”
                        handleBoxGetMore()
                    } else {
                        Log.runtime(TAG, "芝麻炼金⚗️开启宝箱失败: ${openJo.optString("resultView")}")
                    }
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace("$TAG.openTreasureBox", t)
        }
    }

    /** 宝箱“得到更多”：做1个任务后再次开箱 */
    private suspend fun handleBoxGetMore(): Unit = CoroutineUtils.run {
        try {
            delay(1500)
            val listRes = AntMemberRpcCall.Zmxy.Alchemy.alchemyQueryListV3()
            val listJo = JSONObject(listRes)
            if (!ResChecker.checkRes(TAG, listJo)) return@run
            val data = listJo.optJSONObject("data") ?: return@run
            val toCompleteVOS = data.optJSONArray("toCompleteVOS") ?: return@run

            var finishedTask = false
            for (i in 0 until toCompleteVOS.length()) {
                val task = toCompleteVOS.optJSONObject(i) ?: continue
                val bizType = task.optString("bizType")
                val title = task.optString("title")
                val templateId = task.optString("templateId")

                if (TaskBlacklist.isTaskInBlacklist(title)) continue
                if (task.optBoolean("shareAssist", false)) continue

                if (bizType == "AD_TASK") {
                    val logExtMap = task.optJSONObject("logExtMap") ?: continue
                    val bizId = logExtMap.optString("bizId")
                    Log.other("芝麻炼金⚗️开宝箱得到更多，正在完成广告任务[$title]...")
                    delay(10000)
                    val adFinishRes = AntMemberRpcCall.taskFinish(bizId)
                    val adFinishJo = JSONObject(adFinishRes)
                    if (ResChecker.checkRes(TAG, adFinishJo) || "0" == adFinishJo.optString("errCode")) {
                        Log.other("芝麻炼金⚗️[得到更多广告任务完成: $title]")
                        finishedTask = true
                        break
                    }
                } else if (bizType == "LIFE_RECORD") {
                    Log.other("芝麻炼金⚗️开宝箱得到更多，正在完成任务[$title]...")
                    val recordId = joinSesameTask(templateId, title)
                    if (recordId.isEmpty()) continue
                    AntMember.reportGameDurationIfNeeded(task, title)
                    delay(9000 + (Math.random() * 1000).toLong())
                    AntMemberRpcCall.Zmxy.Alchemy.taskFeedback(templateId)
                    delay(6000 + (Math.random() * 1000).toLong())
                    val pushRes = AntMemberRpcCall.Zmxy.Alchemy.pushActivity(recordId)
                    val pushJo = JSONObject(pushRes)
                    if (ResChecker.checkRes(TAG, pushJo)) {
                        Log.other("芝麻炼金⚗️[得到更多任务完成: $title]")
                        finishedTask = true
                        break
                    }
                }
            }

            if (finishedTask) {
                delay(2000)
                val queryRes = AntMemberRpcCall.Zmxy.Alchemy.queryTreasureBox()
                val queryJo = JSONObject(queryRes)
                if (ResChecker.checkRes(TAG, queryJo)) {
                    val boxData = queryJo.optJSONObject("data") ?: return@run
                    val rewardAmountStr = boxData.optString("rewardAmount", "0")
                    val rewardAmount = rewardAmountStr.toIntOrNull() ?: boxData.optInt("rewardAmount", 0)
                    if (rewardAmount > 0) {
                        val openRes = AntMemberRpcCall.Zmxy.Alchemy.openTreasureBox()
                        val openJo = JSONObject(openRes)
                        if (ResChecker.checkRes(TAG, openJo)) {
                            val got = openJo.optJSONObject("data")?.optInt("rewardAmount", rewardAmount) ?: rewardAmount
                            Log.other("芝麻炼金⚗️[开启宝箱“得到更多”成功]#获得额外芝麻粒 +$got")
                        } else {
                            Log.runtime(TAG, "再次开启宝箱失败: ${openJo.optString("resultView")}")
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.error(TAG, "handleBoxGetMore: $e")
        }
    }

    /** 满级红包提现 */
    private fun handleAlchemyWithdraw() {
        try {
            if (hasFlagToday("alchemyWithdraw")) return
            val resultStr = AntMemberRpcCall.Zmxy.Alchemy.withdraw()
            val result = JSONObject(resultStr)
            if (result.optBoolean("success")) {
                val amount = result.optJSONObject("data")?.optString("amount", "") ?: ""
                Log.other("芝麻炼金⚗️满级红包提现成功" + (if (amount.isNotEmpty()) " +$amount" else ""))
                setFlagToday("alchemyWithdraw")
            } else {
                Log.error(TAG, "满级红包提现失败: $resultStr")
            }
        } catch (e: Throwable) {
            Log.error(TAG, "handleAlchemyWithdraw: $e")
        }
    }

    /**
     * 芝麻炼金
     */
    suspend fun doSesameAlchemy(): Unit = CoroutineUtils.run {
        try {
            Log.runtime(TAG, "开始执行芝麻炼金⚗️")

            // ================= Step 1: 自动炼金 (消耗芝麻粒升级) =================
            val homeRes = AntMemberRpcCall.Zmxy.Alchemy.alchemyQueryHome()
            val homeJo = JSONObject(homeRes)
            if (ResChecker.checkRes(TAG, homeJo)) {
                val data = homeJo.optJSONObject("data")
                if (data != null) {
                    val staminaStatus = data.optString("staminaStatus", "")
                    val staminaExhausted = staminaStatus == "EXHAUSTED" ||
                            data.optBoolean("staminaExhausted", false) ||
                            (data.has("staminaCurrent") && data.optInt("staminaCurrent", -1) == 0)
                    val hasBottleQuota = data.optBoolean("hasBottleQuota", true)
                    var staminaRecoveryExhausted = false
                    if (needsStaminaRecovery(data)) {
                        val ok = ensureStamina(hasBottleQuota)
                        if (!ok) {
                            staminaRecoveryExhausted = true
                            if (staminaExhausted) {
                                Log.other("芝麻炼金⚗️体力已耗尽且药水补充失败，继续尝试炼金")
                            }
                        }
                    }
                    var zmlBalance = data.optInt("zmlBalance", 0) // 当前芝麻粒
                    val cost = data.optInt("alchemyCostZml", 5) // 单次消耗
                    var capReached = data.optBoolean("capReached", false) // 是否达到上限
                    var currentLevel = data.optInt("currentLevel", 0)
                    var freeAlchemyNum = data.optInt("freeAlchemyNum", 0) // 免费炼金次数
                    var paidAlchemyCount = 0

                    // 计算安全上限：免费次数 + 芝麻粒可支撑的次数
                    val maxAttempts = freeAlchemyNum + (if (capReached) 0 else zmlBalance / cost)
                    var attemptCount = 0

                    // 循环炼金逻辑
                    while (attemptCount < maxAttempts && !capReached) {
                        delay(1500)
                        val alchemyRes = AntMemberRpcCall.Zmxy.Alchemy.alchemyExecute()
                        val alchemyJo = JSONObject(alchemyRes)
                        attemptCount++

                        // 每5轮查一次体力，低于等于70就补充药水保持爆棚
                        if (!staminaRecoveryExhausted && attemptCount % 5 == 0) {
                            try {
                                val checkJo = JSONObject(AntMemberRpcCall.Zmxy.Alchemy.alchemyQueryHome())
                                val checkData = checkJo.optJSONObject("data")
                                if (checkJo.optBoolean("success") && checkData != null) {
                                    val status = checkData.optString("staminaStatus", "")
                                    val exhausted = status == "EXHAUSTED" ||
                                            checkData.optBoolean("staminaExhausted", false) ||
                                            (checkData.has("staminaCurrent") && checkData.optInt("staminaCurrent", -1) == 0)
                                    if (needsStaminaRecovery(checkData)) {
                                        if (!ensureStamina(true)) {
                                            staminaRecoveryExhausted = true
                                            if (exhausted) {
                                                Log.other("芝麻炼金⚗️体力已耗尽且药水补充失败，继续尝试炼金")
                                            }
                                        }
                                    }
                                }
                            } catch (e: Throwable) {
                                Log.error(TAG, "体力状态复查失败: $e")
                            }
                        }

                        if (alchemyJo.optBoolean("success")) {
                            val alData = alchemyJo.optJSONObject("data")
                            if (alData != null) {
                                val levelUp = alData.optBoolean("levelUp", false)
                                val levelFull = alData.optBoolean("levelFull", false)
                                val goldNum = alData.optInt("goldNum", 0)

                                if (levelUp) currentLevel++
                                if (levelFull) capReached = true

                                Log.other(
                                    "芝麻炼金⚗️[炼金成功]" +
                                            "#消耗" + (if (freeAlchemyNum > 0) "免费" else cost.toString() + "粒") +
                                            " | 获得" + goldNum + "金" +
                                            " | 当前等级Lv." + currentLevel +
                                            (if (levelUp) "（升级🎉）" else "") +
                                            (if (levelFull) "（满级🏆）" else "")
                                )

                                if (freeAlchemyNum > 0) {
                                    freeAlchemyNum--
                                } else {
                                    zmlBalance -= cost
                                    paidAlchemyCount++
                                }

                                // 满级红包提现
                                val roundStatus = alData.optString("roundStatus", "")
                                if (roundStatus == "WAIT_WITHDRAW") {
                                    handleAlchemyWithdraw()
                                }
                            } else {
                                break
                            }
                        } else {
                            val resultView = alchemyJo.optString("resultView", "")
                            val resultCode = alchemyJo.optString("resultCode", "")
                            val upperView = resultView.uppercase()
                            val upperCode = resultCode.uppercase()
                            if (resultCode == "BUSINESS_CONCURRENCE_INTERCEPT" || resultView.contains("并发") || resultView.contains("太快")) {
                                Log.error(TAG, "芝麻炼金失败: 业务并发拦截 ($resultCode)")
                                break
                            } else if (resultView.contains("CAP_REACHED") || resultView.contains("CURRENT_LEVEL_MAX")) {
                                capReached = true
                                Log.other("芝麻炼金⚗️已达上限")
                            } else if (resultView.contains("体力") || upperView.contains("STAMINA") || upperView.contains("EXHAUSTED")
                                || upperCode.contains("STAMINA") || upperCode.contains("EXHAUSTED")
                            ) {
                                val recovered = ensureStamina(hasBottleQuota = true)
                                if (recovered) {
                                    delay(1500)
                                    continue // 体力恢复成功，继续炼金
                                } else {
                                    Log.other("芝麻炼金⚗️体力恢复失败或无可用配额，退出炼金")
                                    break
                                }
                            } else {
                                Log.error(TAG, "芝麻炼金失败: $resultView ($resultCode)")
                                break
                            }
                        }
                    }
                    if (capReached) {
                        setFlagToday("alchemyCapReached")
                    }
                }
            } else {
                Log.error(TAG, "芝麻炼金首页查询失败")
            }

            // ================= Step 2: 自动签到 & 时段奖励 =================
            val checkInRes = AntMemberRpcCall.Zmxy.Alchemy.alchemyQueryCheckIn("alchemy")
            val checkInJo = JSONObject(checkInRes)
            if (ResChecker.checkRes(TAG, checkInJo)) {
                val data = checkInJo.optJSONObject("data")
                if (data != null) {
                    val currentDay = data.optJSONObject("currentDateCheckInTaskVO")
                    if (currentDay != null) {
                        val status = currentDay.optString("status")
                        val checkInDate = currentDay.optString("checkInDate")
                        if ("CAN_COMPLETE" == status && !checkInDate.isEmpty()) {
                            // 炼金签到
                            val completeRes = AntMemberRpcCall.zmCheckInCompleteTask(checkInDate, "alchemy")
                            try {
                                val completeJo = JSONObject(completeRes)
                                if (ResChecker.checkRes(TAG, completeJo)) {
                                    val prize = completeJo.optJSONObject("data")
                                    val num = prize?.optInt(
                                        "zmlNum", prize.optJSONObject("prize")?.optInt("num", 0) ?: 0
                                    ) ?: 0
                                    Log.other("芝麻炼金⚗️[每日签到成功]#获得" + num + "粒")
                                } else {
                                    Log.error("$TAG.doSesameAlchemy", "炼金签到失败:$completeRes")
                                }
                            } catch (e: Throwable) {
                                Log.printStackTrace(
                                    "$TAG.doSesameAlchemy.alchemyCheckInComplete", e
                                )
                            }
                        } // status 为 COMPLETED 时不再重复签到
                    }
                }
            }

            // 1. 查询时段任务
            val queryRespStr = AntMemberRpcCall.Zmxy.Alchemy.alchemyQueryTimeLimitedTask()
    //            Log.runtime(TAG, "芝麻炼金⚗️[检查时段奖励]")

            val queryResp = JSONObject(queryRespStr)
            if (!ResChecker.checkRes(TAG + "查询时段任务失败:", queryResp) || !ResChecker.checkRes(
                    TAG, queryResp
                ) || queryResp.optJSONObject("data") == null
            ) {
                Log.error(
                    TAG, "芝麻炼金⚗️[检查时段奖励错误] alchemyQueryTimeLimitedTask raw=$queryResp"
                )
                return
            }

            val timeLimitedTaskVO = queryResp.getJSONObject("data").optJSONObject("timeLimitedTaskVO")
            if (timeLimitedTaskVO == null) {
                Log.runtime(TAG, "芝麻炼金⚗️[当前没有时段奖励任务]")
                return
            }

            // 2. 获取任务信息
            val taskName = timeLimitedTaskVO.optString("longTitle", "未知任务")
            val templateId = timeLimitedTaskVO.getString("templateId") // 动态获取
            val state = timeLimitedTaskVO.optInt("state", 0) // 1: 可领取, 2: 未到时间
            val tomorrow = timeLimitedTaskVO.optBoolean("tomorrow", false)
            timeLimitedTaskVO.optInt("rewardAmount", 0)
    //            Log.runtime(
    //                TAG, "芝麻炼金⚗️[任务检查] 任务=$taskName 状态=$state 奖励=$rewardAmount 明天=$tomorrow"
    //            )

            // 3. 如果是明天任务，跳过
            if (tomorrow) {
    //                Log.runtime(TAG, "芝麻炼金⚗️[任务跳过] 任务=$taskName 是明天的奖励")
                return
            }

            // 4. 如果状态是可领取，则领取奖励
            if (state == 1) { // 可领取
                Log.runtime(TAG, "芝麻炼金⚗️[开始领取任务奖励] 任务=$taskName")

                val collectRespStr = AntMemberRpcCall.Zmxy.Alchemy.alchemyCompleteTimeLimitedTask(templateId)
                val collectResp = JSONObject(collectRespStr)

                if (!ResChecker.checkRes(
                        TAG, collectResp
                    ) || collectResp.optJSONObject("data") == null
                ) {
                    Log.error(TAG, "领取任务奖励失败 raw=$collectResp")
                } else {
                    val data = collectResp.getJSONObject("data")
                    val zmlNum = data.optInt("zmlNum", 0)
                    val toast = data.optString("toast", "")
                    Log.runtime(TAG, "芝麻炼金⚗️[领取成功] 获得芝麻粒=$zmlNum 提示=$toast")
                }
            }


            // ================= Step 3: 自动做任务 =================
    //            Log.runtime(TAG, "芝麻炼金⚗️[开始扫描任务列表]")
            val listRes = AntMemberRpcCall.Zmxy.Alchemy.alchemyQueryListV3()
            val listJo = JSONObject(listRes)

            if (ResChecker.checkRes(TAG, listJo)) {
                val data = listJo.optJSONObject("data")
                if (data != null) {
                    // 用于记录所有已处理的黑名单任务，避免在不同任务组间重复记录
                    val allProcessedBlacklistTasks = mutableSetOf<String>()

                    val toComplete = data.optJSONArray("toCompleteVOS")
                    if (toComplete != null) {
                        processAlchemyTasks(toComplete, allProcessedBlacklistTasks)
                    }
                    val dailyTaskVO = data.optJSONObject("dailyTaskListVO")
                    if (dailyTaskVO != null) {
                        processAlchemyTasks(
                            dailyTaskVO.optJSONArray("waitJoinTaskVOS"), allProcessedBlacklistTasks
                        )
                        processAlchemyTasks(
                            dailyTaskVO.optJSONArray("waitCompleteTaskVOS"), allProcessedBlacklistTasks
                        )
                    }
                }
            }

            // 任务完成后再次检查体力药水
            checkAndUseStamina()

            // ================= Step 4:任务完成后一键收取芝麻粒 =================
            Log.runtime(TAG, "芝麻炼金⚗️[任务处理完毕，准备开启宝箱及收取芝麻粒]")
            delay(2000) // 稍作等待，确保任务奖励到账

            // 4.0 开启炼金宝箱
            openTreasureBox()

            // 4.1 查询是否有可收取的芝麻粒
            val queryFeedbackRes = AntMemberRpcCall.queryCreditFeedback()
            val feedbackJo = JSONObject(queryFeedbackRes)
            if (ResChecker.checkRes(TAG, feedbackJo)) {
                val feedbackList = feedbackJo.optJSONArray("creditFeedbackVOS")
                if (feedbackList != null && feedbackList.length() > 0) {
                    Log.runtime(
                        TAG, "芝麻炼金⚗️[发现" + feedbackList.length() + "个待收取项，执行一键收取]"
                    )

                    // 4.2 执行一键收取
                    val collectRes = AntMemberRpcCall.collectAllCreditFeedback()
                    val collectJo = JSONObject(collectRes)
                    if (ResChecker.checkRes(TAG, collectJo)) {
                        Log.other("芝麻炼金⚗️[一键收取成功]#收割完毕")
                    } else {
                        Log.runtime(TAG, "芝麻炼金⚗️[一键收取失败]#" + collectJo.optString("resultView"))
                    }
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace("$TAG.doSesameAlchemy", t)
        }
    }

    /**
     * 处理芝麻炼金任务列表
     * @param taskList 任务列表
     * @param processedBlacklistTasks 已处理的黑名单任务集合（用于避免重复日志）
     */
    @Throws(JSONException::class)
    private suspend fun processAlchemyTasks(
        taskList: JSONArray?, processedBlacklistTasks: MutableSet<String>
    ) {
        if (taskList == null || taskList.length() == 0) return

        for (i in 0..<taskList.length()) {
            val task = taskList.getJSONObject(i)
            val title = task.optString("title")
            val templateId = task.optString("templateId")
            val finishFlag = task.optBoolean("finishFlag", false)
            val bizType = task.optString("bizType", "")

            if (finishFlag) continue

            // 使用TaskBlacklist进行黑名单检查（标题或模板ID命中均跳过）
            if (TaskBlacklist.isTaskInBlacklist(title) || TaskBlacklist.isTaskInBlacklist(templateId)) {
                // 只有在所有任务组中未处理过时才记录日志
                if (!processedBlacklistTasks.contains(title)) {
                    //Log.runtime(TAG, "跳过黑名单任务: $title")
                    processedBlacklistTasks.add(title)
                }
                continue
            }

            // 特殊处理：广告浏览任务（逛15秒商品橱窗 / 浏览15秒视频广告 等）
            // 这类任务没有有效 templateId，需要用 logExtMap.bizId 走 com.alipay.adtask.biz.mobilegw.service.task.finish
            if ("AD_TASK" == bizType) {
                val logExtMap = task.optJSONObject("logExtMap")
                if (logExtMap == null) {
                    Log.runtime(TAG, "芝麻炼金广告任务缺少logExtMap, 跳过: $title")
                    continue
                }
                val bizId = logExtMap.optString("bizId", "")
                if (bizId.isEmpty()) {
                    Log.runtime(TAG, "芝麻炼金广告任务缺少bizId, 跳过: $title")
                    continue
                }

    //                Log.runtime(TAG, "芝麻炼金广告任务: $title 准备执行") //(bizId=" + bizId + ")

                var sleepTime = 8000
                if (title.contains("15秒") || title.contains("15s")) {
                    // 抓包规则里写明“每次浏览不少于15秒”
                    sleepTime = 10000
                }
                delay(sleepTime.toLong())

                try {
                    val adFinishRes = AntMemberRpcCall.taskFinish(bizId)
                    val adFinishJo = JSONObject(adFinishRes)
                    // 兼容返回中只有 errCode=0 的情况
                    if (ResChecker.checkRes(
                            TAG, adFinishJo
                        ) || "0" == adFinishJo.optString("errCode")
                    ) {
                        val reward = task.optInt("rewardAmount", 0)
                        Log.other("芝麻炼金⚗️[广告任务完成: " + title + "]#获得" + reward + "粒")
                    } else {
                        Log.error(TAG, "芝麻炼金广告任务上报失败: $title - $adFinishRes")
                        // 如果返回系统异常，说明该任务类型不支持（一般是玩游戏类的），加入黑名单
                        val adErrMsg = adFinishJo.optString("errMsg", "")
                        if (adErrMsg.contains("系统异常")) {
                            val errCode = adFinishJo.optString("errCode", "")
                            autoAddToBlacklist(title, title, errCode, adErrMsg)
                        }
                    }
                } catch (e: Throwable) {
                    Log.printStackTrace("$TAG.processAlchemyTasks.adTask", e)
                }
                // 广告任务不再走 templateId / recordId 这套逻辑
                continue
            }

            // 普通任务：仍然使用模板+recordId 的 Promise 流程
            if (templateId.contains("invite") || templateId.contains("upload") || templateId.contains("auth") || templateId.contains("banli")) {
                continue
            }
            val actionUrl = task.optString("actionUrl", "")
            if (actionUrl.startsWith("alipays://") && !actionUrl.contains("chInfo")) {
                // 需要外部 App，无法仅靠 hook 完成
                continue
            }

    //            Log.runtime(TAG, "芝麻炼金任务: $title 准备执行")

            var recordId = task.optString("recordId", "")

            if (recordId.isEmpty()) {
                // templateId 为空或无效时，直接跳过，避免 "参数[templateId]不是有效的入参"
                if (templateId == null || templateId.trim { it <= ' ' }.isEmpty()) {
                    Log.runtime(TAG, "芝麻炼金任务: 模板为空，跳过 $title")
                    continue
                }
                val joinRes = AntMemberRpcCall.joinSesameTask(templateId)
                val joinJo = JSONObject(joinRes)
                val resultCode = joinJo.optString("resultCode", joinJo.optString("code", ""))
                val resultView = joinJo.optString("resultView", joinJo.optString("desc", joinRes))
                if (joinJo.optBoolean("success", false) || "SUCCESS" == resultCode) {
                    val joinData = joinJo.optJSONObject("data")
                    if (joinData != null) {
                        recordId = joinData.optString("recordId")
                    }
                    Log.runtime(TAG, "芝麻炼金-任务领取成功: $title")
                    delay(1000)
                } else {
                    if (resultView.contains("存在进行中的生活记录") || resultView.contains("操作太频繁")) {
                        Log.runtime(TAG, "任务跳过: $title - $resultView")
                    } else {
                        Log.error(TAG, "任务领取失败: $title - $resultView")
                    }
                    if (resultCode == "ILLEGAL_ARGUMENT" || resultCode == "PROMISE_TEMPLATE_NOT_EXIST" || resultView.contains("不是有效的入参") || resultView.contains("模板不存在")) {
                        autoAddToBlacklist(templateId, title, resultCode, resultView)
                    }
                    continue
                }
            }

            AntMemberRpcCall.feedBackSesameTask(templateId)

            var sleepTime = 3000
            if (title.contains("浏览") || title.contains("逛")) {
                sleepTime = 15000
            }
            delay(sleepTime.toLong())

            if (!recordId.isEmpty()) {
                val finishRes = AntMemberRpcCall.finishSesameTask(recordId)
                val finishJo = JSONObject(finishRes)
                val finishResultCode = finishJo.optString("resultCode", finishJo.optString("code", ""))
                val finishResultView = finishJo.optString("resultView", finishJo.optString("desc", finishRes))
                if (finishJo.optBoolean("success", false) || "SUCCESS" == finishResultCode) {
                    val reward = task.optInt("rewardAmount", 0)
                    Log.other("芝麻炼金⚗️[任务完成: " + title + "]#获得" + reward + "粒")
                } else {
                    if (finishResultView.contains("操作太频繁")) {
                        Log.runtime(TAG, "芝麻炼金任务限频跳过: $title - $finishResultView")
                    } else {
                        Log.error(TAG, "芝麻炼金任务完成失败: $title - $finishResultView")
                    }
                    val errorCode = finishResultCode.ifEmpty { finishJo.optString("errorCode", "") }
                    val errorMsg = finishResultView.ifEmpty { finishJo.optString("errorMsg", "") }
                    if (!errorCode.isEmpty() || !errorMsg.isEmpty()) {
                        autoAddToBlacklist(templateId, title, errorCode, errorMsg)
                    }
                }
            }
            delay(2000)
        }
    }
}
