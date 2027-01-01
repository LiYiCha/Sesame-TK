package fansirsqi.xposed.sesame.task.antMember

import android.annotation.SuppressLint
import android.net.Uri
import fansirsqi.xposed.sesame.data.Status.Companion.canMemberPointExchangeBenefitToday
import fansirsqi.xposed.sesame.data.Status.Companion.canMemberSignInToday
import fansirsqi.xposed.sesame.data.Status.Companion.hasFlagToday
import fansirsqi.xposed.sesame.data.Status.Companion.memberPointExchangeBenefitToday
import fansirsqi.xposed.sesame.data.Status.Companion.memberSignInToday
import fansirsqi.xposed.sesame.data.Status.Companion.setFlagToday
import fansirsqi.xposed.sesame.data.StatusFlags
import fansirsqi.xposed.sesame.entity.MemberBenefit
import fansirsqi.xposed.sesame.entity.SesameGift
import fansirsqi.xposed.sesame.hook.internal.LocationHelper.requestLocationSuspend
import fansirsqi.xposed.sesame.hook.internal.SecurityBodyHelper.getSecurityBodyData
import fansirsqi.xposed.sesame.model.ModelFields
import fansirsqi.xposed.sesame.model.ModelGroup
import fansirsqi.xposed.sesame.model.modelFieldExt.BooleanModelField
import fansirsqi.xposed.sesame.model.modelFieldExt.ChoiceModelField
import fansirsqi.xposed.sesame.model.modelFieldExt.SelectModelField
import fansirsqi.xposed.sesame.util.TaskBlacklist.autoAddToBlacklist
import fansirsqi.xposed.sesame.task.ModelTask
import fansirsqi.xposed.sesame.task.antOrchard.AntOrchardRpcCall.orchardSpreadManure
import fansirsqi.xposed.sesame.task.antOrchard.UrlUtil
import fansirsqi.xposed.sesame.task.antOrchard.XLightRpcCall
import fansirsqi.xposed.sesame.util.CoroutineUtils
import fansirsqi.xposed.sesame.util.GlobalThreadPools
import fansirsqi.xposed.sesame.task.common.GameCenterPlayRpcCall
import fansirsqi.xposed.sesame.task.otherTask.GoldBeanPark
import fansirsqi.xposed.sesame.task.otherTask.OtherTask
import fansirsqi.xposed.sesame.task.otherTask2.OtherTask2
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.ResChecker
import fansirsqi.xposed.sesame.util.TaskBlacklist
import fansirsqi.xposed.sesame.util.TimeUtil
import fansirsqi.xposed.sesame.util.maps.IdMapManager
import fansirsqi.xposed.sesame.util.maps.MemberBenefitsMap
import fansirsqi.xposed.sesame.util.maps.SesameGiftMap
import fansirsqi.xposed.sesame.util.maps.UserMap
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Objects
import java.util.regex.Pattern
import kotlin.math.max
import kotlin.random.Random

class AntMember : ModelTask() {
    override fun getName(): String {
        return "会员"
    }

    override fun getGroup(): ModelGroup {
        return ModelGroup.MEMBER
    }

    override fun getIcon(): String {
        return "AntMember.png"
    }

    private var memberSign: BooleanModelField? = null
    private var memberTask: BooleanModelField? = null
    private var memberPointExchangeBenefit: BooleanModelField? = null
    private var memberPointExchangeBenefitList: SelectModelField? = null
    private var collectSesame: BooleanModelField? = null
    private var collectSesameWithOneClick: BooleanModelField? = null
    private var sesameTask: BooleanModelField? = null

    // 成就馆勋章领取
    private var sesameAchievements: BooleanModelField? = null
    private var collectInsuredGold: BooleanModelField? = null
    private var enableGameCenter: BooleanModelField? = null
    private var merchantSign: BooleanModelField? = null
    private var merchantKmdk: BooleanModelField? = null
    private var merchantMoreTask: BooleanModelField? = null
    private var beanSignIn: BooleanModelField? = null
    private var beanExchangeBubbleBoost: BooleanModelField? = null

    // 芝麻炼金
    private var sesameAlchemy: BooleanModelField? = null
    private var sesameSplitActivity: BooleanModelField? = null

    // 芝麻树
    private var enableZhimaTree: BooleanModelField? = null

    // 黄金票配置 - 签到及猜涨跌
    private var enableGoldTicket: BooleanModelField? = null
    private var enableGoldTicketGuess: BooleanModelField? = null
    private var goldTicketGuessStrategy: ChoiceModelField? = null

    // 黄金票配置 - 提取/兑换
    private var enableGoldTicketConsume: BooleanModelField? = null

    /** 账单 贴纸/拼贴世界 功能开关 */
    private var collectStickers: BooleanModelField? = null
    private var billBlockWorld: BooleanModelField? = null

    // 芝麻粒兑换
    private var sesameGrainExchange: BooleanModelField? = null
    private var sesameGrainExchangeList: SelectModelField? = null

