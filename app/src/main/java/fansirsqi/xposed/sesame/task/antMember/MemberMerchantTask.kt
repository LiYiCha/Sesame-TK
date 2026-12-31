package fansirsqi.xposed.sesame.task.antMember

import fansirsqi.xposed.sesame.data.Status.Companion.hasFlagToday
import fansirsqi.xposed.sesame.data.Status.Companion.setFlagToday
import fansirsqi.xposed.sesame.data.StatusFlags
import fansirsqi.xposed.sesame.util.CoroutineUtils
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.ResChecker
import fansirsqi.xposed.sesame.util.TaskBlacklist
import fansirsqi.xposed.sesame.util.TimeUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.util.Locale

/**
 * 商家服务子任务（开通检测、开门打卡、签到、招财金、积分球、积分任务与活动中心）。
 */
internal object MemberMerchantTask {

    private const val TAG = "AntMember"
    private const val MERCHANT_EXAM_TASK_CODE = "JYMWDDJF_TASK"
    private const val MERCHANT_EXAM_PRODUCE_CHANNEL = "GW_MRCHSERVEBASE_DEFAULT"
    private const val MERCHANT_UNCLOSED_AD_TASK_CODE = "SYH_RTB_SHOW_TASK_INDEX_1"

    suspend fun runWorkflow(
        merchantKmdk: Boolean,
        merchantSign: Boolean,
        merchantMoreTask: Boolean
    ) {
        val needKmdkSignIn =
            merchantKmdk &&
                !hasFlagToday(StatusFlags.FLAG_ANTMEMBER_MERCHANT_KMDK_SIGNIN_DONE) &&
                TimeUtil.isNowAfterTimeStr("0600") &&
                TimeUtil.isNowBeforeTimeStr("1200")
        val needKmdkSignUp =
            merchantKmdk &&
                !hasFlagToday(StatusFlags.FLAG_ANTMEMBER_MERCHANT_KMDK_SIGNUP_DONE)
        val needMerchantSign =
            merchantSign &&
                !hasFlagToday(StatusFlags.FLAG_ANTMEMBER_MERCHANT_SIGN_DONE)
        val needMerchantMoreTask =
            merchantMoreTask &&
                !hasFlagToday(StatusFlags.FLAG_ANTMEMBER_MERCHANT_MORE_TASK_DONE)
        val needMerchantActivity =
            merchantMoreTask &&
                !hasFlagToday("antMember::merchantActivityDone")

        if (!(needKmdkSignIn || needKmdkSignUp || needMerchantSign || needMerchantMoreTask || needMerchantActivity)) {
            Log.other("商家服务🏬[今日已处理完毕，跳过执行]")
            return
        }

        if (!canRunMerchantService()) {
            return
        }

        if (needMerchantSign) {
            if (doMerchantSign()) {
                setFlagToday(StatusFlags.FLAG_ANTMEMBER_MERCHANT_SIGN_DONE)
                collectMerchantPointBalls()
            }
        }
        if (needMerchantMoreTask) {
            doMerchantMoreTask()
        }
        if (needMerchantActivity) {
            runMerchantActivityTasks()
        }
        if (merchantKmdk && (needKmdkSignIn || needKmdkSignUp)) {
            if (needKmdkSignIn) {
                if (kmdkSignIn()) {
                    setFlagToday(StatusFlags.FLAG_ANTMEMBER_MERCHANT_KMDK_SIGNIN_DONE)
                }
            } else if (TimeUtil.isNowAfterTimeStr("1200")) {
                setFlagToday(StatusFlags.FLAG_ANTMEMBER_MERCHANT_KMDK_SIGNIN_DONE)
            }
            if (needKmdkSignUp) {
                if (kmdkSignUp()) {
                    setFlagToday(StatusFlags.FLAG_ANTMEMBER_MERCHANT_KMDK_SIGNUP_DONE)
                }
            }
        }
    }

