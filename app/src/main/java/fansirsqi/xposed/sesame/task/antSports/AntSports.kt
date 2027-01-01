package fansirsqi.xposed.sesame.task.antSports

import android.annotation.SuppressLint
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedHelpers
import fansirsqi.xposed.sesame.data.Status
import fansirsqi.xposed.sesame.data.StatusFlags
import fansirsqi.xposed.sesame.entity.AlipayUser
import fansirsqi.xposed.sesame.hook.ApplicationHook
import fansirsqi.xposed.sesame.model.BaseModel
import fansirsqi.xposed.sesame.model.ModelFields
import fansirsqi.xposed.sesame.model.ModelGroup
import fansirsqi.xposed.sesame.model.modelFieldExt.BooleanModelField
import fansirsqi.xposed.sesame.model.modelFieldExt.ChoiceModelField
import fansirsqi.xposed.sesame.model.modelFieldExt.IntegerModelField
import fansirsqi.xposed.sesame.model.modelFieldExt.SelectModelField
import fansirsqi.xposed.sesame.model.modelFieldExt.StringModelField
import fansirsqi.xposed.sesame.util.DataStore
import fansirsqi.xposed.sesame.task.ModelTask
import fansirsqi.xposed.sesame.task.TaskCommon
import fansirsqi.xposed.sesame.util.*
import fansirsqi.xposed.sesame.util.maps.UserMap
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.*

import kotlin.math.max
import kotlin.math.min

/**
 * @file AntSports.kt
 * @brief 支付宝蚂蚁运动主任务逻辑（Kotlin 重构版）。
 *
 * @details
 * 负责统一调度蚂蚁运动相关的所有自动化逻辑，包括：
 * - 步数同步与行走路线（旧版 & 新版路线）
 * - 运动任务面板任务、首页能量球任务
 * - 首页金币收集、慈善捐步
 * - 文体中心任务 / 行走路线
 * - 抢好友大战（训练好友 + 抢购好友）
 * - 健康岛（Neverland）任务、泡泡、走路建造
 *
 * 所有 RPC 调用均通过 {@link AntSportsRpcCall} 与 {@link AntSportsRpcCall.NeverlandRpcCall} 完成。
 */
@SuppressLint("DefaultLocale")
class AntSports : ModelTask() {

    companion object {
        /** @brief 日志 TAG */
        private val TAG: String = AntSports::class.java.simpleName

        /** @brief 运动任务完成日期缓存键 */
        private const val SPORTS_TASKS_COMPLETED_DATE = "SPORTS_TASKS_COMPLETED_DATE"

        /** @brief 训练好友 0 金币达上限日期缓存键 */
        internal const val TRAIN_FRIEND_ZERO_COIN_DATE = "TRAIN_FRIEND_ZERO_COIN_DATE"
    }

    /** @brief 临时步数缓存（-1 表示未初始化） */
    private var tmpStepCount: Int = -1

    // 配置字段
    private lateinit var walk: BooleanModelField
    private lateinit var walkPathTheme: ChoiceModelField
    private var walkPathThemeId: String? = null
    private lateinit var walkCustomPath: BooleanModelField
    private lateinit var walkCustomPathId: StringModelField
    private lateinit var openTreasureBox: BooleanModelField
    private lateinit var receiveCoinAssetField: BooleanModelField
    private lateinit var donateCharityCoin: BooleanModelField
    private lateinit var donateCharityCoinType: ChoiceModelField
    private lateinit var donateCharityCoinAmount: IntegerModelField
    private lateinit var minExchangeCount: IntegerModelField
    private lateinit var latestExchangeTime: IntegerModelField
    private lateinit var syncStepCount: IntegerModelField
    private lateinit var tiyubiz: BooleanModelField
    private lateinit var battleForFriends: BooleanModelField
    private lateinit var battleForFriendType: ChoiceModelField
    private lateinit var originBossIdList: SelectModelField
    private lateinit var sportsTasksField: BooleanModelField
    private lateinit var sportsEnergyBubble: BooleanModelField

    // 训练好友相关配置
    private lateinit var trainFriend: BooleanModelField
    private lateinit var zeroCoinLimit: IntegerModelField

    /** @brief 记录训练好友连续获得 0 金币的次数 */
    private var zeroTrainCoinCount: Int = 0

    // 健康岛任务
    private lateinit var neverlandTask: BooleanModelField
    private lateinit var neverlandGrid: BooleanModelField
    private lateinit var neverlandGridStepCount: IntegerModelField


    /**
     * @brief 任务名称
     */
    override fun getName(): String = "运动"

    /**
     * @brief 所属任务分组
     */
    override fun getGroup(): ModelGroup = ModelGroup.SPORTS

    /**
     * @brief 图标文件名
     */
    override fun getIcon(): String = "AntSports.png"