    override fun getFields(): ModelFields {
        val modelFields = ModelFields()
        modelFields.addField(BooleanModelField("memberSign", "会员签到", false).also {
            memberSign = it
        })
        modelFields.addField(BooleanModelField("memberTask", "会员任务", false).also {
            memberTask = it
        })



        modelFields.addField(
            BooleanModelField(
                "memberPointExchangeBenefit", "会员积分 | 兑换权益", false
            ).also { memberPointExchangeBenefit = it })
        modelFields.addField(
            SelectModelField(
                "memberPointExchangeBenefitList",
                "会员积分 | 兑换列表",
                LinkedHashSet<String?>()
            ) {
                MemberBenefit.getList()
            }.also { memberPointExchangeBenefitList = it })


        modelFields.addField(
            BooleanModelField(
                "sesameGrainExchange", "芝麻信用 | 芝麻粒兑换道具", false
            ).also { sesameGrainExchange = it })

        // 使用 SesameGiftMap 来存储和回显商品名称
        modelFields.addField(
            SelectModelField(
                "sesameGrainExchangeList",
                "芝麻信用 | 兑换列表",
                LinkedHashSet<String?>()
            ) {
                SesameGift.getList()
            }.also { sesameGrainExchangeList = it })

        modelFields.addField(
            BooleanModelField(
                "sesameTask", "芝麻信用|芝麻粒信用任务", false
            ).also { sesameTask = it })
        modelFields.addField(
            BooleanModelField(
                "sesameSplitActivity", "芝麻信用|芝麻粒瓜分报名", false,
                "按当前活动要求消耗芝麻粒报名瓜分。"
            ).also { sesameSplitActivity = it })
        modelFields.addField(
            BooleanModelField(
                "sesameAchievements", "芝麻信用|成就馆领取", false
            ).also { sesameAchievements = it })
        modelFields.addField(BooleanModelField("collectSesame", "芝麻信用|芝麻粒领取", false).also {
            collectSesame = it
        })
        modelFields.addField(
            BooleanModelField(
                "collectSesameWithOneClick", "芝麻信用|芝麻粒领取使用一键收取", false
            ).also { collectSesameWithOneClick = it })
        // 芝麻炼金
        modelFields.addField(
            BooleanModelField(
                "sesameAlchemy", "芝麻炼金", false
            ).also { sesameAlchemy = it })
        // 芝麻树
        modelFields.addField(BooleanModelField("enableZhimaTree", "芝麻信用|芝麻树", false).also {
            enableZhimaTree = it
        })


        modelFields.addField(
            BooleanModelField(
                "collectInsuredGold", "蚂蚁保|保障金领取", false
            ).also { collectInsuredGold = it })

        // 黄金票配置
        modelFields.addField(
            BooleanModelField(
                "enableGoldTicket", "黄金票签到", false
            ).also { enableGoldTicket = it })
        modelFields.addField(
            BooleanModelField(
                "enableGoldTicketGuess", "黄金票 | 猜涨跌", false
            ).also { enableGoldTicketGuess = it })
        modelFields.addField(
            ChoiceModelField(
                "goldTicketGuessStrategy", "黄金票 | 猜涨跌策略", 0,
                arrayOf("随机", "选择人数最多", "猜涨", "猜跌")
            ).also { goldTicketGuessStrategy = it })
        modelFields.addField(
            BooleanModelField(
                "enableGoldTicketConsume", "黄金票提取(兑换黄金)", false
            ).also { enableGoldTicketConsume = it })
        modelFields.addField(BooleanModelField("enableGameCenter", "游戏中心签到", false).also {
            enableGameCenter = it
        })
        modelFields.addField(
            BooleanModelField(
                "merchantSign", "商家服务|签到", false
            ).also { merchantSign = it })
        modelFields.addField(
            BooleanModelField(
                "merchantKmdk", "商家服务|开门打卡", false
            ).also { merchantKmdk = it })
        modelFields.addField(
            BooleanModelField(
                "merchantMoreTask", "商家服务|积分任务", false
            ).also {
                merchantMoreTask = it
            })
        modelFields.addField(
            BooleanModelField(
                "beanSignIn", "安心豆签到", false
            ).also { beanSignIn = it })
        modelFields.addField(
            BooleanModelField(
                "beanExchangeBubbleBoost", "安心豆兑换时光加速器", false
            ).also { beanExchangeBubbleBoost = it })

        collectStickers = BooleanModelField("CollectStickers", "领取贴纸", false)
        modelFields.addField(collectStickers)
        billBlockWorld = BooleanModelField("billBlockWorld", "账单拼贴世界", false)
        modelFields.addField(billBlockWorld)



        return modelFields
    }

    override fun runJava() {
        // 使用协程上下文运行
        runBlocking {
            try {
                Log.debug(TAG, "执行开始-$name")
                // 异步获取位置信息-for 2101
                requestLocationSuspend()
                // 芝麻信用相关检测
                val isSesameOpened: Boolean = checkSesameCanRun()

                // 并行执行独立任务
                val deferredTasks = mutableListOf<Deferred<Unit>>()

                if (memberSign!!.value) {
                    deferredTasks.add(async(Dispatchers.IO) { doMemberSign() })
                }

                if (memberTask!!.value) {
                    deferredTasks.add(async(Dispatchers.IO) { doAllMemberAvailableTask() })
                }

                if (memberPointExchangeBenefit!!.value) {
                    deferredTasks.add(async(Dispatchers.IO) { memberPointExchangeBenefit() })
                }
                if (isSesameOpened) {

                    // 芝麻粒兑换入口
                    if (sesameGrainExchange!!.value) {
                        deferredTasks.add(async(Dispatchers.IO) { doSesameGrainExchange() })
                    }
                    if ((sesameTask!!.value || collectSesame!!.value)) {
                        // 芝麻粒福利签到
                        doSesameZmlCheckIn()
                        if (hasFlagToday(StatusFlags.FLAG_ANTMEMBER_DO_ALL_SESAME_TASK)) {
                            Log.runtime(TAG, "⏭️ 今天已完成过芝麻信用任务，跳过执行")
                        } else {
                            // 芝麻信用任务（今日首次）
                            Log.runtime(TAG, "🎮 开始执行芝麻信用任务（今日首次）")
                            doAllAvailableSesameTask()
                            handleSmallGoals()
                            handleGrowthGuideTasks()
                            queryAndCollect() //做完任务领取球
                            Log.runtime(TAG, "✅ 芝麻信用任务已完成，今天不再执行")
                        }
                        if (sesameSplitActivity?.value == true) {
                            handleSplitActivity()
                        }
                        // 芝麻信用通行证（每次执行）
                        if (sesameTask!!.value) {
                            handleCreditPassages()
                        }
                        if (collectSesame!!.value) {
                            deferredTasks.add(async(Dispatchers.IO) {
                                collectSesame(
                                    collectSesameWithOneClick!!.value
                                )
                            })
                        }
                    }

                    // 成就馆勋章领取
                    if (sesameAchievements!!.value) {
                        handleCreditAchievements()
                    }

                    // 芝麻炼金
                    if (sesameAlchemy!!.value) {
                        deferredTasks.add(async(Dispatchers.IO) {
                            doSesameAlchemy()
                            // ===== 次日奖励：只有今天还没领过才执行 =====
                            if (!hasFlagToday(StatusFlags.FLAG_ZMXY_ALCHEMY_NEXT_DAY_AWARD)) {
                                doSesameAlchemyNextDayAward()
                            }
//                            else Log.runtime(TAG, "✅ 芝麻粒次日奖励已领取，今天不再执行")
                            // ===== 金豆任务（炼金版金豆夺宝，复用 GoldBeanPark 参数化实现：签到+抽签+换量任务+芝麻粒换金豆） =====
                            val exchangeAmount = OtherTask.goldenBeanSesameExchangeAmount.value
                                ?.takeIf { it != 0 }
                                ?: OtherTask2.alchemyGoldenBeanExchange.value
                                ?: 0
                            GoldBeanPark.forAlchemy(exchangeAmount).runAlchemyBeanTasks()
                        })
                    }

                    // 芝麻树
                    if (enableZhimaTree!!.value) {
                        deferredTasks.add(async(Dispatchers.IO) { doZhimaTree() })
                    }
                }


                //保障金
                if (collectInsuredGold!!.value) {
                    deferredTasks.add(async(Dispatchers.IO) { collectInsuredGold() })
                }

                // 【更新】执行黄金票任务，替换旧的 goldTicket()
                if (enableGoldTicket!!.value || enableGoldTicketConsume!!.value) {
                    // 传入签到和提取的开关值
                    deferredTasks.add(async(Dispatchers.IO) {
                        doGoldTicketTask(
                            enableGoldTicket!!.value, enableGoldTicketConsume!!.value
                        )
                    })
                }

                if (enableGameCenter!!.value) {
                    deferredTasks.add(async(Dispatchers.IO) { enableGameCenter() })
                }

                if (beanSignIn!!.value) {
                    deferredTasks.add(async(Dispatchers.IO) {
                        beanSignIn()
                        // V2: 安心豆浏览任务 (signup → send → 发奖回查)
                        processAllBeanBrowseTasks()
                    })
                }

                // V2: 签到浮窗 + 游戏中心入口 (自动开启)
                deferredTasks.add(async(Dispatchers.IO) { doSignFloatingBall() })
                deferredTasks.add(async(Dispatchers.IO) { doQueryGameEntrance() })

                if (beanExchangeBubbleBoost!!.value) {
                    deferredTasks.add(async(Dispatchers.IO) { beanExchangeBubbleBoost() })
                }

                if (merchantSign!!.value || merchantKmdk!!.value || merchantMoreTask!!.value) {
                    deferredTasks.add(async(Dispatchers.IO) {
                        runMerchantWorkflow()
                    })
                }

                if (collectStickers!!.value) {
                    queryAndCollectStickers()
                }
                if (billBlockWorld!!.value) {
                    runBillBlockWorld()
                }


                // 等待所有异步任务完成
                deferredTasks.awaitAll()

            } catch (t: Throwable) {
                Log.printStackTrace(TAG, t)
            } finally {
                Log.debug(TAG, "执行结束-$name")
            }
        }
    }

