package fansirsqi.xposed.sesame.task.antOrchard

import android.util.Base64
import fansirsqi.xposed.sesame.data.Status
import fansirsqi.xposed.sesame.data.StatusFlags
import fansirsqi.xposed.sesame.entity.AlipayUser
import fansirsqi.xposed.sesame.hook.internal.SecurityBodyHelper
import fansirsqi.xposed.sesame.model.ModelFields
import fansirsqi.xposed.sesame.util.GlobalThreadPools
import fansirsqi.xposed.sesame.model.ModelGroup
import fansirsqi.xposed.sesame.model.modelFieldExt.BooleanModelField
import fansirsqi.xposed.sesame.model.modelFieldExt.ChoiceModelField
import fansirsqi.xposed.sesame.model.modelFieldExt.IntegerModelField
import fansirsqi.xposed.sesame.model.modelFieldExt.SelectModelField
import fansirsqi.xposed.sesame.task.ModelTask
import fansirsqi.xposed.sesame.util.CoroutineUtils
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.RandomUtil
import fansirsqi.xposed.sesame.util.ResChecker
import fansirsqi.xposed.sesame.util.TaskBlacklist
import fansirsqi.xposed.sesame.task.other.game.GameTask
import fansirsqi.xposed.sesame.task.other.OtherTask0
import fansirsqi.xposed.sesame.util.maps.UserMap
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import androidx.core.net.toUri
import fansirsqi.xposed.sesame.task.antFarm.AntFarmRpcCall
import fansirsqi.xposed.sesame.task.common.GameCenterPlayRpcCall

class AntOrchard : ModelTask() {
    companion object {
        internal val TAG = AntOrchard::class.java.simpleName
        private const val STATUS_YEB_WATER_COUNT = "ANTORCHARD_SPREAD_MANURE_COUNT_YEB"
        private const val STATUS_MONEY_TREE_COLLECTED = "ANTORCHARD_MONEY_TREE_COLLECTED"
        private const val RECEIVE_SPREAD_MANURE_ACTIVITY_AWARD_ACTION = "RECEIVE_SPREAD_MANURE_ACTIVITY_AWARD"
        private const val ACTION_SOURCE = "gonggexiguan"
        internal const val TASK_JINDOU_TREASURE = "ORCHARD_NORMAL_JINDOUDUOBAO"
        internal const val TASK_FORTUNE_TREE = "ORCHARD_NORMAL_FACAISHU_NEW"
    }

    private var userId: String? = UserMap.currentUid
    internal var treeLevel: String? = null
    private val dailyTask by lazy { AntOrchardDailyTask(this) }
    internal var executeIntervalInt: Int = 0

    private lateinit var executeInterval: IntegerModelField
    private lateinit var receiveSevenDayGift: BooleanModelField
    private lateinit var limitedTask: BooleanModelField
    private lateinit var receiveOrchardTaskAward: BooleanModelField
    private lateinit var orchardChouChouLe: BooleanModelField
    private lateinit var orchardSpreadManureCount: IntegerModelField
    internal lateinit var assistFriendList: SelectModelField
    //模式选择
    private lateinit var plantModeField: ChoiceModelField



    override fun getName(): String = "农场"

    override fun getGroup(): ModelGroup = ModelGroup.ORCHARD

    override fun getIcon(): String = "AntOrchard.png"

    override fun getFields(): ModelFields {
        val modelFields = ModelFields()


        modelFields.addField(
            ChoiceModelField(
                "plantMode",
                "种植模式",
                PlantModeType.MAIN,
                PlantModeType.nickNames,
                "选择森林自动种植的优先策略"
            ).also { plantModeField = it }
        )

        modelFields.addField(
            IntegerModelField("executeInterval", "执行间隔(毫秒)", 500).also { executeInterval = it }
        )
        modelFields.addField(
            BooleanModelField("receiveSevenDayGift", "收取七日礼包", true).also { receiveSevenDayGift = it }
        )
        modelFields.addField(
            BooleanModelField("limitedTask", "限时挑战", false).also { limitedTask = it }
        )
        modelFields.addField(
            BooleanModelField("receiveOrchardTaskAward", "收取农场任务奖励", false).also { receiveOrchardTaskAward = it }
        )
        modelFields.addField(
            BooleanModelField("orchardChouChouLe", "农场抽抽乐", false).also { orchardChouChouLe = it }
        )
        modelFields.addField(
            IntegerModelField("orchardSpreadManureCount", "农场每日施肥次数", 0).also { orchardSpreadManureCount = it }
        )
        modelFields.addField(
            SelectModelField("assistFriendList", "助力好友列表", LinkedHashSet(), AlipayUser::getList).also { assistFriendList = it }
        )

        return modelFields
    }

