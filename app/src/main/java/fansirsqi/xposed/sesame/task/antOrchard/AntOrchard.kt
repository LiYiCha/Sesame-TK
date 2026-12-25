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
        private val TAG = AntOrchard::class.java.simpleName
        private const val STATUS_YEB_WATER_COUNT = "ANTORCHARD_SPREAD_MANURE_COUNT_YEB"
        private const val STATUS_MONEY_TREE_COLLECTED = "ANTORCHARD_MONEY_TREE_COLLECTED"
        private const val RECEIVE_SPREAD_MANURE_ACTIVITY_AWARD_ACTION = "RECEIVE_SPREAD_MANURE_ACTIVITY_AWARD"
        private const val ACTION_SOURCE = "gonggexiguan"
        private const val TASK_JINDOU_TREASURE = "ORCHARD_NORMAL_JINDOUDUOBAO"
        private const val TASK_FORTUNE_TREE = "ORCHARD_NORMAL_FACAISHU_NEW"
    }

    private var userId: String? = UserMap.currentUid
    private var treeLevel: String? = null
    private var executeIntervalInt: Int = 0

    private lateinit var executeInterval: IntegerModelField
    private lateinit var receiveSevenDayGift: BooleanModelField
    private lateinit var limitedTask: BooleanModelField
    private lateinit var receiveOrchardTaskAward: BooleanModelField
    private lateinit var orchardChouChouLe: BooleanModelField
    private lateinit var orchardSpreadManureCount: IntegerModelField
    private lateinit var assistFriendList: SelectModelField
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
        } catch (ignore: Throwable) {}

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
        } catch (_: Throwable) {}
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
                } catch (ignore: Throwable) {}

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
                } catch (ignore: Throwable) {}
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
                } catch (_: Throwable) {}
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

    private fun doOrchardDailyTask(userId: String) {
        try {
            val response = AntOrchardRpcCall.orchardListTask()
            val responseJson = JSONObject(response)

            if (responseJson.optString("resultCode") != "100") {
                Log.error("doOrchardDailyTask响应异常", response)
                return
            }

            val inTeam = responseJson.optBoolean("inTeam", false)
            Log.runtime(TAG, if (inTeam) "当前为农场 team 模式（合种/帮帮种已开启）" else "当前为普通单人农场模式")

            if (responseJson.has("signTaskInfo")) {
                val signTaskInfo = responseJson.getJSONObject("signTaskInfo")
                orchardSign(signTaskInfo)
            }

            val taskList = responseJson.getJSONArray("taskList")
            enrichMultiStageAntiepTasks(taskList)
            for (i in 0 until taskList.length()) {
                val task = taskList.getJSONObject(i)
                val taskStatus = task.optString("taskStatus")
                if (taskStatus != "TODO" && taskStatus != "FINISHED") continue

                val actionType = task.optString("actionType")
                val sceneCode = task.optString("sceneCode")
                val taskId = task.optString("taskId")
                task.optString("groupId")

                var title = if (task.has("taskDisplayConfig")) {
                    task.getJSONObject("taskDisplayConfig").optString("title", "未知任务")
                } else {
                    "未知任务"
                }

                if (TaskBlacklist.isTaskInBlacklist(taskId) || TaskBlacklist.isTaskInBlacklist(title)) {
                    continue
                }

                if (actionType == "VISIT" || actionType == "XLIGHT") {
                    val rightsTimes = task.optInt("rightsTimes", 0)
                    var rightsTimesLimit = task.optInt("rightsTimesLimit", 0)

                    val extend = task.optJSONObject("extend")
                    if (extend != null && rightsTimesLimit <= 0) {
                        val limitStr = extend.optString("rightsTimesLimit", "")
                        if (limitStr.isNotEmpty()) {
                            try {
                                rightsTimesLimit = limitStr.toInt()
                            } catch (ignored: Throwable) {
                            }
                        }
                    }

                    val timesToDo = if (rightsTimesLimit > 0) {
                        val remaining = rightsTimesLimit - rightsTimes
                        if (remaining <= 0) continue else remaining
                    } else {
                        1
                    }

                    val taskSource = if (taskId in setOf(TASK_JINDOU_TREASURE, TASK_FORTUNE_TREE)) "ch_appcenter__chsub_9patch" else "ch_appcenter__chsub_commonapp"
                    for (cnt in 0 until timesToDo) {
                        val finishResponse = JSONObject(AntOrchardRpcCall.finishTask(userId, sceneCode, taskId, taskSource))
                        val success = finishResponse.optBoolean("success", false)
                        if (success) {
                            Log.farm("农场广告任务📺[$title] 第${rightsTimes + cnt + 1}次")
                        } else {
                            val errorCode = finishResponse.optString("code", "")
                            val errorDesc = finishResponse.optString("desc", "")
                            if (errorCode == "400000040" || errorCode == "400000001" || errorDesc.contains("不支持rpc") || errorDesc.contains("配置不存在")) {
                                TaskBlacklist.autoAddToBlacklist(taskId, title, errorCode, errorDesc)
                            } else {
                                Log.error(TAG, "农场广告任务[$title] 完成失败: $finishResponse")
                            }
                            break
                        }
                        CoroutineUtils.sleepCompat(executeIntervalInt.toLong())
                    }
                    continue
                }

                if (actionType == "TRIGGER" || actionType == "ADD_HOME" || actionType == "PUSH_SUBSCRIBE") {
                    val taskSource = if (taskId in setOf(TASK_JINDOU_TREASURE, TASK_FORTUNE_TREE)) "ch_appcenter__chsub_9patch" else "ch_appcenter__chsub_commonapp"
                    val finishResponse = JSONObject(AntOrchardRpcCall.finishTask(userId, sceneCode, taskId, taskSource))
                    if (ResChecker.checkRes("$TAG[finishTask]", finishResponse)) {
                        Log.farm("农场任务🧾[$title]")
                    } else {
                        val errorCode = finishResponse.optString("code", "")
                        val errorDesc = finishResponse.optString("desc", "")
                        // 过滤不支持rpc和任务全局配置不存在
                        if (errorCode.equals("400000040")||errorCode.equals("400000001")) {
                            TaskBlacklist.autoAddToBlacklist(taskId, title, errorCode, errorDesc)
                        }
                        Log.error(TAG, "农场任务🧾[$title]${finishResponse.optString("desc")}")
                    }
                    continue
                }

                // 农场乐园及小游戏时长类任务
                val gameContract = orchardGamePlayContract(task)
                if (gameContract != null) {
                    if (taskStatus == "FINISHED") {
                        val taskPlantType = task.optString("taskPlantType", "ANTIEP")
                        runCatching {
                            val joClaim = JSONObject(AntOrchardRpcCall.triggerTbTask(taskId, taskPlantType))
                            if (ResChecker.checkRes("$TAG[triggerTbTask][$title]", joClaim)) {
                                val incAward = joClaim.optInt("incAwardCount", 0)
                                Log.farm("农场乐园任务🎮[$title] 领取 +${incAward}g肥料")
                            }
                        }.onFailure { Log.error(TAG, "农场乐园任务🎮[$title] 领奖异常: $it") }
                        continue
                    }
                    Log.farm("检测到农场乐园任务🎮[$title]，开始上报时长(${gameContract.playTime}s)...")
                    val ack = GameCenterPlayRpcCall.submitForAck(gameContract)
                    if (ack.accepted) {
                        Log.farm("农场乐园任务🎮[$title] 时长上报已接受")
                    } else {
                        Log.runtime(TAG, "农场乐园任务🎮[$title] 时长响应: ${ack.raw}")
                    }
                    CoroutineUtils.sleepCompat(1500)
                    val taskSource = if (taskId in setOf(TASK_JINDOU_TREASURE, TASK_FORTUNE_TREE)) "ch_appcenter__chsub_9patch" else "ch_appcenter__chsub_commonapp"
                    runCatching {
                        val finishResponse = JSONObject(AntOrchardRpcCall.finishTask(userId, sceneCode, taskId, taskSource))
                        if (ResChecker.checkRes("$TAG[finishGameTask][$title]", finishResponse)) {
                            CoroutineUtils.sleepCompat(1000)
                            val taskPlantType = task.optString("taskPlantType", "ANTIEP")
                            val joClaim = JSONObject(AntOrchardRpcCall.triggerTbTask(taskId, taskPlantType))
                            val incAward = joClaim.optInt("incAwardCount", 0)
                            Log.farm("农场乐园任务🎮[$title] 完成并领取 +${incAward}g肥料")
                        } else {
                            Log.error(TAG, "农场乐园任务🎮[$title] 完成失败: ${finishResponse.optString("desc")}")
                        }
                    }.onFailure { Log.error(TAG, "农场乐园任务🎮[$title] 完成或领奖异常: $it") }
                    continue
                }

                if (actionType == "MULTI_STAGE") {
                    val taskPlantType = task.optString("taskPlantType", "ANTIEP")

                    // 1. 若任务状态已经是 FINISHED（说明该阶段试玩已达标，可以直接领奖）：
                    // 跳过提交时长和 finishTask 步骤，直接调用 triggerTbTask 领取奖励！
                    if (taskStatus == "FINISHED") {
                        val joClaim = JSONObject(AntOrchardRpcCall.triggerTbTask(taskId, taskPlantType))
                        if (ResChecker.checkRes("$TAG[triggerTbTask][$title]", joClaim)) {
                            val incAward = joClaim.optInt("incAwardCount", 0)
                            Log.farm("农场试玩任务🎮[$title] 领取 +${incAward}g肥料")
                        } else {
                            Log.error(TAG, "农场试玩任务🎮[$title] 领取已达标奖励失败: ${joClaim.optString("resultDesc")}")
                        }
                        continue
                    }

                    val rightsTimes = task.optInt("rightsTimes", 0)
                    val rightsTimesLimit = task.optInt("rightsTimesLimit", 1)
                    val displayConfig = task.optJSONObject("taskDisplayConfig")
                    val targetUrl = displayConfig?.optString("targetUrl", "") ?: ""

                    var gameAppId = ""
                    var chInfo = "bbnc_mc_xbioen04"
                    if (targetUrl.isNotEmpty()) {
                        try {
                            val uri = targetUrl.toUri()
                            gameAppId = uri.getQueryParameter("appId") ?: ""
                            val ch = uri.getQueryParameter("chInfo")
                            if (!ch.isNullOrEmpty()) {
                                chInfo = ch
                            }
                        } catch (ignored: Throwable) {
                        }
                    }

                    // 动态提取梯队配置列表：从 queryOptionalPlay 的 FLOATING_BALL 配置获取
                    // floatingBallPlayInfo.taskList[].multiStageVisitFloatBallParams（各梯队 timeCount）
                    var stageList: JSONArray? = null
                    if (gameAppId.isNotEmpty()) {
                        try {
                            val optionalRes = AntOrchardRpcCall.queryOptionalPlayFloatingBall(gameAppId, chInfo)
                            val optionalJson = JSONObject(optionalRes)
                            val optionalTaskList = optionalJson.optJSONObject("floatingBallPlayInfo")?.optJSONArray("taskList")
                            if (optionalTaskList != null) {
                                for (k in 0 until optionalTaskList.length()) {
                                    val optionalTask = optionalTaskList.optJSONObject(k) ?: continue
                                    if (optionalTask.optString("taskType") == taskId ||
                                        optionalTask.optJSONObject("bizInfo")?.optString("algTaskId") == taskId
                                    ) {
                                        stageList = optionalTask.optJSONArray("multiStageVisitFloatBallParams")
                                        // taskDisplayConfig 缺 title 时（如 FLOATBALL1），用 bizInfo.title 兜底
                                        if (title == "未知任务") {
                                            val bizTitle = optionalTask.optJSONObject("bizInfo")?.optString("title", "")
                                            bizTitle?.let {
                                                if (it.isNotEmpty()) {
                                                    title = bizTitle
                                                }
                                            }
                                        }
                                        break
                                    }
                                }
                            }
                        } catch (t: Throwable) {
                            // ignore
                        }
                    }

                    var hasNextStage = true
                    var currentRightsTimes = rightsTimes

                    while (hasNextStage && currentRightsTimes < rightsTimesLimit) {
                        if (gameAppId.isNotEmpty()) {
                            val stageConfig = stageList?.optJSONObject(currentRightsTimes)
                            val stageTimeCount = stageConfig?.optInt("timeCount", 30) ?: (if (currentRightsTimes >= 1) 30 else 0)
                            val hbCount = if (stageTimeCount <= 0) 0 else ((stageTimeCount + 29) / 30)

                            if (hbCount > 0) {
                                var heartBeatOk = true
                                for (hb in 1..hbCount) {
                                    val durationRes = AntOrchardRpcCall.submitUserPlayDurationAction(gameAppId, 30, chInfo)
                                    if (!ResChecker.checkRes("$TAG[submitTime][$title]", durationRes)) {
                                        Log.error(TAG, "农场试玩任务🎮[$title] 时长提交失败，终止处理")
                                        heartBeatOk = false
                                        break
                                    }
                                    if (hb < hbCount) CoroutineUtils.sleepCompat(3000)
                                }
                                if (!heartBeatOk) break
                                CoroutineUtils.sleepCompat(1000)
                            }
                        }

                        // 时长发够后以 H5 方式提交 AntiEP 阶段试玩完成 (自动生成最新唯一时间戳 outBizNo)
                        val finishResponse = JSONObject(AntOrchardRpcCall.finishTaskH5(sceneCode, taskId))
                        if (ResChecker.checkRes("$TAG[finishStage][$title]", finishResponse)) {
                            val awardVO = finishResponse.optJSONObject("finishAwardResultVO")
                            val delta = awardVO?.optInt("deltaAwardCount") ?: 0
                            val currentStage = awardVO?.optInt("stage") ?: (currentRightsTimes + 1)
                            
                            // 动态读取服务端返回的 hasNextStage 标记，并结合 delta 和 limit 防死循环
                            val serverHasNext = awardVO?.optBoolean("hasNextStage") ?: false
                            hasNextStage = serverHasNext && (currentRightsTimes + 1 < rightsTimesLimit)

                            // 触发农场领取本阶段肥料奖励
                            val joClaim = JSONObject(AntOrchardRpcCall.triggerTbTask(taskId, taskPlantType))
                            val incAward = joClaim.optInt("incAwardCount", delta)
                            Log.farm("农场试玩任务🎮[$title] 第${currentStage}阶段 +${if (incAward > 0) incAward else delta}g肥料")
                            currentRightsTimes++
                        } else {
                            val errorDesc = finishResponse.optString("desc", finishResponse.optString("memo", "阶段未完成"))
                            Log.error(TAG, "农场试玩任务🎮[$title] 阶段处理结束: $errorDesc")
                            break
                        }
                        CoroutineUtils.sleepCompat(executeIntervalInt.toLong())
                    }
                    continue
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "doOrchardDailyTask err:", t)
        }
    }

    private fun orchardGamePlayContract(task: JSONObject): GameCenterPlayRpcCall.Contract? {
        val display = task.optJSONObject("taskDisplayConfig")
        val isOrchardGame = display?.optString("type")?.trim() == "nongchangleyuan" ||
                task.optString("actionType") == "GAME_PLAY"
        val contract = GameCenterPlayRpcCall.resolveContract(task, display) ?: return null
        if (!isOrchardGame && contract.playTime <= 0) return null
        val duration = display?.optJSONObject("floatBallConfig")?.optInt("floatBallDuration", 0) ?: contract.playTime
        val finalPlayTime = if (duration > 0) duration.coerceAtMost(Int.MAX_VALUE - 1) + 1 else contract.playTime
        return contract.copy(playTime = finalPlayTime)
    }

    private fun orchardSign(signTaskInfo: JSONObject) {
        try {
            val currentSignItem = signTaskInfo.getJSONObject("currentSignItem")
            if (!currentSignItem.getBoolean("signed")) {
                val joSign = JSONObject(AntOrchardRpcCall.orchardSign())
                if (joSign.getString("resultCode") == "100") {
                    val awardCount = joSign.getJSONObject("signTaskInfo")
                        .getJSONObject("currentSignItem")
                        .getInt("awardCount")
                    Log.farm("农场签到📅[获得肥料]#${awardCount}g")
                } else {
                    Log.runtime(TAG, joSign.toString())
                }

                // 访问金豆夺宝
                val joBean = JSONObject(AntOrchardRpcCall.orchardToGoldenBeanIndex())
                if (!joBean.optBoolean("success")){
                    Log.error(TAG,"农场访问金豆夺宝失败:[$joBean]")
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "orchardSign err:", t)
        }
    }

    private fun smashedGoldenEgg(count: Int) {
        if (count <= 0) return
        try {
            val response = AntOrchardRpcCall.smashedGoldenEgg(count)
            val jo = JSONObject(response)
            val resultCode = jo.optString("resultCode")
            val resultDesc = jo.optString("resultDesc")
            if (resultCode == "G01" || resultDesc.contains("没有可砸蛋机会")) {
                Log.runtime(TAG, "暂无可砸蛋机会")
                return
            }

            if (ResChecker.checkRes("$TAG[smashEgg]", jo)) {
                val batchSmashedList = jo.getJSONArray("batchSmashedList")
                for (i in 0 until batchSmashedList.length()) {
                    val smashedItem = batchSmashedList.getJSONObject(i)
                    val manureCount = smashedItem.optInt("manureCount", 0)
                    val jackpot = smashedItem.optBoolean("jackpot", false)
                    Log.farm("砸出肥料 🎖️: $manureCount g" + if (jackpot) "（触发大奖）" else "")
                }
            } else {
                Log.runtime(TAG, jo.optString("resultDesc", "未知错误"))
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "smashedGoldenEgg err:", t)
        }
    }

    private fun triggerTbTask() {
        try {
            val response = AntOrchardRpcCall.orchardListTask()
            val jo = JSONObject(response)

            if (jo.getString("resultCode") == "100") {
                val jaTaskList = jo.getJSONArray("taskList")
                for (i in 0 until jaTaskList.length()) {
                    val jo2 = jaTaskList.getJSONObject(i)
                    if (jo2.getString("taskStatus") != "FINISHED") continue

                    val title = jo2.getJSONObject("taskDisplayConfig").getString("title")
                    val awardCount = jo2.optInt("awardCount", 0)
                    val taskId = jo2.getString("taskId")
                    val taskPlantType = jo2.getString("taskPlantType")

                    val jo3 = JSONObject(AntOrchardRpcCall.triggerTbTask(taskId, taskPlantType))
                    if (jo3.getString("resultCode") == "100") {
                        Log.farm("领取奖励🎖️[$title]#${awardCount}g肥料")
                    } else {
                        Log.runtime(TAG, jo3.toString())
                    }
                }
            } else {
                Log.runtime(TAG, jo.getString("resultDesc"))
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "triggerTbTask err:", t)
        }
    }

    private fun receiveOrchardVisitAward() {
        try {
            val awardSources = listOf(
                Pair("tmall", "upgrade_tmall_exchange_task"),
                Pair("antfarm", "ANTFARM_ORCHARD_PLUS"),
                Pair("widget", "widget_shoufei")
            )
            var hasAwardReceived = false

            for ((diversionSource, source) in awardSources) {
                val response = AntOrchardRpcCall.receiveOrchardVisitAward(diversionSource, source)
                val jo = JSONObject(response)

                if (!ResChecker.checkRes("$TAG[visitAward]", response)) {
                    continue
                }

                val awardList = jo.optJSONArray("orchardVisitAwardList")
                if (awardList == null || awardList.length() == 0) {
                    continue
                }

                for (i in 0 until awardList.length()) {
                    val awardObj = awardList.optJSONObject(i) ?: continue
                    val awardCount = awardObj.optInt("awardCount", 0)
                    val awardDesc = awardObj.optString("awardDesc", "")
                    Log.farm("回访奖励[$awardDesc] $awardCount g肥料")
                    hasAwardReceived = true
                }
            }

            if (hasAwardReceived) {
                Status.setFlagToday(StatusFlags.FLAG_ANTORCHARD_WIDGET_DAILY_AWARD)
                Log.runtime(TAG, "回访奖励领取完成")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "receiveOrchardVisitAward err:", t)
        }
    }

    private fun limitedTimeChallenge() {
        try {
            val wua = SecurityBodyHelper.getSecurityBodyData(4).toString()
            val response = AntOrchardRpcCall.orchardSyncIndexCommonApp(wua)
            val root = JSONObject(response)
            if (!ResChecker.checkRes("$TAG[syncIndex]", root)) return

            val challenge = root.optJSONObject("limitedTimeChallenge") ?: return
            val currentRound = challenge.optInt("currentRound", 0)
            if (currentRound <= 0) return

            val taskArray = challenge.optJSONArray("limitedTimeChallengeTasks") ?: return
            val targetIdx = currentRound - 1
            if (targetIdx !in 0 until taskArray.length()) return

            val roundTask = taskArray.optJSONObject(targetIdx) ?: return
            val ongoing = roundTask.optBoolean("ongoing", false)
            val MtaskStatus = roundTask.optString("taskStatus")
            val MtaskId = roundTask.optString("taskId")
            val MawardCount = roundTask.optInt("awardCount", 0)

            if (MtaskStatus == "FINISHED" && ongoing) {
                val awardResp = AntOrchardRpcCall.receiveTaskAward("ORCHARD_LIMITED_TIME_CHALLENGE", MtaskId)
                val joo = JSONObject(awardResp)
                if (ResChecker.checkRes("$TAG[receiveAward]", joo)) {
                    Log.farm("第 $currentRound 轮 限时任务🎁[肥料 * $MawardCount]")
                }
                return
            }

            if (roundTask.optString("taskStatus") != "TODO") return
            val childTasks = roundTask.optJSONArray("childTaskList") ?: return

            for (i in 0 until childTasks.length()) {
                val child = childTasks.optJSONObject(i) ?: continue
                child.optString("taskId", "未知ID")
                val actionType = child.optString("actionType")
                val groupId = child.optString("groupId")
                val taskStatus = child.optString("taskStatus")
                val sceneCode = child.optString("sceneCode")
                val taskRequire = child.optInt("taskRequire", 0)
                val taskProgress = child.optInt("taskProgress", 0)

                if (taskStatus != "TODO") continue
                if (groupId == "GROUP_1_STEP_3_GAME_WZZT_30s") continue
                if (groupId == "GROUP_1_STEP_2_GAME_WZZT_30s") continue

                when (actionType) {
                    "SPREAD_MANURE" -> {
                        val need = taskRequire - taskProgress
                        if (need > 0) {
                            repeat(need) {
                                val w = SecurityBodyHelper.getSecurityBodyData(4).toString()
                                val r = AntOrchardRpcCall.orchardSpreadManure(w, "ch_appcenter__chsub_9patch")
                                if (JSONObject(r).optString("resultCode") != "100") return
                            }
                        }
                    }
                    "GAME_CENTER" -> {
                        val r = AntOrchardRpcCall.noticeGame("2021004165643274")
                        if (ResChecker.checkRes("$TAG[noticeGame]", JSONObject(r))) {
                            Log.runtime(TAG, "游戏任务触发成功")
                        }
                    }
                    "VISIT" -> {
                        val displayCfg = child.optJSONObject("taskDisplayConfig") ?: continue
                        val targetUrl = displayCfg.optString("targetUrl", "")
                        if (targetUrl.isEmpty()) continue

                        val finalUrl = UrlUtil.getFullNestedUrl(targetUrl, "url") ?: ""
                        val spaceCodeFeeds = if (finalUrl.isNotEmpty()) UrlUtil.extractParamFromUrl(finalUrl, "spaceCodeFeeds") else null
                        val finalSpaceCode = spaceCodeFeeds ?: UrlUtil.getParamValue(targetUrl, "spaceCodeFeeds") ?: ""
                        if (finalSpaceCode.isEmpty()) continue

                        val pageFrom = "ch_url-https://render.alipay.com/p/yuyan/180020010001263018/game.html"
                        val session = "u_41ba1_2f33e"
                        val r = XLightRpcCall.xlightPlugin(finalUrl, pageFrom, session, finalSpaceCode)
                        val jr = JSONObject(r)

                        val playingResult = jr.optJSONObject("resData")?.optJSONObject("playingResult") ?: jr.optJSONObject("playingResult")
                        if (playingResult == null) continue

                        val playingBizId = playingResult.optString("playingBizId", "")
                        val eventRewardDetail = playingResult.optJSONObject("eventRewardDetail")
                        val infoListArray = eventRewardDetail?.optJSONArray("eventRewardInfoList")
                        if (infoListArray == null || infoListArray.length() == 0) continue

                        val playEventInfo = infoListArray.getJSONObject(0)
                        val finishResult = XLightRpcCall.finishTask(playingBizId, playEventInfo, sceneCode, groupId)
                        if (ResChecker.checkRes("$TAG[finishVisit]", JSONObject(finishResult))) {
                            Log.runtime(TAG, "浏览广告任务完成")
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "limitedTimeChallenge err:", t)
        }
    }

    private fun querySubplotsActivity(taskRequire: Int) {
        try {
            val response = AntOrchardRpcCall.querySubplotsActivity(treeLevel!!)
            val jo = JSONObject(response)

            if (jo.getString("resultCode") == "100") {
                val subplotsActivityList = jo.getJSONArray("subplotsActivityList")
                for (i in 0 until subplotsActivityList.length()) {
                    val jo2 = subplotsActivityList.getJSONObject(i)
                    if (jo2.getString("activityType") != "WISH") continue

                    val activityId = jo2.getString("activityId")
                    when (jo2.getString("status")) {
                        "NOT_STARTED" -> {
                            val extend = jo2.getString("extend")
                            val jo3 = JSONObject(extend)
                            val wishActivityOptionList = jo3.getJSONArray("wishActivityOptionList")
                            var optionKey: String? = null

                            for (j in 0 until wishActivityOptionList.length()) {
                                val jo4 = wishActivityOptionList.getJSONObject(j)
                                if (taskRequire == jo4.getInt("taskRequire")) {
                                    optionKey = jo4.getString("optionKey")
                                    break
                                }
                            }

                            if (optionKey != null) {
                                val jo5 = JSONObject(AntOrchardRpcCall.triggerSubplotsActivity(activityId, "WISH", optionKey))
                                if (jo5.getString("resultCode") == "100") {
                                    Log.farm("农场许愿✨[每日施肥$taskRequire 次]")
                                } else {
                                    Log.runtime(TAG, jo5.getString("resultDesc"))
                                }
                            }
                        }
                        "FINISHED" -> {
                            val jo3 = JSONObject(AntOrchardRpcCall.receiveOrchardRights(activityId, "WISH"))
                            if (jo3.getString("resultCode") == "100") {
                                Log.farm("许愿奖励✨[肥料${jo3.getInt("amount")}g]")
                                querySubplotsActivity(taskRequire)
                                return
                            } else {
                                Log.runtime(TAG, jo3.getString("resultDesc"))
                            }
                        }
                    }
                }
            } else {
                Log.runtime(TAG, jo.getString("resultDesc"))
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "querySubplotsActivity err:", t)
        }
    }

    // 农场营地接管：活动处于待选奖状态时选择肥料奖励
    private suspend fun runCampTakeover() {
        val level = treeLevel?.takeIf { it.isNotBlank() && it != "0" } ?: return
        try {
            val resp = JSONObject(AntOrchardRpcCall.querySubplotsActivity(level))
            if (!ResChecker.checkRes(TAG, resp)) return
            val activities = resp.optJSONArray("subplotsActivityList") ?: return
            for (i in 0 until activities.length()) {
                val activity = activities.optJSONObject(i) ?: continue
                if (activity.optString("activityType") != "CAMP_TAKEOVER") continue
                var extend = activity.optJSONObject("extend")
                if (extend == null || extend.length() == 0) {
                    val extStr = activity.optString("extend")
                    if (extStr.isNotBlank()) {
                        runCatching { JSONObject(extStr) }.getOrNull()?.let { extend = it }
                    }
                }
                val current = extend?.optJSONObject("currentActivityInfo") ?: continue
                if (current.optString("activityStatus") != "TO_DO_TASK") {
                    chooseCampTakeoverPrize(current, level)
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "农场营地接管失败", t)
        }
    }

    private suspend fun chooseCampTakeoverPrize(current: JSONObject, level: String) {
        try {
            val prizes = current.optJSONArray("recommendPrizeList") ?: return
            for (i in 0 until prizes.length()) {
                val prize = prizes.optJSONObject(i) ?: continue
                if (prize.optString("prizeType") != "FEILIAO") continue
                val sendOrderId = prize.optString("sendOrderId")
                if (sendOrderId.isBlank()) return
                val resp = JSONObject(AntOrchardRpcCall.choosePrize(sendOrderId))
                if (ResChecker.checkRes(TAG, resp)) {
                    Log.farm("农场营地接管🎁[已选择肥料奖励]")
                    GlobalThreadPools.sleepCompat(1500)
                    val again = JSONObject(AntOrchardRpcCall.querySubplotsActivity(level))
                    val activities = again.optJSONArray("subplotsActivityList")
                    var confirmed = false
                    for (j in 0 until (activities?.length() ?: 0)) {
                        val a = activities?.optJSONObject(j) ?: continue
                        if (a.optString("activityType") != "CAMP_TAKEOVER") continue
                        var ext = a.optJSONObject("extend")
                        if (ext == null) {
                            val extStr = a.optString("extend")
                            if (extStr.isNotBlank()) {
                                runCatching { JSONObject(extStr) }.getOrNull()?.let { ext = it }
                            }
                        }
                        val cur = ext?.optJSONObject("currentActivityInfo") ?: continue
                        val list = cur.optJSONArray("recommendPrizeList")
                        var stillPending = false
                        for (k in 0 until (list?.length() ?: 0)) {
                            if (list?.optJSONObject(k)?.optString("sendOrderId") == sendOrderId) stillPending = true
                        }
                        if (!stillPending) confirmed = true
                    }
                    if (!confirmed) Log.runtime(TAG, "营地接管选肥回查未确认，下轮重试")
                }
                return
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "营地接管选肥失败", t)
        }
    }

    private suspend fun handleLeyuanDailyTasks() {
        try {
            val queryRes = AntOrchardRpcCall.queryOptionalPlay()
            val jo = JSONObject(queryRes)
            if (!jo.optBoolean("success")) {
                Log.runtime(TAG, "queryOptionalPlay 失败: $queryRes")
                return
            }
            val taskTriggerPlayInfo = jo.optJSONObject("taskTriggerPlayInfo") ?: return
            val taskList = taskTriggerPlayInfo.optJSONArray("taskList") ?: return
            for (i in 0 until taskList.length()) {
                val task = taskList.getJSONObject(i)
                val taskType = task.optString("taskType")
                var taskStatus = task.optString("taskStatus")
                val title = task.optString("title")
                val awardCount = task.optInt("awardCount", 0)

                // 自动签到任务完成逻辑
                if (taskStatus == "TODO" && taskType == "DAILY_LEYUAN_QIANDAO") {
                    val outBizNo = "${taskType}_${System.currentTimeMillis()}_${(100000..999999).random()}"
                    Log.runtime(TAG, "正在尝试完成农场乐园每日签到...")
                    val finishRes = AntOrchardRpcCall.finishTaskLeyuan(taskType, "ANTORCHARD_LEYUAN_DAILY_TASK", outBizNo)
                    val finishJo = JSONObject(finishRes)
                    if (finishJo.optBoolean("success")) {
                        Log.runtime(TAG, "农场乐园每日签到完成成功")
                        taskStatus = "FINISHED"
                    } else {
                        Log.runtime(TAG, "农场乐园每日签到完成失败: ${finishJo.optString("desc")}")
                    }
                    CoroutineUtils.sleepCompat(2000)
                }

                if (taskStatus == "FINISHED") {
                    Log.runtime(TAG, "发现可领取的农场乐园任务奖励: $title, 额度: $awardCount")
                    val claimRes = AntOrchardRpcCall.receiveTaskAwardantorchard(taskType, awardCount)
                    val claimJo = JSONObject(claimRes)
                    if (claimJo.optBoolean("success")) {
                        Log.farm("农场乐园🎁[领取任务奖励: $title 成功，获得 ${claimJo.optInt("incAwardCount", awardCount)} 肥料]")
                    } else {
                        Log.runtime(TAG, "领取农场乐园任务奖励失败: ${claimJo.optString("desc")}")
                    }
                    CoroutineUtils.sleepCompat(2000)
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "handleLeyuanDailyTasks 流程异常", t)
        }
    }

    private fun orchardAssistFriend() {
        try {
            if (!Status.canAntOrchardAssistFriendToday()) {
                Log.runtime(TAG, "今日已助力，跳过农场助力")
                return
            }

            val friendSet = assistFriendList.value
            for (uid in friendSet) {
                val shareId = Base64.encodeToString(
                    ("$uid-${RandomUtil.getRandomInt(5)}ANTFARM_ORCHARD_SHARE_P2P").toByteArray(),
                    Base64.NO_WRAP
                )
                val str = AntOrchardRpcCall.achieveBeShareP2P(shareId)
                val jsonObject = JSONObject(str)
                CoroutineUtils.sleepCompat(800)
                val name = UserMap.getMaskName(uid)

                if (!ResChecker.checkRes("$TAG[assistP2P]", str)) {
                    val code = jsonObject.getString("code")
                    if (code == "600000027") {
                        Log.runtime(TAG, "农场助力💪今日助力他人次数上限")
                        Status.antOrchardAssistFriendToday()
                        return
                    }
                    Log.error(TAG, "农场助力😔失败[$name]${jsonObject.optString("desc")}")
                    continue
                }
                Log.farm("农场助力💪[助力:$name]")
            }
            Status.antOrchardAssistFriendToday()
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "orchardAssistFriend err:", t)
        }
    }

    /**
     * 按场景补查 ANTIEP 多阶段任务详情并回填至原任务列表，确保状态与阶段配置完整
     */
    private fun enrichMultiStageAntiepTasks(taskList: JSONArray) {
        try {
            val grouped = LinkedHashMap<String, MutableList<JSONObject>>()
            for (i in 0 until taskList.length()) {
                val task = taskList.optJSONObject(i) ?: continue
                if (task.optString("actionType") == "MULTI_STAGE" && task.optString("taskPlantType") == "ANTIEP") {
                    val scene = task.optString("sceneCode")
                    if (scene.isNotEmpty()) {
                        grouped.getOrPut(scene) { mutableListOf() }.add(task)
                    }
                }
            }
            if (grouped.isEmpty()) return

            for ((scene, entries) in grouped) {
                val ids = entries.mapNotNull { it.optString("taskId").takeIf { id -> id.isNotEmpty() } }
                if (ids.isEmpty()) continue
                val detailStr = AntOrchardRpcCall.listTaskByIds(ids, scene)
                if (detailStr.isEmpty()) continue
                val detailJson = JSONObject(detailStr)
                if (!ResChecker.checkRes("$TAG[listTaskByIds][$scene]", detailJson)) continue
                val detailArr = detailJson.optJSONArray("taskList") ?: continue
                val detailMap = LinkedHashMap<String, JSONObject>()
                for (j in 0 until detailArr.length()) {
                    val d = detailArr.optJSONObject(j) ?: continue
                    val id = d.optString("taskId")
                    if (id.isNotEmpty()) detailMap[id] = d
                }
                for (orig in entries) {
                    val detail = detailMap[orig.optString("taskId")] ?: continue
                    val keys = detail.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        orig.put(k, detail.opt(k))
                    }
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "补查 ANTIEP 多阶段任务详情异常:", t)
        }
    }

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