    private fun handleGrowthGuideTasks() = MemberCreditGrowthTask.handleGrowthGuideTasks()

    private fun handleCreditAchievements() = MemberCreditGrowthTask.handleCreditAchievements()

    private fun handleCreditPassages() = MemberCreditGrowthTask.handleCreditPassages()

    /**
     * 会员积分0元兑，权益道具兑换（已抽离至 MemberBenefitExchangeTask）
     */
    private fun memberPointExchangeBenefit() {
        MemberBenefitExchangeTask.run(memberPointExchangeBenefitList?.value)
    }

    /**
     * 会员签到
     */
    internal suspend fun doMemberSign() = MemberSignInTask.doMemberSign()

    private suspend fun doAllMemberAvailableTask() = MemberSignInTask.doAllMemberAvailableTask(this)

    /**
     * 芝麻信用任务
     */
    private suspend fun doAllAvailableSesameTask() = MemberSesameTask.doAllAvailableSesameTask()

    private suspend fun handleSmallGoals() = MemberSesameTask.handleSmallGoals()

    private suspend fun handleSplitActivity() = MemberSesameTask.handleSplitActivity()

    private fun doSesameZmlCheckIn() = MemberSesameTask.doSesameZmlCheckIn()

    private fun doSesameAlchemyNextDayAward() = MemberSesameTask.doSesameAlchemyNextDayAward()

    private suspend fun collectSesame(withOneClick: Boolean) = MemberSesameTask.collectSesame(withOneClick)

    /**
     * 保障金领取
     */
    private suspend fun collectInsuredGold(): Unit = CoroutineUtils.run {
        try {
            var s = AntMemberRpcCall.queryAvailableCollectInsuredGold()
            delay(200)
            var jo = JSONObject(s)
            if (!ResChecker.checkRes(TAG, jo)) {
                Log.error("$TAG.collectInsuredGold.queryInsuredHome", "保障金🏥[响应失败]#$s")
                return@run
            }
            jo = jo.getJSONObject("data")
            val signInBall = jo.getJSONObject("signInDTO")
            val otherBallList = jo.getJSONArray("eventToWaitDTOList")
            if (1 == signInBall.getInt("sendFlowStatus") && 1 == signInBall.getInt("sendType")) {
                s = AntMemberRpcCall.collectInsuredGold(signInBall)
                delay(2000)
                jo = JSONObject(s)
                if (!ResChecker.checkRes(TAG, jo)) {
                    Log.error("$TAG.collectInsuredGold.collectInsuredGold", "保障金🏥[响应失败]#$s")
                    return@run
                }
                val gainGold = jo.getJSONObject("data").getString("gainSumInsuredYuan")
                Log.other("保障金🏥[领取保证金]#+" + gainGold + "元")
            }
            for (i in 0..<otherBallList.length()) {
                val anotherBall = otherBallList.getJSONObject(i)
                s = AntMemberRpcCall.collectInsuredGold(anotherBall)
                delay(2000)
                jo = JSONObject(s)
                if (!ResChecker.checkRes(TAG, jo)) {
                    Log.error("$TAG.collectInsuredGold.collectInsuredGold", "保障金🏥[响应失败]#$s")
                    return@run
                }
                val gainGold = jo.getJSONObject("data").getJSONObject("gainSumInsuredDTO").getString("gainSumInsuredYuan")
                Log.other("保障金🏥[领取保证金]+" + gainGold + "元")
            }
        } catch (t: Throwable) {
            Log.printStackTrace("$TAG.collectInsuredGold", t)
        }
    }

