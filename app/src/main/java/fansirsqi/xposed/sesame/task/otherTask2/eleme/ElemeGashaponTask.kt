package fansirsqi.xposed.sesame.task.otherTask2.eleme

import android.net.Uri
import fansirsqi.xposed.sesame.data.Status
import fansirsqi.xposed.sesame.hook.MtopSender
import fansirsqi.xposed.sesame.hook.internal.SecurityBodyHelper
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.Notify
import fansirsqi.xposed.sesame.util.RandomUtil
import fansirsqi.xposed.sesame.util.maps.UserMap
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.util.UUID
import java.util.concurrent.locks.ReentrantLock

/**
 * 饿了么「扭蛋券」外部联动与扭蛋机/商品浏览活动模块：
 * 1) 对接天天免单 collection=2602 外部联动任务 48106001（interchangeBizType=SHLQ）：
 *    解析 alipayActionLink -> 请求 302 跳转地址获取 token / source / taskIdentification
 *    -> 调用 querychannelconfig 获取 stayGameId/taskId/taskListId
 *    -> 执行 slotmachine(queryStayConfig/startStay/accelerateStay/finishStay)
 *    -> 调用 finishexternaltask 回传完成并领取免单卡。
 * 2) 若开启「扭蛋券活动与抽奖」开关，查询扭蛋首页余额与商品浏览任务（FEEDS_STAY_CLICK），
 *    推进浏览赚扭蛋券（204）并使用 slotmachine.lottery 抽奖赢金币（203）或购物红包。
 */
object ElemeGashaponTask {
    private const val TAG = "ElemeGashaponTask"
    private const val SUB_TAG = "[扭蛋券]"

    const val FLAG_GASHAPON_DONE = "Eleme_Gashapon_Done"

    private const val API_CHANNEL_CONFIG = "mtop.cainiao.cnactivitycenter.alliance.querychannelconfig"
    private const val API_LONGQUAN_RESOURCE = "mtop.com.cainiao.longquan.place.getPageResourceContent"
    private const val API_SLOTMACHINE = "mtop.cainiao.interact.sdk.gateway.interactalliance.slotmachine"
    private const val API_FEEDS_REWARD = "mtop.cainiao.cnactivitycenter.v2.feeds.rewardv2"
    private const val API_FINISH_EXTERNAL = "mtop.cnactivitycenter.common.externaltask.finishexternaltask"
    private const val API_LOTTERY = "mtop.cnactivitycenter.interactalliance.slotmachine.lottery"

    private const val ASAC_TASK_REWARD = "7A25829OGXG8A8WZ00UPCN"
    private const val ASAC_LOTTERY = "7A258292JZG8A8D1P9VECN"

    private const val BIZ_CODE = "allianceSlotMachine"
    private const val PLACE_CREDITS = "3580001"
    private const val PLACE_TASKS = "3604001"
    private const val CREDIT_TICKET = "204"
    private const val CREDIT_COIN = "203"
    private const val LOTTERY_COST = 10

    private const val MAX_STAGES_PER_RUN = 5
    private const val MAX_GASHAPON_TASK_RUNS = 5
    private const val MAX_LOTTERY_DRAWS_PER_RUN = 20

    private val lock = ReentrantLock()

    data class ChannelSession(
        val channelToken: String,
        val externalTaskToken: String,
        val source: String,
        val stayGameId: String,
        val taskId: String,
        val taskListId: String,
        val subChannelId: String,
        val pageId: String
    )

    data class ShlqExternalResult(
        val actedCount: Int,
        val claimedCount: Int,
        val rewardTotal: Int,
        val blockedCount: Int,
        val session: ChannelSession? = null
    )

    @Volatile
    private var cachedUid: String = ""

    @Volatile
    private var cachedSession: ChannelSession? = null

    /**
     * 判断任务是否为上海龄巧扭蛋券外部联动任务（48106001 / SHLQ）
     */
    fun isShlqExternalTask(task: JSONObject): Boolean {
        val missionId = task.optLong("missionDefId").takeIf { it > 0 } ?: task.optLong("id")
        if (missionId == 48106001L) return true
        val extVal = task.optJSONObject("ext")?.optJSONObject("extValue") ?: return false
        if (extVal.optString("interchangeBizType").equals("SHLQ", ignoreCase = true)) return true
        val alipayLink = extVal.optString("alipayActionLink")
        return alipayLink.contains("pop2me.com", ignoreCase = true) && alipayLink.contains("SHLQ")
    }

