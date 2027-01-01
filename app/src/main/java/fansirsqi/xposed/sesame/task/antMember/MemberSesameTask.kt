package fansirsqi.xposed.sesame.task.antMember

import fansirsqi.xposed.sesame.data.Status.Companion.setFlagToday
import fansirsqi.xposed.sesame.data.StatusFlags
import fansirsqi.xposed.sesame.util.CoroutineUtils
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.ResChecker
import fansirsqi.xposed.sesame.util.TaskBlacklist
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.util.Objects

/**
 * 芝麻信用日常任务、小目标、瓜分活动、芝麻粒收取与积分宝箱执行器。
 */
internal object MemberSesameTask {

    private val TAG: String = AntMember.TAG

    suspend fun doAllAvailableSesameTask(): Unit = CoroutineUtils.run {
        try {
            val s = AntMemberRpcCall.queryAvailableSesameTask()
            delay(500)
            var jo = JSONObject(s)
            if (jo.has("resData")) {
                jo = jo.getJSONObject("resData")
            }
            if (!ResChecker.checkRes(TAG, jo)) {
                Log.error(
                    "$TAG.doAllAvailableSesameTask.queryAvailableSesameTask", "芝麻信用💳[查询任务响应失败]#$s"
                )
                return
            }

            val taskObj = jo.getJSONObject("data")
            var totalTasks = 0
            var completedTasks = 0
            var skippedTasks = 0

            // 处理日常任务
            if (taskObj.has("dailyTaskListVO")) {
                val dailyTaskListVO = taskObj.getJSONObject("dailyTaskListVO")

                if (dailyTaskListVO.has("waitCompleteTaskVOS")) {
                    val waitCompleteTaskVOS = dailyTaskListVO.getJSONArray("waitCompleteTaskVOS")
                    totalTasks += waitCompleteTaskVOS.length()
                    Log.runtime(
                        TAG, "芝麻信用💳[待完成任务]#开始处理(" + waitCompleteTaskVOS.length() + "个)"
                    )
                    val results: IntArray = AntMember.joinAndFinishSesameTaskWithResult(waitCompleteTaskVOS)
                    completedTasks += results[0]
                    skippedTasks += results[1]
                }

                if (dailyTaskListVO.has("waitJoinTaskVOS")) {
                    val waitJoinTaskVOS = dailyTaskListVO.getJSONArray("waitJoinTaskVOS")
                    totalTasks += waitJoinTaskVOS.length()
                    Log.runtime(
                        TAG, "芝麻信用💳[待加入任务]#开始处理(" + waitJoinTaskVOS.length() + "个)"
                    )
                    val results: IntArray = AntMember.joinAndFinishSesameTaskWithResult(waitJoinTaskVOS)
                    completedTasks += results[0]
                    skippedTasks += results[1]
                }
            }

            // 处理toCompleteVOS任务
            if (taskObj.has("toCompleteVOS")) {
                val toCompleteVOS = taskObj.getJSONArray("toCompleteVOS")
                totalTasks += toCompleteVOS.length()
                Log.runtime(
                    TAG, "芝麻信用💳[toCompleteVOS任务]#开始处理(" + toCompleteVOS.length() + "个)"
                )
                val results: IntArray = AntMember.joinAndFinishSesameTaskWithResult(toCompleteVOS)
                completedTasks += results[0]
                skippedTasks += results[1]
            }

            // 统计结果并决定是否关闭开关
            Log.runtime(
                TAG, "芝麻信用💳[任务处理完成]#总任务:" + totalTasks + "个, 完成:" + completedTasks + "个, 跳过:" + skippedTasks + "个"
            )

            // 如果所有任务都已完成或跳过（没有剩余可完成任务），关闭开关
            if (totalTasks > 0 && (completedTasks + skippedTasks) >= totalTasks) {
                setFlagToday(StatusFlags.FLAG_ANTMEMBER_DO_ALL_SESAME_TASK)
                Log.runtime(TAG, "芝麻信用💳[已全部完成任务，临时关闭]")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG + "doAllAvailableSesameTask err", t)
        }
    }