    /**
     * 执行会员任务 类型1
     * @param task 单个任务对象
     */
    internal suspend fun processTask(
        task: JSONObject,
        seenAdBizIds: MutableSet<String> = HashSet()
    ): Unit = CoroutineUtils.run {
        val taskConfigInfo = task.optJSONObject("taskConfigInfo")
            ?: task.optJSONObject("simpleTaskConfig")
            ?: task.optJSONObject("taskConfig")
            ?: return@run
        val adExtMap = task.optJSONObject("lightsAdExtMap") ?: taskConfigInfo.optJSONObject("lightsAdExtMap")
        if (adExtMap != null) {
            MemberSignInTask.completeMemberAdTaskItem(task, seenAdBizIds)
            return@run
        }
        val taskStatus = task.optString("status").ifEmpty { task.optString("taskStatus") }.uppercase()
        if (taskStatus in setOf("FINISHED", "AWARDED", "SUCCESS", "EXPIRED")) return@run
        val name = taskConfigInfo.optString("name").ifEmpty { taskConfigInfo.optString("title") }
        val id = taskConfigInfo.optLong("id", 0L).let {
            if (it > 0L) it else taskConfigInfo.optString("taskConfigId").ifEmpty { task.optString("taskConfigId") }.toLongOrNull() ?: 0L
        }
        if (id <= 0L || name.isEmpty() || TaskBlacklist.isTaskInBlacklist(name)) return@run
        val awardParamPoint = taskConfigInfo.optJSONObject("awardParam")?.optString("awardParamPoint")
            ?: taskConfigInfo.optString("awardPoint")
            ?: task.optString("awardNum", "0")
        val targetBusinessArrayRaw = taskConfigInfo.optJSONArray("targetBusiness")
            ?: task.optJSONArray("targetBusiness")
        val targetBusiness = targetBusinessArrayRaw?.optString(0).orEmpty()
        val targetBusinessArray = targetBusiness.split('#').dropLastWhile { it.isEmpty() }.toTypedArray()
        if (targetBusinessArray.size < 3) {
            Log.runtime(TAG, "processTask target param skip[$name]: $targetBusiness")
            return@run
        }
        val bizType = targetBusinessArray[0]
        val bizSubType = targetBusinessArray[1]
        val bizParam = targetBusinessArray[2]

        val gameContract = GameCenterPlayRpcCall.resolveContract(task, taskConfigInfo)
        if (gameContract != null) {
            Log.other(TAG, "会员任务检测到小游戏[$name]，开始上报时长(${gameContract.playTime}s)...")
            GameCenterPlayRpcCall.submitForAck(gameContract)
            delay(1500)
        }

        delay(16000)
        // 先报名再执行
        try {
            val applyResp = AntMemberRpcCall.applyMemberTask(id.toString())
            val applyJo = runCatching { JSONObject(applyResp) }.getOrNull()
            if (applyJo != null && ResChecker.checkRes(TAG, applyJo)) {
                Log.runtime(TAG, "会员任务V2报名[$name]成功")
            } else {
                Log.error(TAG, "会员任务V2报名[$name]未成功: $applyResp")
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            Log.error(TAG, "会员任务V2报名[$name]异常: ${e.message}")
        }
        val str = AntMemberRpcCall.executeTask(bizParam, bizSubType, bizType, id)
        val jo = JSONObject(str)
        if (!ResChecker.checkRes(TAG + "执行会员任务失败:", jo)) {
            Log.error(TAG, "执行任务失败:" + jo.optString("resultDesc"))
            return@run
        }
        if (checkMemberTaskFinished(id)) {
            Log.other("会员任务🎖️[$name]#获得积分$awardParamPoint")
        }
    }

    /**
     * 查询指定会员任务是否完成
     * @param taskId 任务id
     */
    private suspend fun checkMemberTaskFinished(taskId: Long): Boolean {
        return try {
            val str = AntMemberRpcCall.queryAllStatusTaskList()
            delay(500)
            val jsonObject = JSONObject(str)
            if (!ResChecker.checkRes(TAG + "查询会员任务状态失败:", jsonObject)) {
                Log.error(
                    "$TAG.checkMemberTaskFinished", "会员任务响应失败: " + jsonObject.optString("resultDesc")
                )
                return false
            }
            val taskList = MemberSignInTask.collectMemberAvailableTasks(jsonObject)
            for (item in taskList) {
                val taskConfigInfo = item.optJSONObject("taskConfigInfo")
                    ?: item.optJSONObject("simpleTaskConfig")
                    ?: item.optJSONObject("taskConfig")
                val id = taskConfigInfo?.optLong("id", 0L)?.takeIf { it > 0L }
                    ?: taskConfigInfo?.optString("taskConfigId")?.ifEmpty { item.optString("taskConfigId") }?.toLongOrNull()
                    ?: 0L
                if (taskId == id) {
                    val status = item.optString("status").ifEmpty { item.optString("taskStatus") }.uppercase()
                    if (status !in setOf("FINISHED", "AWARDED", "SUCCESS", "EXPIRED")) {
                        return false
                    }
                }
            }
            true
        } catch (_: JSONException) {
            false
        }
    }

    /**
     * 黄金票任务入口（已抽离至 MemberGoldTicketTask）
     */
    private fun doGoldTicketTask(doSignIn: Boolean, doConsume: Boolean) {
        MemberGoldTicketTask.run(
            doSignIn = doSignIn,
            doConsume = doConsume,
            enableGuess = enableGoldTicketGuess?.value == true,
            guessStrategy = goldTicketGuessStrategy?.value ?: 0
        )
    }

    /** 游戏中心签到与日常任务（已抽离至 MemberGameCenterTask） */
    private suspend fun enableGameCenter() = MemberGameCenterTask.run()

    /** 安心豆签到与浏览任务（已抽离至 MemberBeanTask） */
    private fun beanSignIn() = MemberBeanTask.beanSignIn()
    private fun processAllBeanBrowseTasks() = MemberBeanTask.processAllBeanBrowseTasks()

    /** 按服务端字段解析浮球广告任务类型 */
    private fun resolveFloatingBallAdType(
        rootJo: JSONObject,
        dataJo: JSONObject?,
        activeTaskInfo: JSONObject?
    ): String = fansirsqi.xposed.sesame.task.common.MemberFloatingBallSupport.resolveAdType(
        rootJo, dataJo, activeTaskInfo
    )

    /**
     * 签到浮窗 V2: 查询并触发签到浮窗（区分 video 与 treasure，避免视频浮球落入宝箱分支触发 PARAM_ILLEGAL）
     */
    private suspend fun doSignFloatingBall() = MemberFloatingBallTask.doSignFloatingBall()

    private fun tryCompleteXlightInteraction(adExt: JSONObject?) = MemberFloatingBallTask.tryCompleteXlightInteraction(adExt)

    private fun doQueryGameEntrance() = MemberFloatingBallTask.doQueryGameEntrance()

    private fun beanExchangeBubbleBoost() {
        try {
            // 检查RPC调用是否可用
            try {
                val accountInfo = AntMemberRpcCall.queryUserAccountInfo()

                var jo = JSONObject(accountInfo)
                if (!ResChecker.checkRes(TAG, jo)) {
                    Log.runtime(jo.toString())
                    return
                }

                val userCurrentPoint = jo.getJSONObject("result").getInt("userCurrentPoint")

                // 检查beanExchangeDetail调用
                val exchangeDetailStr = AntMemberRpcCall.beanExchangeDetail("IT20230214000700069722")

                jo = JSONObject(exchangeDetailStr)
                if (!ResChecker.checkRes(TAG, jo)) {
                    Log.runtime(jo.toString())
                    return
                }

                jo = jo.getJSONObject("result").getJSONObject("rspContext").getJSONObject("params").getJSONObject("exchangeDetail")
                val itemId = jo.getString("itemId")
                val itemName = jo.getString("itemName")
                jo = jo.getJSONObject("itemExchangeConsultDTO")
                val realConsumePointAmount = jo.getInt("realConsumePointAmount")

                if (!jo.getBoolean("canExchange") || realConsumePointAmount > userCurrentPoint) {
                    return
                }

                val exchangeResult = AntMemberRpcCall.beanExchange(itemId, realConsumePointAmount)

                jo = JSONObject(exchangeResult)
                if (ResChecker.checkRes(TAG, jo)) {
                    Log.runtime(TAG, "安心豆🫘[兑换:$itemName]")
                } else {
                    Log.runtime(jo.toString())
                }
            } catch (e: NullPointerException) {
                Log.printStackTrace(TAG, "安心豆🫘[RPC桥接失败]#可能是RpcBridge未初始化", e)
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "beanExchangeBubbleBoost err:", t)
        }
    }

    private suspend fun doSesameAlchemy() = MemberAlchemyTask.doSesameAlchemy()

    /**
     * 芝麻树任务入口（已抽离至 MemberZhimaTreeTask）
     */
    private suspend fun doZhimaTree(): Unit = MemberZhimaTreeTask.run()

    /**
     * 查询 + 自动领取贴纸
     */
    fun queryAndCollectStickers() = MemberStickersTask.queryAndCollectStickers()

    // === 账单拼贴世界（已抽离至 MemberBlockWorldTask） ===

    fun runBillBlockWorld() {
        MemberBlockWorldTask.run()
    }

    companion object {
        internal val TAG: String = AntMember::class.java.simpleName

        /**
         * 查询 + 自动领取可领取球（精简一行输出领取信息）
         */
        @SuppressLint("DefaultLocale")
        fun queryAndCollect() {
            try {
                // 1. 查询进度球状态
                val queryResp = AntMemberRpcCall.Zmxy.queryScoreProgress()
                if (queryResp == null || queryResp.isEmpty()) {
                    Log.other(TAG, "查询信用进度失败: 响应为空")
                    return
                }

                val json = JSONObject(queryResp)

                // 检查 success
                if (!ResChecker.checkRes(TAG, json)) {
                    Log.other(TAG, "查询信用进度失败: resultCode = ${json.optString("resultCode")}")
                    return
                }

                val score = json.optInt("score", 0)

                // 按版本分字段收集进度球ID（批量领取时新格式ID与老格式ID分开放）
                val newIdList = JSONArray()
                val legacyIdList = JSONArray()
                val newIdSet = mutableSetOf<String>()
                val legacyIdSet = mutableSetOf<String>()

                // 1. 解析老字段 totalWaitProcessVO -> ballIdList
                val totalWait = json.optJSONObject("totalWaitProcessVO")
                if (totalWait != null) {
                    val progressIds = totalWait.optJSONArray("totalProgressIdList")
                    if (progressIds != null) {
                        for (i in 0 until progressIds.length()) {
                            val id = progressIds.optString(i)
                            if (!id.isNullOrEmpty()) {
                                legacyIdSet.add(id)
                            }
                        }
                    }
                }

                // 2. 解析新字段 newProgressBallIds (root级) -> newProgressBallIds
                val newProgressBallIds = json.optJSONArray("newProgressBallIds")
                if (newProgressBallIds != null) {
                    for (i in 0 until newProgressBallIds.length()) {
                        val id = newProgressBallIds.optString(i)
                        if (!id.isNullOrEmpty()) {
                            newIdSet.add(id)
                        }
                    }
                }

                // 3. 解析新字段 newProgressAggregateMap (嵌套的维度数组) -> newProgressBallIds
                val aggregateMap = json.optJSONObject("newProgressAggregateMap")
                if (aggregateMap != null) {
                    val keys = aggregateMap.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        val list = aggregateMap.optJSONArray(key)
                        if (list != null) {
                            for (i in 0 until list.length()) {
                                val item = list.optJSONObject(i)
                                val ballIds = item?.optJSONArray("newProgressBallIds")
                                if (ballIds != null) {
                                    for (j in 0 until ballIds.length()) {
                                        val id = ballIds.optString(j)
                                        if (!id.isNullOrEmpty()) {
                                            newIdSet.add(id)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 填充至 JSONArray
                newIdSet.forEach { newIdList.put(it) }
                legacyIdSet.forEach { legacyIdList.put(it) }

                var finalEco = json.optJSONObject("economicDimension")
                var finalSoc = json.optJSONObject("socialDimension")

                if (newIdList.length() > 0 || legacyIdList.length() > 0) {
                    // 批量领取：新格式ID放 newProgressBallIds，老格式ID放 ballIdList（均为 JSON 数组，非分隔符）
                    val collectResp = AntMemberRpcCall.Zmxy.collectProgressBall(newIdList, legacyIdList)
                    if (collectResp != null && !collectResp.isEmpty()) {
                        val collectJson = JSONObject(collectResp)
                        if (collectJson.optBoolean("success")) {
                            // 领取成功，更新维度信息以反映最新状态
                            val ecoObj = collectJson.optJSONObject("economicDimension")
                            if (ecoObj != null) finalEco = ecoObj
                            
                            val socObj = collectJson.optJSONObject("socialDimension")
                            if (socObj != null) finalSoc = socObj

                            val ecoProgress = collectJson.optInt("collectedEconomicProgress", 0)
                            val socProgress = collectJson.optInt("collectedSocialProgress", 0)
                            val totalProgress = collectJson.optInt("collectedProgress", 0)
                            val accelProgress = collectJson.optDouble("collectedAccelerateProgress", 0.0)
                            val rate = collectJson.optDouble("currentAccelerateValue", -1.0)

                            val progressDetail = StringBuilder()
                            if (ecoProgress > 0) progressDetail.append("经济维度: +$ecoProgress ")
                            if (socProgress > 0) progressDetail.append("社交维度: +$socProgress ")
                            if (totalProgress > 0) progressDetail.append("总加速进度: +$totalProgress ")
                            if (accelProgress > 0.0) progressDetail.append("本次加速进度: +$accelProgress ")

                            if (progressDetail.isEmpty()) {
                                progressDetail.append("加速进度: 0")
                            }

                            Log.other(
                                TAG, String.format(
                                    "领取完成 → %s, 当前加速倍率: %.2f",
                                    progressDetail.toString().trim(),
                                    rate
                                )
                            )
                        } else {
                            Log.error(TAG, "领取信用进度球失败: result = $collectJson")
                        }
                    } else {
                        Log.error(TAG, "领取信用进度球失败: 响应为空")
                    }
                } else {
                    Log.runtime(TAG, "暂无待领取的信用进度球")
                }

                // 打印每日一次的信用/守约进度（在领取完成后打印）
                if (!hasFlagToday("Flag_AntMember_PrintScoreProgress")) {
                    val ecoCur = finalEco?.optInt("currentProgress", 0) ?: 0
                    val ecoTar = finalEco?.optInt("targetProgress", 0) ?: 0
                    val ecoName = finalEco?.optString("dimensionName", "经济表现") ?: "经济表现"

                    val socCur = finalSoc?.optInt("currentProgress", 0) ?: 0
                    val socTar = finalSoc?.optInt("targetProgress", 0) ?: 0
                    val socName = finalSoc?.optString("dimensionName", "社会表现") ?: "社会表现"

                    Log.other(TAG, "📊 今日芝麻信用进度: 分数 $score | $ecoName: $ecoCur/$ecoTar | $socName: $socCur/$socTar")
                    setFlagToday("Flag_AntMember_PrintScoreProgress")
                }

            } catch (e: Exception) {
                Log.printStackTrace(TAG + "queryAndCollect err", e)
            }
        }

        /**
         * 会员积分收取
         * @param page 第几页
         * @param pageSize 每页数据条数
         */
        internal suspend fun queryPointCert(page: Int, pageSize: Int) {
            try {
                var s = AntMemberRpcCall.queryPointCertV2(page, pageSize)
                delay(500)
                var jo = JSONObject(s)
                if (ResChecker.checkRes(TAG + "查询会员积分证书失败:", jo) && jo.has("pointToClaim")) {
                    val pointToClaim = jo.optInt("pointToClaim", 0)
                    if (pointToClaim > 0 && jo.optBoolean("showReceiveAllPointFunction")) {
                        s = AntMemberRpcCall.receiveAllPointByUser()
                        delay(500)
                        val receiveAllJo = JSONObject(s)
                        val receiveAllSuccess = ResChecker.checkRes(TAG + "会员积分一键领取失败:", receiveAllJo)
                        if (receiveAllSuccess) {
                            val receiveSumPoint = receiveAllJo.optInt("receiveSumPoint", 0)
                            val receiveStatus = receiveAllJo.optString("receiveStatus")
                            if ("SUCCESS" == receiveStatus || receiveSumPoint > 0) {
                                Log.other("会员积分🎖️[一键领取]#" + receiveSumPoint + "积分")
                                return
                            }
                            Log.runtime(TAG, "会员积分🎖️[一键领取未确认成功，回退逐条领取]#receiveStatus=$receiveStatus")
                        } else {
                            Log.runtime(TAG, "会员积分🎖️[一键领取失败，回退逐条领取]")
                        }
                    }
                    claimMemberPointCertList(jo, page, pageSize)
                    return
                }
                // V2 查询失败，回退 V1 逐条领取
                s = AntMemberRpcCall.queryPointCert(page, pageSize)
                delay(500)
                jo = JSONObject(s)
                if (ResChecker.checkRes(TAG + "查询会员积分证书失败:", jo)) {
                    claimMemberPointCertList(jo, page, pageSize)
                } else {
                    Log.runtime(jo.getString("resultDesc"))
                    Log.runtime(s)
                }
            } catch (t: Throwable) {
                Log.printStackTrace(TAG, "queryPointCert err:", t)
            }
        }

        /**
         * 逐条领取会员积分证书
         * @param queryObject 查询接口返回的证书列表对象
         * @param page 当前页码
         * @param pageSize 每页数据条数
         */
        private suspend fun claimMemberPointCertList(queryObject: JSONObject, page: Int, pageSize: Int) {
            val hasNextPage = queryObject.optBoolean("hasNextPage")
            val certList = queryObject.optJSONArray("certList") ?: JSONArray()
            for (i in 0..<certList.length()) {
                val certObject = certList.getJSONObject(i)
                val bizTitle = certObject.optString("bizTitle").ifEmpty { certObject.optString("title", "会员积分") }
                val id = certObject.optString("id").ifEmpty { certObject.optString("certId") }
                if (id.isEmpty()) {
                    continue
                }
                val pointAmount = certObject.optInt("pointAmount", certObject.optInt("point", 0))
                val s = AntMemberRpcCall.receivePointByUser(id)
                delay(500)
                val receiveJo = JSONObject(s)
                if (ResChecker.checkRes(TAG + "会员积分领取失败:", receiveJo)) {
                    Log.other("会员积分🎖️[领取" + bizTitle + "]#" + pointAmount + "积分")
                } else {
                    Log.runtime(receiveJo.optString("resultDesc"))
                    Log.runtime(s)
                }
            }
            if (hasNextPage) {
                queryPointCert(page + 1, pageSize)
            }
        }

        private fun decodeUrlComponentRepeated(value: String?, maxRounds: Int = 3): String =
            MemberAdSupport.decodeUrlComponentRepeated(value, maxRounds)

        private fun parseJsonObjectOrNull(raw: String?): JSONObject? =
            MemberAdSupport.parseJsonObjectOrNull(raw)

        private fun extractQueryParam(rawUrl: String?, name: String): String? =
            MemberAdSupport.extractQueryParam(rawUrl, name)

        private fun buildAdTaskSpaceCodeFromRenderConfigKey(rawRenderConfigKey: String?): String? =
            MemberAdSupport.buildAdTaskSpaceCodeFromRenderConfigKey(rawRenderConfigKey)

        private fun extractAdRenderConfigValue(rawRenderConfigKey: String?, key: String): String =
            MemberAdSupport.extractAdRenderConfigValue(rawRenderConfigKey, key)

        private fun extractAdTaskSpaceCodeFromCdpQueryParams(rawUrl: String?): String? =
            MemberAdSupport.extractAdTaskSpaceCodeFromCdpQueryParams(rawUrl)

        private fun buildAdTaskSpaceCodeFromLogExtMap(
            logExtMap: JSONObject?,
            fallbackSpaceCode: String?,
            fallbackRewardNum: String?
        ): String? = MemberAdSupport.buildAdTaskSpaceCodeFromLogExtMap(
            logExtMap, fallbackSpaceCode, fallbackRewardNum
        )

        private fun resolveAdTaskSpaceCode(
            logExtMap: JSONObject?,
            actionUrl: String?,
            fallbackSpaceCode: String?,
            fallbackRewardNum: String?
        ): String? = MemberAdSupport.resolveAdTaskSpaceCode(
            logExtMap, actionUrl, fallbackSpaceCode, fallbackRewardNum
        )

        private fun resolveSesameAdTaskSpaceCode(task: JSONObject, logExtMap: JSONObject): String? =
            MemberAdSupport.resolveSesameAdTaskSpaceCode(task, logExtMap)

        private fun isAdTaskFinishSuccess(response: JSONObject): Boolean =
            MemberAdSupport.isAdTaskFinishSuccess(TAG, response)

        private fun isAdTaskAlreadyFinished(response: JSONObject): Boolean =
            MemberAdSupport.isAdTaskAlreadyFinished(response)

        private fun isAdTaskRetryable(response: JSONObject): Boolean =
            MemberAdSupport.isAdTaskRetryable(response)

        private fun formatSesameAdTaskReward(task: JSONObject): String =
            MemberAdSupport.formatSesameAdTaskReward(task)

        /**
         * 炼金次数类广告任务完成后回查登记结果
         */
        private fun confirmAlchemyAdTaskFinished(adTaskBizId: String, taskTitle: String): Boolean? {
            return try {
                val lastOperateRes = AntMemberRpcCall.queryLastOperateTask("alchemy")
                val lastOperateJo = JSONObject(lastOperateRes)
                if (!ResChecker.checkRes(TAG, lastOperateJo)) {
                    Log.runtime(TAG, "炼金次数回查失败: $taskTitle - $lastOperateRes")
                    return null
                }
                val lastTask = lastOperateJo.optJSONObject("data")?.optJSONObject("lastOperateTaskVO")
                val matched = lastTask?.optBoolean("finishFlag", false) == true &&
                        "LJCS" == lastTask.optString("rewardType") &&
                        (adTaskBizId.isEmpty() || adTaskBizId == lastTask.optString("adTaskBizId"))
                if (!matched) {
                    Log.runtime(TAG, "炼金次数回查未确认: $taskTitle | adTaskBizId=$adTaskBizId")
                }
                matched
            } catch (t: Throwable) {
                Log.printStackTrace("$TAG.confirmAlchemyAdTaskFinished", t)
                null
            }
        }

        /**
         * 检查是否满足运行芝麻信用任务的条件
         * @return bool
         */
        private fun checkSesameCanRun(): Boolean {
            try {
                // 优先走 V8 首页，失败时回退 V7
                var s = AntMemberRpcCall.queryHomeV8()
                var jo = try {
                    JSONObject(s)
                } catch (t: Throwable) {
                    Log.error("$TAG.checkSesameCanRun.queryHomeV8", "芝麻信用💳[首页解析失败]，回退V7")
                    s = AntMemberRpcCall.queryHome()
                    JSONObject(s)
                }
                if (!ResChecker.checkRes(TAG, jo)) {
                    Log.runtime("$TAG.checkSesameCanRun", "芝麻信用💳[V8首页响应失败]，回退V7")
                    s = AntMemberRpcCall.queryHome()
                    jo = JSONObject(s)
                    if (!ResChecker.checkRes(TAG, jo)) {
                        Log.error("$TAG.checkSesameCanRun.queryHome", "芝麻信用💳[首页响应失败]#$s")
                        return false
                    }
                }
                val entrance = jo.optJSONObject("entrance")
                if (entrance == null || !entrance.optBoolean("openApp")) {
                    Log.other("芝麻信用💳[未开通芝麻信用]")
                    return false
                }
                return true
            } catch (t: Throwable) {
                Log.printStackTrace("$TAG.checkSesameCanRun", t)
                return false
            }
        }

        /**
         * 检查任务是否在黑名单中
         * @param taskTitle 任务标题
         * @return true表示在黑名单中，应该跳过
         */
        private fun isTaskInBlacklist(taskTitle: String?): Boolean {
            return TaskBlacklist.isTaskInBlacklist(taskTitle)
        }

        /**
         * 若为小游戏或时长类任务，上报游戏时长并等待满足时长
         */
        internal suspend fun reportGameDurationIfNeeded(task: JSONObject, taskTitle: String) {
            var gameContract = GameCenterPlayRpcCall.resolveContract(task)
            if (gameContract == null) {
                val isPassOrConversionTask = taskTitle.contains("通关") || taskTitle.contains("通过") ||
                    taskTitle.contains("充值") || taskTitle.contains("首充")
                val parsedDuration = if (isPassOrConversionTask) null else listOf(
                    taskTitle,
                    task.optString("subTitle"),
                    task.optString("subtitle"),
                    task.optString("taskDesc"),
                    task.optString("desc"),
                ).firstNotNullOfOrNull { GameCenterPlayRpcCall.parseDurationSeconds(it) }
                val isGameTask = !isPassOrConversionTask &&
                    (taskTitle.contains("玩") || taskTitle.contains("游戏")) &&
                    (parsedDuration != null || taskTitle.contains("秒") || taskTitle.contains("分钟"))
                if (isGameTask) {
                    val playTime = parsedDuration ?: 30
                    val actionUrl = task.optString("actionUrl")
                    val targetUrl = task.optString("targetUrl")
                    val gameAppId = sequenceOf(
                        task.optString("appId"),
                        task.optString("gameAppId"),
                        task.optString("game_id"),
                        runCatching { Uri.parse(actionUrl).getQueryParameter("appId") }.getOrNull(),
                        runCatching { Uri.parse(actionUrl).getQueryParameter("gameAppId") }.getOrNull(),
                        runCatching { Uri.parse(actionUrl).getQueryParameter("game_id") }.getOrNull(),
                        runCatching { Uri.parse(targetUrl).getQueryParameter("appId") }.getOrNull(),
                        runCatching { Uri.parse(targetUrl).getQueryParameter("gameAppId") }.getOrNull(),
                        runCatching { Uri.parse(targetUrl).getQueryParameter("game_id") }.getOrNull(),
                    ).firstOrNull { !it.isNullOrBlank() }.orEmpty()

                    val source = sequenceOf(
                        task.optString("source"),
                        task.optString("chInfo"),
                        task.optString("oriChInfo"),
                        runCatching { Uri.parse(actionUrl).getQueryParameter("source") }.getOrNull(),
                        runCatching { Uri.parse(actionUrl).getQueryParameter("chInfo") }.getOrNull(),
                        runCatching { Uri.parse(targetUrl).getQueryParameter("source") }.getOrNull(),
                    ).firstOrNull { !it.isNullOrBlank() } ?: "zfbhy_mc_wkenoz66"

                    if (gameAppId.isNotBlank()) {
                        gameContract = GameCenterPlayRpcCall.Contract(gameAppId, playTime, source)
                    }
                }
            }

            if (gameContract != null) {
                Log.other(TAG, "芝麻信用💳[上报游戏时长]#$taskTitle 时长: ${gameContract.playTime}秒, appId: ${gameContract.gameAppId}")
                try {
                    val ack = GameCenterPlayRpcCall.submitForAck(gameContract)
                    if (ack.accepted) {
                        Log.other(TAG, "芝麻信用💳[时长上报已接受]#$taskTitle")
                    }
                } catch (e: Throwable) {
                    Log.error(TAG, "芝麻信用💳上报游戏时长失败: $e")
                }
                val waitSeconds = (gameContract.playTime + 1).coerceAtLeast(31)
                Log.runtime(TAG, "芝麻信用💳等待${waitSeconds}秒以满足游戏时长校验[$taskTitle]...")
                delay(waitSeconds * 1000L)
            } else {
                delay(1000)
            }
        }

        /**
         * 芝麻信用-领取并完成任务（带结果统计）
         * @param taskList 任务列表
         * @return int数组 [完成数量, 跳过数量]
         * @throws JSONException JSON解析异常，上抛处理
         */
        @Throws(JSONException::class)
        internal suspend fun joinAndFinishSesameTaskWithResult(taskList: JSONArray): IntArray {
            var completedCount = 0
            var skippedCount = 0

            for (i in 0..<taskList.length()) {
                val task = taskList.getJSONObject(i)
                val taskTitle = if (task.has("title")) task.getString("title") else "未知任务"

                // 打印任务状态信息用于调试
                val finishFlag = task.optBoolean("finishFlag", false)
                val actionText = task.optString("actionText", "")

                //   Log.runtime(TAG, "芝麻信用💳[任务状态调试]#" + taskTitle + " - finishFlag:" + finishFlag + ", actionText:" + actionText);

                // 检查任务是否已完成
                if (finishFlag || "已完成" == actionText) {
                    //Log.runtime(TAG, "芝麻信用💳[跳过已完成任务]#$taskTitle")
                    skippedCount++
                    continue
                }

                // 检查黑名单
                if (isTaskInBlacklist(taskTitle)) {
                    //Log.runtime(TAG, "芝麻信用💳[跳过黑名单任务]#$taskTitle")
                    skippedCount++
                    continue
                }
 
                val bizType = task.optString("bizType", "")
                if ("AD_TASK" == bizType) {
                    val logExtMap = task.optJSONObject("logExtMap")
                    val bizId = logExtMap?.optString("bizId", "")?.ifEmpty { task.optString("adTaskBizId", "") }
                        ?: task.optString("adTaskBizId", "")
                    if (bizId.isEmpty()) {
                        Log.runtime(TAG, "芝麻信用广告任务缺少bizId, 跳过: $taskTitle")
                        skippedCount++
                        continue
                    }

                    Log.runtime(TAG, "芝麻信用广告任务: $taskTitle 准备执行")

                    // 炼金次数类任务先登记次数
                    val isLjcs = "LJCS" == task.optString("rewardType")
                    val adTaskBizId = task.optString("adTaskBizId").ifEmpty { bizId }
                    if (isLjcs) {
                        try {
                            val rewardRes = AntMemberRpcCall.adRewardLjcs(adTaskBizId)
                            val rewardJo = JSONObject(rewardRes)
                            if (!ResChecker.checkRes(TAG, rewardJo)) {
                                if (isAdTaskAlreadyFinished(rewardJo)) {
                                    Log.runtime(TAG, "炼金次数登记已完成，继续浏览上报: $taskTitle")
                                } else {
                                    Log.error(TAG, "炼金次数登记失败: $taskTitle - $rewardRes")
                                    skippedCount++
                                    continue
                                }
                            }
                        } catch (e: Throwable) {
                            Log.printStackTrace("$TAG.doAllAvailableSesameTask.adRewardLjcs", e)
                            skippedCount++
                            continue
                        }
                    }

                    // 广告浏览配置查询，解析失败直接上报
                    val spaceCode = resolveSesameAdTaskSpaceCode(task, logExtMap ?: JSONObject())
                    if (!spaceCode.isNullOrEmpty()) {
                        try {
                            val layerRes = AntMemberRpcCall.adTaskApplayerQuery(spaceCode)
                            val layerJo = JSONObject(layerRes)
                            if (!ResChecker.checkRes(TAG, layerJo) && "0" != layerJo.optString("errCode")) {
                                if (isAdTaskRetryable(layerJo)) {
                                    Log.runtime(TAG, "芝麻信用广告浏览配置暂时不可用: $taskTitle - $layerRes")
                                } else {
                                    Log.error(TAG, "芝麻信用广告浏览配置失败: $taskTitle - $layerRes")
                                }
                                skippedCount++
                                continue
                            }
                        } catch (e: Throwable) {
                            Log.printStackTrace("$TAG.doAllAvailableSesameTask.adTaskApplayerQuery", e)
                            skippedCount++
                            continue
                        }
                    }

                    var sleepTime = 16000L
                    if (taskTitle.contains("15秒") || taskTitle.contains("15s") || taskTitle.contains("逛一逛")) {
                        sleepTime = 16000L
                    } else {
                        sleepTime = 8000L
                    }
                    delay(sleepTime)

                    try {
                        val adFinishRes = AntMemberRpcCall.taskFinish(bizId, true)
                        val adFinishJo = JSONObject(adFinishRes)
                        when {
                            isAdTaskFinishSuccess(adFinishJo) -> {
                                if (isLjcs) {
                                    confirmAlchemyAdTaskFinished(adTaskBizId, taskTitle)
                                }
                                Log.other("芝麻信用💳[广告任务完成: " + taskTitle + "]#获得" + formatSesameAdTaskReward(task))
                                completedCount++
                            }
                            isAdTaskAlreadyFinished(adFinishJo) -> {
                                Log.runtime(TAG, "芝麻信用广告任务已完成，跳过重复上报: $taskTitle")
                                completedCount++
                            }
                            else -> {
                                Log.error(TAG, "芝麻信用广告任务上报失败: $taskTitle - $adFinishRes")
                                val adErrMsg = adFinishJo.optString("errMsg", "")
                                if (adErrMsg.contains("系统异常")) {
                                    val errCode = adFinishJo.optString("errCode", "")
                                    autoAddToBlacklist(taskTitle, taskTitle, errCode, adErrMsg)
                                }
                                skippedCount++
                            }
                        }
                    } catch (e: Throwable) {
                        Log.printStackTrace("$TAG.doAllAvailableSesameTask.adTask", e)
                        skippedCount++
                    }
                    continue
                }

                // 添加检查，确保templateId存在
                if (!task.has("templateId")) {
                    Log.runtime(TAG, "芝麻信用💳[跳过缺少templateId任务]#$taskTitle")
                    skippedCount++
                    continue
                }

                val taskTemplateId = task.getString("templateId")
                val needCompleteNum = if (task.has("needCompleteNum")) task.getInt("needCompleteNum") else 1
                val completedNum = task.optInt("completedNum", 0)
                var s: String?
                val recordId: String?
                var responseObj: JSONObject?


                if (task.has("actionUrl") && task.getString("actionUrl").contains("jumpAction")) {
                    // 跳转APP任务 依赖跳转的APP发送请求鉴别任务完成 仅靠hook目标应用无法完成
                    //Log.runtime(TAG, "芝麻信用💳[跳过跳转APP任务]#$taskTitle")
                    skippedCount++
                    continue
                }

                var taskCompleted = false
                if (!task.has("todayFinish")) {
                    // 领取任务
                    s = AntMemberRpcCall.joinSesameTask(taskTemplateId)
                    delay(200)
                    responseObj = JSONObject(s)
                    if (!ResChecker.checkRes(TAG, responseObj)) {
                        Log.error(TAG, "芝麻信用💳[领取任务" + taskTitle + "失败]#" + s)
                        // 自动添加到黑名单
                        val errorCode = responseObj.optString("errorCode", responseObj.optString("resultCode", ""))
                        val errorMsg = responseObj.optString("errorMsg", responseObj.optString("resultView", ""))
                        if (!errorCode.isEmpty() || !errorMsg.isEmpty()) {
                            autoAddToBlacklist(taskTitle, taskTitle, errorCode, errorMsg)
                        }
                        skippedCount++
                        continue
                    }
                    recordId = responseObj.getJSONObject("data").getString("recordId")
                } else {
                    if (!task.has("recordId")) {
                        Log.error(TAG, "芝麻信用💳[任务" + taskTitle + "未获取到recordId]#" + task)
                        skippedCount++
                        continue
                    }
                    recordId = task.getString("recordId")
                }

                // 租赁类任务完成前需先提交租赁动作
                if (taskTemplateId == "zml_zmzl_cyz_erfang") {
                    val actionRes = AntMemberRpcCall.submitSesameRentAction()
                    val actionJo = parseJsonObjectOrNull(actionRes)
                    if (actionJo == null || !ResChecker.checkRes(TAG, actionJo)) {
                        Log.error(TAG, "芝麻信用💳[租赁动作提交失败]#$taskTitle - $actionRes")
                        skippedCount++
                        continue
                    }
                }

                // 小游戏/时长类任务：上报游戏时长并等待满足时长
                reportGameDurationIfNeeded(task, taskTitle)

                // 完成任务
                for (j in completedNum..<needCompleteNum) {
                    s = AntMemberRpcCall.finishSesameTask(recordId)
                    delay(1500)
                    responseObj = JSONObject(s)
                    if (ResChecker.checkRes(TAG, responseObj)) {
                        Log.runtime(
                            TAG, "芝麻信用💳[完成任务" + taskTitle + "]#(" + (j + 1) + "/" + needCompleteNum + "天)"
                        )
                        taskCompleted = true
                    } else {
                        Log.error(TAG, "芝麻信用💳[完成任务" + taskTitle + "失败]#" + s)
                        // 自动添加到自动添加到黑名单
                        val errorCode = responseObj.optString("errorCode", responseObj.optString("resultCode", ""))
                        val errorMsg = responseObj.optString("errorMsg", responseObj.optString("resultView", ""))
                        if (!errorCode.isEmpty() || !errorMsg.isEmpty()) {
                            autoAddToBlacklist(taskTitle, taskTitle, errorCode, errorMsg)
                        }
                        break
                    }
                }

                if (taskCompleted) {
                    completedCount++
                } else {
                    skippedCount++
                }
            }

            return intArrayOf(completedCount, skippedCount)
        }

    }

    /**
     * 商家服务整体执行工作流（已抽离至 MemberMerchantTask）
     */
    internal suspend fun runMerchantWorkflow() {
        MemberMerchantTask.runWorkflow(
            merchantKmdk = merchantKmdk?.value == true,
            merchantSign = merchantSign?.value == true,
            merchantMoreTask = merchantMoreTask?.value == true
        )
    }

    /**
     * 芝麻粒兑换道具
     * 仿照会员积分兑换逻辑：遍历列表更新Map，同时匹配用户设置进行兑换
     */
    private suspend fun doSesameGrainExchange() = MemberGrainExchangeTask.doSesameGrainExchange(sesameGrainExchangeList!!.value)
}