package fansirsqi.xposed.sesame.task.antSports

import fansirsqi.xposed.sesame.data.Status
import fansirsqi.xposed.sesame.data.StatusFlags
import fansirsqi.xposed.sesame.model.BaseModel
import fansirsqi.xposed.sesame.util.GlobalThreadPools
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.RandomUtil
import fansirsqi.xposed.sesame.util.ResChecker
import fansirsqi.xposed.sesame.util.TaskBlacklist
import fansirsqi.xposed.sesame.util.TimeUtil
import org.json.JSONArray
import org.json.JSONObject
import java.util.Random
import kotlin.math.max
import kotlin.math.min

/**
 * 健康岛（Neverland）子任务：签到、任务大厅、浏览任务、捡泡泡与自动走路建造。
 */
@Suppress("GrazieInspection")
internal class SportsNeverlandTask(
    private val neverlandTask: Boolean,
    private val neverlandGrid: Boolean,
    private val neverlandGridStepCount: Int
) {

    private val TAG = "Neverland"

    /** @brief 最大失败次数（优先使用 BaseModel 配置，默认 5 次） */
    private val MAX_ERROR_COUNT: Int =
        if (BaseModel.setMaxErrorCount.value > 0) BaseModel.setMaxErrorCount.value else 5

    /** @brief 任务循环间隔（毫秒） */
    private val TASK_LOOP_DELAY: Long = 1000

    /**
     * @brief 健康岛任务入口
     */
    fun runNeverland() {
        try {
            Log.runtime(TAG, "开始执行健康岛任务")
            if (neverlandTask) {
                // 1. 签到
                neverlandDoSign()
                // 2. 任务大厅循环处理
                loopHandleTaskCenter()
                // 3. 浏览任务
                handleHealthIslandTask()
                // 4. 捡泡泡
                neverlandPickAllBubble()
            }

            if (neverlandGrid) {
                // 5. 自动走路建造
                neverlandAutoTask()
            }

            Log.runtime(TAG, "健康岛任务结束")
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "runNeverland err:", t)
        }
    }

    // ---------------------------------------------------------------
    // 1. 健康岛签到
    // ---------------------------------------------------------------

    /**
     * @brief 健康岛签到流程
     */
    private fun neverlandDoSign() {
        try {
            if (Status.hasFlagToday("AntSports::neverlandDoSign::已签到")) return

            Log.runtime(TAG, "健康岛 · 检查签到状态")
            val jo = JSONObject(AntSportsRpcCall.NeverlandRpcCall.querySign(3, "jkdsportcard"))

            if (!ResChecker.checkRes(TAG + "查询签到失败:", jo) ||
                !ResChecker.checkRes(TAG, jo) ||
                jo.optJSONObject("data") == null
            ) {
                val errorCode = jo.optString("errorCode", "")
                if ("ALREADY_SIGN_IN" == errorCode ||
                    "已签到" == jo.optString("errorMsg", "")
                ) {
                    Status.setFlagToday("AntSports::neverlandDoSign::已签到")
                }
                return
            }

            val data = jo.getJSONObject("data")
            val signInfo = data.optJSONObject("continuousSignInfo")
            if (signInfo != null && signInfo.optBoolean("signedToday", false)) {
                Log.runtime(
                    TAG,
                    "今日已签到 ✔ 连续：${signInfo.optInt("continuitySignedDayCount")} 天"
                )
                return
            }

            Log.runtime(TAG, "健康岛 · 正在签到…")
            val signRes = JSONObject(AntSportsRpcCall.NeverlandRpcCall.takeSign(3, "jkdsportcard"))

            if (!ResChecker.checkRes(TAG + "签到失败:", signRes) ||
                !ResChecker.checkRes(TAG, signRes) ||
                signRes.optJSONObject("data") == null
            ) {
                Log.error(TAG, "takeSign raw=$signRes")
                Status.setFlagToday("AntSports::neverlandDoSign::已签到")
                return
            }

            val signData = signRes.getJSONObject("data")
            val reward = signData.optJSONObject("continuousDoSignInVO")
            val rewardAmount = reward?.optInt("rewardAmount", 0) ?: 0
            val rewardType = reward?.optString("rewardType", "") ?: ""
            val signInfoAfter = signData.optJSONObject("continuousSignInfo")
            val newContinuity = signInfoAfter?.optInt("continuitySignedDayCount", -1) ?: -1

            Log.other(
                "健康岛签到成功 🎉 +" + rewardAmount + rewardType +
                        " 连续：" + newContinuity + " 天"
            )
            Status.setFlagToday("AntSports::neverlandDoSign::已签到")
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "neverlandDoSign err:$t", t)
        }
    }

    // ---------------------------------------------------------------
    // 2. 任务大厅循环处理
    // ---------------------------------------------------------------

    /**
     * @brief 循环处理健康岛任务大厅中的 PROMOKERNEL_TASK & LIGHT_TASK
     */
    private fun loopHandleTaskCenter() {
        var errorCount = 0
        Log.runtime(TAG, "开始循环处理任务大厅（失败限制：$MAX_ERROR_COUNT 次）")

        while (true) {
            try {
                if (errorCount >= MAX_ERROR_COUNT) {
                    Log.error(TAG, "任务处理失败次数达到上限，停止循环")
                    Status.setFlagToday(StatusFlags.FLAG_ANTSPORTS_TASK_CENTER_DONE)
                    break
                }

                val taskCenterResp = JSONObject(AntSportsRpcCall.NeverlandRpcCall.queryTaskCenter())
                if (!ResChecker.checkRes(TAG, taskCenterResp) ||
                    taskCenterResp.optJSONObject("data") == null
                ) {
                    errorCount++
                    GlobalThreadPools.sleepCompat(TASK_LOOP_DELAY)
                    continue
                }

                val taskList = taskCenterResp.getJSONObject("data").optJSONArray("taskCenterTaskVOS")
                if (taskList == null || taskList.length() == 0) {
                    Log.other("任务中心为空，无任务可处理")
                    break
                }

                val pendingTasks = mutableListOf<JSONObject>()
                for (i in 0 until taskList.length()) {
                    val task = taskList.optJSONObject(i) ?: continue

                    val title = task.optString("title", task.optString("taskName", "未知任务"))
                    val type = task.optString("taskType", "")
                    val status = task.optString("taskStatus", "")
                    val taskId = task.optString("id", task.optString("taskId", ""))

                    if ("NOT_SIGNUP" == status) {
                        Log.runtime(TAG, "任务 [$title] 需要手动报名，已自动拉黑并跳过")
                        if (taskId.isNotEmpty()) {
                            TaskBlacklist.addToBlacklist(taskId, title)
                        }
                        continue
                    }

                    if (TaskBlacklist.isTaskInBlacklist(taskId)) continue

                    if (("PROMOKERNEL_TASK" == type || "LIGHT_TASK" == type) &&
                        "FINISHED" != status
                    ) {
                        pendingTasks.add(task)
                    }
                }

                if (pendingTasks.isEmpty()) {
                    Log.runtime(TAG, "没有可处理或领取的任务，退出循环")
                    break
                }

                Log.runtime(TAG, "本次发现 ${pendingTasks.size} 个可处理任务（含待领取）")

                var currentBatchError = 0
                for (task in pendingTasks) {
                    val ok = handleSingleTask(task)
                    if (!ok) currentBatchError++
                    GlobalThreadPools.sleepCompat(3000)
                }

                errorCount += currentBatchError
                Log.runtime(TAG, "当前批次执行完毕，准备下一次刷新检查")
                GlobalThreadPools.sleepCompat(TASK_LOOP_DELAY)
            } catch (t: Throwable) {
                errorCount++
                Log.printStackTrace(TAG, "循环异常", t)
            }
        }
    }

    /**
     * @brief 处理单个大厅任务
     */
    private fun handleSingleTask(task: JSONObject): Boolean {
        return try {
            val title = task.optString("title", "未知任务")
            val type = task.optString("taskType", "")
            val status = task.optString("taskStatus", "")
            val jumpLink = task.optString("jumpLink", "")

            Log.runtime(TAG, "任务：[$title] 状态：$status 类型：$type")

            if ("TO_RECEIVE" == status) {
                try {
                    task.put("scene", "MED_TASK_HALL")
                    if (!task.has("source")) {
                        task.put("source", "jkdsportcard")
                    }

                    val res = JSONObject(AntSportsRpcCall.NeverlandRpcCall.taskReceive(task))
                    if (res.optBoolean("success", false)) {
                        val data = res.optJSONObject("data")
                        var rewardDetail = ""
                        if (data != null && data.has("userItems")) {
                            val items = data.getJSONArray("userItems")
                            val sb = StringBuilder()
                            for (i in 0 until items.length()) {
                                val item = items.getJSONObject(i)
                                val name = item.optString("name", "未知奖励")
                                val amount = item.optInt("modifyCount", 0)
                                val total = item.optInt("count", 0)
                                sb.append("[").append(name)
                                    .append(" +").append(amount)
                                    .append(" (余:").append(total).append(")] ")
                            }
                            rewardDetail = sb.toString()
                        }
                        Log.runtime(TAG, "完成[$title]✔$rewardDetail")
                        return true
                    } else {
                        val errorMsg = res.optString("errorMsg", "未知错误")
                        val errorCode = res.optString("errorCode", "UNKNOWN")
                        Log.error(TAG, "❌ 奖励领取失败 [$errorCode]: $errorMsg")
                        return false
                    }
                } catch (e: Exception) {
                    Log.error(TAG, "领取流程异常: ${e.message}")
                    return false
                }
            }

            if ("SIGNUP_COMPLETE" == status || "INIT" == status) {
                return when (type) {
                    "PROMOKERNEL_TASK" -> handlePromoKernelTask(task, title)
                    "LIGHT_TASK" -> handleLightTask(task, title, jumpLink)
                    else -> {
                        Log.error(TAG, "未处理的任务类型：$type")
                        false
                    }
                }
            }

            Log.runtime(TAG, "任务状态为 $status，跳过执行")
            true
        } catch (e: Exception) {
            Log.printStackTrace(TAG, "handleSingleTask 异常", e)
            false
        }
    }

    // ---------------------------------------------------------------
    // 3. 健康岛浏览任务
    // ---------------------------------------------------------------

    /**
     * @brief 处理健康岛浏览任务（LIGHT_FEEDS_TASK）
     */
    private fun handleHealthIslandTask() {
        try {
//                Log.runtime(TAG, "开始检查健康岛浏览任务")
            var hasTask = true
            while (hasTask) {
                val taskInfoResp = JSONObject(
                    AntSportsRpcCall.NeverlandRpcCall.queryTaskInfo(
                        "health-island",
                        "LIGHT_FEEDS_TASK"
                    )
                )

                if (!ResChecker.checkRes(TAG + "查询健康岛浏览任务失败:", taskInfoResp) ||
                    taskInfoResp.optJSONObject("data") == null
                ) {
                    Log.error(TAG, "健康岛浏览任务查询失败 [$taskInfoResp] 请关闭此功能")
                    return
                }

                val taskInfos = taskInfoResp.getJSONObject("data").optJSONArray("taskInfos")
                if (taskInfos == null || taskInfos.length() == 0) {
                    Log.runtime(TAG, "健康岛浏览任务列表为空")
                    hasTask = false
                    continue
                }

                for (i in 0 until taskInfos.length()) {
                    val taskInfo = taskInfos.getJSONObject(i)
                    val encryptValue = taskInfo.optString("encryptValue")
                    val energyNum = taskInfo.optInt("energyNum", 0)
                    val viewSec = taskInfo.optInt("viewSec", 15)

                    if (encryptValue.isEmpty()) {
                        Log.error(TAG, "健康岛任务 encryptValue 为空，跳过")
                        continue
                    }

                    Log.runtime(TAG, "健康岛浏览任务：能量+$energyNum，需等待${viewSec}秒")
                    GlobalThreadPools.sleepCompat((viewSec / 3).toLong())

                    val receiveResp = JSONObject(
                        AntSportsRpcCall.NeverlandRpcCall.energyReceive(
                            encryptValue,
                            energyNum,
                            "LIGHT_FEEDS_TASK",
                            null
                        )
                    )
                    if (ResChecker.checkRes(TAG + "领取健康岛任务奖励:", receiveResp) &&
                        ResChecker.checkRes(TAG, receiveResp)
                    ) {
                        Log.other("✅ 健康岛浏览任务完成，获得能量+$energyNum")
                    } else {
                        Log.error(TAG, "健康岛任务领取失败: $receiveResp")
                    }

                    GlobalThreadPools.sleepCompat(1000)
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "handleHealthIslandTask err", t)
        }
    }

    // ---------------------------------------------------------------
    // 4. PROMOKERNEL_TASK / LIGHT_TASK 处理
    // ---------------------------------------------------------------

    /**
     * @brief 处理 PROMOKERNEL_TASK（活动类任务）
     */
    private fun handlePromoKernelTask(task: JSONObject, title: String): Boolean {
        return try {
            task.put("scene", "MED_TASK_HALL")
            val res = JSONObject(AntSportsRpcCall.NeverlandRpcCall.taskSend(task))
            if (ResChecker.checkRes(TAG, res)) {
                Log.other("✔ 活动任务完成：$title")
                true
            } else {
                Log.error(TAG, "taskSend 失败: $task 响应：$res")
                false
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, "handlePromoKernelTask 处理 PROMOKERNEL_TASK 异常（$title）", e)
            false
        }
    }

    /**
     * @brief 处理 LIGHT_TASK（浏览类任务）
     */
    private fun handleLightTask(task: JSONObject, title: String, jumpLink: String): Boolean {
        return try {
            var bizId = task.optString("bizId", "")
            if (bizId.isEmpty()) {
                val logExtMap = task.optJSONObject("logExtMap")
                if (logExtMap != null) {
                    bizId = logExtMap.optString("bizId", "")
                }
            }

            if (bizId.isEmpty()) {
                Log.error(TAG, "LIGHT_TASK 未找到 bizId：$title jumpLink=$jumpLink")
                return false
            }

            val res = JSONObject(AntSportsRpcCall.NeverlandRpcCall.finish(bizId))
            if (res.optBoolean("success", false) ||
                "0" == res.optString("errCode", "")
            ) {
                var rewardMsg = ""
                val extendInfo = res.optJSONObject("extendInfo")
                if (extendInfo != null) {
                    val rewardInfo = extendInfo.optJSONObject("rewardInfo")
                    if (rewardInfo != null) {
                        val amount = rewardInfo.optString("rewardAmount", "0")
                        rewardMsg = " (获得奖励: $amount 能量)"
                    }
                }
                Log.other("✔ 浏览任务完成：$title$rewardMsg")
                true
            } else {
                Log.error(TAG, "完成 LIGHT_TASK 失败: $title 返回: $res")
                false
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, "handleLightTask 处理 LIGHT_TASK 异常（$title）", e)
            false
        }
    }

    // ---------------------------------------------------------------
    // 5. 捡泡泡
    // ---------------------------------------------------------------

    /**
     * @brief 健康岛捡泡泡 + 浏览类泡泡任务
     */
    private fun neverlandPickAllBubble() {
        try {
            Log.runtime(TAG, "健康岛 · 检查可领取泡泡")

            val jo = JSONObject(AntSportsRpcCall.NeverlandRpcCall.queryBubbleTask())

            if (!ResChecker.checkRes(TAG + "查询泡泡失败:", jo) ||
                jo.optJSONObject("data") == null
            ) {
                Log.error(TAG, "queryBubbleTask raw=$jo")
                return
            }

            val arr = jo.getJSONObject("data").optJSONArray("bubbleTaskVOS")
            if (arr == null || arr.length() == 0) {
                Log.other("无泡泡可领取")
                return
            }

            val ids = mutableListOf<String>()
            val encryptValues = mutableListOf<String>()

            for (i in 0 until arr.length()) {
                val item = arr.getJSONObject(i)
                val bubbleTaskStatus = item.optString("bubbleTaskStatus")
                val encryptValue = item.optString("encryptValue")
                val energyNum = item.optInt("energyNum", 0)
                val viewSec = item.optInt("viewSec", 15)

                if ("INIT" == bubbleTaskStatus && item.optString("taskId") == "STRATEGY_BALL") {
                    // 策略气泡：领取特殊奖励而非浏览
                    val prizeRes = JSONObject(
                        AntSportsRpcCall.NeverlandRpcCall.receiveSpecialPrize("STRATEGY_BALL_ACTIVITY")
                    )
                    if (ResChecker.checkRes(TAG + " 领取策略气泡失败:", prizeRes)) {
                        Log.other("健康岛策略气泡✅已领取")
                    } else {
                        Log.error(TAG, "策略气泡领取失败 raw=$prizeRes")
                    }
                    continue
                }

                if ("INIT" == bubbleTaskStatus && encryptValue.isNotEmpty()) {
                    encryptValues.add(encryptValue)
                    Log.runtime(
                        TAG,
                        "找到可浏览任务： ${item.optString("title")}，能量+$energyNum，需等待${viewSec}秒"
                    )
                } else if (!item.optBoolean("initState") &&
                    item.optString("medEnergyBallInfoRecordId").isNotEmpty()
                ) {
                    ids.add(item.getString("medEnergyBallInfoRecordId"))
                }
            }

            if (ids.isEmpty() && encryptValues.isEmpty()) {
                Log.runtime(TAG, "没有可领取的泡泡任务")
                return
            }

            if (ids.isNotEmpty()) {
                Log.runtime(TAG, "健康岛 · 正在领取 ${ids.size} 个泡泡…")
                val pick = JSONObject(AntSportsRpcCall.NeverlandRpcCall.pickBubbleTaskEnergy(ids))

                if (!ResChecker.checkRes(TAG + "领取泡泡失败:", pick) ||
                    pick.optJSONObject("data") == null
                ) {
                    Log.error(TAG, "pickBubbleTaskEnergy raw=$pick")
                    return
                }

                val data = pick.getJSONObject("data")
                val changeAmount = data.optString("changeAmount", "0")
                val balance = data.optString("balance", "0")
                if (changeAmount == "0") {
                    Log.runtime(TAG, "健康岛 · 本次未获得任何能量")
                } else {
                    Log.other("捡泡泡成功 🎈 +$changeAmount 余额：$balance")
                }
            }

            for (encryptValue in encryptValues) {
                Log.runtime(TAG, "开始浏览任务，任务 encryptValue: $encryptValue")

                for (i in 0 until arr.length()) {
                    val item = arr.getJSONObject(i)
                    if (encryptValue == item.optString("encryptValue")) {
                        val energyNum = item.optInt("energyNum", 0)
                        val viewSec = item.optInt("viewSec", 15)
                        val title = item.optString("title")

                        GlobalThreadPools.sleepCompat(viewSec * 1000L)

                        val receiveResp = JSONObject(
                            AntSportsRpcCall.NeverlandRpcCall.energyReceive(
                                encryptValue,
                                energyNum,
                                "LIGHT_FEEDS_TASK",
                                "adBubble"
                            )
                        )

                        if (ResChecker.checkRes(TAG + "领取泡泡任务奖励:", receiveResp)) {
                            Log.other("✅ 浏览任务[$title]完成，获得能量+$energyNum")
                        } else {
                            Log.error(TAG, "浏览任务领取失败: $receiveResp")
                        }

                        GlobalThreadPools.sleepCompat((1000 + Math.random() * 1000).toLong())
                        break
                    }
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "neverlandPickAllBubble err:", t)
        }
    }

    // ---------------------------------------------------------------
    // 6. 自动走路建造（步数限制 + 能量限制）
    // ---------------------------------------------------------------

    /**
     * @brief 检查今日步数是否达到上限
     * @return 剩余可走步数（<=0 表示已达上限）
     */
    private fun checkDailyStepLimit(): Int {
        var stepCount = Status.getIntFlagToday(StatusFlags.FLAG_NEVERLAND_STEP_COUNT) ?: 0
        val maxStepLimit = neverlandGridStepCount
        val remainSteps = maxStepLimit - stepCount

        Log.runtime(
            TAG,
            String.format(
                "今日步数统计: 已走 %d/%d 步, 剩余 %d 步",
                stepCount,
                maxStepLimit,
                max(0, remainSteps)
            )
        )
        return remainSteps
    }

    /**
     * @brief 记录步数增加
     * @param addedSteps 本次增加的步数
     * @return 更新后的总步数
     */
    private fun recordStepIncrease(addedSteps: Int): Int {
        if (addedSteps <= 0) {
            return Status.getIntFlagToday(StatusFlags.FLAG_NEVERLAND_STEP_COUNT) ?: 0
        }
        var currentSteps = Status.getIntFlagToday(StatusFlags.FLAG_NEVERLAND_STEP_COUNT) ?: 0
        val newSteps = currentSteps + addedSteps
        Status.setIntFlagToday(StatusFlags.FLAG_NEVERLAND_STEP_COUNT, newSteps)
        val maxLimit = neverlandGridStepCount
        Log.runtime(
            TAG,
            String.format(
                "步数增加: +%d 步, 当前总计 %d/%d 步",
                addedSteps,
                newSteps,
                maxLimit
            )
        )
        return newSteps
    }

    /**
     * @brief 健康岛走路建造任务入口
     */
    private fun neverlandAutoTask() {
        try {
            Log.runtime(TAG, "健康岛 · 启动走路建造任务")

            val baseInfo = JSONObject(AntSportsRpcCall.NeverlandRpcCall.queryBaseinfo())
            if (!ResChecker.checkRes(TAG + " 查询基础信息失败:", baseInfo) ||
                baseInfo.optJSONObject("data") == null
            ) {
                Log.error(TAG, "queryBaseinfo 失败, 响应数据: $baseInfo")
                return
            }

            val baseData = baseInfo.getJSONObject("data")
            receiveNeverlandOfflineAwards(baseData)
            val isNewGame = baseData.optBoolean("newGame", false)
            var branchId = baseData.optString("branchId", "MASTER")
            var mapId = baseData.optString("mapId", "")
            val mapName = baseData.optString("mapName", "未知地图")

            Log.runtime(
                TAG,
                String.format(
                    "当前地图: [%s](%s) | 模式: %s",
                    mapName,
                    mapId,
                    if (isNewGame) "新游戏建造" else "旧版行走"
                )
            )

            var remainSteps = checkDailyStepLimit()
            if (remainSteps <= 0) {
                Log.runtime(TAG, "今日步数已达上限, 任务结束")
                return
            }

            var leftEnergy = queryUserEnergy()
            if (leftEnergy < 5) {
                Log.runtime(TAG, "剩余能量不足(< 5), 无法执行任务")
                return
            }

            if (isNewGame) {
                executeAutoBuild(branchId, mapId, remainSteps, leftEnergy, mapName)
            } else {
                executeAutoWalk(branchId, mapId, remainSteps, leftEnergy, mapName)
            }

            Log.runtime(TAG, "健康岛自动走路建造执行完成 ✓")
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "neverlandAutoTask 发生异常$t", t)
        }
    }

    /**
     * @brief 健康岛离线奖励领取（服务端 offlineAwards 非空才发起）
     */
    private fun receiveNeverlandOfflineAwards(baseData: JSONObject) {
        try {
            val awards = baseData.optJSONArray("offlineAwards")
            if (awards == null || awards.length() == 0) {
                Log.runtime(TAG, "健康岛 · 无离线奖励可领取")
                return
            }
            val res = JSONObject(AntSportsRpcCall.NeverlandRpcCall.offlineAward())
            if (!ResChecker.checkRes(TAG + " 领取离线奖励失败:", res)) return
            val items = res.optJSONObject("data")?.optJSONArray("userItems")
            if (items != null) {
                for (i in 0 until items.length()) {
                    val item = items.optJSONObject(i) ?: continue
                    val count = item.optInt("modifyCount", 0)
                    if (count > 0) {
                        val name = item.optString("itemName", item.optString("itemId", "未知"))
                        Log.other("健康岛离线奖励✅[$name]+$count")
                    }
                }
            }
            TimeUtil.sleep(1000)
            // 回查确认清空
            val again = JSONObject(AntSportsRpcCall.NeverlandRpcCall.queryBaseinfo())
            val left = again.optJSONObject("data")?.optJSONArray("offlineAwards")
            if (left != null && left.length() > 0) {
                Log.error(TAG, "健康岛离线奖励领取后仍有残留，下轮重试")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "receiveNeverlandOfflineAwards err:", t)
        }
    }

    /**
     * @brief 查询用户剩余能量
     */
    private fun queryUserEnergy(): Int {
        return try {
            val energyResp = JSONObject(AntSportsRpcCall.NeverlandRpcCall.queryUserEnergy())
            if (!ResChecker.checkRes(TAG + " 查询用户能量失败:", energyResp) ||
                energyResp.optJSONObject("data") == null
            ) {
                Log.error(TAG, "queryUserEnergy 失败, 响应数据: $energyResp")
                0
            } else {
                val balance = energyResp.getJSONObject("data").optInt("balance", 0)
                Log.runtime(TAG, "当前剩余能量: $balance")
                balance
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "queryUserEnergy err", t)
            0
        }
    }

    /**
     * @brief 执行旧版行走任务（能量泵走路模式）
     */
    private fun executeAutoWalk(
        branchId: String,
        mapId: String,
        remainSteps: Int,
        leftEnergyInit: Int,
        mapName: String
    ) {
        var leftEnergy = leftEnergyInit
        try {
            Log.runtime(TAG, "开始执行旧版行走任务")
            val mapInfoResp = JSONObject(
                AntSportsRpcCall.NeverlandRpcCall.queryMapInfo(mapId, branchId)
            )

            if (!ResChecker.checkRes(TAG + " queryMapInfo 失败:", mapInfoResp) ||
                mapInfoResp.optJSONObject("data") == null
            ) {
                Log.error(TAG, "queryMapInfo 失败，终止走路任务")
                return
            }

            val mapInfo = mapInfoResp.getJSONObject("data")
            if (!mapInfo.optBoolean("canWalk", false)) {
                Log.runtime(TAG, "当前地图不可走(canWalk=false)，跳过走路任务")
                return
            }

            val mapStarData = mapInfo.optJSONObject("starData")
            var lastCurrStar = mapStarData?.optInt("curr", 0) ?: 0

            for (i in 0 until remainSteps) {
                if (leftEnergy < 5) {
                    Log.runtime(TAG, "[$mapName] 能量不足(< 5), 停止走路任务")
                    break
                }

                val walkResp = JSONObject(
                    AntSportsRpcCall.NeverlandRpcCall.walkGrid(branchId, mapId, false)
                )

                if (!ResChecker.checkRes(TAG + " walkGrid 失败:", walkResp) ||
                    walkResp.optJSONObject("data") == null
                ) {
                    val errorCode = walkResp.optString("errorCode", "")
                    Log.error(
                        TAG,
                        String.format(
                            "walkGrid 失败, 错误码: %s, 响应数据: %s",
                            errorCode,
                            walkResp
                        )
                    )
                    break
                }

                val walkData = walkResp.getJSONObject("data")
                leftEnergy = walkData.optInt("leftCount", leftEnergy)

                recordStepIncrease(1)
                val stepThisTime = extractStepIncrease(walkData)

                val starData = walkData.optJSONObject("starData")
                val currStar = starData?.optInt("curr", lastCurrStar) ?: lastCurrStar
                val maxStar = starData?.optInt("count", 0) ?: Int.MAX_VALUE
                val starIncreased = currStar > lastCurrStar
                lastCurrStar = currStar

                var redPocketAdd = 0
                val userItems = walkData.optJSONArray("userItems")
                if (userItems != null && userItems.length() > 0) {
                    val item = userItems.optJSONObject(0)
                    if (item != null) {
                        redPocketAdd = item.optInt("modifyCount", item.optInt("count", 0))
                    }
                }

                val sb = StringBuilder()
                sb.append("[").append(mapName).append("] 前进 ")
                    .append(stepThisTime).append(" 步，")

                if (starIncreased) {
                    sb.append("获得 🌟")
                } else if (redPocketAdd > 0) {
                    sb.append("获得 🧧 +").append(redPocketAdd)
                } else {
                    sb.append("啥也没有")
                }

                Log.other(sb.toString())

                tryReceiveStageReward(branchId, mapId, starData)

                if (currStar >= maxStar) {
                    Log.other("[$mapName] 当前地图已完成星星，准备切换地图")
                    chooseAvailableMap()
                    break
                }
                Thread.sleep(888)
            }
            Log.runtime(TAG, "自动走路任务完成 ✓")
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "executeAutoWalk err", t)
        }
    }

    /**
     * @brief 若有未领取的关卡奖励则尝试领取
     */
    private fun tryReceiveStageReward(branchId: String, mapId: String, starData: JSONObject?) {
        if (starData == null) return

        val rewardLevel = starData.optInt("rewardLevel", -1)
        if (rewardLevel <= 0) return

        val recordArr = starData.optJSONArray("stageRewardRecord")
        if (recordArr != null) {
            for (i in 0 until recordArr.length()) {
                if (recordArr.optInt(i, -1) == rewardLevel) return
            }
        }

        Log.other(String.format("检测到未领取关卡奖励 🎁 map=%s 等级: %d，尝试领取…", mapId, rewardLevel))

        val rewardStr = try {
            AntSportsRpcCall.NeverlandRpcCall.mapStageReward(branchId, rewardLevel, mapId)
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "mapStageReward RPC 调用异常", t)
            return
        }.trim()

        if (rewardStr.isEmpty()) {
            Log.error(TAG, "mapStageReward 返回空字符串")
            return
        }
        if (!rewardStr.startsWith("{")) {
            Log.error(TAG, "mapStageReward 返回非 JSON: $rewardStr")
            return
        }

        val rewardResp = try {
            JSONObject(rewardStr)
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "mapStageReward JSON 解析失败", t)
            return
        }

        if (!ResChecker.checkRes(TAG, rewardResp)) {
            val errCode = rewardResp.optString("errorCode", "")
            if ("ASSET_ITEM_NOT_EXISTED" == errCode) {
                Log.other("关卡奖励已被领取或不存在（可忽略）")
            } else {
                Log.error(TAG, "领取关卡奖励失败: $rewardResp")
            }
            return
        }

        val data = rewardResp.optJSONObject("data")
        val receiveResult = data?.optJSONObject("receiveResult")
        if (receiveResult == null) {
            Log.runtime(TAG, "关卡奖励领取成功 🎉（无奖励详情）")
            return
        }

        val prizes = receiveResult.optJSONArray("prizes")
        val balance = receiveResult.optString("balance", "")

        if (prizes != null && prizes.length() > 0) {
            val sb = StringBuilder()
            for (i in 0 until prizes.length()) {
                val p = prizes.optJSONObject(i) ?: continue
                sb.append(p.optString("title", "未知奖励"))
                    .append(" x")
                    .append(p.optString("modifyCount", "1"))
                if (i != prizes.length() - 1) sb.append("，")
            }
            Log.other(
                String.format(
                    "Lv.%s 奖励领取成功 🎉 %s | 当前余额: %s",
                    rewardLevel,
                    sb.toString(),
                    balance
                )
            )
        } else {
            Log.other("关卡奖励领取成功 🎉（无可展示奖励）")
        }
    }

    /**
     * @brief 查询地图列表，优先返回 DOING 地图，否则随机选择 LOCKED 地图并切换
     */
    private fun chooseAvailableMap(): JSONObject? {
        return try {
            val mapResp = JSONObject(AntSportsRpcCall.NeverlandRpcCall.queryMapList())
            if (!ResChecker.checkRes(TAG + " 查询地图失败:", mapResp)) {
                Log.error(TAG, "queryMapList 失败: $mapResp")
                return null
            }

            val data = mapResp.optJSONObject("data")
            val mapList = data?.optJSONArray("mapList")
            if (mapList == null || mapList.length() == 0) {
                Log.error(TAG, "地图列表为空")
                return null
            }

            var doingMap: JSONObject? = null
            val lockedMaps = mutableListOf<JSONObject>()
            for (i in 0 until mapList.length()) {
                val map = mapList.getJSONObject(i)
                val status = map.optString("status")
                if ("DOING" == status) {
                    doingMap = map
                    break
                } else if ("LOCKED" == status) {
                    lockedMaps.add(map)
                }
            }

            if (doingMap != null) {
                Log.other(
                    "当前 DOING 地图: " + doingMap.optString("mapName") +
                            doingMap.optString("mapId") + " → 执行一次强制切换确保状态一致"
                )
                return chooseMap(doingMap)
            }

            if (lockedMaps.isEmpty()) {
                Log.error(TAG, "没有 DOING 且没有可选的 LOCKED 地图")
                return null
            }

            val chosenLocked = lockedMaps[Random().nextInt(lockedMaps.size)]
            Log.other("随机选择 LOCKED 地图: " + chosenLocked.optString("mapId"))
            chooseMap(chosenLocked)
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "chooseAvailableMap err", t)
            null
        }
    }

    /**
     * @brief 切换当前地图
     */
    private fun chooseMap(map: JSONObject): JSONObject? {
        return try {
            val mapId = map.optString("mapId")
            val branchId = map.optString("branchId")
            val resp = JSONObject(
                AntSportsRpcCall.NeverlandRpcCall.chooseMap(branchId, mapId)
            )
            if (ResChecker.checkRes(TAG, resp)) {
                Log.runtime(TAG, "切换地图成功: $mapId")
                map
            } else {
                Log.error(TAG, "切换地图失败: $resp")
                null
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "chooseMap err", t)
            null
        }
    }

    /**
     * @brief 从 walkData 中提取步数增量
     */
    private fun extractStepIncrease(walkData: JSONObject): Int {
        return try {
            val mapAwards = walkData.optJSONArray("mapAwards")
            if (mapAwards != null && mapAwards.length() > 0) {
                mapAwards.getJSONObject(0).optInt("step", 0)
            } else {
                0
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, t)
            0
        }
    }

    /**
     * @brief 执行自动建造任务（新游戏模式）
     */
    private fun executeAutoBuild(
        branchIdInit: String,
        mapIdInit: String,
        remainStepsInit: Int,
        leftEnergyInit: Int,
        mapName: String
    ) {
        var branchId = branchIdInit
        var mapId = mapIdInit
        var remainSteps = remainStepsInit
        var leftEnergy = leftEnergyInit
        try {
            Log.other(String.format("开始执行建造任务, 地图: %s", mapId))

            val resp = AntSportsRpcCall.NeverlandRpcCall.queryMapInfoNew(mapId)
            val mapInfo = JSONObject(resp)

            if (!ResChecker.checkRes(TAG + " 查询建造地图失败", mapInfo)) {
                Log.error(TAG, "查询建造地图失败 $mapInfo")
                return
            }
            val data = mapInfo.optJSONObject("data")
            if (data == null) {
                Log.error(TAG, "地图Data 为空，无法解析")
                return
            }

            val mapEnergyFinal = data.optInt("mapEnergyFinal")
            val mapEnergyProcess = data.optInt("mapEnergyProcess")
            val buildings = data.optJSONArray("buildingConfigInfos")
            var lastBuildingIndex = -1
            if (buildings != null && buildings.length() > 0) {
                lastBuildingIndex = buildings.getJSONObject(buildings.length() - 1)
                    .optInt("buildingIndex", -1)
                Log.runtime(TAG, "最后一个建筑 Index: $lastBuildingIndex")
            }

            if (mapEnergyProcess == mapEnergyFinal) {
                Log.runtime(TAG, "当前地图已建造完成，准备切换地图...")
                val choiceMapInfo = chooseAvailableMap()
                if (choiceMapInfo == null) {
                    Log.error(TAG, "切换地图失败，可能无可用地图，任务终止。")
                    return
                }
                if (choiceMapInfo.optBoolean("newIsLandFlg", true)) {
                    branchId = choiceMapInfo.optString("branchId")
                    mapId = choiceMapInfo.optString("mapId")
                    Log.runtime(TAG, "成功切换到可建造的新地图: $mapId，继续执行建造。")
                } else {
                    Log.runtime(TAG, "已切换至走路地图: $mapId，将在下次运行时执行，任务终止。")
                    return
                }
            }

            while (remainSteps > 0 && leftEnergy >= 5) {
                val maxMulti = min(10, remainSteps)
                val energyBasedMulti = leftEnergy / 5
                val multiNum = min(maxMulti, energyBasedMulti)

                val buildResp = JSONObject(
                    AntSportsRpcCall.NeverlandRpcCall.build(branchId, mapId, multiNum)
                )
                if (!ResChecker.checkRes(TAG + " build 失败:", buildResp)) {
                    Log.error(
                        TAG,
                        String.format(
                            "build 失败, multiNum=%d, 响应: %s",
                            multiNum,
                            buildResp
                        )
                    )
                    break
                }

                val buildData = buildResp.optJSONObject("data")
                if (buildData == null || buildData.length() == 0) {
                    Log.runtime(TAG, "⚠️ build响应数据为空，当前地图已达限制，任务重新进入地图完成处理流程。")
                    chooseAvailableMap()
                    return
                }

                val before = buildData.optJSONObject("beforeStageInfo")
                val end = buildData.optJSONObject("endStageInfo")
                var actualUsedEnergy = 0

                if (before != null && end != null) {
                    val bIdxBefore = before.optInt("buildingIndex")
                    val bIdxEnd = end.optInt("buildingIndex")
                    actualUsedEnergy = if (bIdxEnd > bIdxBefore) {
                        (before.optInt("buildingEnergyFinal") -
                                before.optInt("buildingEnergyProcess")) +
                                end.optInt("buildingEnergyProcess")
                    } else {
                        end.optInt("buildingEnergyProcess") -
                                before.optInt("buildingEnergyProcess")
                    }
                } else {
                    actualUsedEnergy = multiNum * 5
                }

                leftEnergy -= actualUsedEnergy
                val stepIncrease = calculateBuildSteps(buildData, multiNum)
                val totalSteps = recordStepIncrease(stepIncrease)
                remainSteps -= stepIncrease

                val awardInfo = extractAwardInfo(buildData)

                Log.other(
                    String.format(
                        "建造进度 🏗️ 倍数: x%d | 能量: %d | 本次: +%d | 今日: %d/%d%s",
                        multiNum,
                        leftEnergy,
                        stepIncrease,
                        totalSteps,
                        neverlandGridStepCount,
                        awardInfo
                    )
                )
                GlobalThreadPools.sleepCompat(1000)
            }
            Log.other("自动建造任务完成 ✓")
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "executeAutoBuild err", t)
        }
    }

    /**
     * @brief 计算建造实际产生的步数
     */
    private fun calculateBuildSteps(buildData: JSONObject?, defaultMulti: Int): Int {
        return try {
            val buildResults = buildData?.optJSONArray("buildResults")
            if (buildResults != null && buildResults.length() > 0) {
                buildResults.length()
            } else {
                defaultMulti
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, t)
            defaultMulti
        }
    }

    /**
     * @brief 从建造数据中提取奖励信息
     */
    private fun extractAwardInfo(buildData: JSONObject?): String {
        return try {
            val awards = buildData?.optJSONArray("awards")
            if (awards != null && awards.length() > 0) {
                String.format(" | 获得奖励: %d 项", awards.length())
            } else {
                ""
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, t)
            ""
        }
    }
}