    internal fun canRunMerchantService(): Boolean = CoroutineUtils.run {
        try {
            val jo = JSONObject(AntMemberRpcCall.transcodeCheck())
            if (ResChecker.checkRes(TAG, jo)) {
                val data = jo.optJSONObject("data")
                if (data?.optBoolean("isOpened") == true) {
                    return@run true
                }
                Log.other("商家服务🏬[未开通，本轮跳过]")
                return@run false
            }
            Log.runtime(TAG, "canRunMerchantService err: $jo")
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "canRunMerchantService err:", t)
        }
        false
    }

    internal fun kmdkSignIn(): Boolean = CoroutineUtils.run {
        try {
            val s = AntMemberRpcCall.queryActivity()
            val jo = JSONObject(s)
            if (!ResChecker.checkRes(TAG, jo)) {
                Log.runtime(TAG, "queryActivity $s")
                return@run false
            }

            when (jo.optString("signInStatus")) {
                "SIGN_IN_ENABLE" -> {
                    val activityNo = jo.optString("activityNo")
                    if (activityNo.isEmpty()) return@run false
                    val joSignIn = JSONObject(AntMemberRpcCall.signIn(activityNo))
                    if (ResChecker.checkRes(TAG, joSignIn)) {
                        Log.other("商家服务🏬[开门打卡签到成功]")
                        return@run true
                    }
                    Log.runtime(TAG, joSignIn.optString("errorMsg"))
                    Log.runtime(TAG, joSignIn.toString())
                    return@run false
                }
                "SIGN_IN_DISABLE" -> return@run true
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "kmdkSignIn err:", t)
        }
        false
    }

    internal suspend fun kmdkSignUp(): Boolean = CoroutineUtils.run {
        try {
            for (i in 0..4) {
                val jo = JSONObject(AntMemberRpcCall.queryActivity())
                if (ResChecker.checkRes(TAG, jo)) {
                    val activityNo = jo.optString("activityNo")
                    if (activityNo.isEmpty()) {
                        continue
                    }
                    if (TimeUtil.getFormatDate().replace("-", "") != activityNo.split("_".toRegex()).dropLastWhile { it.isEmpty() }.toTypedArray().getOrNull(2)) {
                        break
                    }
                    if ("SIGN_UP" == jo.optString("signUpStatus")) {
                        return@run true
                    }
                    if ("UN_SIGN_UP" == jo.optString("signUpStatus")) {
                        val activityPeriodName = jo.optString("activityPeriodName")
                        val joSignUp = JSONObject(AntMemberRpcCall.signUp(activityNo))
                        if (ResChecker.checkRes(TAG, joSignUp)) {
                            Log.other("商家服务🏬[" + activityPeriodName + "开门打卡报名]")
                            return@run true
                        } else {
                            Log.runtime(TAG, joSignUp.optString("errorMsg"))
                            Log.runtime(TAG, joSignUp.toString())
                        }
                    }
                } else {
                    Log.runtime(TAG, "queryActivity")
                    Log.runtime(TAG, jo.toString())
                }
                delay(500)
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "kmdkSignUp err:", t)
        }
        false
    }

    internal fun doMerchantSign(): Boolean = CoroutineUtils.run {
        var handled = false
        try {
            if (doMerchantZcjSignIn()) {
                handled = true
            }
            val homeBeforeSign = queryMerchantHomePage()
            val signInAvailable = homeBeforeSign?.optJSONObject("data")
                ?.takeIf { it.has("signIn") }
                ?.optBoolean("signIn", false)
            if (signInAvailable == false) {
                Log.other("商家服务🏬[每日签到]#首页未显示可签到，今日按已处理")
                return@run true
            }
            val s = AntMemberRpcCall.merchantSign()
            var jo = JSONObject(s)
            if (!ResChecker.checkRes(TAG, jo)) {
                if (!handled) {
                    Log.runtime(TAG, "doMerchantSign err:$s")
                }
                return@run handled
            }
            jo = jo.getJSONObject("data")
            val signResult = jo.optString("signInResult")
            val reward = jo.optString("todayReward")
            if ("SUCCESS" == signResult || "SIGNINED" == signResult) {
                queryMerchantHomePage()
                Log.other("商家服务🏬[每日签到]#获得积分$reward")
                return@run true
            } else {
                val homeAfterSign = queryMerchantHomePage()
                val signInStillAvailable = homeAfterSign?.optJSONObject("data")
                    ?.takeIf { it.has("signIn") }
                    ?.optBoolean("signIn")
                if (signInStillAvailable == false) {
                    Log.other("商家服务🏬[每日签到]#服务端确认今日不可重复签到(signInResult=$signResult)")
                    return@run true
                }
                Log.runtime(TAG, "商家服务🏬[每日签到] 签到结果未确认 signInResult=$signResult raw=$s")
                return@run false
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "doMerchantSign err:", t)
        }
        handled
    }

    private fun queryMerchantHomePage(): JSONObject? = CoroutineUtils.run {
        try {
            val response = JSONObject(AntMemberRpcCall.merchantHomePage())
            if (ResChecker.checkRes(TAG, response)) {
                return@run response
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "queryMerchantHomePage err:", t)
        }
        null
    }

    internal fun doMerchantZcjSignIn(): Boolean = CoroutineUtils.run {
        try {
            val queryResp = JSONObject(AntMemberRpcCall.zcjSignInQuery())
            if (!ResChecker.checkRes(TAG, queryResp)) {
                return@run false
            }
            val button = queryResp.optJSONObject("data")?.optJSONObject("button") ?: return@run false
            when (button.optString("status")) {
                "RECEIVED" -> return@run true
                "UNRECEIVED" -> {
                    val executeResp = JSONObject(AntMemberRpcCall.zcjSignInExecute())
                    if (!ResChecker.checkRes(TAG, executeResp)) {
                        Log.runtime(TAG, "doMerchantZcjSignIn err:$executeResp")
                        return@run false
                    }
                    val data = executeResp.optJSONObject("data")
                    val reward = data?.optString("todayReward").orEmpty()
                    val widgetName = data?.optString("widgetName").orEmpty().ifEmpty { "招财金签到" }
                    if (reward.isNotEmpty()) {
                        Log.other("商家服务🏬[$widgetName]#获得积分$reward")
                    } else {
                        Log.other("商家服务🏬[$widgetName]")
                    }
                    return@run true
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "doMerchantZcjSignIn err:", t)
        }
        false
    }

    internal suspend fun collectMerchantPointBalls(): Boolean = CoroutineUtils.run {
        try {
            val jo = JSONObject(AntMemberRpcCall.merchantBallQuery())
            if (!ResChecker.checkRes(TAG, jo)) {
                return@run false
            }
            val pointBalls = jo.optJSONObject("data")?.optJSONArray("pointBalls") ?: return@run false
            var received = false
            for (i in 0..<pointBalls.length()) {
                val pointBall = pointBalls.optJSONObject(i) ?: continue
                val ballId = pointBall.optString("id")
                if (ballId.isEmpty()) continue
                val ballName = pointBall.optString("name", "积分球")
                val receiveResp = JSONObject(AntMemberRpcCall.ballReceive(ballId))
                if (!ResChecker.checkRes(TAG, receiveResp)) continue
                val pointReceived = receiveResp.optJSONObject("data")?.optString("pointReceived").orEmpty()
                if (pointReceived.isNotEmpty()) {
                    Log.other("商家服务🏬领取[$ballName]#获得积分$pointReceived")
                } else {
                    Log.other("商家服务🏬领取[$ballName]")
                }
                received = true
            }
            return@run received
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "collectMerchantPointBalls err:", t)
        }
        false
    }

    internal suspend fun doMerchantMoreTask(): Unit = CoroutineUtils.run {
        try {
            var orderTaskCode = ""
            for (round in 1..4) {
                var progressChanged = false
                val taskList = mutableListOf<JSONObject>()

                val moreRespStr = AntMemberRpcCall.taskMoreQuery(orderTaskCode)
                if (moreRespStr.isNotEmpty()) {
                    val moreJo = JSONObject(moreRespStr)
                    if (ResChecker.checkRes(TAG, moreJo)) {
                        val data = moreJo.optJSONObject("data")
                        orderTaskCode = data?.optString("orderTaskCode").orEmpty()
                        val tasks = data?.optJSONArray("taskList")
                        if (tasks != null) {
                            for (i in 0 until tasks.length()) {
                                tasks.optJSONObject(i)?.let { taskList.add(it) }
                            }
                        }
                    }
                }

                val serviceRespStr = AntMemberRpcCall.taskServiceQuery()
                if (serviceRespStr.isNotEmpty()) {
                    val serviceJo = JSONObject(serviceRespStr)
                    if (ResChecker.checkRes(TAG, serviceJo)) {
                        val tasks = serviceJo.optJSONObject("data")?.optJSONArray("taskList")
                        if (tasks != null) {
                            for (i in 0 until tasks.length()) {
                                tasks.optJSONObject(i)?.let { taskList.add(it) }
                            }
                        }
                    }
                }

                if (taskList.isEmpty()) {
                    if (round == 1) {
                        Log.other("商家服务🏬[积分任务]#未查询到任务列表")
                    }
                    break
                }

                for (task in taskList) {
                    val taskCode = task.optString("taskCode")
                    if (taskCode == MERCHANT_UNCLOSED_AD_TASK_CODE) continue
                    val title = task.optString("title", task.optString("taskName", "商家任务"))
                    val status = task.optString("status").uppercase(Locale.ROOT)
                    val reward = task.optString("reward", task.optString("point", ""))
                    val pointBallId = task.optString("pointBallId")
                    val bizId = task.optJSONObject("extendLog")?.optJSONObject("bizExtMap")?.optString("bizId").orEmpty()

                    if (status == "NEED_RECEIVE" || ((status == "PROCESSING" || status == "EXCHANGE_PENDING") && (pointBallId.isNotBlank() || bizId.isNotBlank()))) {
                        if (pointBallId.isNotBlank()) {
                            val jo = JSONObject(AntMemberRpcCall.ballReceive(pointBallId))
                            if (ResChecker.checkRes(TAG, jo)) {
                                val pointReceived = jo.optJSONObject("data")?.optString("pointReceived").orEmpty()
                                val logReward = if (pointReceived.isNotEmpty()) pointReceived else reward
                                Log.other("商家服务🏬[$title]#领取积分$logReward")
                                progressChanged = true
                            }
                        } else if (bizId.isNotBlank()) {
                            val jo = JSONObject(AntMemberRpcCall.taskFinish(bizId))
                            if (ResChecker.checkRes(TAG, jo)) {
                                Log.other("商家服务🏬[$title]#领取积分$reward")
                                progressChanged = true
                            }
                        }
                    } else if (status == "UNRECEIVED") {
                        val jo = JSONObject(AntMemberRpcCall.taskReceive(taskCode))
                        if (ResChecker.checkRes(TAG, jo)) {
                            Log.other("商家服务🏬[$title]#领取任务")
                            progressChanged = true
                            delay(300)
                        }
                    } else if (status in setOf("PROCESSING", "PROCESS", "WAIT_COMPLETE", "EXCHANGE_PENDING")) {
                        if (taskCode == MERCHANT_EXAM_TASK_CODE) {
                            val examResp = JSONObject(AntMemberRpcCall.merchantExamPage(taskCode))
                            if (ResChecker.checkRes(TAG, examResp)) {
                                val examData = examResp.optJSONObject("data")
                                if (examData != null && examData.optBoolean("available", false)) {
                                    val actionCode = examData.optString("actionCode").trim()
                                    if (actionCode.isNotEmpty()) {
                                        val produceResp = JSONObject(AntMemberRpcCall.produce(actionCode, MERCHANT_EXAM_PRODUCE_CHANNEL))
                                        if (ResChecker.checkRes(TAG, produceResp)) {
                                            Log.other("商家服务🏬[$title]#完成答题任务")
                                            progressChanged = true
                                        }
                                    }
                                }
                            }
                        } else {
                            val actionCodes = resolveMerchantActionCodes(task)
                            for (actionCode in actionCodes) {
                                val queryActivity = JSONObject(AntMemberRpcCall.actioncode(actionCode))
                                if (!ResChecker.checkRes(TAG, queryActivity)) continue
                                delay(300)
                                val produce = JSONObject(AntMemberRpcCall.produce(actionCode))
                                if (ResChecker.checkRes(TAG, produce)) {
                                    Log.other("商家服务🏬[$title]#完成任务")
                                    progressChanged = true
                                    break
                                }
                            }
                        }
                    }
                }

                if (!progressChanged) break
                delay(500)
            }

            collectMerchantPointBalls()
            setFlagToday(StatusFlags.FLAG_ANTMEMBER_MERCHANT_MORE_TASK_DONE)
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "doMerchantMoreTask err:", t)
        }
    }

    private fun resolveMerchantActionCodes(task: JSONObject): List<String> {
        val candidates = LinkedHashSet<String>()
        val buttonActionCode = task.optJSONObject("button")
            ?.optJSONObject("extInfo")
            ?.optString("actionCode")
            .orEmpty()
        addMerchantActionCodeCandidates(candidates, buttonActionCode)

        val taskActionCode = task.optString("actionCode")
        addMerchantActionCodeCandidates(candidates, taskActionCode)

        val taskCode = task.optString("taskCode")
        if (task.has("sendPointImmediately") && taskCode.isNotEmpty()) {
            addMerchantActionCodeCandidate(candidates, "${taskCode}_VIEWED")
        }
        addMerchantActionCodeCandidate(candidates, resolveDefaultActionCode(taskCode))
        return candidates.toList()
    }

    internal fun resolveDefaultActionCode(taskCode: String): String? = when (taskCode) {
        "SYH_CPC_DYNAMIC" -> "SYH_CPC_DYNAMIC_VIEWED"
        "JFLLRW_TASK" -> "JFLL_VIEWED"
        "ZFBHYLLRW_TASK" -> "ZFBHYLL_VIEWED"
        "QQKLLRW_TASK" -> "QQKLL_VIEWED"
        "RCR_RWZX_LLRW_TASK" -> "rcr_llrw_VIEWED"
        "SSLLRW_TASK" -> "SSLL_VIEWED"
        "CYLLRW_TASK" -> "CYLLRW_VIEWED"
        "ELMGYLLRW2_TASK" -> "ELMGYLL_VIEWED"
        "ZMXYLLRW_TASK" -> "ZMXYLL_VIEWED"
        "GXYKPDDYH_TASK" -> "xykhkzd_VIEWED"
        "HHKLLRW_TASK" -> "HHKLLX_VIEWED"
        "TBNCLLRW_TASK" -> "TBNCLLRW_TASK_VIEWED"
        else -> null
    }

    internal fun addMerchantActionCodeCandidates(candidates: LinkedHashSet<String>, actionCode: String?) {
        val normalizedActionCode = actionCode.orEmpty().trim()
        if (normalizedActionCode.isEmpty()) return
        candidates.add(normalizedActionCode)
        if (!normalizedActionCode.endsWith("_VIEWED")) {
            candidates.add("${normalizedActionCode}_VIEWED")
        }
    }

    private fun addMerchantActionCodeCandidate(candidates: LinkedHashSet<String>, actionCode: String?) {
        val normalizedActionCode = actionCode.orEmpty().trim()
        if (normalizedActionCode.isNotEmpty()) {
            candidates.add(normalizedActionCode)
        }
    }

    private suspend fun runMerchantActivityTasks() {
        val taskCenInfo = "MZVPQ0DScvD6NjaPJzk8iJ41BasQ3Mol"
        try {
            val listRaw = AntMemberRpcCall.queryMerchantActivityTasks(taskCenInfo)
            if (listRaw.isEmpty()) return
            val listJo = JSONObject(listRaw)
            if (!listJo.optBoolean("success")) return
            val tasks = listJo.optJSONArray("taskDetailList") ?: return

            var allSettled = true
            for (i in 0 until tasks.length()) {
                val task = tasks.optJSONObject(i) ?: continue
                val taskId = task.optString("taskId")
                if (taskId.isBlank()) continue
                if (task.optString("taskType") != "BROWSER" || !task.optBoolean("canAccess", true)) continue
                val desc = task.optJSONObject("taskMaterial")?.optString("taskDesc").orEmpty().ifBlank { taskId }
                if (TaskBlacklist.isTaskInBlacklist(desc) || TaskBlacklist.isTaskInBlacklist(taskId)) continue

                var status = task.optString("taskProcessStatus")
                if (status == "RECEIVE_SUCCESS") continue
                if (status == "NONE_SIGNUP") {
                    val signRaw = AntMemberRpcCall.triggerMerchantActivityTask(taskId, "signup", taskCenInfo)
                    val signJo = runCatching { JSONObject(signRaw) }.getOrNull()
                    if (signJo == null || !signJo.optBoolean("success")) {
                        allSettled = false
                        val errCode = signJo?.optString("resultCode").orEmpty()
                        val errMsg = signJo?.optString("resultDesc").orEmpty()
                        TaskBlacklist.autoAddToBlacklist(taskId, desc, errCode, errMsg)
                        Log.error(TAG, "商家服务🏬活动中心报名失败[$desc]: $signRaw")
                        continue
                    }
                    status = "NOT_DONE"
                    delay(400)
                }
                if (status == "NOT_DONE") {
                    val sendRaw = AntMemberRpcCall.triggerMerchantActivityTask(taskId, "send", taskCenInfo)
                    val sendJo = runCatching { JSONObject(sendRaw) }.getOrNull()
                    if (sendJo == null || !sendJo.optBoolean("success")) {
                        allSettled = false
                        val errCode = sendJo?.optString("resultCode").orEmpty()
                        val errMsg = sendJo?.optString("resultDesc").orEmpty()
                        TaskBlacklist.autoAddToBlacklist(taskId, desc, errCode, errMsg)
                        Log.error(TAG, "商家服务🏬活动中心执行失败[$desc]: $sendRaw")
                        continue
                    }
                    val prizes = sendJo.optJSONArray("prizeSendInfo")
                    for (j in 0 until (prizes?.length() ?: 0)) {
                        val prize = prizes?.optJSONObject(j) ?: continue
                        if (prize.optString("sendStatus") != "SUCCESS") continue
                        val amount = prize.optJSONObject("price")?.optString("amount").orEmpty()
                        Log.other("商家服务🏬活动中心[$desc]#${if (amount.isNotEmpty()) "${amount}元" else "已完成"}")
                    }
                    delay(400)
                } else {
                    allSettled = false
                }
            }
            if (allSettled) {
                setFlagToday("antMember::merchantActivityDone")
            }
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            Log.printStackTrace(TAG, "runMerchantActivityTasks err:", t)
        }
    }
}