    override fun check(): Boolean {
        return super.check()
    }

    override suspend fun runSuspend() {
        try {
            Log.debug(TAG, "执行开始-$name")
            executeIntervalInt = maxOf(executeInterval.value, 500)

            val indexResponse = AntOrchardRpcCall.orchardIndex()
            val indexJson = JSONObject(indexResponse)

            if (indexJson.optString("resultCode") != "100") {
                Log.runtime(TAG, indexJson.optString("resultDesc", "orchardIndex 调用失败"))
                return
            }

            if (!indexJson.optBoolean("userOpenOrchard", false)) {
                enableField.value = false
                Log.farm("请先开启芭芭农场！")
                return
            }

            val taobaoDataStr = indexJson.optString("taobaoData")
            if (taobaoDataStr.isNotEmpty()) {
                val taobaoData = JSONObject(taobaoDataStr)
                treeLevel = taobaoData.optJSONObject("gameInfo")
                    ?.optJSONObject("plantInfo")
                    ?.optJSONObject("seedStage")
                    ?.optInt("stageLevel")
                    ?.toString()
            }

            if (userId == null) {
                userId = UserMap.currentUid
            }

            // 七日礼包
            if (receiveSevenDayGift.value) {
                if (indexJson.has("lotteryPlusInfo")) {
                    drawLotteryPlus(indexJson.getJSONObject("lotteryPlusInfo"))
                } else {
                    checkLotteryPlus()
                }
            }

            // 每日肥料 (Entry入口)
            extraInfoGet("entry")

            // 检查施肥阶段丰收奖励
            tryReceiveSpreadManureActivityAward(indexJson)

            // 砸金蛋
            if (OtherTask0.gameOrchard.value) {
                val goldenEggInfo = indexJson.optJSONObject("goldenEggInfo")
                if (goldenEggInfo != null) {
                    var unsmashed = goldenEggInfo.optInt("unsmashedGoldenEggs")
                    val limit = goldenEggInfo.optInt("goldenEggLimit")
                    var smashed = goldenEggInfo.optInt("smashedGoldenEggs")

                    if (unsmashed > 0) {
                        // 现成的蛋先砸了
                        smashedGoldenEgg(unsmashed)
                        smashed += unsmashed
                        unsmashed = 0
                    }

                    val remain = limit - smashed
                    if (remain > 0) {
                        val reportOk = GameTask.Orchard_ncscc.report(remain)
                        if (reportOk) {
                            CoroutineUtils.sleepCompat(1500)
                            // 上报成功后，机会已就绪，直接砸掉对应数量的金蛋
                            smashedGoldenEgg(remain)
                        }
                    }
                }
            }

            // 农场任务
            if (receiveOrchardTaskAward.value) {
                doOrchardDailyTask(userId!!)
                triggerTbTask()
                handleLeyuanDailyTasks()
                runCampTakeover()
            }

            // 农场抽抽乐
            if (orchardChouChouLe.value && !Status.hasFlagToday(StatusFlags.FLAG_ANTORCHARD_CHOUCHOULE_DONE)) {
                CoroutineUtils.sleepCompat(200)
                userId?.takeIf { it.isNotBlank() }?.let {
                    OrchardChouChouLe(executeIntervalInt).run(it)
                }
            }

            // 摇钱树余额奖励 (每天7点后)
            receiveMoneyTreeReward()

            // 回访奖励
            if (!Status.hasFlagToday(StatusFlags.FLAG_ANTORCHARD_WIDGET_DAILY_AWARD)) {
                receiveOrchardVisitAward()
            }

            if(limitedTask.value) {
                limitedTimeChallenge()
            }

            // 施肥逻辑
            val orchardSpreadManureCountValue = orchardSpreadManureCount.value
            if (orchardSpreadManureCountValue > 0) {
                runCuisineLinkTask(userId.orEmpty())
                CoroutineUtils.sleepCompat(200)
                orchardSpreadManure()
            }

            // 许愿 (仅根据果树计数判断，或者可以改为独立配置，此处保持原逻辑使用果树计数)
            val wateredMain = Status.getIntFlagToday(StatusFlags.FLAG_ANTORCHARD_SPREAD_MANURE_COUNT) ?: 0
            if (wateredMain in 3..<10) {
                querySubplotsActivity(3)
            } else if (wateredMain >= 10) {
                querySubplotsActivity(10)
            }

            // 助力
            if (assistFriendList.value.isNotEmpty()) {
                orchardAssistFriend()
            }

        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "start.run err:", t)
        } finally {
            Log.debug(TAG, "执行结束-$name")
        }
    }

    /**
     * 庄园互通美食任务：由庄园气泡下发「施肥一次领美食」，与普通施肥共用当日次数
     */
    private suspend fun runCuisineLinkTask(uid: String) {
        if (Status.hasFlagToday(StatusFlags.FLAG_ANTORCHARD_CUISINE_LINK_DONE)) return
        if (uid.isBlank()) return
        try {
            val linkSource = "ZHUANGYUAN_QIPAO_GJSL"
            val enterStr = AntFarmRpcCall.enterFarmBySource(uid, linkSource)
            if (enterStr.isNullOrEmpty() || !ResChecker.checkRes(TAG, JSONObject(enterStr))) {
                return
            }
            CoroutineUtils.sleepCompat(RandomUtil.delay().toLong())

            fun queryCuisineTask(): Pair<String, String>? {
                val jo = JSONObject(AntOrchardRpcCall.orchardLazyIndex("main", linkSource))
                if (!ResChecker.checkRes(TAG, jo)) return null
                val rights = jo.optJSONObject("rightsSendTask") ?: return null
                return rights.optString("taskStatus", "") to rights.optString("taskId", "")
            }

            var task = queryCuisineTask()
            if (task == null) {
                Status.setFlagToday(StatusFlags.FLAG_ANTORCHARD_CUISINE_LINK_DONE)
                return
            }
            if (task.first == "RECEIVED" || task.second != "CUISINE_TASK") {
                Status.setFlagToday(StatusFlags.FLAG_ANTORCHARD_CUISINE_LINK_DONE)
                return
            }

            if (task.first == "TODO") {
                val wua = SecurityBodyHelper.getSecurityBodyData(4).toString()
                val spreadStr = AntOrchardRpcCall.orchardSpreadManure(wua, linkSource, false, "main")
                if (spreadStr.isEmpty()) return
                val spreadJo = JSONObject(spreadStr)
                if (ResChecker.checkRes(TAG, spreadJo)) {
                    Log.farm("芭芭农场💩互通施肥[600g]")
                } else {
                    val desc = spreadJo.optString("resultDesc", spreadJo.optString("desc", ""))
                    if (desc.contains("次数已经用完") || desc.contains("次数用完")) {
                        Status.setFlagToday(StatusFlags.FLAG_ANTORCHARD_CUISINE_LINK_DONE)
                    } else {
                        Log.runtime(TAG, "互通施肥未成功[$desc]")
                    }
                    return
                }
                CoroutineUtils.sleepCompat(RandomUtil.delay().toLong())
                task = queryCuisineTask() ?: return
            }

            if (task.first == "FINISHED") {
                val claimStr = AntOrchardRpcCall.receiveTaskAward(
                    "ANTFARM_ORCHARD_TASK_V2",
                    "CUISINE_TASK",
                    linkSource
                )
                if (claimStr.isEmpty()) return
                val claimJo = JSONObject(claimStr)
                val count = claimJo.optInt("incAwardCount", 1)
                if (ResChecker.checkRes(TAG, claimJo) || count > 0) {
                    Log.farm("芭芭农场🎁领取[${parseCuisineFoodName(claimJo)}]${count}份")
                    Status.setFlagToday(StatusFlags.FLAG_ANTORCHARD_CUISINE_LINK_DONE)
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "runCuisineLinkTask err:", t)
        }
    }

    private fun parseCuisineFoodName(award: JSONObject): String {
        val data = award.optString("returnData", "")
        if (data.isEmpty()) return "美食"
        return try {
            val outer = JSONObject(data)
            val inner = outer.optString("PROVIDE_RIGHTS_NEW", "")
            if (inner.isEmpty()) return "美食"
            val obj = JSONObject(inner)
            obj.optJSONObject("awardInfo")?.optString("awardName")?.takeIf { it.isNotEmpty() }
                ?: obj.optString("rightsName").takeIf { it.isNotEmpty() }
                ?: "美食"
        } catch (_: Throwable) {
            "美食"
        }
    }

    private fun orchardSpreadManure() {
        try {
            val modeSet = plantModeField.value
            val targetLimit = orchardSpreadManureCount.value


            // 1. 如果是 摇钱树模式(YEB) 或者 混合模式(HYBRID)
            if (modeSet == PlantModeType.YEB || modeSet == PlantModeType.HYBRID) {
                waterTree("yeb", targetLimit)
            }

            // 2. 如果是 果树模式(MAIN) 或者 混合模式(HYBRID)
            if (modeSet == PlantModeType.MAIN || modeSet == PlantModeType.HYBRID) {
                waterTree("main", targetLimit)
            }

        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "orchardSpreadManure err:", t)
        }
    }

    private fun waterTree(targetScene: String, targetLimit: Int) {
        val isMain = targetScene == "main"
        val sceneName = if (isMain) "种果树" else "种摇钱树"
        // 独立计数：果树使用原Flag，摇钱树使用新Key
        val statusKey = if (isMain) StatusFlags.FLAG_ANTORCHARD_SPREAD_MANURE_COUNT else STATUS_YEB_WATER_COUNT

        var totalWatered = Status.getIntFlagToday(statusKey) ?: 0

        if (totalWatered >= targetLimit) {
            Log.runtime(TAG, "$sceneName: 今日已完成施肥目标 $totalWatered/$targetLimit")
            return
        }

        Log.runtime(TAG, "开始 $sceneName 任务，当前进度: $totalWatered")

        // 切换场景
        try {
            AntOrchardRpcCall.switchPlantScene(targetScene)
            CoroutineUtils.sleepCompat(500)
        } catch (e: Throwable) {
            if (Log.isCancellationOrInterrupt(e)) throw e
            Log.debug(TAG, "切换场景失败($targetScene): ${e.message}")
        }

        val sourceList = listOf(
            "DNHZ_NC_zhimajingnangSF",
            "widget_shoufei",
            "ch_appcenter__chsub_9patch"
        )

        do {
            try {
                // 检查肥料余额
                val orchardIndexData = JSONObject(AntOrchardRpcCall.orchardIndex())
                if (orchardIndexData.optString("resultCode") != "100") break

                val taobaoDataStr = orchardIndexData.optString("taobaoData")
                if (taobaoDataStr.isEmpty()) break

                val gameInfo = JSONObject(taobaoDataStr).optJSONObject("gameInfo")
                val accountInfo = gameInfo?.optJSONObject("accountInfo")

                if (accountInfo != null) {
                    val happyPoint = accountInfo.optInt("happyPoint", 0)
                    val wateringCost = 600 // 默认消耗

                    if (happyPoint < wateringCost) {
                        Log.runtime(TAG, "$sceneName 肥料不足: 当前 $happyPoint < 消耗 $wateringCost")
                        return
                    }
                }

                // 核心逻辑：果树施肥到199次时，强制开启5连，突破200次限制到204次
                var useBatchSpread = false
                var actualWaterTimes = 1

                if (isMain && totalWatered == 199) {
                    useBatchSpread = true
                    actualWaterTimes = 5 // 预期增加5次
                    Log.runtime(TAG, "$sceneName 触发199次临界点，开启5连施肥模式以突破限制")
                }

                val wua = SecurityBodyHelper.getSecurityBodyData(4).toString()
                val randomSource = sourceList.random()

                // 执行施肥请求
                val spreadResponse = AntOrchardRpcCall.orchardSpreadManure(wua, randomSource, useBatchSpread, targetScene)
                val spreadJson = JSONObject(spreadResponse)
                val resultCode = spreadJson.optString("resultCode")

                // 摇钱树特有逻辑：达到上限停止 (P14)
                if (resultCode == "P14" && !isMain) {
                    Log.runtime(TAG, "$sceneName 已达持仓金额上限，停止施肥")
                    return
                }

                if (resultCode != "100") {
                    Log.error(TAG, "$sceneName 施肥失败: ${spreadJson.optString("resultDesc")}")
                    return
                }

                // 更新计数
                val spreadTaobaoDataStr = spreadJson.optString("taobaoData")
                if (spreadTaobaoDataStr.isNotEmpty()) {
                    val spreadTaobaoData = JSONObject(spreadTaobaoDataStr)

                    // 尝试从服务端获取今日次数，如果不准确(或服务端没返回)则手动累加
                    // 注意：摇钱树模式下 taobaoData 结构可能不同，这里主要针对果树统计
                    var dailyCount = 0
                    if (isMain && spreadTaobaoData.has("statistics")) {
                        dailyCount = spreadTaobaoData.getJSONObject("statistics").optInt("dailyAppWateringCount")
                    }

                    if (dailyCount > 0) {
                        totalWatered = dailyCount
                    } else {
                        totalWatered += actualWaterTimes
                    }

                    Status.setIntFlagToday(statusKey, totalWatered)

                    val stageText = spreadTaobaoData.optJSONObject("currentStage")?.optString("stageText") ?: ""
                    Log.farm("施肥💩[$sceneName] $stageText|累计:$totalWatered")
                } else {
                    // 兜底逻辑
                    totalWatered += actualWaterTimes
                    Status.setIntFlagToday(statusKey, totalWatered)
                    Log.farm("施肥💩[$sceneName] 成功|累计:$totalWatered")
                }

                CoroutineUtils.sleepCompat(500)
                // 检查施肥后礼盒
                checkFertilizerBox(targetScene)

            } finally {
                CoroutineUtils.sleepCompat(executeIntervalInt.toLong())
            }
        } while (totalWatered < targetLimit)

        Log.runtime(TAG, "$sceneName 施肥结束，最终累计: $totalWatered")
        try {
            val finalIndex = JSONObject(AntOrchardRpcCall.orchardIndex())
            tryReceiveSpreadManureActivityAward(finalIndex)
        } catch (e: Throwable) {
            if (Log.isCancellationOrInterrupt(e)) throw e
            Log.debug(TAG, "施肥结束回查丰收奖励失败: ${e.message}")
        }
    }

    private fun receiveMoneyTreeReward() {
        if (plantModeField.value == PlantModeType.MAIN) {
            return
        }
        try {
            val cal = Calendar.getInstance()
            val hour = cal.get(Calendar.HOUR_OF_DAY)
            // 每天7点后尝试领取
            if (hour >= 7 && !Status.hasFlagToday(STATUS_MONEY_TREE_COLLECTED)) {
                try {
                    AntOrchardRpcCall.switchPlantScene("yeb")
                    CoroutineUtils.sleepCompat(500)
                } catch (e: Throwable) {
                    if (Log.isCancellationOrInterrupt(e)) throw e
                    Log.debug(TAG, "切换至余额宝场景失败: ${e.message}")
                }

                Log.runtime(TAG, "检测到7点已过，尝试领取摇钱树余额奖励...")
                val res = AntOrchardRpcCall.moneyTreeTrigger()
                val json = JSONObject(res)
                val result = json.optJSONObject("result")
                if ((json.has("success") && !json.optBoolean("success")) ||
                    (result?.has("success") == true && !result.optBoolean("success"))
                ) {
                    Log.error(TAG, "摇钱树奖励领取失败: $json")
                } else if (result?.optString("errCode") == "03000021" && result.optString("errKey") == "emptyAwardList") {
                    Log.farm("摇钱树💰[奖励已领取，本轮无需重复领取]")
                    Status.setFlagToday(STATUS_MONEY_TREE_COLLECTED)
                } else {
                    val amount = result?.optJSONObject("awardInfo")?.optString("totalAmount")?.toBigDecimalOrNull()
                    if (amount == null || amount.signum() < 0) {
                        Log.error(TAG, "摇钱树领奖结果未确认，保留后续回查: $json")
                    } else {
                        if (amount.signum() > 0) {
                            Log.farm("摇钱树💰[获得余额]#${amount.toPlainString()} 元")
                        } else {
                            Log.runtime(TAG, "摇钱树暂无奖励可领")
                        }
                        Status.setFlagToday(STATUS_MONEY_TREE_COLLECTED)
                    }
                }

                try {
                    AntOrchardRpcCall.switchPlantScene("main")
                    CoroutineUtils.sleepCompat(500)
                } catch (e: Throwable) {
                    if (Log.isCancellationOrInterrupt(e)) throw e
                    Log.debug(TAG, "切回主场景失败: ${e.message}")
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "receiveMoneyTreeReward err:", t)
        }
    }

    // 辅助方法：施肥后检测肥料礼盒
    private fun checkFertilizerBox(currentPlantScene: String) {
        extraInfoGet(from = "water")
    }

    /**
     * 自动领取施肥达标阶段丰收奖励
     */
    private fun tryReceiveSpreadManureActivityAward(indexJson: JSONObject) {
        try {
            val alreadyReceived =
                indexJson.has("manureTaskAwardReceive") && indexJson.optBoolean("manureTaskAwardReceive", false)
            val stage =
                indexJson
                    .optJSONObject("spreadManureActivity")
                    ?.optJSONObject("spreadManureStage")
                    ?: return
            val status = stage.optString("status")
            if (alreadyReceived || status != "FINISHED") {
                return
            }
            val sceneCode = stage.optString("sceneCode")
            val taskType = stage.optString("taskType")
            if (sceneCode.isBlank() || taskType.isBlank()) {
                Log.runtime(TAG, "丰收奖励🎁字段缺失: sceneCode=$sceneCode taskType=$taskType")
                return
            }
            val awardCount = stage.optInt("awardCount", 0)
            val awardResp =
                JSONObject(
                    AntOrchardRpcCall.receiveTaskAward(sceneCode, taskType, ACTION_SOURCE),
                )
            if (ResChecker.checkRes(TAG, awardResp)) {
                Log.farm("丰收奖励🎁[领取成功]#${awardCount}g肥料")
                try {
                    AntOrchardRpcCall.refinedOperation(RECEIVE_SPREAD_MANURE_ACTIVITY_AWARD_ACTION)
                } catch (e: Throwable) {
                    if (Log.isCancellationOrInterrupt(e)) throw e
                    Log.debug(TAG, "丰收奖励后续 refinedOperation 失败: ${e.message}")
                }
            } else {
                Log.error(TAG, "丰收奖励🎁领取失败: $awardResp")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "tryReceiveSpreadManureActivityAward err:", t)
        }
    }

    /**
     * 获取额外信息（包含每日肥料、施肥礼盒）
     * @param from "entry" 或 "water"
     */
    private fun extraInfoGet(from: String = "entry") {
        try {
            val response = AntOrchardRpcCall.extraInfoGet(from)
            val jo = JSONObject(response)

            if (jo.getString("resultCode") == "100") {
                val data = jo.optJSONObject("data") ?: return
                val extraData = data.optJSONObject("extraData") ?: return
                val fertilizerPacket = extraData.optJSONObject("fertilizerPacket") ?: return

                // 状态为 waitTake 时领取
                if (fertilizerPacket.optString("status") == "todayFertilizerWaitTake") {
                    val num = fertilizerPacket.optInt("todayFertilizerNum")
                    val setResponse = JSONObject(AntOrchardRpcCall.extraInfoSet())
                    if (setResponse.getString("resultCode") == "100") {
                        val typeName = if (from == "water") "礼盒" else "每日"
                        Log.farm("领取${typeName}肥料💩[${num}g]")
                    }
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "extraInfoGet err:", t)
        }
    }

    private fun checkLotteryPlus() {
        try {
            if (treeLevel == null) return
            val response = AntOrchardRpcCall.querySubplotsActivity(treeLevel!!)
            val json = JSONObject(response)
            if (!ResChecker.checkRes("$TAG[querySubplot]", json)) return

            val subplots = json.optJSONArray("subplotsActivityList") ?: return
            for (i in 0 until subplots.length()) {
                val activity = subplots.getJSONObject(i)
                if (activity.optString("activityType") == "LOTTERY_PLUS") {
                    val extendStr = activity.optString("extend")
                    if (extendStr.isNotEmpty()) {
                        val lotteryPlusInfo = JSONObject(extendStr)
                        drawLotteryPlus(lotteryPlusInfo)
                    }
                    break
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "checkLotteryPlus err", t)
        }
    }

    private fun drawLotteryPlus(lotteryPlusInfo: JSONObject) {
        try {
            if (!lotteryPlusInfo.has("userSevenDaysGiftsItem")) return

            val itemId = lotteryPlusInfo.getString("itemId")
            val jo = lotteryPlusInfo.getJSONObject("userSevenDaysGiftsItem")
            val ja = jo.getJSONArray("userEverydayGiftItems")

            for (i in 0 until ja.length()) {
                val jo2 = ja.getJSONObject(i)
                if (jo2.getString("itemId") == itemId) {
                    if (!jo2.getBoolean("received")) {
                        Log.runtime(TAG, "七日礼包: 发现未领取奖励 (itemId=$itemId)")
                        val jo3 = JSONObject(AntOrchardRpcCall.drawLottery())
                        if (jo3.getString("resultCode") == "100") {
                            val userEverydayGiftItems = jo3.getJSONObject("lotteryPlusInfo")
                                .getJSONObject("userSevenDaysGiftsItem")
                                .getJSONArray("userEverydayGiftItems")

                            for (j in 0 until userEverydayGiftItems.length()) {
                                val jo4 = userEverydayGiftItems.getJSONObject(j)
                                if (jo4.getString("itemId") == itemId) {
                                    val awardCount = jo4.optInt("awardCount", 1)
                                    Log.farm("七日礼包🎁[获得肥料]#${awardCount}g")
                                    break
                                }
                            }
                        } else {
                            Log.runtime(TAG, jo3.toString())
                        }
                    } else {
                        Log.runtime(TAG, "七日礼包: 今日已领取")
                    }
                    break
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "drawLotteryPlus err:", t)
        }
    }

    private fun doOrchardDailyTask(userId: String) = dailyTask.doOrchardDailyTask(userId)

    private fun smashedGoldenEgg(count: Int) = dailyTask.smashedGoldenEgg(count)

    private fun triggerTbTask() = dailyTask.triggerTbTask()

    private fun receiveOrchardVisitAward() = dailyTask.receiveOrchardVisitAward()

    private fun limitedTimeChallenge() = AntOrchardActivityTask.limitedTimeChallenge(this)

    private fun querySubplotsActivity(taskRequire: Int) = AntOrchardActivityTask.querySubplotsActivity(this, taskRequire)

    private suspend fun runCampTakeover() = AntOrchardActivityTask.runCampTakeover(this)

    private suspend fun handleLeyuanDailyTasks() = AntOrchardActivityTask.handleLeyuanDailyTasks()

    private fun orchardAssistFriend() = AntOrchardActivityTask.orchardAssistFriend(this)

    private fun enrichMultiStageAntiepTasks(taskList: JSONArray) = AntOrchardActivityTask.enrichMultiStageAntiepTasks(taskList)

    object PlantModeType {
        const val MAIN = 0
        const val YEB = 1
        const val HYBRID = 2

        @JvmField
        val nickNames = arrayOf(
            "种果树(Main)",
            "种摇钱树(Yeb)",
            "混合模式(先摇钱树后果树)"
        )
    }
}