    /**
     * @brief 定义本任务所需的所有配置字段
     */
    override fun getFields(): ModelFields {
        val modelFields = ModelFields()

        // 行走路线
        modelFields.addField(BooleanModelField("walk", "行走路线 | 开启", false).also { walk = it })
        modelFields.addField(
            ChoiceModelField(
                "walkPathTheme",
                "行走路线 | 主题",
                WalkPathTheme.DA_MEI_ZHONG_GUO,
                WalkPathTheme.nickNames
            ).also { walkPathTheme = it }
        )
        modelFields.addField(
            BooleanModelField("walkCustomPath", "行走路线 | 开启自定义路线", false).also { walkCustomPath = it }
        )
        modelFields.addField(
            StringModelField(
                "walkCustomPathId",
                "行走路线 | 自定义路线代码(debug)",
                "p0002023122214520001"
            ).also { walkCustomPathId = it }
        )

        // 旧版路线相关
        modelFields.addField(
            BooleanModelField("openTreasureBox", "开启宝箱", false).also { openTreasureBox = it }
        )

        // 运动任务 & 能量球
        modelFields.addField(
            BooleanModelField("sportsTasks", "开启运动任务", false).also { sportsTasksField = it }
        )
        modelFields.addField(
            BooleanModelField(
                "sportsEnergyBubble",
                "运动球任务(开启后有概率出现滑块验证)",
                false
            ).also { sportsEnergyBubble = it }
        )

        // 首页金币 & 捐步
        modelFields.addField(
            BooleanModelField("receiveCoinAsset", "收能量🎈", false).also { receiveCoinAssetField = it }
        )
        modelFields.addField(
            BooleanModelField("donateCharityCoin", "捐能量🎈 | 开启", false).also { donateCharityCoin = it }
        )
        modelFields.addField(
            ChoiceModelField(
                "donateCharityCoinType",
                "捐能量🎈 | 方式",
                DonateCharityCoinType.ONE,
                DonateCharityCoinType.nickNames
            ).also { donateCharityCoinType = it }
        )
        modelFields.addField(
            IntegerModelField("donateCharityCoinAmount", "捐能量🎈 | 数量(每次)", 100)
                .also { donateCharityCoinAmount = it }
        )

        // 健康岛任务
        modelFields.addField(
            BooleanModelField("neverlandTask", "健康岛 | 任务", false).also { neverlandTask = it }
        )
        modelFields.addField(
            BooleanModelField("neverlandGrid", "健康岛 | 自动走路建造", false).also { neverlandGrid = it }
        )
        modelFields.addField(
            IntegerModelField("neverlandGridStepCount", "健康岛 | 今日走路最大次数", 20)
                .also { neverlandGridStepCount = it }
        )

        // 抢好友相关
        modelFields.addField(
            BooleanModelField("battleForFriends", "抢好友 | 开启", false).also { battleForFriends = it }
        )
        modelFields.addField(
            ChoiceModelField(
                "battleForFriendType",
                "抢好友 | 动作",
                BattleForFriendType.ROB,
                BattleForFriendType.nickNames
            ).also { battleForFriendType = it }
        )
        modelFields.addField(
            SelectModelField(
                "originBossIdList",
                "抢好友 | 好友列表",
                LinkedHashSet(),
                AlipayUser::getList
            ).also { originBossIdList = it }
        )

        // 训练好友相关
        modelFields.addField(
            BooleanModelField("trainFriend", "训练好友 | 开启", false).also { trainFriend = it }
        )
        modelFields.addField(
            IntegerModelField("zeroCoinLimit", "训练好友 | 0金币上限次数当天关闭", 5)
                .also { zeroCoinLimit = it }
        )

        // 文体中心 & 捐步 & 步数同步
        modelFields.addField(BooleanModelField("tiyubiz", "文体中心", false).also { tiyubiz = it })
        modelFields.addField(
            IntegerModelField("minExchangeCount", "最小捐步步数", 0).also { minExchangeCount = it }
        )
        modelFields.addField(
            IntegerModelField("latestExchangeTime", "最晚捐步时间(24小时制)", 22)
                .also { latestExchangeTime = it }
        )
        modelFields.addField(
            IntegerModelField("syncStepCount", "自定义同步步数", 22000).also { syncStepCount = it }
        )

        // 本地字段：能量兑换双击卡
        val coinExchangeDoubleCard = BooleanModelField(
            "coinExchangeDoubleCard",
            "能量🎈兑换限时能量双击卡",
            false
        )
        modelFields.addField(coinExchangeDoubleCard)

        return modelFields
    }