    /**
     * 独立执行扭蛋机活动（商品浏览赚取扭蛋券任务 + 消耗扭蛋券抽奖）
     */
    @JvmOverloads
    fun handle(preValidatedCookie: String? = null) {
        if (!ElemeTask.elemeGashapon.value) return
        if (!lock.tryLock()) return

        try {
            val cookie = preValidatedCookie?.takeIf { it.isNotEmpty() }
                ?: ElemeAuth.resolveValidatedCookie(SUB_TAG)
                ?: return

            val session = resolveSessionForStandalone(cookie)
            if (session == null) {
                Log.other("饿了么", "$SUB_TAG ℹ️ 未获取到扭蛋活动入口参数（需免单列表含扭蛋券联动任务），跳过执行")
                return
            }

            val initialCredits = queryCredits(session)
            if (initialCredits == null) {
                Log.other("饿了么", "$SUB_TAG ⚠️ 无法查询扭蛋券资产（请确认宿主 MTOP 会话有效），跳过执行")
                return
            }
            val startTickets = initialCredits.first
            val startCoins = initialCredits.second
            Log.runtime("饿了么", "$SUB_TAG · 初始资产: 扭蛋券=${startTickets} | 金币=${startCoins}")

            var tasksCompleted = 0
            var ticketsFromTasks = 0
            var coinsFromTasks = 0

            // 1. 查询扭蛋机商品浏览任务列表（3604001）并推进可加速点击类任务
            val taskItems = queryGashaponTaskList(session)
            if (taskItems != null) {
                var runsLeft = MAX_GASHAPON_TASK_RUNS
                for (i in 0 until taskItems.length()) {
                    if (runsLeft <= 0 || Thread.currentThread().isInterrupted) break
                    val item = taskItems.optJSONObject(i) ?: continue
                    val gameId = item.optString("gameId")
                    val actionType = item.optString("actionType").uppercase()
                    val taskName = item.optJSONObject("taskShowInfo")?.optString("taskShowTitle")
                        ?.ifEmpty { item.optString("taskName") } ?: gameId
                    val stayGameId = item.optJSONObject("taskShowInfo")
                        ?.optJSONObject("taskShowExt")?.optString("stayGameId").orEmpty()
                    val limitNum = item.optInt("userLimitNum", 0)
                    val finishedNum = item.optInt("userFinishedNum", 0)

                    if (gameId.isEmpty() || stayGameId.isEmpty() || limitNum <= finishedNum) continue
                    // 仅执行日志已验证完整协议的点击浏览加速任务（FEEDS_STAY_CLICK）
                    if (actionType != "FEEDS_STAY_CLICK") continue

                    var subRemaining = minOf(limitNum - finishedNum, runsLeft)
                    while (subRemaining > 0 && runsLeft > 0 && !Thread.currentThread().isInterrupted) {
                        val acceptRes = callSlotmachineAbility(
                            domainCode = "task",
                            abilityCode = "acceptTask",
                            subType = BIZ_CODE,
                            exParams = JSONObject().apply {
                                put("gameId", gameId)
                                put("idempotentKey", UUID.randomUUID().toString())
                            }
                        )
                        if (!acceptRes.ok) {
                            Log.other("饿了么", "$SUB_TAG · 接取[$taskName]失败: ${formatMtopError(acceptRes)}")
                            break
                        }
                        val stayRes = executeStayClicks(
                            stayGameId = stayGameId,
                            session = session,
                            collectFeedsReward = true,
                            logPrefix = "$SUB_TAG [$taskName]"
                        )
                        ticketsFromTasks += stayRes.ticketsEarned
                        coinsFromTasks += stayRes.coinsEarned
                        if (!stayRes.finished) {
                            break
                        }
                        tasksCompleted++
                        subRemaining--
                        runsLeft--
                        if (subRemaining > 0) {
                            Thread.sleep(RandomUtil.nextGaussianLong(800, 1400))
                        }
                    }
                }
            }

            // 2. 刷新余额，消耗扭蛋券抽奖（每次消耗 10 张）
            val beforeDrawCredits = if (tasksCompleted > 0) queryCredits(session) ?: initialCredits else initialCredits
            var ticketBalance = beforeDrawCredits.first
            var draws = 0
            var coinsWon = 0
            val redPackets = mutableListOf<String>()
            var lotteryBlocked = false

            while (ticketBalance >= LOTTERY_COST && draws < MAX_LOTTERY_DRAWS_PER_RUN && !Thread.currentThread().isInterrupted) {
                Thread.sleep(RandomUtil.nextGaussianLong(900, 1500))
                val lotteryRes = callLottery(session)
                if (!lotteryRes.ok) {
                    lotteryBlocked = true
                    Log.other("饿了么", "$SUB_TAG ⚠️ 扭蛋抽奖失败: ${formatMtopError(lotteryRes)}")
                    break
                }
                val resultArr = extractLotteryResultArray(lotteryRes)
                if (resultArr == null || resultArr.length() == 0) {
                    Log.other("饿了么", "$SUB_TAG ℹ️ 扭蛋抽奖返回空结果，停止抽奖")
                    break
                }
                draws++
                ticketBalance -= LOTTERY_COST
                for (j in 0 until resultArr.length()) {
                    val prize = resultArr.optJSONObject(j) ?: continue
                    val pType = prize.optString("type")
                    val pName = prize.optString("name").ifEmpty { "奖品" }
                    val detail = prize.optJSONObject("detail")
                    when (pType) {
                        "redPacket" -> {
                            val amount = detail?.optString("amount").orEmpty()
                            val threshold = detail?.optString("amountThreshold").orEmpty()
                            val desc = if (threshold.isNotEmpty()) "${amount}元红包(满${threshold}可用)" else "${amount}元红包"
                            redPackets.add(desc)
                            Log.other("饿了么", "$SUB_TAG 🎁 第 $draws 次抽奖命中【$pName】: $desc")
                            Notify.sendPrizeNotification(
                                "🎉 饿了么扭蛋券红包通知",
                                "扭蛋抽奖获得【$pName】$desc！"
                            )
                        }
                        "credit" -> {
                            val cType = detail?.optString("creditType").orEmpty()
                            val cVal = detail?.optString("creditValue")?.toIntOrNull() ?: 0
                            if (cType == CREDIT_COIN) {
                                coinsWon += cVal
                                Log.other("饿了么", "$SUB_TAG · 第 $draws 次抽奖: +$cVal 金币 ($pName)")
                            } else {
                                Log.other("饿了么", "$SUB_TAG · 第 $draws 次抽奖: $pName +$cVal")
                            }
                        }
                        else -> {
                            Log.other("饿了么", "$SUB_TAG · 第 $draws 次抽奖: $pName")
                        }
                    }
                }
            }

            // 3. 查询最终资产并汇总
            val endCredits = if (draws > 0 || tasksCompleted > 0) queryCredits(session) else initialCredits
            val endTickets = endCredits?.first ?: ticketBalance
            val endCoins = endCredits?.second ?: (startCoins + coinsFromTasks + coinsWon)
            if (!lotteryBlocked && endTickets < LOTTERY_COST && (draws > 0 || tasksCompleted > 0)) {
                Status.setFlagToday(FLAG_GASHAPON_DONE)
            }

            val summaryParts = mutableListOf<String>()
            if (tasksCompleted > 0) summaryParts.add("完成任务 $tasksCompleted 轮")
            if (ticketsFromTasks > 0) summaryParts.add("获扭蛋券 +$ticketsFromTasks")
            if (draws > 0) summaryParts.add("抽奖 $draws 次")
            if (coinsWon + coinsFromTasks > 0) summaryParts.add("得金币 +${coinsWon + coinsFromTasks}")
            if (redPackets.isNotEmpty()) summaryParts.add("红包 ${redPackets.joinToString("/")}")
            summaryParts.add("剩余扭蛋券 $endTickets｜金币 $endCoins")
            Log.other("饿了么", "$SUB_TAG 🎰 ${summaryParts.joinToString("｜")}")
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            Log.runtime(TAG, "$SUB_TAG 任务中断退出")
        } catch (t: Throwable) {
            val msg = "$SUB_TAG ❌ 执行异常: ${t.message}"
            Log.error(TAG, msg)
            Log.other("饿了么", msg)
        } finally {
            lock.unlock()
        }
    }