    /**
     * 芝麻信用小目标：自动加入并完成每日打卡，回查确认当天的 CHECKED 状态
     */
    suspend fun handleSmallGoals() {
        try {
            val listRes = AntMemberRpcCall.querySmallGoals()
            if (listRes.isEmpty()) return
            val jo = JSONObject(listRes)
            if (!ResChecker.checkRes(TAG, jo)) return
            val data = jo.optJSONObject("data") ?: return
            val businessDate = data.optJSONObject("meta")?.optString("businessDate").orEmpty()
            val goals = data.optJSONArray("goals") ?: data.optJSONArray("goalList") ?: return

            for (i in 0 until goals.length()) {
                val goal = goals.optJSONObject(i) ?: continue
                val goalId = goal.optString("goalId").ifEmpty { goal.optString("id") }
                val title = goal.optString("title").ifEmpty { goal.optString("goalName", goalId) }
                if (goalId.isEmpty() || TaskBlacklist.isTaskInBlacklist(title)) continue

                var action = goal.optString("action").uppercase()
                var joined = goal.optBoolean("joined", false)
                var instance = goal.optJSONObject("goalInstance")

                if (action == "JOIN" || !joined) {
                    val joinRaw = AntMemberRpcCall.joinSmallGoal(goalId)
                    val joinJo = runCatching { JSONObject(joinRaw) }.getOrNull()
                    if (joinJo == null || !ResChecker.checkRes(TAG, joinJo)) {
                        Log.error(TAG, "芝麻小目标加入失败[$title]: $joinRaw")
                        continue
                    }
                    delay(500)
                    val refreshed = runCatching { JSONObject(AntMemberRpcCall.querySmallGoals()) }.getOrNull()
                    val refGoals = refreshed?.optJSONObject("data")?.let { d ->
                        d.optJSONArray("goals") ?: d.optJSONArray("goalList")
                    }
                    val updated = (0 until (refGoals?.length() ?: 0))
                        .mapNotNull { refGoals?.optJSONObject(it) }
                        .firstOrNull { it.optString("goalId").ifEmpty { it.optString("id") } == goalId }
                    if (updated != null) {
                        action = updated.optString("action").uppercase()
                        joined = updated.optBoolean("joined", false)
                        instance = updated.optJSONObject("goalInstance")
                    }
                }

                if (joined && action == "CHECKIN") {
                    val instanceId = instance?.optString("operationGoalInstanceId").orEmpty()
                    if (instanceId.isEmpty()) continue
                    val checkinRaw = AntMemberRpcCall.checkinSmallGoal(goalId, instanceId)
                    val checkinJo = runCatching { JSONObject(checkinRaw) }.getOrNull()
                    if (checkinJo == null || !ResChecker.checkRes(TAG, checkinJo)) {
                        Log.error(TAG, "芝麻小目标打卡失败[$title]: $checkinRaw")
                        continue
                    }
                    val acceptedDate = checkinJo.optJSONObject("data")?.optString("acceptedDate").orEmpty()
                    delay(500)
                    val refreshed = runCatching { JSONObject(AntMemberRpcCall.querySmallGoals()) }.getOrNull()
                    val refData = refreshed?.optJSONObject("data")
                    val refDate = refData?.optJSONObject("meta")?.optString("businessDate").orEmpty().ifEmpty { businessDate }
                    val refGoals = refData?.let { d -> d.optJSONArray("goals") ?: d.optJSONArray("goalList") }
                    val updatedGoal = (0 until (refGoals?.length() ?: 0))
                        .mapNotNull { refGoals?.optJSONObject(it) }
                        .firstOrNull { it.optString("goalId").ifEmpty { it.optString("id") } == goalId }
                    val refInstance = updatedGoal?.optJSONObject("goalInstance")
                    val days = refInstance?.optJSONArray("days")
                    val targetDate = acceptedDate.ifEmpty { refDate }
                    val confirmed = targetDate.isNotEmpty() && days != null && (0 until days.length()).any { idx ->
                        val day = days.optJSONObject(idx)
                        day != null && day.optString("date") == targetDate && day.optString("state") == "CHECKED"
                    }
                    if (confirmed) {
                        Log.other("芝麻小目标[当日打卡已确认] $title date=$targetDate 累计${refInstance?.optInt("checkedCount", 0)}天")
                    }
                }
            }
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            Log.printStackTrace(TAG, "handleSmallGoals err:", t)
        }
    }

