package fansirsqi.xposed.sesame.task.antMember

import fansirsqi.xposed.sesame.hook.internal.SecurityBodyHelper.getSecurityBodyData
import fansirsqi.xposed.sesame.task.antOrchard.AntOrchardRpcCall.orchardSpreadManure
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.ResChecker
import org.json.JSONObject
import java.util.Objects

/**
 * 芝麻信用成长引导、成就馆与通行证任务执行器。
 */
internal object MemberCreditGrowthTask {

    private val TAG: String = AntMember.TAG

    fun handleGrowthGuideTasks() {
        try {
            Log.runtime("$TAG.", "开始执行信誉任务领取")
            var resp: String?
            try {
                resp = AntMemberRpcCall.Zmxy.queryGrowthGuideToDoList("", "1.0.2025.10.27")
            } catch (e: Throwable) {
                Log.printStackTrace("$TAG.handleGrowthGuideTasks.queryGrowthGuideToDoList", e)
                return
            }

            if (resp.isEmpty()) {
                Log.runtime("$TAG.handleGrowthGuideTasks", "信誉任务列表返回空")
                return
            }

            val root: JSONObject?
            try {
                root = JSONObject(resp)
            } catch (e: Throwable) {
                Log.printStackTrace("$TAG.handleGrowthGuideTasks.parseRootJson", e)
                return
            }

            if (!ResChecker.checkRes(TAG, root)) {
                Log.runtime(
                    "$TAG.handleGrowthGuideTasks", "信誉任务列表获取失败: " + root.optString("resultView", resp)
                )
                return
            }
            // 成长引导列表（不会用，只做计数）
            val growthGuideList = root.optJSONArray("growthGuideList")
            growthGuideList?.length() ?: 0

            // 待处理任务列表
            val toDoList = root.optJSONArray("toDoList")
            val toDoCount = toDoList?.length() ?: 0
            if (toDoList == null || toDoCount == 0) {
                return
            }

            for (i in 0..<toDoList.length()) {
                var task: JSONObject? = null
                try {
                    task = toDoList.optJSONObject(i)
                } catch (_: Throwable) {
                }

                if (task == null) continue

                val behaviorId = task.optString("behaviorId", "")
                val title = task.optString("title", "")
                val status = task.optString("status", "")
                val subTitle = task.optString("subTitle", "")

                // ===== 2.1 公益类任务 =====
                if ("wait_receive" == status) {
                    val openResp: String?
                    try {
                        openResp = AntMemberRpcCall.Zmxy.openBehaviorCollect(behaviorId)
                    } catch (e: Throwable) {
                        Log.printStackTrace("$TAG.handleGrowthGuideTasks.openBehaviorCollect", e)
                        continue
                    }

                    try {
                        val openJo = JSONObject(openResp)
                        if (ResChecker.checkRes(TAG, openJo)) {
                            Log.other("信誉任务[领取成功] $title")
                        } else {
                            Log.runtime(
                                "$TAG.handleGrowthGuideTasks", ("信誉任务[领取失败] behaviorId=" + behaviorId + " title=" + title + " resp=" + openResp)
                            )
                        }
                    } catch (e: Throwable) {
                        Log.printStackTrace(
                            "$TAG.handleGrowthGuideTasks.parseOpenBehaviorCollect", e
                        )
                    }
                    continue
                }

                // ===== 2.2 每日问答 =====
                if ("meiriwenda" == behaviorId && "wait_doing" == status) { //如果等待去做才执行，一般不会进入下面的今日已参与判断

                    if (subTitle.contains("今日已参与")) {
                        Log.other("信誉任务[每日问答] $subTitle（跳过答题）")
                        continue
                    }

                    try {
                        // ① 查询题目
                        val quizResp = AntMemberRpcCall.Zmxy.queryDailyQuiz(behaviorId)
                        val quizJo: JSONObject?
                        try {
                            quizJo = JSONObject(quizResp)
                        } catch (e: Throwable) {
                            Log.printStackTrace(
                                "$TAG.handleGrowthGuideTasks.parseDailyQuiz 每日问答[解析失败]$quizResp", e
                            )
                            continue
                        }

                        if (!ResChecker.checkRes(TAG, quizJo)) {
                            continue
                        }

                        val data = quizJo.optJSONObject("data")
                        if (data == null) {
                            Log.error("$TAG.handleGrowthGuideTasks", "每日问答[返回缺少data]")
                            continue
                        }

                        val qVo = data.optJSONObject("questionVo")
                        if (qVo == null) {
                            Log.error("$TAG.handleGrowthGuideTasks", "每日问答[缺少questionVo]")
                            continue
                        }

                        val rightAnswer = qVo.optJSONObject("rightAnswer")
                        if (rightAnswer == null) {
                            Log.error("$TAG.handleGrowthGuideTasks", "每日问答[缺少rightAnswer]")
                            continue
                        }

                        val bizDate = data.optLong("bizDate", 0L)
                        val questionId = qVo.optString("questionId", "")
                        val questionContent = qVo.optString("questionContent", "")
                        val answerId = rightAnswer.optString("answerId", "")
                        val answerContent = rightAnswer.optString("answerContent", "")

                        if (bizDate <= 0 || questionId.isEmpty() || answerId.isEmpty()) {
                            Log.error("$TAG.handleGrowthGuideTasks", "每日问答[关键字段缺失]")
                            continue
                        }

                        // ② 提交答案
                        val pushResp = AntMemberRpcCall.Zmxy.pushDailyTask(
                            behaviorId, bizDate, answerId, questionId, "RIGHT"
                        )

                        val pushJo: JSONObject?
                        try {
                            pushJo = JSONObject(pushResp)
                        } catch (e: Throwable) {
                            Log.printStackTrace(
                                "$TAG.handleGrowthGuideTasks.parsePushDailyTask 每日问答[提交解析失败]$quizResp", e
                            )
                            continue
                        }

                        if (ResChecker.checkRes(TAG, pushJo)) {
                            Log.other(
                                TAG,
                                ("信誉任务[每日答题成功] " + questionContent + " | 答案=" + answerContent + "(" + answerId + ")" + (if (subTitle.isEmpty()) "" else " | $subTitle"))
                            )
                        } else {
                            Log.error(
                                "$TAG.handleGrowthGuideTasks", "每日问答[提交失败] resp=$pushResp"
                            )
                        }
                    } catch (e: Throwable) {
                        Log.printStackTrace("$TAG.handleGrowthGuideTasks.meiriwenda", e)
                    }
                }

                // ===== 2.3 视频问答 =====
                if ("shipingwenda" == behaviorId && "wait_doing" == status) {
                    val bizDate = System.currentTimeMillis()
                    val questionId = "question3"
                    val answerId = "A"
                    val answerType = "RIGHT"

                    val pushResp = AntMemberRpcCall.Zmxy.pushDailyTask(
                        behaviorId, bizDate, answerId, questionId, answerType
                    )

                    val jo: JSONObject?
                    try {
                        jo = JSONObject(pushResp)
                    } catch (e: Throwable) {
                        Log.printStackTrace(
                            "$TAG.handleGrowthGuideTasks.parsePushDailyTask 视频问答[提交解析失败]$pushResp", e
                        )
                        continue  // 改为continue，避免return影响循环
                    }

                    if (ResChecker.checkRes(TAG, jo)) {
                        Log.other("信誉任务[视频问答提交成功] → ")
                    } else {
                        Log.error("$TAG.handleGrowthGuideTasks", "视频问答[提交失败] → $pushResp")
                    }
                }

                // ===== 2.4 芭芭农场施肥 =====
                if ("babanongchang_7d" == behaviorId && "wait_doing" == status) {
                    try {
                        // 假设getWua()方法存在，返回wua（为空即可）
                        val wua = getSecurityBodyData(4) // 传入空字符串
                        val source = "DNHZ_NC_zhimajingnangSF" // 从buttonUrl提取的source
                        Log.runtime(TAG, "set Wua $wua")

                        val spreadManureDataStr = orchardSpreadManure(
                            Objects.requireNonNull(wua).toString(), source, false
                        )
                        val spreadManureData: JSONObject?
                        try {
                            spreadManureData = JSONObject(spreadManureDataStr)
                        } catch (e: Throwable) {
                            Log.printStackTrace(
                                "$TAG.handleGrowthGuideTasks.parsePushDailyTask 芭芭农场[提交解析失败]$spreadManureDataStr", e
                            )
                            continue
                        }

                        if ("100" != spreadManureData.optString("resultCode")) {
                            Log.runtime(
                                TAG, "农场 orchardSpreadManure 错误：" + spreadManureData.optString("resultDesc")
                            )
                            continue
                        }

                        val taobaoDataStr = spreadManureData.optString("taobaoData", "")
                        if (taobaoDataStr.isEmpty()) {
                            Log.error("$TAG.handleGrowthGuideTasks", "芭芭农场[缺少taobaoData]")
                            continue
                        }

                        val spreadTaobaoData: JSONObject?
                        try {
                            spreadTaobaoData = JSONObject(taobaoDataStr)
                        } catch (e: Throwable) {
                            Log.printStackTrace(
                                "$TAG.handleGrowthGuideTasks.parsePushDailyTask 芭芭农场[taobaoData解析失败]$taobaoDataStr", e
                            )
                            continue
                        }

                        val currentStage = spreadTaobaoData.optJSONObject("currentStage")
                        if (currentStage == null) {
                            Log.error("$TAG.handleGrowthGuideTasks", "芭芭农场[缺少currentStage]")
                            continue
                        }

                        val stageText = currentStage.optString("stageText", "")
                        val statistics = spreadTaobaoData.optJSONObject("statistics")
                        val dailyAppWateringCount = statistics?.optInt("dailyAppWateringCount", 0) ?: 0

                        Log.forest("今日农场已施肥💩 $dailyAppWateringCount 次 [$stageText]")

                        Log.other(
                            TAG, "信誉任务[芭芭农场施肥成功] $title | 已施肥 $dailyAppWateringCount 次"
                        )
                    } catch (e: Throwable) {
                        Log.printStackTrace("$TAG.handleGrowthGuideTasks.babanongchang", e)
                    }
                }
            }
        } catch (e: Throwable) {
            Log.printStackTrace("$TAG.handleGrowthGuideTasks.Fatal", e)
        }
    }