    /**
     * 执行饿了么「逛一逛寻找10个扭蛋券 (48106001 / SHLQ)」多阶段外部联动任务并立即领奖。
     */
    fun completeShlqExternalStages(
        cookie: String,
        initialTask: JSONObject,
        bizScene: String,
        label: String
    ): ShlqExternalResult {
        val missionDefId = initialTask.optLong("missionDefId").takeIf { it > 0 } ?: initialTask.optLong("id")
        val title = LuckyStarRpcCall.taskTitle(initialTask)
        val collectionId = initialTask.optString("missionCollectionId")
            .ifEmpty { initialTask.optString("missionCollectId", LuckyStarRpcCall.ETMD_COLLECTION_ID) }
        val queryBizScene = if (collectionId == LuckyStarRpcCall.ETMD_COLLECTION_ID) {
            LuckyStarRpcCall.ETMD_CHANNEL_SCENE
        } else {
            bizScene
        }

        var currentTask = initialTask
        var actedCount = 0
        var claimedCount = 0
        var rewardTotal = 0
        var blockedCount = 0
        var lastSession: ChannelSession? = null

        // 若此前已有达成但未领奖的阶段，先领奖释放下一阶段 token
        val preTargets = LuckyStarRpcCall.getRewardStages(currentTask)
        if (preTargets.isNotEmpty()) {
            for (stage in preTargets) {
                val prizeRes = LuckyStarRpcCall.receivePrize(cookie, currentTask, stage, bizScene)
                if (prizeRes.isSuccess) {
                    claimedCount++
                    val gain = parseStageRewardAmount(stage)
                    rewardTotal += gain
                    Log.other("饿了么", "$label · 领奖 $title 抽奖机会 ×$gain")
                }
                Thread.sleep(RandomUtil.nextGaussianLong(800, 1400))
            }
            refreshSingleTask(cookie, missionDefId, collectionId, queryBizScene)?.let { currentTask = it }
        }

        val unfinishedInitial = countUnfinishedStages(currentTask)
        if (unfinishedInitial <= 0) {
            return ShlqExternalResult(actedCount, claimedCount, rewardTotal, blockedCount, cachedSessionForCurrentUser())
        }

        val rounds = minOf(unfinishedInitial, MAX_STAGES_PER_RUN)
        for (round in 1..rounds) {
            if (Thread.currentThread().isInterrupted) break
            if (round > 1) {
                val refreshed = refreshSingleTask(cookie, missionDefId, collectionId, queryBizScene)
                if (refreshed == null) {
                    Log.other("饿了么", "$label ⚠️ [$title] 第 $round 轮刷新任务状态失败，停止联动")
                    break
                }
                currentTask = refreshed
                if (countUnfinishedStages(currentTask) <= 0) break
            }

            val finishedBefore = countFinishedStages(currentTask)
            val session = resolveChannelSessionFromTask(currentTask)
            if (session == null) {
                Log.other("饿了么", "$label ❌ [$title] 解析外链跳转参数失败（未拿到跳转链接或渠道配置）")
                break
            }
            lastSession = session
            cacheSession(session)

            Log.other("饿了么", "$label · 开始外部联动[$title] 第 $round/$rounds 阶段（需完成商品浏览积分 ${session.stayGameId}）")
            val stayRes = executeStayClicks(
                stayGameId = session.stayGameId,
                session = session,
                collectFeedsReward = ElemeTask.elemeGashapon.value,
                logPrefix = "$label [$title#$round]"
            )
            if (!stayRes.finished) {
                Log.other("饿了么", "$label ⚠️ [$title] 浏览积分阶段未完成，跳过上报")
                break
            }

            Thread.sleep(RandomUtil.nextGaussianLong(500, 900))
            val finishRes = callFinishExternalTask(session)
            if (!finishRes.ok) {
                Log.other("饿了么", "$label ❌ [$title] 通知外部任务完成失败: ${formatMtopError(finishRes)}")
                break
            }
            val externalOk = extractInnerResultBoolean(finishRes)
            if (!externalOk) {
                Log.other("饿了么", "$label ⚠️ [$title] finishexternaltask 未返回成功结果: ${finishRes.body()}")
                break
            }

            actedCount++
            Log.other("饿了么", "$label · 打点 $title（外部联动第 $round 阶段完成）")

            // 等待饿了么服务端异步落库后刷新状态并即时领奖，解锁下一阶段 token
            Thread.sleep(RandomUtil.nextGaussianLong(1800, 2600))
            val afterTask = refreshSingleTask(cookie, missionDefId, collectionId, queryBizScene) ?: continue
            currentTask = afterTask

            val rewardStages = LuckyStarRpcCall.getRewardStages(afterTask)
            val needSingleClaim = rewardStages.isEmpty() && LuckyStarRpcCall.isTaskRewardable(afterTask)
            val targets: List<JSONObject?> = if (rewardStages.isNotEmpty()) {
                rewardStages
            } else if (needSingleClaim) {
                listOf(null)
            } else {
                emptyList()
            }

            if (targets.isEmpty() && countFinishedStages(afterTask) <= finishedBefore) {
                Log.other("饿了么", "$label ⚠️ [$title] 已调用外部完成通知但阶段进度未前进，停止后续轮次")
                break
            }

            for (stage in targets) {
                val prizeRes = LuckyStarRpcCall.receivePrize(cookie, afterTask, stage, bizScene)
                if (prizeRes.isSuccess) {
                    claimedCount++
                    val gain = parseStageRewardAmount(stage)
                    rewardTotal += gain
                    Log.other("饿了么", "$label · 领奖 $title 抽奖机会 ×$gain")
                } else {
                    val rawStr = "${prizeRes.errorCode} ${prizeRes.errorMsg} ${prizeRes.rawJson?.toString().orEmpty()}"
                    val isRisk = Regex("FAIL_BIZ_USER_RISK|RISK_USER|USER_RISK|NO_DECISION_ITEM|风控用户", RegexOption.IGNORE_CASE)
                        .containsMatchIn(rawStr)
                    if (isRisk) {
                        blockedCount++
                        Log.other("饿了么", "$label 🛡️ 领奖被拦 $title: ${prizeRes.errorCode}::${prizeRes.errorMsg}")
                    } else {
                        Log.other("饿了么", "$label ❌ 领奖失败 $title: ${prizeRes.errorCode}::${prizeRes.errorMsg}")
                    }
                }
                Thread.sleep(RandomUtil.nextGaussianLong(1200, 1800))
            }
        }

        return ShlqExternalResult(actedCount, claimedCount, rewardTotal, blockedCount, lastSession)
    }