    /**
     * 芝麻粒瓜分活动报名：校验轮次、余额与报名状态，报名后回查 SIGNED 确认
     */
    suspend fun handleSplitActivity() {
        var taskKey = "芝麻粒瓜分报名"
        if (TaskBlacklist.isTaskInBlacklist(taskKey)) return
        var raw = ""
        try {
            raw = AntMemberRpcCall.querySplitActivity()
            if (raw.isEmpty()) return
            val response = JSONObject(raw)
            if (!ResChecker.checkRes(TAG, response)) {
                Log.error(TAG, "瓜分活动查询失败: $raw")
                return
            }
            val data = response.optJSONObject("data") ?: return
            if (data.optBoolean("degrade")) return
            val activity = data.optJSONObject("activityVO") ?: return
            if (activity.optBoolean("end")) return
            val round = data.optJSONObject("roundVO")?.optString("round").orEmpty()
            if (round.isEmpty()) return
            taskKey = "芝麻粒瓜分报名:$round"
            if (TaskBlacklist.isTaskInBlacklist(taskKey)) return

            val playStatus = data.optJSONObject("playVO")?.optString("status").orEmpty()
            if (playStatus == "SIGNED") {
                Log.runtime(TAG, "瓜分芝麻粒[已报名] round=$round")
                return
            }

            val cost = activity.optLong("signCostPoint", -1L)
            val balance = data.optLong("zmlBalance", -1L)
            if (cost < 0 || balance < 0) return
            if (balance < cost) {
                Log.other("瓜分芝麻粒[余额不足] 需要${cost}粒，当前${balance}粒")
                return
            }

            raw = AntMemberRpcCall.signSplitActivity()
            val signed = JSONObject(raw)
            if (!ResChecker.checkRes(TAG, signed) || signed.optJSONObject("data")?.optBoolean("success") != true) {
                Log.error(TAG, "瓜分活动报名失败: $raw")
                return
            }

            delay(500)
            raw = AntMemberRpcCall.querySplitActivity()
            val refreshed = JSONObject(raw)
            val after = refreshed.optJSONObject("data")
            if (ResChecker.checkRes(TAG, refreshed) && after != null &&
                after.optJSONObject("roundVO")?.optString("round") == round &&
                after.optJSONObject("playVO")?.optString("status") == "SIGNED"
            ) {
                Log.other("瓜分芝麻粒[报名已确认] round=$round 消耗${cost}粒")
            } else {
                Log.error(TAG, "瓜分活动报名后未确认 SIGNED: $raw")
            }
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            Log.printStackTrace(TAG, "瓜分芝麻粒处理异常 raw=$raw", t)
        }
    }