    /**
     * 查询成就馆主页/页签数据（优先 V3，失败或为空时回退 V2）
     */
    private fun queryAccomplishmentWithFallback(visitId: String, tabCode: String): JSONObject? {
        val v3Raw = AntMemberRpcCall.queryAccomplishmentHallV3(visitId, tabCode)
        val v3Jo = v3Raw?.takeIf { it.isNotEmpty() }?.let { runCatching { JSONObject(it) }.getOrNull() }
        if (v3Jo != null && ResChecker.checkRes(TAG, v3Jo)) {
            return v3Jo
        }
        val v2Raw = AntMemberRpcCall.queryAccomplishmentHome(tabCode)
        val v2Jo = v2Raw?.takeIf { it.isNotEmpty() }?.let { runCatching { JSONObject(it) }.getOrNull() }
        return if (v2Jo != null && ResChecker.checkRes(TAG, v2Jo)) v2Jo else null
    }

    /**
     * 成就馆：自动领取已达成的成就勋章
     */
    fun handleCreditAchievements() {
        try {
            val visitId = java.util.UUID.randomUUID().toString()
            val home = queryAccomplishmentWithFallback(visitId, "") ?: run {
                Log.error("$TAG.handleCreditAchievements", "成就馆查询失败")
                return
            }
            val tabs = home.optJSONObject("data")?.optJSONArray("tabs") ?: return
            for (i in 0 until tabs.length()) {
                val tabCode = tabs.optJSONObject(i)?.optString("tabCode").orEmpty()
                if (tabCode.isEmpty()) continue
                claimAchievementsInTab(visitId, tabCode)
            }
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (t: Throwable) {
            Log.printStackTrace("handleCreditAchievements", t)
        }
    }

    /**
     * 遍历单个页签下的成就系列，领取已达标的勋章等级
     */
    private fun claimAchievementsInTab(visitId: String, tabCode: String) {
        val resp = queryAccomplishmentWithFallback(visitId, tabCode) ?: run {
            Log.error("$TAG.handleCreditAchievements", "成就馆页签查询失败 tab=$tabCode")
            return
        }
        val categories = resp.optJSONObject("data")?.optJSONArray("themeCategories") ?: return
        for (c in 0 until categories.length()) {
            val seriesList = categories.optJSONObject(c)?.optJSONArray("seriesList") ?: continue
            for (s in 0 until seriesList.length()) {
                val medal = seriesList.optJSONObject(s) ?: continue
                val seriesCode = medal.optString("medalSeriesCode")
                if (seriesCode.isEmpty()) continue
                var target = medal
                // 已领取且达到下一级阈值时，查详情定位当前可领取的等级
                if (medal.optLong("claimedAt") > 0 && medal.optLong("nextThreshold") > 0 &&
                    medal.optLong("currentValue") >= medal.optLong("nextThreshold")
                ) {
                    val detailRaw = AntMemberRpcCall.enterAccomplishmentDetailV2(seriesCode) ?: continue
                    val detail = JSONObject(detailRaw)
                    val levels = detail.optJSONObject("data")?.optJSONArray("levels")
                    if (!ResChecker.checkRes(TAG, detail) || levels == null) {
                        Log.error("$TAG.handleCreditAchievements", "成就等级查询失败 series=$seriesCode")
                        continue
                    }
                    target = (0 until levels.length()).mapNotNull { levels.optJSONObject(it) }
                        .filter {
                            it.optLong("claimedAt") == 0L && it.optLong("threshold") > 0 &&
                                it.optLong("currentValue") >= it.optLong("threshold")
                        }
                        .maxByOrNull { it.optInt("levelNo") } ?: medal
                }
                val claimed = target.optLong("claimedAt") > 0
                val ready = !claimed && (target.optString("displayState") == "UNCLAIMED" ||
                    (target.optLong("threshold") > 0 && target.optLong("currentValue") >= target.optLong("threshold")))
                if (!ready) continue
                val medalName = target.optString("medalName", seriesCode)
                val v3Raw = AntMemberRpcCall.claimAccomplishmentSeriesV3(seriesCode)
                val v3Jo = v3Raw?.takeIf { it.isNotEmpty() }?.let { runCatching { JSONObject(it) }.getOrNull() }
                if (v3Jo != null && ResChecker.checkRes(TAG, v3Jo)) {
                    Log.other("成就馆🎖️[领取成功] $medalName")
                    fansirsqi.xposed.sesame.util.ThreadUtil.sleep(1000)
                } else {
                    val v2Raw = AntMemberRpcCall.claimAccomplishmentV2(seriesCode)
                    val v2Jo = v2Raw?.takeIf { it.isNotEmpty() }?.let { runCatching { JSONObject(it) }.getOrNull() }
                    if (v2Jo != null && ResChecker.checkRes(TAG, v2Jo)) {
                        Log.other("成就馆🎖️[领取成功] $medalName")
                        fansirsqi.xposed.sesame.util.ThreadUtil.sleep(1000)
                    } else {
                        Log.error("$TAG.handleCreditAchievements", "成就馆领取失败 $medalName - v3=$v3Raw v2=$v2Raw")
                    }
                }
            }
        }
    }

    /**
     * 通行证：自动激活资格已满足且无需验证的信用特权
     */
    fun handleCreditPassages() {
        try {
            val raw = AntMemberRpcCall.queryPassageScenes() ?: return
            if (raw.isEmpty()) return
            val resp = JSONObject(raw)
            if (!ResChecker.checkRes(TAG, resp)) {
                Log.error("$TAG.handleCreditPassages", "通行证场景查询失败")
                return
            }
            val scenes = resp.optJSONObject("data")?.optJSONArray("scenes") ?: return
            for (i in 0 until scenes.length()) {
                val scene = scenes.optJSONObject(i) ?: continue
                val sceneCode = scene.optString("sceneCode")
                if (sceneCode.isEmpty()) continue
                val status = scene.optString("activationStatus")
                if (status == "ACTIVATED") continue
                if (status != "INACTIVATED" || scene.optString("qualificationStatus") != "ELIGIBLE" ||
                    scene.optString("verificationStatus") != "NOT_REQUIRED"
                ) {
                    continue
                }
                val sceneName = scene.optString("sceneName", sceneCode)
                val panelRaw = AntMemberRpcCall.queryPassageActivationPanel(sceneCode) ?: continue
                val panel = JSONObject(panelRaw)
                if (!ResChecker.checkRes(TAG, panel)) {
                    Log.error("$TAG.handleCreditPassages", "通行证开通面板查询失败 $sceneName")
                    continue
                }
                val panelScene = panel.optJSONObject("data")
                if (panelScene == null || panelScene.optString("activationStatus") == "ACTIVATED") continue
                if (panelScene.optString("sceneCode") != sceneCode ||
                    panelScene.optString("qualificationStatus") != "ELIGIBLE" ||
                    panelScene.optString("verificationStatus") != "NOT_REQUIRED"
                ) {
                    Log.runtime(TAG, "通行证[$sceneName]资格或验证条件待满足，跳过")
                    continue
                }
                val activateRaw = AntMemberRpcCall.activatePassage(sceneCode) ?: continue
                val activateJo = JSONObject(activateRaw)
                if (ResChecker.checkRes(TAG, activateJo)) {
                    Log.other("通行证🎫[激活成功] $sceneName")
                    fansirsqi.xposed.sesame.util.ThreadUtil.sleep(1000)
                } else {
                    Log.error("$TAG.handleCreditPassages", "通行证激活失败 $sceneName - $activateRaw")
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace("handleCreditPassages", t)
        }
    }

}