    private fun resolveSessionForStandalone(cookie: String): ChannelSession? {
        cachedSessionForCurrentUser()?.let { return it }
        val resp = LuckyStarRpcCall.queryTaskList(
            cookie = cookie,
            collectionId = LuckyStarRpcCall.ETMD_COLLECTION_ID,
            bizScene = LuckyStarRpcCall.ETMD_CHANNEL_SCENE
        ) ?: return null
        val list = LuckyStarRpcCall.extractTaskArray(resp) ?: return null
        for (i in 0 until list.length()) {
            val task = list.optJSONObject(i) ?: continue
            if (isShlqExternalTask(task)) {
                return resolveChannelSessionFromTask(task)?.also { cacheSession(it) }
            }
        }
        return null
    }

    private fun cachedSessionForCurrentUser(): ChannelSession? {
        val uid = UserMap.currentUid.orEmpty()
        return if (cachedUid == uid) cachedSession else null
    }

    private fun cacheSession(session: ChannelSession) {
        cachedUid = UserMap.currentUid.orEmpty()
        cachedSession = session
    }

    private fun refreshSingleTask(
        cookie: String,
        missionDefId: Long,
        collectionId: String,
        bizScene: String
    ): JSONObject? {
        val resp = LuckyStarRpcCall.queryTaskList(
            cookie = cookie,
            missionId = missionDefId,
            collectionId = collectionId,
            bizScene = bizScene
        ) ?: return null
        val arr = LuckyStarRpcCall.extractTaskArray(resp) ?: return null
        for (i in 0 until arr.length()) {
            val t = arr.optJSONObject(i) ?: continue
            val id = t.optLong("missionDefId").takeIf { it > 0 } ?: t.optLong("id")
            if (id == missionDefId || isShlqExternalTask(t)) return t
        }
        return null
    }