    /**
     * 芝麻粒福利签到：查询签到任务列表，今日可签到时完成签到
     */
    fun doSesameZmlCheckIn() {
        try {
            val checkInRes = AntMemberRpcCall.zmlCheckInQueryTaskLists()
            val checkInJo = JSONObject(checkInRes)
            if (ResChecker.checkRes(TAG, checkInJo)) {
                val data = checkInJo.optJSONObject("data")
                if (data != null) {
                    val currentDay = data.optJSONObject("currentDateCheckInTaskVO")
                    if (currentDay != null) {
                        val status = currentDay.optString("status")
                        val checkInDate = currentDay.optString("checkInDate")
                        if ("CAN_COMPLETE" == status && !checkInDate.isEmpty()) {
                            // 信誉主页签到
                            val completeRes = AntMemberRpcCall.zmCheckInCompleteTask(checkInDate, "zml")
                            try {
                                val completeJo = JSONObject(completeRes)
                                if (ResChecker.checkRes(TAG, completeJo)) {
                                    val prize = completeJo.optJSONObject("data")
                                    val num = prize?.optInt(
                                        "zmlNum", if (prize.optJSONObject("prize") != null) Objects.requireNonNull(
                                            prize.optJSONObject("prize")
                                        ).optInt("num", 0) else 0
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
        } catch (t: Throwable) {
            Log.printStackTrace("$TAG.doSesameZmlCheckIn", t)
        }
    }

    fun doSesameAlchemyNextDayAward() = CoroutineUtils.run {
        try {
            // ===== 调用领取奖励 RPC =====

            val awardRes = AntMemberRpcCall.Zmxy.Alchemy.claimAward()

            val jo = JSONObject(awardRes)

            if (!ResChecker.checkRes(TAG, jo)) {
                Log.error("芝麻炼金⚗️[次日奖励失败]：$awardRes")
                // 即使失败也要设 flag，避免卡死重复调用
                setFlagToday(StatusFlags.FLAG_ZMXY_ALCHEMY_NEXT_DAY_AWARD)
                return@run
            }

            val data = jo.optJSONObject("data")
            var gotNum = 0

            if (data != null) {
                // 解析奖励数组
                val arr = data.optJSONArray("alchemyAwardSendResultVOS")
                if (arr != null && arr.length() > 0) {
                    val item = arr.optJSONObject(0)
                    if (item != null) {
                        gotNum = item.optInt("pointNum", 0)
                    }
                }
            }

            if (gotNum > 0) {
                Log.other("芝麻炼金⚗️[次日奖励领取成功]#获得" + gotNum + "粒")
            } else {
                Log.runtime("芝麻炼金⚗️[次日奖励无奖励] 已领取或无可领奖励")
            }

            // ★★★★★ 不论有无奖励都标记今日完成 ★★★★★
            setFlagToday(StatusFlags.FLAG_ZMXY_ALCHEMY_NEXT_DAY_AWARD)
        } catch (t: Throwable) {
            Log.printStackTrace("doSesameAlchemyNextDayAward", t)
            // 异常也要标记，否则会无限尝试
            setFlagToday(StatusFlags.FLAG_ZMXY_ALCHEMY_NEXT_DAY_AWARD)
        }
    }

    /**
     * 芝麻粒收取
     * @param withOneClick 启用一键收取
     */
    suspend fun collectSesame(withOneClick: Boolean): Unit = CoroutineUtils.run {
        try {
            var jo = JSONObject(AntMemberRpcCall.queryCreditFeedback())
            delay(500)
            if (!ResChecker.checkRes(TAG, jo)) {
                Log.error(
                    "$TAG.collectSesame.queryCreditFeedback", "芝麻信用💳[查询未领取芝麻粒响应失败]#$jo"
                )
                return
            }
            val availableCollectList = jo.getJSONArray("creditFeedbackVOS")
            if (withOneClick) {
                delay(2000)
                jo = JSONObject(AntMemberRpcCall.collectAllCreditFeedback())
                delay(2000)
                if (!ResChecker.checkRes(TAG, jo)) {
                    Log.error(
                        "$TAG.collectSesame.collectAllCreditFeedback", "芝麻信用💳[一键收取芝麻粒响应失败]#$jo"
                    )
                    return
                }
            }
            for (i in 0..<availableCollectList.length()) {
                jo = availableCollectList.getJSONObject(i)
                if ("UNCLAIMED" != jo.getString("status")) {
                    continue
                }
                val title = jo.getString("title")
                val creditFeedbackId = jo.getString("creditFeedbackId")
                val potentialSize = jo.getString("potentialSize")
                if (!withOneClick) {
                    jo = JSONObject(AntMemberRpcCall.collectCreditFeedback(creditFeedbackId))
                    delay(2000)
                    if (!ResChecker.checkRes(TAG, jo)) {
                        Log.error(
                            "$TAG.collectSesame.collectCreditFeedback", "芝麻信用💳[收取芝麻粒响应失败]#$jo"
                        )
                        continue
                    }
                }
                Log.other("芝麻信用💳[" + title + "]#" + potentialSize + "粒" + (if (withOneClick) "(一键收取)" else ""))
            }

            // 收取完成后处理积分宝箱
            handlePointTreasureBox()
        } catch (t: Throwable) {
            Log.printStackTrace("$TAG.collectSesame", t)
        }
    }

    /**
     * 积分宝箱：可领取时开启并回查确认
     * @return false 表示宝箱状态未确认，保留后续重试
     */
    fun handlePointTreasureBox(): Boolean {
        try {
            val queryJo = JSONObject(AntMemberRpcCall.queryPointTreasureBox())
            if (!ResChecker.checkRes(TAG, queryJo)) {
                Log.error("$TAG.handlePointTreasureBox", "积分宝箱查询失败:$queryJo")
                return false
            }
            val data = queryJo.optJSONObject("data") ?: return false
            if (!data.optBoolean("hasBox", false) || "WAIT_CLAIM" != data.optString("status")) {
                return true
            }
            val openJo = JSONObject(AntMemberRpcCall.openPointTreasureBox())
            if (!ResChecker.checkRes(TAG, openJo)) {
                Log.error("$TAG.handlePointTreasureBox", "开启积分宝箱失败:$openJo")
                return false
            }
            val reward = openJo.optJSONObject("data")?.optInt("rewardAmount", 0) ?: 0
            Log.other("芝麻信用💳[开启积分宝箱]#获得${reward}粒")

            val refreshedJo = JSONObject(AntMemberRpcCall.queryPointTreasureBox())
            if (!ResChecker.checkRes(TAG, refreshedJo)) {
                Log.error("$TAG.handlePointTreasureBox", "积分宝箱回查失败:$refreshedJo")
                return false
            }
            val refreshedData = refreshedJo.optJSONObject("data") ?: return false
            if (refreshedData.optBoolean("hasBox", false) && refreshedData.optString("status") == "WAIT_CLAIM") {
                Log.error("$TAG.handlePointTreasureBox", "开启积分宝箱后仍为WAIT_CLAIM，停止重复提交")
                return false
            }
            return true
        } catch (t: Throwable) {
            Log.printStackTrace("$TAG.handlePointTreasureBox", t)
            return false
        }
    }
}