    /**
     * @brief Xposed 启动时 hook 步数读取逻辑，实现自定义步数同步
     */
    override fun boot(classLoader: ClassLoader) {
        try {
            XposedHelpers.findAndHookMethod(
                "com.alibaba.health.pedometer.core.datasource.PedometerAgent",
                classLoader,
                "readDailyStep",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val originStep = param.result as Int
                        val step = tmpStepCount()
                        // 早于 8 点或步数小于自定义步数时进行 hook
                        if (TaskCommon.IS_AFTER_8AM && originStep < step) {
                            param.result = step
                        }
                    }
                }
            )
            Log.runtime(TAG, "hook readDailyStep successfully")
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "hook readDailyStep err:", t)
        }
    }

    /**
     * @brief 任务主入口
     */
    override fun runJava() {
        Log.debug(TAG, "执行开始-" + name)

        try {
            val loader = fansirsqi.xposed.sesame.hook.context.AppContext.getClassLoader()
            if (loader == null) {
                Log.error(TAG, "ClassLoader is null, 跳过运动任务")
                return
            }

            // 健康岛整体任务（任务大厅 + 泡泡 + 走路建造）
            if (neverlandTask.value || neverlandGrid.value) {
                Log.runtime(TAG, "开始执行健康岛")
                SportsNeverlandTask(neverlandTask.value, neverlandGrid.value, neverlandGridStepCount.value).runNeverland()
                Log.runtime(TAG, "健康岛结束")
            }

            // 步数同步
            if (!Status.hasFlagToday(StatusFlags.FLAG_ANTSPORTS_SYNC_STEP_DONE) &&
                TimeUtil.isNowAfterOrCompareTimeStr("0600")) {
                syncStepTask()
            }

            // 运动任务
            if (!Status.hasFlagToday(StatusFlags.FLAG_ANTSPORTS_DAILY_TASKS_DONE) &&
                sportsTasksField.value) {
                sportsTasks()
            }

            // 运动球任务
            if (sportsEnergyBubble.value) {
                sportsEnergyBubbleTask()
            }

            // 新版行走路线
            if (walk.value) {
                getWalkPathThemeIdOnConfig()
                walk()
            }

            // 旧版路线：只开宝箱
            if (openTreasureBox.value && !walk.value) {
                queryMyHomePage(loader)
            }

            // 捐能量
            if (donateCharityCoin.value && Status.canDonateCharityCoin()) {
                queryProjectList(loader)
            }

            // 捐步
            val currentUid = UserMap.currentUid
            if (minExchangeCount.value > 0 &&
                currentUid != null &&
                Status.canExchangeToday(currentUid)) {
                queryWalkStep(loader)
            }

            // 文体中心
            if (tiyubiz.value) {
                userTaskGroupQuery("SPORTS_DAILY_SIGN_GROUP")
                userTaskGroupQuery("SPORTS_DAILY_GROUP")
                userTaskRightsReceive()
                pathFeatureQuery()
                participate()
            }

            // 抢好友大战
            if (battleForFriends.value) {
                queryClubHome()
                queryTrainItem()
                buyMember()
            }

            // 首页金币
            if (receiveCoinAssetField.value) {
                receiveCoinAsset()
            }

        } catch (t: Throwable) {
            Log.runtime(TAG, "runJava error:")
            Log.printStackTrace(TAG, t)
        } finally {
            Log.debug(TAG, "执行结束-" + name)
        }
    }

    /**
     * @brief 尝试调用静态方法，兼容多个方法名（用于处理混淆）
     */
    private fun tryCallStaticMethod(clazz: Class<*>, vararg methodNames: String): Any? =
        AntSportsReflectHelper.tryCallStaticMethod(clazz, *methodNames)

    /**
     * @brief 尝试调用上传步数方法，兼容混淆后的方法名
     */
    private fun tryCallUploadStep(rpcManager: Any, step: Int): Boolean? =
        AntSportsReflectHelper.tryCallUploadStep(rpcManager, step)

    /**
     * 步数同步任务
     */
    private fun syncStepTask() {
        addChildTask(
            ChildModelTask(
                "syncStep",
                Runnable {
                    val step = tmpStepCount()
                    try {
                        val loader = fansirsqi.xposed.sesame.hook.context.AppContext.getClassLoader()
                        if (loader == null) {
                            Log.error(TAG, "ClassLoader is null, 跳过同步步数")
                            return@Runnable
                        }

                        val rpcManagerClass = loader.loadClass("com.alibaba.health.pedometer.intergation.rpc.RpcManager")
                        
                        // 获取 RpcManager 单例，兼容混淆后的方法名
                        val rpcManager = tryCallStaticMethod(rpcManagerClass, "get", "a", "getInstance")
                        if (rpcManager == null) {
                            return@Runnable
                        }
                        
                        // 调用上传步数方法，兼容混淆后的方法名
                        val success = tryCallUploadStep(rpcManager, step)
                        if (success == null) {
                            Log.runtime(TAG, "调用同步步数方法失败")
                            return@Runnable
                        }

                        if (success) {
                            Log.other("同步步数🏃🏻‍♂️[$step 步]")
                            Status.setFlagToday(StatusFlags.FLAG_ANTSPORTS_SYNC_STEP_DONE)
                        } else {
                            Log.error(TAG, "同步运动步数失败:$step")
                        }
                    } catch (t: Throwable) {
                        Log.printStackTrace(TAG, "0600同步步数失败:", t)
                    }
                }
            )
        )
    }

    /**
     * @brief 计算今日用于同步的随机步数
     *
     * @return 步数值（最大 100000）
     */
    fun tmpStepCount(): Int {
        if (tmpStepCount >= 0) {
            return tmpStepCount
        }
        tmpStepCount = syncStepCount.value
        if (tmpStepCount > 0) {
            tmpStepCount = RandomUtil.nextInt(tmpStepCount, tmpStepCount + 2000)
            if (tmpStepCount > 100_000) {
                tmpStepCount = 100_000
            }
        }
        return tmpStepCount
    }

    // ---------------------------------------------------------------------
    // 运动任务面板
    // ---------------------------------------------------------------------

    /**
     * @brief 处理运动任务面板中的任务（含签到、完成、领奖）
     */
    private fun sportsTasks() {
        try {
            sportsCheckIn()
            val jo = JSONObject(AntSportsRpcCall.queryCoinTaskPanel())

            if (ResChecker.checkRes(TAG, jo)) {
                val data = jo.getJSONObject("data")
                val taskList = data.getJSONArray("taskList")

                var totalTasks = 0
                var completedTasks = 0
                var availableTasks = 0

                for (i in 0 until taskList.length()) {
                    val taskDetail = taskList.getJSONObject(i)
                    val taskId = taskDetail.getString("taskId")
                    val taskName = taskDetail.getString("taskName")
                    val taskStatus = taskDetail.getString("taskStatus")
                    val taskType = taskDetail.optString("taskType", "")

                    // 排除自动结算任务
                    if (taskType == "SETTLEMENT") continue

                    // 黑名单过滤
                    if (TaskBlacklist.isTaskInBlacklist(taskId) || TaskBlacklist.isTaskInBlacklist(taskName)) {
                        continue
                    }

                    totalTasks++

                    when (taskStatus) {
                        "HAS_RECEIVED" -> {
                            completedTasks++
                        }
                        "WAIT_RECEIVE" -> {
                            if (receiveTaskReward(taskDetail, taskName)) {
                                completedTasks++
                            }
                        }
                        "WAIT_COMPLETE" -> {
                            availableTasks++
                            if (completeTask(taskDetail, taskName)) {
                                completedTasks++
                            }
                        }
                        else -> {
                            Log.error(TAG, "做任务得能量🎈[未知状态：$taskName，状态：$taskStatus]")
                        }
                    }
                }

                Log.runtime(TAG, "运动任务完成情况：$completedTasks/$totalTasks，可执行任务：$availableTasks")

                // 所有任务完成后标记
                if (totalTasks > 0 && completedTasks >= totalTasks && availableTasks == 0) {
                    val today = TimeUtil.getDateStr2()
                    DataStore.put(SPORTS_TASKS_COMPLETED_DATE, today)
                    Status.setFlagToday(StatusFlags.FLAG_ANTSPORTS_DAILY_TASKS_DONE)
                    Log.runtime(TAG, "✅ 所有运动任务已完成，今日不再执行")
                }
            }
        } catch (e: Exception) {
            Log.printStackTrace(e)
        }
    }

    /**
     * @brief 领取单个任务奖励
     *
     * @param taskDetail 任务详情 JSON
     * @param taskName   任务名称
     * @return 是否视为成功
     */
    private fun receiveTaskReward(taskDetail: JSONObject, taskName: String): Boolean {
        return try {
            val assetId = taskDetail.getString("assetId")
            val prizeAmount = taskDetail.getInt("prizeAmount").toString()

            val result = AntSportsRpcCall.pickBubbleTaskEnergy(assetId)
            val resultData = JSONObject(result)

            if (ResChecker.checkRes(TAG, result)) {
                Log.other("做任务得能量🎈[$taskName] +$prizeAmount 能量")
                true
            } else {
                val errorMsg = resultData.optString("errorMsg", "未知错误")
                val errorCode = resultData.optString("errorCode", "")
                Log.error(TAG, "做任务得能量🎈[领取失败：$taskName，错误：$errorCode - $errorMsg]")
                !resultData.optBoolean("retryable", true) || errorCode == "CAMP_TRIGGER_ERROR"
            }
        } catch (e: Exception) {
            Log.error(TAG, "做任务得能量🎈[领取异常：$taskName，错误：${e.message}]")
            false
        }
    }

    /**
     * @brief 执行任务（可能包含多次完成）
     */
    private fun completeTask(taskDetail: JSONObject, taskName: String): Boolean {
        return try {
            val taskId = taskDetail.getString("taskId")
            val prizeAmount = taskDetail.getString("prizeAmount")
            val currentNum = taskDetail.getInt("currentNum")
            val limitConfigNum = taskDetail.getInt("limitConfigNum")
            val remainingNum = limitConfigNum - currentNum
            val needSignUp = taskDetail.optBoolean("needSignUp", false)

            if (remainingNum <= 0) {
                return true
            }

            // 需要先签到
            if (needSignUp) {
                if (!signUpForTask(taskId, taskName)) {
                    return false
                }
                GlobalThreadPools.sleepCompat(2000)
            }

            for (i in 0 until remainingNum) {
                val result = JSONObject(AntSportsRpcCall.completeExerciseTasks(taskId))
                if (ResChecker.checkRes(TAG, result)) {
                    Log.runtime(
                        TAG,
                        "做任务得能量🎈[完成任务：$taskName，得$prizeAmount💰]#(${i + 1}/$remainingNum)"
                    )

                    if (i == remainingNum - 1) {
                        GlobalThreadPools.sleepCompat(2000)
                        receiveCoinAsset()
                    }
                } else {
                    val errorMsg = result.optString("errorMsg", "未知错误")
                    Log.error(
                        TAG,
                        "做任务得能量🎈[任务失败：$taskName，错误：$errorMsg]#(${i + 1}/$remainingNum)"
                    )
                    val errorCode = result.optString("errorCode", "")
                    if (errorCode.isNotEmpty()) {
                        TaskBlacklist.autoAddToBlacklist(taskId, taskName, errorCode, errorMsg)
                    }
                    break
                }

                if (remainingNum > 1 && i < remainingNum - 1) {
                    GlobalThreadPools.sleepCompat(10000)
                }
            }
            true
        } catch (e: Exception) {
            Log.error(TAG, "做任务得能量🎈[执行异常：$taskName，错误：${e.message}]")
            false
        }
    }

    /**
     * @brief 为任务执行报名
     */
    private fun signUpForTask(taskId: String, taskName: String): Boolean {
        return try {
            val result = AntSportsRpcCall.signUpTask(taskId)
            val resultData = JSONObject(result)

            if (ResChecker.checkRes(TAG, resultData)) {
                val data = resultData.optJSONObject("data")
                val taskOrderId = data?.optString("taskOrderId", "") ?: ""
                Log.other("做任务得能量🎈[签到成功：$taskName，订单：$taskOrderId]")
                true
            } else {
                val errorMsg = resultData.optString("errorMsg", "未知错误")
                Log.error(TAG, "做任务得能量🎈[签到失败：$taskName，错误：$errorMsg]")
                false
            }
        } catch (e: Exception) {
            Log.error(TAG, "做任务得能量🎈[签到异常：$taskName，错误：${e.message}]")
            false
        }
    }

    /**
     * @brief 运动首页推荐能量球任务
     *
     * @details
     * - 使用 {@link AntSportsRpcCall#queryEnergyBubbleModule} 获取 recBubbleList
     * - 对有 channel 的记录执行任务
     * - 成功后统一调用 pickBubbleTaskEnergy 领取奖励
     */
    private fun sportsEnergyBubbleTask() {
        try {
            val jo = JSONObject(AntSportsRpcCall.queryEnergyBubbleModule())
            if (!ResChecker.checkRes(TAG, jo)) {
                Log.error(TAG, "queryEnergyBubbleModule fail: $jo")
                return
            }

            val data = jo.optJSONObject("data") ?: return
            if (!data.has("recBubbleList")) return

            val recBubbleList = data.optJSONArray("recBubbleList") ?: return
            if (recBubbleList.length() == 0) return

            var hasCompletedTask = false

            for (i in 0 until recBubbleList.length()) {
                val bubble = recBubbleList.optJSONObject(i) ?: continue

                val id = bubble.optString("id")
                val taskId = bubble.optString("channel", "")
                if (taskId.isEmpty()) continue
                if (TaskBlacklist.isTaskInBlacklist(id)) continue

                val sourceName = bubble.optString("simpleSourceName", "")
                val coinAmount = bubble.optInt("coinAmount", 0)
                Log.runtime(TAG, "运动首页任务[开始完成：$sourceName，taskId=$taskId，coin=$coinAmount]")

                val completeRes = JSONObject(AntSportsRpcCall.completeExerciseTasks(taskId))
                if (ResChecker.checkRes(TAG, completeRes)) {
                    hasCompletedTask = true
                    val dataObj = completeRes.optJSONObject("data")
                    val assetCoinAmount = dataObj?.optInt("assetCoinAmount", 0) ?: 0
                    Log.other("运动球任务✅[$sourceName]#奖励$assetCoinAmount💰")
                } else {
                    completeRes.optString("errorCode", "")
                    completeRes.optString("errorMsg", "")
                    Log.error(TAG, "运动球任务❌[$sourceName]#$completeRes 任务：$bubble")

                    if (id.isNotEmpty()) {
                        TaskBlacklist.addToBlacklist(id, sourceName)
                    }
                }

                val sleepMs = RandomUtil.nextInt(10000, 30000)
                GlobalThreadPools.sleepCompat(sleepMs.toLong())
            }

            if (hasCompletedTask) {
                val result = AntSportsRpcCall.pickBubbleTaskEnergy()
                val resultJson = JSONObject(result)
                if (ResChecker.checkRes(TAG, resultJson)) {
                    val dataObj = resultJson.optJSONObject("data")
                    val balance = dataObj?.optString("balance", "0") ?: "0"
                    Log.other("拾取能量球成功  当前余额: $balance💰")
                } else {
                    Log.error(TAG, "领取能量球任务失败: ${resultJson.optString("errorMsg", "未知错误")}")
                }
            } else {
//                Log.runtime(TAG, "未完成任何任务，跳过领取能量球")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "sportsEnergyBubbleTask err:", t)
        }
    }

    /**
     * @brief 运动签到：先 query 再 signIn
     */
    private fun sportsCheckIn() {
        try {
            val queryJo = JSONObject(AntSportsRpcCall.signInCoinTask("query"))
            if (ResChecker.checkRes(TAG, queryJo)) {
                val data = queryJo.getJSONObject("data")
                val isSigned = data.getBoolean("signed")

                if (!isSigned) {
                    val signConfigList = data.getJSONArray("signConfigList")
                    for (i in 0 until signConfigList.length()) {
                        val configItem = signConfigList.getJSONObject(i)
                        val toDay = configItem.getBoolean("toDay")
                        val itemSigned = configItem.getBoolean("signed")

                        if (toDay && !itemSigned) {
                            val coinAmount = configItem.getInt("coinAmount")
                            val signJo = JSONObject(AntSportsRpcCall.signInCoinTask("signIn"))
                            if (ResChecker.checkRes(TAG, signJo)) {
                                val signData = signJo.getJSONObject("data")
                                val subscribeConfig = if (signData.has("subscribeConfig"))
                                    signData.getJSONObject("subscribeConfig")
                                else JSONObject()

                                val expireDays = if (subscribeConfig.has("subscribeExpireDays"))
                                    subscribeConfig.getString("subscribeExpireDays")
                                else "未知"
                                val toast = if (signData.has("toast")) signData.getString("toast") else ""

                                Log.other(
                                    "做任务得能量🎈[签到${expireDays}天|" +
                                            coinAmount + "能量，" + toast + "💰]"
                                )
                            } else {
                                Log.runtime(TAG, "签到接口调用失败：$signJo")
                            }
                            break
                        }
                    }
                } else {
                    Log.runtime(TAG, "运动签到今日已签到")
                }
            } else {
                Log.runtime(TAG, "查询签到状态失败：$queryJo")
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, "sportsCheck_in err", e)
        }
    }

    /**
     * @brief 首页金币收集逻辑
     */
    private fun receiveCoinAsset() {
        try {
            val s = AntSportsRpcCall.queryCoinBubbleModule()
            var jo = JSONObject(s)
            if (ResChecker.checkRes(TAG, jo)) {
                val data = jo.getJSONObject("data")
                if (!data.has("receiveCoinBubbleList")) return

                val ja = data.getJSONArray("receiveCoinBubbleList")
                for (i in 0 until ja.length()) {
                    jo = ja.getJSONObject(i)
                    val assetId = jo.getString("assetId")
                    val coinAmount = jo.getInt("coinAmount")
                    val res = JSONObject(AntSportsRpcCall.receiveCoinAsset(assetId, coinAmount))
                    if (ResChecker.checkRes(TAG, res)) {
                        Log.other("收集金币💰[$coinAmount 个]")
                    } else {
                        Log.runtime(TAG, "首页收集金币 $res")
                    }
                }
            } else {
                Log.runtime(TAG, s)
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "receiveCoinAsset err:", t)
        }
    }

    // ---------------------------------------------------------------------
    // 新版行走路线（SportsPlay）
    // ---------------------------------------------------------------------

    /**
     * @brief 新版行走路线主流程 主入口
     */
    private fun walk() {
        try {
            val user = JSONObject(AntSportsRpcCall.queryUser())
            if (!ResChecker.checkRes(TAG, user)) {
                Log.error(TAG, "查询用户失败: $user")
                return
            }

            val data = user.optJSONObject("data")
            val joinedPathId = data?.optString("joinedPathId") ?: ""
            if(joinedPathId.isEmpty()) {

                Log.error(TAG, "未找到有效线路: $user")
            }
            val path = queryPath(joinedPathId)

            if (path == null) {
                Log.error(TAG, "无法获取路线详情(PathId: $joinedPathId)")
                return
            }
            val userPathStep = path.getJSONObject("userPathStep")

            //如果是 JOIN 则还没走完
            if ("COMPLETED" == userPathStep.getString("pathCompleteStatus")) {
                Log.runtime(TAG, "行走路线🚶🏻‍♂️路线[${userPathStep.getString("pathName")}]已完成")
                // 获取新路线 ID：自动选线模式（themeId 为空）扫描全主题取完成次数最少，否则按配置主题
                val newPathId = if (walkPathThemeId.isNullOrBlank()) {
                    selectLeastCompletedRoutePathId(userPathStep.optString("pathId"))
                } else {
                    queryJoinPath(walkPathThemeId)    //walkPathThemeId 在进入walk()之前已经获取了
                }
                if (!newPathId.isNullOrEmpty()) {
                    Log.runtime(TAG, "发现新路线，准备加入: $newPathId")
                    joinPath(newPathId)
                } else {
                    Log.error(TAG, "未发现可加入的新路线，可能当前地图已全部走完")
                }
                return
            }

            val pathObj = path.getJSONObject("path")
            val minGoStepCount = pathObj.getInt("minGoStepCount")
            val pathStepCount = pathObj.getInt("pathStepCount")
            val forwardStepCount = userPathStep.getInt("forwardStepCount")
            val remainStepCount = userPathStep.getInt("remainStepCount")
            val needStepCount = pathStepCount - forwardStepCount

            if (remainStepCount >= minGoStepCount) {
                val useStepCount = min(remainStepCount, needStepCount)
                walkGo(userPathStep.getString("pathId"), useStepCount, userPathStep.getString("pathName"))
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "walk err:", t)
        }
    }

    /**
     * @brief 新版路线行走一步
     */
    private fun walkGo(pathId: String, useStepCount: Int, pathName: String) {
        try {
            val date = Date()
            @SuppressLint("SimpleDateFormat") val sdf = SimpleDateFormat("yyyy-MM-dd")
            val jo = JSONObject(AntSportsRpcCall.walkGo(sdf.format(date), pathId, useStepCount))
            if (ResChecker.checkRes(TAG, jo)) {
                Log.other(TAG, "行走路线🚶🏻‍♂️路线[$pathName]#前进了${useStepCount}步")
                queryPath(pathId)
            } else {
                Log.error(TAG, "walkGo失败： [pathId: $pathId]: $jo")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "walkGo err:", t)
        }
    }

    /**
     * @brief 查询世界地图
     */
    private fun queryWorldMap(themeId: String?): JSONObject? {
        var theme: JSONObject? = null
        if (themeId.isNullOrEmpty()) return null
        try {
            val jo = JSONObject(AntSportsRpcCall.queryWorldMap(themeId))
            if (ResChecker.checkRes(TAG + "queryWorldMap失败： [ThemeID: $themeId]: ", jo)) {
                theme = jo.getJSONObject("data")
            } else {
                Log.error(TAG, "queryWorldMap失败： [ThemeID: $themeId]: $jo")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "queryWorldMap err:", t)
        }
        return theme
    }

    /**
     * @brief 查询指定城市的路线详情
     * @param cityId 城市 ID
     */
    private fun queryCityPath(cityId: String): JSONObject? {
        var city: JSONObject? = null
        try {
            val jo = JSONObject(AntSportsRpcCall.queryCityPath(cityId))
            if (ResChecker.checkRes(TAG, jo)) {
                city = jo.getJSONObject("data")
            } else {
                Log.error(TAG, "queryCityPath失败： [CityID: $cityId]$jo")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "queryCityPath err:", t)
        }
        return city
    }

    /**
     * @brief 查询路线详情（同时触发宝箱领取）
     */
    /*
    private fun queryPath(pathId: String): JSONObject? {
        var path: JSONObject? = null
        try {
            val date = Date()
            @SuppressLint("SimpleDateFormat") val sdf = SimpleDateFormat("yyyy-MM-dd")
            val jo = JSONObject(AntSportsRpcCall.queryPath(sdf.format(date), pathId))
            if (ResChecker.checkRes(TAG, jo)) {
                path = jo.getJSONObject("data")
                val ja = jo.getJSONObject("data").getJSONArray("treasureBoxList")
                for (i in 0 until ja.length()) {
                    val treasureBox = ja.getJSONObject(i)
                    receiveEvent(treasureBox.getString("boxNo"))
                }
            } else {
                Log.error(TAG, "queryPath失败： $jo")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "queryPath err:", t)
        }
        return path
    }*/


    //这里会返回路线详情
    private fun queryPath(pathId: String): JSONObject? {
        try {
            val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
            val response = AntSportsRpcCall.queryPath(dateStr, pathId)
            val jo = JSONObject(response)

            if (!ResChecker.checkRes(TAG, jo)) {
                Log.error(TAG, "queryPath 请求失败: $response")
                return null
            }

            // 2. 检查数据节点是否存在
            val data = jo.optJSONObject("data")
            if (data == null) {
                Log.error(TAG, "queryPath 响应成功但 data 节点为空: $response")
                return null
            }

            // --- 逻辑处理 ---
            val userPath = data.optJSONObject("userPathStep")
            Log.runtime(TAG, "路线: ${userPath?.optString("pathName")}, 进度: ${userPath?.optInt("pathProgress")}%")

            val boxList = data.optJSONArray("treasureBoxList")
            if (boxList != null && boxList.length() > 0) {
                for (i in 0 until boxList.length()) {
                    val boxNo = boxList.optJSONObject(i)?.optString("boxNo")
                    if (!boxNo.isNullOrEmpty()) receiveEvent(boxNo)
                }
            }

            return data
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "queryPath 过程中发生崩溃", t)
        }
        return null
    }

    /**
     * @brief 新版路线开启宝箱并打印奖励
     */
    private fun receiveEvent(eventBillNo: String) {
        try {
            val jo = JSONObject(AntSportsRpcCall.receiveEvent(eventBillNo))
            if (!ResChecker.checkRes(TAG, jo)) return

            val ja = jo.getJSONObject("data").getJSONArray("rewards")
            for (i in 0 until ja.length()) {
                val reward = ja.getJSONObject(i)
                Log.runtime(
                    TAG,
                    "行走路线🎁开启宝箱[${reward.getString("rewardName")}]*${reward.getInt("count")}"
                )
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "receiveEvent err:", t)
        }
    }

    /**
     * @brief 根据主题 ID 挑选可加入的 pathId
     */
    private fun queryJoinPath(themeId: String?): String? {
        if (walkCustomPath.value) {
            return walkCustomPathId.value
        }
        var pathId: String? = null
        try {
            val theme = queryWorldMap(walkPathThemeId)
            if (theme == null) {
                Log.error(TAG, "queryJoinPath-> theme 失败：$theme")
                return null
            }
            val cityList = theme.getJSONArray("cityList")
            for (i in 0 until cityList.length()) {
                val cityId = cityList.getJSONObject(i).getString("cityId")
                val city = queryCityPath(cityId) ?: continue
                val cityPathList = city.getJSONArray("cityPathList")
                for (j in 0 until cityPathList.length()) {
                    val cityPath = cityPathList.getJSONObject(j)
                    pathId = cityPath.getString("pathId")
                    if ("COMPLETED" != cityPath.getString("pathCompleteStatus")) {
                        return pathId
                    }
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "queryJoinPath err:", t)
        }
        return pathId
    }

    /**
     * 自动选线：扫描全部主题，优先返回今日完成次数最少的未完成路线
     *
     * @param excludePathId 需要排除的路线（一般是刚走完的当前路线）
     */
    private fun selectLeastCompletedRoutePathId(excludePathId: String?): String? {
        var bestPathId: String? = null
        var bestCount = Int.MAX_VALUE
        try {
            val themeResp = JSONObject(AntSportsRpcCall.queryThemeList())
            val themeList = themeResp.optJSONArray("themeList")
                ?: themeResp.optJSONObject("data")?.optJSONArray("themeList")
                ?: return null
            for (i in 0 until themeList.length()) {
                val themeId = themeList.optJSONObject(i)?.optString("themeId") ?: continue
                if (themeId.isBlank()) continue
                val world = queryWorldMap(themeId) ?: continue
                val cityList = world.optJSONArray("cityList") ?: continue
                for (j in 0 until cityList.length()) {
                    val cityId = cityList.optJSONObject(j)?.optString("cityId") ?: continue
                    if (cityId.isBlank()) continue
                    val city = queryCityPath(cityId) ?: continue
                    val cityPathList = city.optJSONArray("cityPathList") ?: continue
                    for (k in 0 until cityPathList.length()) {
                        val cityPath = cityPathList.optJSONObject(k) ?: continue
                        val pathId = cityPath.optString("pathId")
                        if (pathId.isBlank() || pathId == excludePathId) continue
                        if ("COMPLETED" == cityPath.optString("pathCompleteStatus")) continue
                        if (cityPath.optBoolean("locked", false)) continue
                        val count = cityPath.optInt("completeCount", 0)
                        if (count < bestCount) {
                            bestCount = count
                            bestPathId = pathId
                        }
                    }
                }
            }
            if (bestPathId != null) {
                Log.runtime(TAG, "自动选线🚶🏻‍♂️完成次数最少($bestCount 次)：$bestPathId")
            } else {
                Log.error(TAG, "自动选线未找到可加入的路线")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "selectLeastCompletedRoutePathId err:", t)
        }
        return bestPathId
    }

    /**
     * @brief 加入新版路线
     */
    private fun joinPath(pathId: String?) {
        var realPathId = pathId
        if (realPathId == null) {
            // 默认龙年祈福线
            realPathId = "p0002023122214520001"
        }
        try {
            val jo = JSONObject(AntSportsRpcCall.joinPath(realPathId))
            if (ResChecker.checkRes(TAG, jo)) {
                val path = queryPath(realPathId)
                Log.runtime(TAG, "行走路线🚶🏻‍♂️路线[${path?.getJSONObject("path")?.getString("name")}]已加入")
            } else {
                Log.error(TAG, "行走路线🚶🏻‍♂️路线[$realPathId]有误，无法加入！")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "joinPath err:", t)
        }
    }

    /**
     * @brief 根据配置索引同步更新路线主题 ID
     */
    private fun getWalkPathThemeIdOnConfig() {
        val index = walkPathTheme.value
        if (index >= 0 && index < WalkPathTheme.themeIds.size) {
            walkPathThemeId = WalkPathTheme.themeIds[index]
        } else {
            Log.error(TAG, "非法的路线主题索引: $index，已回退至默认主题")
            walkPathThemeId = WalkPathTheme.themeIds[WalkPathTheme.DA_MEI_ZHONG_GUO]
        }
    }

    // ---------------------------------------------------------------------
    // 旧版行走路线（保留兼容）
    // ---------------------------------------------------------------------

    /**
     * @brief 旧版行走路线首页逻辑（开宝箱 + 行走 + 加入路线）
     */
    private fun queryMyHomePage(loader: ClassLoader) {
        try {
            var s = AntSportsRpcCall.queryMyHomePage()
            var jo = JSONObject(s)
            if (ResChecker.checkRes(TAG, jo)) {
                val pathJoinStatus = jo.getString("pathJoinStatus")
                if ("GOING" == pathJoinStatus) {
                    if (jo.has("pathCompleteStatus")) {
                        if ("COMPLETED" == jo.getString("pathCompleteStatus")) {
                            jo = JSONObject(AntSportsRpcCall.queryBaseList())
                            if (ResChecker.checkRes(TAG, jo)) {
                                val allPathBaseInfoList = jo.getJSONArray("allPathBaseInfoList")
                                val otherAllPathBaseInfoList = jo.getJSONArray("otherAllPathBaseInfoList")
                                    .getJSONObject(0)
                                    .getJSONArray("allPathBaseInfoList")
                                join(loader, allPathBaseInfoList, otherAllPathBaseInfoList, "")
                            } else {
                                Log.runtime(TAG, jo.getString("resultDesc"))
                            }
                        }
                    } else {
                        val rankCacheKey = jo.getString("rankCacheKey")
                        val ja = jo.getJSONArray("treasureBoxModelList")
                        for (i in 0 until ja.length()) {
                            parseTreasureBoxModel(loader, ja.getJSONObject(i), rankCacheKey)
                        }
                        val joPathRender = jo.getJSONObject("pathRenderModel")
                        val title = joPathRender.getString("title")
                        val minGoStepCount = joPathRender.getInt("minGoStepCount")
                        jo = jo.getJSONObject("dailyStepModel")
                        val consumeQuantity = jo.getInt("consumeQuantity")
                        val produceQuantity = jo.getInt("produceQuantity")
                        val day = jo.getString("day")
                        val canMoveStepCount = produceQuantity - consumeQuantity
                        if (canMoveStepCount >= minGoStepCount) {
                            go(loader, day, rankCacheKey, canMoveStepCount, title)
                        }
                    }
                } else if ("NOT_JOIN" == pathJoinStatus) {
                    val firstJoinPathTitle = jo.getString("firstJoinPathTitle")
                    val allPathBaseInfoList = jo.getJSONArray("allPathBaseInfoList")
                    val otherAllPathBaseInfoList = jo.getJSONArray("otherAllPathBaseInfoList")
                        .getJSONObject(0)
                        .getJSONArray("allPathBaseInfoList")
                    join(loader, allPathBaseInfoList, otherAllPathBaseInfoList, firstJoinPathTitle)
                }
            } else {
                Log.runtime(TAG, jo.getString("resultDesc"))
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "queryMyHomePage err:", t)
        }
    }

    /**
     * @brief 旧版路线加入逻辑（根据可解锁路径列表）
     */
    private fun join(
        loader: ClassLoader,
        allPathBaseInfoList: JSONArray,
        otherAllPathBaseInfoList: JSONArray,
        firstJoinPathTitle: String
    ) {
        try {
            var index = -1
            var title: String? = null
            var pathId: String? = null
            var jo: JSONObject

            for (i in allPathBaseInfoList.length() - 1 downTo 0) {
                jo = allPathBaseInfoList.getJSONObject(i)
                if (jo.getBoolean("unlocked")) {
                    title = jo.getString("title")
                    pathId = jo.getString("pathId")
                    index = i
                    break
                }
            }
            if (index < 0 || index == allPathBaseInfoList.length() - 1) {
                for (j in otherAllPathBaseInfoList.length() - 1 downTo 0) {
                    jo = otherAllPathBaseInfoList.getJSONObject(j)
                    if (jo.getBoolean("unlocked")) {
                        if (j != otherAllPathBaseInfoList.length() - 1 || index != allPathBaseInfoList.length() - 1) {
                            title = jo.getString("title")
                            pathId = jo.getString("pathId")
                            index = j
                        }
                        break
                    }
                }
            }
            if (index >= 0) {
                val s = if (title == firstJoinPathTitle) {
                    AntSportsRpcCall.openAndJoinFirst()
                } else {
                    AntSportsRpcCall.join(pathId ?: "")
                }
                jo = JSONObject(s)
                if (ResChecker.checkRes(TAG, jo)) {
                    Log.other("加入线路🚶🏻‍♂️[$title]")
                    queryMyHomePage(loader)
                } else {
                    Log.runtime(TAG, jo.getString("resultDesc"))
                }
            } else {
                Log.runtime(TAG, "好像没有可走的线路了！")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "join err:", t)
        }
    }

    /**
     * @brief 旧版路线行走逻辑
     */
    private fun go(loader: ClassLoader, day: String, rankCacheKey: String, stepCount: Int, title: String) {
        try {
            val s = AntSportsRpcCall.go(day, rankCacheKey, stepCount)
            val jo = JSONObject(s)
            if (ResChecker.checkRes(TAG, jo)) {
                Log.other("行走线路🚶🏻‍♂️[$title]#前进了${jo.getInt("goStepCount")}步")
                val completed = "COMPLETED" == jo.getString("completeStatus")
                val ja = jo.getJSONArray("allTreasureBoxModelList")
                for (i in 0 until ja.length()) {
                    parseTreasureBoxModel(loader, ja.getJSONObject(i), rankCacheKey)
                }
                if (completed) {
                    Log.other("完成线路🚶🏻‍♂️[$title]")
                    queryMyHomePage(loader)
                }
            } else {
                Log.runtime(TAG, jo.getString("resultDesc"))
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "go err:", t)
        }
    }

    /**
     * @brief 解析旧版宝箱模型并按时间安排子任务开箱
     */
    private fun parseTreasureBoxModel(loader: ClassLoader, jo: JSONObject, rankCacheKey: String) {
        try {
            val canOpenTime = jo.getString("canOpenTime")
            val issueTime = jo.getString("issueTime")
            val boxNo = jo.getString("boxNo")
            val userId = jo.getString("userId")
            if (canOpenTime == issueTime) {
                openTreasureBox(boxNo, userId)
            } else {
                val cot = canOpenTime.toLong()
                val now = rankCacheKey.toLong()
                val delay = cot - now
                if (delay <= 0) {
                    openTreasureBox(boxNo, userId)
                    return
                }
                if (delay < BaseModel.checkInterval.value) {
                    val taskId = "BX|$boxNo"
                    if (hasChildTask(taskId)) return
                    Log.runtime(TAG, "还有 $delay ms 开运动宝箱")
                    addChildTask(
                        ChildModelTask(
                            taskId,
                            "BX",
                            Runnable {
                                Log.runtime(TAG, "蹲点开箱开始")
                                val startTime = System.currentTimeMillis()
                                while (System.currentTimeMillis() - startTime < 5_000) {
                                    if (openTreasureBox(boxNo, userId) > 0) {
                                        break
                                    }
                                    GlobalThreadPools.sleepCompat(200)
                                }
                            },
                            System.currentTimeMillis() + delay
                        )
                    )
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "parseTreasureBoxModel err:", t)
        }
    }

    /**
     * @brief 旧版宝箱开启
     * @return 获得的奖励数量
     */
    private fun openTreasureBox(boxNo: String, userId: String): Int {
        try {
            val s = AntSportsRpcCall.openTreasureBox(boxNo, userId)
            var jo = JSONObject(s)
            if (ResChecker.checkRes(TAG, jo)) {
                val ja = jo.getJSONArray("treasureBoxAwards")
                var num = 0
                for (i in 0 until ja.length()) {
                    jo = ja.getJSONObject(i)
                    num += jo.getInt("num")
                    Log.other("运动宝箱🎁[$num${jo.getString("name")}]")
                }
                return num
            } else if ("TREASUREBOX_NOT_EXIST" == jo.getString("resultCode")) {
                Log.runtime(jo.getString("resultDesc"))
                return 1
            } else {
                Log.runtime(jo.getString("resultDesc"))
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "openTreasureBox err:", t)
        }
        return 0
    }

    // ---------------------------------------------------------------------
    // 旧版捐步 & 慈善
    // ---------------------------------------------------------------------

    /**
     * @brief 查询慈善项目列表并执行捐赠
     */
    private fun queryProjectList(loader: ClassLoader) {
        try {
            var jo = JSONObject(AntSportsRpcCall.queryProjectList(0))
            if (ResChecker.checkRes(TAG, jo)) {
                var charityCoinCount = jo.getInt("charityCoinCount")
                if (charityCoinCount < donateCharityCoinAmount.value) return

                val ja = jo.getJSONObject("projectPage").getJSONArray("data")
                for (i in 0 until ja.length()) {
                    if (charityCoinCount < donateCharityCoinAmount.value) break
                    val basicModel = ja.getJSONObject(i).getJSONObject("basicModel")
                    if ("DONATE_COMPLETED" == basicModel.getString("footballFieldStatus")) break
                    donate(
                        loader,
                        donateCharityCoinAmount.value,
                        basicModel.getString("projectId"),
                        basicModel.getString("title")
                    )
                    Status.donateCharityCoin()
                    charityCoinCount -= donateCharityCoinAmount.value
                    if (donateCharityCoinType.value == DonateCharityCoinType.ONE) break
                }
            } else {
                Log.runtime(TAG)
                Log.runtime(jo.getString("resultDesc"))
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "queryProjectList err:", t)
        }
    }

    /**
     * @brief 执行一次慈善捐赠
     */
    private fun donate(loader: ClassLoader, donateCharityCoin: Int, projectId: String, title: String) {
        try {
            val s = AntSportsRpcCall.donate(donateCharityCoin, projectId)
            val jo = JSONObject(s)
            if (ResChecker.checkRes(TAG, jo)) {
                Log.other("捐赠活动❤️[$title][$donateCharityCoin 能量🎈]")
            } else {
                Log.runtime(TAG, jo.getString("resultDesc"))
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "donate err:", t)
        }
    }

    /**
     * @brief 查询行走步数，并根据条件自动捐步
     */
    private fun queryWalkStep(loader: ClassLoader) {
        try {
            var s = AntSportsRpcCall.queryWalkStep()
            var jo = JSONObject(s)
            if (ResChecker.checkRes(TAG, jo)) {
                jo = jo.getJSONObject("dailyStepModel")
                val produceQuantity = jo.getInt("produceQuantity")
                val hour = TimeUtil.getFormatTime().split(":").first().toInt()

                if (produceQuantity >= minExchangeCount.value || hour >= latestExchangeTime.value) {
                    AntSportsRpcCall.walkDonateSignInfo(produceQuantity)
                    s = AntSportsRpcCall.donateWalkHome(produceQuantity)
                    jo = JSONObject(s)
                    if (!jo.getBoolean("isSuccess")) return
                    val walkDonateHomeModel = jo.getJSONObject("walkDonateHomeModel")
                    val walkUserInfoModel = walkDonateHomeModel.getJSONObject("walkUserInfoModel")
                    if (!walkUserInfoModel.has("exchangeFlag")) {
                        Status.exchangeToday(UserMap.currentUid ?: return)
                        return
                    }
                    val donateToken = walkDonateHomeModel.getString("donateToken")
                    val walkCharityActivityModel = walkDonateHomeModel.getJSONObject("walkCharityActivityModel")
                    val activityId = walkCharityActivityModel.getString("activityId")
                    s = AntSportsRpcCall.exchange(activityId, produceQuantity, donateToken)
                    jo = JSONObject(s)
                    if (jo.getBoolean("isSuccess")) {
                        val donateExchangeResultModel = jo.getJSONObject("donateExchangeResultModel")
                        val userCount = donateExchangeResultModel.getInt("userCount")
                        val amount = donateExchangeResultModel.getJSONObject("userAmount").getDouble("amount")
                        Log.other("捐出活动❤️[$userCount 步]#兑换$amount 元公益金")
                        Status.exchangeToday(UserMap.currentUid ?: return)
                    } else if (s.contains("已捐步")) {
                        Status.exchangeToday(UserMap.currentUid ?: return)
                    } else {
                        Log.runtime(TAG, jo.getString("resultDesc"))
                    }
                }
            } else {
                Log.runtime(TAG, jo.getString("resultDesc"))
            }
        } catch (t: Throwable) {
            Log.error(TAG, "queryWalkStep err: ${t.message}")
        }
    }


    // 文体中心（已抽离至 SportsTiyubizTask）
    private fun userTaskGroupQuery(groupId: String) = SportsTiyubizTask.userTaskGroupQuery(groupId)
    private fun participate() = SportsTiyubizTask.participate()
    private fun userTaskRightsReceive() = SportsTiyubizTask.userTaskRightsReceive()
    private fun pathFeatureQuery() = SportsTiyubizTask.pathFeatureQuery()

    // 抢好友大战（已抽离至 SportsClubTask）
    private val clubTask by lazy {
        SportsClubTask(
            getZeroTrainCoinCount = { zeroTrainCoinCount },
            setZeroTrainCoinCount = { zeroTrainCoinCount = it }
        )
    }
    private fun queryClubHome() = clubTask.queryClubHome(zeroCoinLimit.value)
    private fun queryTrainItem() = clubTask.queryTrainItem()
    private fun buyMember() = clubTask.buyMember(
        originBossIdList.value,
        battleForFriendType.value,
        trainFriend.value
    )

    // 健康岛（Neverland）已抽离至 SportsNeverlandTask.kt

    // ---------------------------------------------------------------------
    // 配置用枚举/常量
    // ---------------------------------------------------------------------

    /**
     * @brief 蚂蚁运动路线主题常量与映射表
     */
    interface WalkPathTheme {
        companion object {
            const val DA_MEI_ZHONG_GUO = 0  ///< 大美中国 (默认)
            const val GONG_YI_YI_XIAO_BU = 1  ///< 公益一小步
            const val DENG_DING_ZHI_MA_SHAN = 2  ///< 登顶芝麻山
            const val WEI_C_DA_TIAO_ZHAN = 3  ///< 维C大挑战
            const val LONG_NIAN_QI_FU = 4  ///< 龙年祈福
            const val SHOU_HU_TI_YU_MENG = 5  ///< 守护体育梦
            const val LOWEST_COMPLETION = 6  ///< 自动（全主题完成次数最少）

            /** @brief 界面显示的名称列表 */
            val nickNames = arrayOf(
                "大美中国",
                "公益一小步",
                "登顶芝麻山",
                "维C大挑战",
                "龙年祈福",
                "守护体育梦",
                "自动（完成次数最少）"
            )

            /**
             * @brief 对应目标应用接口的 ThemeID 映射表
             * @note 数组顺序必须与上方常量定义保持严格一致
             */
            val themeIds = arrayOf(
                "M202308082226",  ///< [0] 大美中国
                "M202401042147",  ///< [1] 公益一小步
                "V202405271625",  ///< [2] 登顶芝麻山
                "202404221422",   ///< [3] 维C大挑战
                "WF202312050200", ///< [4] 龙年祈福
                "V202409061650",  ///< [5] 守护体育梦
                ""                ///< [6] 自动选线（空 = 扫描全主题取完成次数最少）
            )
        }
    }

    /**
     * @brief 慈善捐能量模式
     */
    interface DonateCharityCoinType {
        companion object {
            const val ONE = 0
            // 保留原 ALL 选项的文案，方便以后扩充
            val nickNames = arrayOf("捐赠一个项目", "捐赠所有项目")
        }
    }

    /**
     * @brief 抢好友模式
     */
    interface BattleForFriendType {
        companion object {
            const val ROB = 0
            const val DONT_ROB = 1
            val nickNames = arrayOf("选中抢", "选中不抢")
        }
    }
}