    private fun countFinishedStages(task: JSONObject): Int {
        val stages = task.optJSONArray("missionStageDTOS") ?: return 0
        var finished = 0
        for (i in 0 until stages.length()) {
            val st = stages.optJSONObject(i) ?: continue
            if (st.optString("status") == "FINISH") finished++
        }
        return finished
    }

    private fun countUnfinishedStages(task: JSONObject): Int {
        val stages = task.optJSONArray("missionStageDTOS")
        if (stages == null || stages.length() == 0) {
            val top = task.optString("status")
            if (top == "FINISH" || top == "FINISHED") return 0
            return task.optJSONObject("actionConfig")?.optJSONObject("actionValue")
                ?.optInt("finalStageCount")?.takeIf { it > 0 } ?: 1
        }
        var open = 0
        for (i in 0 until stages.length()) {
            val st = stages.optJSONObject(i) ?: continue
            val status = st.optString("status")
            val rewardStatus = st.optString("rewardStatus")
            if (status != "FINISH" && rewardStatus != "SUCCESS" && rewardStatus != "RECEIVED") {
                open++
            }
        }
        return open
    }

    private fun parseStageRewardAmount(stage: JSONObject?): Int {
        var gain = 0
        val arr = stage?.optJSONArray("rewards")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val rw = arr.optJSONObject(i) ?: continue
                val v = rw.optDouble("value", 0.0).toInt()
                if (v > 0) gain += v
            }
        }
        return if (gain > 0) gain else 1
    }

    /**
     * 从任务 extValue 解析跳转外链，通过 HTTP 302 拿到扭蛋活动渠道 token 与 taskIdentification，并查询渠道配置。
     */
    private fun resolveChannelSessionFromTask(task: JSONObject): ChannelSession? {
        val actionUrl = extractActionHttpUrl(task)
        if (actionUrl.isNullOrBlank()) {
            Log.runtime(TAG, "任务缺少跳转链接")
            return null
        }
        val location = ElemeHttpUtil.getRedirectLocation(actionUrl)
        if (location.isNullOrBlank()) {
            Log.runtime(TAG, "获取 pop2me 重定向 Location 失败")
            return null
        }
        val params = parseUrlAndFragmentParams(location)
        val channelToken = params["token"].orEmpty()
        val externalTaskToken = params["taskIdentification"].orEmpty()
        val source = params["source"].orEmpty().ifEmpty { "tumi" }
        if (channelToken.isEmpty() || externalTaskToken.isEmpty()) {
            Log.runtime(TAG, "重定向 URL 缺少 token/taskIdentification: $location")
            return null
        }

        val cfgRes = sendCainiaoMtop(
            apiName = API_CHANNEL_CONFIG,
            data = JSONObject().put("token", channelToken).toString(),
            needWua = false,
            usePost = false
        )
        if (!cfgRes.ok) {
            Log.runtime(TAG, "querychannelconfig 失败: ${formatMtopError(cfgRes)}")
            return null
        }
        val cfgObj = cfgRes.body()?.optJSONObject("result")
        if (cfgObj == null) {
            Log.runtime(TAG, "querychannelconfig 响应无 result: ${cfgRes.data}")
            return null
        }
        val stayGameId = cfgObj.optString("stayGameId")
        val taskId = cfgObj.optString("taskId")
        val taskListId = cfgObj.optString("taskListId")
        val subChannelId = cfgObj.optString("subChannelId").ifEmpty { "80004305" }
        val pageId = cfgObj.optString("pageId").ifEmpty { "856001" }
        if (stayGameId.isEmpty() || taskId.isEmpty() || taskListId.isEmpty()) {
            Log.runtime(TAG, "querychannelconfig 缺少关键游戏配置字段: $cfgObj")
            return null
        }
        return ChannelSession(
            channelToken = channelToken,
            externalTaskToken = externalTaskToken,
            source = source,
            stayGameId = stayGameId,
            taskId = taskId,
            taskListId = taskListId,
            subChannelId = subChannelId,
            pageId = pageId
        )
    }

    private fun extractActionHttpUrl(task: JSONObject): String? {
        val extVal = task.optJSONObject("ext")?.optJSONObject("extValue") ?: return null
        val alipayLink = extVal.optString("alipayActionLink")
        if (alipayLink.isNotEmpty()) {
            val urlParam = runCatching { Uri.parse(alipayLink).getQueryParameter("url") }.getOrNull()
            if (!urlParam.isNullOrBlank()) return urlParam
        }
        for (key in listOf("elemeActionLink", "taobaoActionLink")) {
            val link = extVal.optString(key)
            if (link.isEmpty()) continue
            val schemeParam = runCatching { Uri.parse(link).getQueryParameter("scheme") }.getOrNull()
            val candidate = schemeParam ?: link
            val qrParam = runCatching { Uri.parse(candidate).getQueryParameter("qrcode") }.getOrNull()
                ?: runCatching { Uri.parse(candidate).getQueryParameter("url") }.getOrNull()
            if (!qrParam.isNullOrBlank()) return qrParam
        }
        return null
    }

    private fun parseUrlAndFragmentParams(fullUrl: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        fun collectQuery(query: String?) {
            if (query.isNullOrBlank()) return
            for (pair in query.split('&')) {
                val eq = pair.indexOf('=')
                if (eq <= 0) continue
                val k = pair.substring(0, eq)
                val v = runCatching { URLDecoder.decode(pair.substring(eq + 1), "UTF-8") }
                    .getOrDefault(pair.substring(eq + 1))
                if (k.isNotEmpty() && v.isNotEmpty()) out[k] = v
            }
        }
        val hashIdx = fullUrl.indexOf('#')
        val mainPart = if (hashIdx >= 0) fullUrl.substring(0, hashIdx) else fullUrl
        val qIdx = mainPart.indexOf('?')
        if (qIdx >= 0) collectQuery(mainPart.substring(qIdx + 1))
        if (hashIdx >= 0) {
            val frag = fullUrl.substring(hashIdx + 1)
            val fQIdx = frag.indexOf('?')
            collectQuery(if (fQIdx >= 0) frag.substring(fQIdx + 1) else frag.trimStart('/'))
        }
        return out
    }

    private data class StayOutcome(
        val finished: Boolean,
        val ticketsEarned: Int,
        val coinsEarned: Int
    )

    private fun executeStayClicks(
        stayGameId: String,
        session: ChannelSession,
        collectFeedsReward: Boolean,
        logPrefix: String
    ): StayOutcome {
        val cfgRes = callSlotmachineAbility(
            domainCode = "stay",
            abilityCode = "queryStayConfig",
            subType = stayGameId,
            exParams = JSONObject().put("stayGameId", stayGameId)
        )
        if (!cfgRes.ok) {
            Log.other("饿了么", "$logPrefix queryStayConfig 失败: ${formatMtopError(cfgRes)}")
            return StayOutcome(false, 0, 0)
        }
        val cfgResult = cfgRes.body()?.optJSONObject("result")
        val targetScore = cfgResult?.optInt("targetScore", 500)?.takeIf { it > 0 } ?: 500
        val feature = cfgResult?.optJSONObject("feature")
        val clickTimes = feature?.optString("totalClickTimes")?.toIntOrNull()?.takeIf { it > 0 } ?: 10

        val startRes = callSlotmachineAbility(
            domainCode = "stay",
            abilityCode = "startStay",
            subType = stayGameId,
            exParams = JSONObject().put("stayGameId", stayGameId)
        )
        if (!startRes.ok) {
            Log.other("饿了么", "$logPrefix startStay 失败: ${formatMtopError(startRes)}")
            return StayOutcome(false, 0, 0)
        }
        val startResult = startRes.body()?.optJSONObject("result")
        val recordId = startResult?.optLong("recordId", 0L)?.takeIf { it > 0L } ?: 0L
        if (recordId <= 0L) {
            Log.other("饿了么", "$logPrefix startStay 未返回有效 recordId: ${startRes.data}")
            return StayOutcome(false, 0, 0)
        }

        var accumulatedScore = 0
        var ticketsEarned = 0
        var coinsEarned = 0
        var feedsEnabled = collectFeedsReward
        var feedsWarned = false
        val feedsUuid = UUID.randomUUID().toString()
        val maxClicks = maxOf(clickTimes + 3, 15)

        for (step in 1..maxClicks) {
            if (Thread.currentThread().isInterrupted) break
            Thread.sleep(RandomUtil.nextGaussianLong(1400, 2200))

            if (feedsEnabled) {
                val rewardRes = callFeedsRewardV2(session, feedsUuid, step)
                if (rewardRes.ok) {
                    val resObj = rewardRes.body()?.optJSONObject("result")
                    if (resObj?.optBoolean("win") == true) {
                        val detail = resObj.optJSONObject("detail")
                        val cType = detail?.optString("creditType").orEmpty()
                        val cVal = detail?.optString("creditValue")?.toIntOrNull() ?: 0
                        if (cType == CREDIT_TICKET) ticketsEarned += cVal
                        else if (cType == CREDIT_COIN) coinsEarned += cVal
                    }
                } else {
                    if (!feedsWarned) {
                        feedsWarned = true
                        Log.runtime(TAG, "$logPrefix 附带领取扭蛋券失败(继续主任务): ${formatMtopError(rewardRes)}")
                    }
                    // 风控或签名拒绝时停止继续打 feeds.rewardv2，避免影响主任务积分
                    if (rewardRes.isSecurityFail() || rewardRes.retCode.contains("RISK")) {
                        feedsEnabled = false
                    }
                }
            }

            val accRes = callSlotmachineAbility(
                domainCode = "stay",
                abilityCode = "accelerateStay",
                subType = stayGameId,
                exParams = JSONObject().apply {
                    put("stayGameId", stayGameId)
                    put("recordId", recordId.toString())
                    put("actionCode", "CLICK")
                    put("idempotentKey", System.currentTimeMillis().toString())
                }
            )
            if (!accRes.ok) {
                Log.other("饿了么", "$logPrefix accelerateStay 第${step}次失败: ${formatMtopError(accRes)}")
                return StayOutcome(false, ticketsEarned, coinsEarned)
            }
            val score = accRes.body()?.optJSONObject("result")?.optInt("accelerateScore", 50) ?: 50
            accumulatedScore += if (score > 0) score else 50
            if (accumulatedScore >= targetScore) break
        }

        val finishRes = callSlotmachineAbility(
            domainCode = "stay",
            abilityCode = "finishStay",
            subType = stayGameId,
            exParams = JSONObject().apply {
                put("stayGameId", stayGameId)
                put("recordId", recordId.toString())
                put("feature", "{}")
            }
        )
        if (!finishRes.ok) {
            Log.other("饿了么", "$logPrefix finishStay 失败: ${formatMtopError(finishRes)}")
            return StayOutcome(false, ticketsEarned, coinsEarned)
        }
        val finishOk = finishRes.body()?.optJSONObject("result")?.optBoolean("result") == true
        if (!finishOk) {
            Log.other("饿了么", "$logPrefix finishStay 返回未完成: ${finishRes.body()}")
        }
        return StayOutcome(finishOk, ticketsEarned, coinsEarned)
    }

    private fun callSlotmachineAbility(
        domainCode: String,
        abilityCode: String,
        subType: String,
        exParams: JSONObject
    ): MtopSender.Result {
        val sysVer = ElemeMtopUtil.getActiveProfile().alipayVer
        exParams.put("clientSource", 2)
        exParams.put("system", "Android")
        exParams.put("systemVersion", sysVer)
        val model = JSONObject().apply {
            put("domainCode", domainCode)
            put("abilityCode", abilityCode)
            put("subType", subType)
            put("exParams", exParams)
        }
        val data = JSONObject().put("models", JSONArray().put(model).toString())
        return sendCainiaoMtop(API_SLOTMACHINE, data.toString(), needWua = false, usePost = false)
    }

    private fun callFinishExternalTask(session: ChannelSession): MtopSender.Result {
        val data = JSONObject().apply {
            put("bizCode", BIZ_CODE)
            put("externalTaskToken", session.externalTaskToken)
            put("gameId", session.taskId)
            put("source", session.source)
            put("taskListId", session.taskListId)
        }
        return sendCainiaoMtop(API_FINISH_EXTERNAL, data.toString(), needWua = false, usePost = false)
    }

    /**
     * 查询扭蛋券（204）与金币（203）余额
     */
    private fun queryCredits(session: ChannelSession): Pair<Int, Int>? {
        val sysVer = ElemeMtopUtil.getActiveProfile().alipayVer
        val paramMap = JSONObject().apply {
            put("subChannelId", session.subChannelId)
            put("channel", session.source)
            put("clientSource", 2)
            put("system", "Android")
            put("systemVersion", sysVer)
        }
        val data = JSONObject().apply {
            put("inclusivePlaceIds", "[\"$PLACE_CREDITS\"]")
            put("pageId", session.pageId)
            put("paramMap", paramMap.toString())
        }
        val res = sendCainiaoMtop(API_LONGQUAN_RESOURCE, data.toString(), needWua = false, usePost = false)
        if (!res.ok) {
            Log.runtime(TAG, "查询扭蛋券余额失败: ${formatMtopError(res)}")
            return null
        }
        val contentArr = res.body()?.optJSONObject("result")
            ?.optJSONObject("placeContentMap")
            ?.optJSONObject(PLACE_CREDITS)
            ?.optJSONArray("contentList") ?: return null
        val creditsObj = contentArr.optJSONObject(0)?.optJSONObject("data") ?: return 0 to 0
        val tickets = creditsObj.optJSONObject(CREDIT_TICKET)?.optInt("userCredit", 0) ?: 0
        val coins = creditsObj.optJSONObject(CREDIT_COIN)?.optInt("userCredit", 0) ?: 0
        return tickets to coins
    }

    private fun queryGashaponTaskList(session: ChannelSession): JSONArray? {
        val sysVer = ElemeMtopUtil.getActiveProfile().alipayVer
        val (ua, umid) = resolveSecurityTokens()
        val paramMap = JSONObject().apply {
            put("subChannelId", session.subChannelId)
            put("channel", session.source)
            put("clientSource", 2)
            put("system", "Android")
            put("systemVersion", sysVer)
            put("sdkBizCode", BIZ_CODE)
            put("bizType", BIZ_CODE)
        }
        val data = JSONObject().apply {
            put("asac", ASAC_TASK_REWARD)
            put("inclusivePlaceIds", "[\"$PLACE_TASKS\"]")
            put("pageId", session.pageId)
            put("paramMap", paramMap.toString())
            if (ua.isNotEmpty()) put("ua", ua)
            put("umidToken", umid)
        }
        val res = sendCainiaoMtop(API_LONGQUAN_RESOURCE, data.toString(), needWua = true, usePost = true)
        if (!res.ok) {
            Log.other("饿了么", "$SUB_TAG ⚠️ 获取扭蛋任务列表失败: ${formatMtopError(res)}")
            return null
        }
        return res.body()?.optJSONObject("result")
            ?.optJSONObject("placeContentMap")
            ?.optJSONObject(PLACE_TASKS)
            ?.optJSONArray("contentList")
            ?.optJSONObject(0)
            ?.optJSONObject("data")
            ?.optJSONObject("value")
            ?.optJSONArray("taskItemList")
    }

    private fun callFeedsRewardV2(session: ChannelSession, uuid: String, step: Int): MtopSender.Result {
        val sysVer = ElemeMtopUtil.getActiveProfile().alipayVer
        val (ua, umid) = resolveSecurityTokens()
        val data = JSONObject().apply {
            put("asac", ASAC_TASK_REWARD)
            put("bizCode", BIZ_CODE)
            put("clientSource", 2)
            put("clientType", "ALIPAY")
            put("idempotentKey", "$uuid@0_1_${step}_0_32\$32\$\$${session.subChannelId}")
            put("stayTime", 0)
            put("system", "Android")
            put("systemVersion", sysVer)
            if (ua.isNotEmpty()) put("ua", ua)
            if (umid.isNotEmpty()) put("umidToken", umid)
            put("version", "")
        }
        return sendCainiaoMtop(API_FEEDS_REWARD, data.toString(), needWua = true, usePost = true)
    }

    private fun callLottery(session: ChannelSession): MtopSender.Result {
        val sysVer = ElemeMtopUtil.getActiveProfile().alipayVer
        val (ua, umid) = resolveSecurityTokens()
        val data = JSONObject().apply {
            put("asac", ASAC_LOTTERY)
            put("channel", session.source)
            put("clientSource", 2)
            put("subChannelId", session.subChannelId)
            put("system", "Android")
            put("systemVersion", sysVer)
            if (ua.isNotEmpty()) put("ua", ua)
            if (umid.isNotEmpty()) put("umidToken", umid)
        }
        return sendCainiaoMtop(API_LOTTERY, data.toString(), needWua = true, usePost = true)
    }

    private fun resolveSecurityTokens(): Pair<String, String> {
        val ua = MtopSender.getObservedDataUa().takeIf { !it.isNullOrEmpty() }
            ?: SecurityBodyHelper.getSecurityBodyData(8)?.takeIf { it.isNotEmpty() }
            ?: SecurityBodyHelper.getSecurityBodyData(4).orEmpty()
        val umid = MtopSender.getObservedDataUmid().takeIf { !it.isNullOrEmpty() }
            ?: SecurityBodyHelper.getUmidToken().orEmpty()
        return ua to umid
    }

    private fun extractLotteryResultArray(res: MtopSender.Result): JSONArray? {
        val body = res.body() ?: return null
        return body.optJSONArray("result")
            ?: body.optJSONObject("data")?.optJSONArray("result")
    }

    private fun extractInnerResultBoolean(res: MtopSender.Result): Boolean {
        val body = res.body() ?: return false
        if (body.optJSONObject("result")?.optBoolean("result") == true) return true
        return body.optBoolean("result", false)
    }

    private fun sendCainiaoMtop(
        apiName: String,
        data: String,
        needWua: Boolean,
        usePost: Boolean
    ): MtopSender.Result {
        val primary = MtopSender.sendWithConfig(
            apiName,
            "1.0",
            data,
            needWua,
            null,
            MtopSender.SendConfig(usePost, true, false, "DEFAULT_AUTH")
        )
        if (primary.ok || (!primary.isAuthExpired() && !primary.isSecurityFail())) {
            return primary
        }
        // 部分账号/网关对 ecode 或 openAppkey 要求不同，按观测策略重试一次
        Log.runtime(TAG, "MTOP 重试($apiName): ${primary.brief()}")
        return MtopSender.sendWithConfig(
            apiName,
            "1.0",
            data,
            needWua,
            null,
            MtopSender.SendConfig(usePost, true, true, "")
        )
    }

    private fun formatMtopError(res: MtopSender.Result): String {
        val codeMsg = listOf(res.retCode, res.retMsg).filter { it.isNotEmpty() }.joinToString("::")
        return codeMsg.ifEmpty { res.brief() }
    }
}
