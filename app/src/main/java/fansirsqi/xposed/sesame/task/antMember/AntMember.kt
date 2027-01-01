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
import kotlin.math.min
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

    private fun handleGrowthGuideTasks() {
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
    private fun handleCreditAchievements() {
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
                    Thread.sleep(1000)
                } else {
                    val v2Raw = AntMemberRpcCall.claimAccomplishmentV2(seriesCode)
                    val v2Jo = v2Raw?.takeIf { it.isNotEmpty() }?.let { runCatching { JSONObject(it) }.getOrNull() }
                    if (v2Jo != null && ResChecker.checkRes(TAG, v2Jo)) {
                        Log.other("成就馆🎖️[领取成功] $medalName")
                        Thread.sleep(1000)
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
    private fun handleCreditPassages() {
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
                    Thread.sleep(1000)
                } else {
                    Log.error("$TAG.handleCreditPassages", "通行证激活失败 $sceneName - $activateRaw")
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace("handleCreditPassages", t)
        }
    }


    /**
     * 会员积分0元兑，权益道具兑换
     */
    private enum class ExchangeSafety { AUTO, LOG_ONLY, UNAVAILABLE }

    private data class ExchangeCandidate(
        val name: String,
        val benefitId: String,
        val itemId: String,
        val pointNeeded: String,
        val benefitMark: String,
        val itemSource: String,
        val safety: ExchangeSafety,
        val safetyReason: String
    )

    private fun buildExchangeCandidate(benefit: JSONObject): ExchangeCandidate? {
        val benefitId = benefit.optString("benefitId").trim()
        val itemId = benefit.optString("itemId").trim()
        val name = benefit.optString("name", benefit.optString("shortTitle", "未知权益")).trim()
        if (benefitId.isEmpty()) {
            Log.runtime(TAG, "商品[$name] 没有 benefitId，跳过")
            return null
        }
        val pricePresentation = benefit.optJSONObject("pricePresentation")
        val pointNeeded = pricePresentation?.optString("point").orEmpty()
            .ifEmpty { benefit.optJSONObject("pointPriceForDisplay")?.optString("minPoint").orEmpty() }
        val yuan = pricePresentation?.optString("yuan").orEmpty()
        val channelPrice = benefit.optString("channelPrice")
        val benefitMark = benefit.optString("benefitMark")
        val itemSource = benefit.optString("itemSource")
        val actionUrl = benefit.optString("actionUrl")
        val extInfo = benefit.optJSONObject("extInfo")
        val linkInfo = benefit.optJSONObject("linkInfo")
        val nextQuantity = benefit.optInt("nextQuantity", -1)
        val reserve = benefit.optInt("reserve", -1)
        val serverUsable = when {
            benefit.has("usable") -> benefit.optBoolean("usable", false)
            benefit.has("exchangeable") -> benefit.optBoolean("exchangeable", false)
            else -> true
        }
        val statusReason = when {
            !serverUsable -> "服务端不可兑"
            nextQuantity == 0 && reserve <= 0 -> "库存不足"
            else -> ""
        }
        // 纯积分虚拟道具：必须同时满足官方道具标记与 PROMO 来源
        val isPureVirtual = benefitMark.equals("ONE_PARTY_VIRTUAL_ITEM", ignoreCase = true) &&
                itemSource.equals("PROMO", ignoreCase = true)
        val cashLike = hasPositiveCash(channelPrice, yuan)
        val orderLike = hasOrderLikeText(
            name, benefitMark, actionUrl, itemSource, extInfo?.toString(), linkInfo?.toString()
        )
        val safety = when {
            statusReason.isNotEmpty() -> ExchangeSafety.UNAVAILABLE to statusReason
            !isPureVirtual -> ExchangeSafety.LOG_ONLY to "非纯积分虚拟道具"
            cashLike || orderLike -> ExchangeSafety.LOG_ONLY to "涉及实付或下单链路"
            else -> ExchangeSafety.AUTO to ""
        }
        return ExchangeCandidate(
            name = name,
            benefitId = benefitId,
            itemId = itemId,
            pointNeeded = pointNeeded,
            benefitMark = benefitMark,
            itemSource = itemSource,
            safety = safety.first,
            safetyReason = safety.second
        )
    }

    private fun hasPositiveCash(vararg rawValues: String?): Boolean {
        return rawValues.any { value ->
            val normalized = value?.trim().orEmpty()
            normalized.isNotEmpty() && (normalized.toBigDecimalOrNull()?.signum() ?: 0) > 0
        }
    }

    private val exchangeOrderKeywords = listOf(
        "收货", "发货", "下单", "实付", "支付页", "支付链路", "支付金额", "支付成功", "支付时", "邮寄", "快递", "订单",
        "付邮", "邮费", "包邮", "商品详情", "商品", "实物", "优惠券", "红包", "话费", "券", "小程序",
        "goods", "goodsDetail", "platformPhysicalItem", "MINIAPP_ITEMBASE", "UNION_PRICE", "DEDUCT_CASH",
        "COUPON_PURCHASE", "needSendCoupon", "recruitPlatform"
    )

    private fun hasOrderLikeText(vararg textValues: String?): Boolean {
        val text = textValues.joinToString(" ").lowercase()
        return exchangeOrderKeywords.any { text.contains(it.lowercase()) }
    }

    private fun memberPointExchangeBenefit() {
        if (hasFlagToday("memberBenefit::refresh")) {
            return
        }
        try {
            val userId = UserMap.currentUid
            Log.runtime(TAG, "会员积分商品加载..")
            // 1. 分类配置直接放在函数内部
            val categoryMap = mapOf(
                "公益道具" to listOf("94000SR2025022012011004"),
                "出行旅游" to listOf("94000SR2025010611441006", "94000SR2025010611458001"),
                "餐饮" to listOf("94000SR2025110315351006"),
                "皮肤藏品" to listOf("94000SR2025110315357001", "94000SR2025111015444005"),
                "理财还款" to listOf("94000SR2025011411575008", "94000SR2025091814834002"),
                "红包神券" to listOf("94000SR2025092414916001"),
                "充值缴费" to listOf("94000SR2025011611640002", "94000SR2025091814821018")
            )
            // 3. 遍历分类
            categoryMap.forEach { (catName, ids) ->
                var currentPage = 1
                var hasNextPage = true
                while (hasNextPage) {//此处请求过载，容易风控，循环频繁请求会炸
                    GlobalThreadPools.sleepCompat(1000L)
                    val responseStr = AntMemberRpcCall.queryDeliveryZoneDetail(ids, currentPage, 48)
                    if (responseStr.isNullOrEmpty()) {
                        Log.error(TAG, "分类[$catName] 接口返回空字符串")
                        break
                    }
                    val jo = JSONObject(responseStr)
                    if (!ResChecker.checkRes(TAG, jo)) {
                        Log.error(TAG, "分类[$catName] 校验失败: $responseStr")
                        break
                    }
                    val benefits = jo.optJSONArray("briefConfigInfos")
                    if (benefits == null || benefits.length() == 0) {
                        Log.error(TAG, "分类[$catName] 第 $currentPage 页没有权益数据")
                        break
                    }
                    for (i in 0 until benefits.length()) {
                        val rawItem = benefits.getJSONObject(i)
                        // 兼容 benefitInfo 嵌套结构
                        val benefit = if (rawItem.has("benefitInfo")) rawItem.getJSONObject("benefitInfo") else rawItem
                        val candidate = buildExchangeCandidate(benefit) ?: continue
                        // 记录 benefitId 映射关系
                        IdMapManager.getInstance(MemberBenefitsMap::class.java).add(candidate.benefitId, candidate.name)
                        // 校验是否在白名单
                        val inWhiteList = memberPointExchangeBenefitList?.value?.contains(candidate.benefitId) ?: false
                        if (!inWhiteList) {
                            // 如果不在白名单，保持安静，不刷 record 日志，或者你可以按需开启
                            continue
                        }
                        // 校验频率限制
                        if (!canMemberPointExchangeBenefitToday(candidate.benefitId)) {
                            // Log.runtime(TAG, "跳过[$name]: 今日已兑换过")
                            continue
                        }
                        // 按安全等级分派
                        when (candidate.safety) {
                            ExchangeSafety.UNAVAILABLE -> {
                                Log.runtime(TAG, "会员积分🎐跳过[${candidate.name}]#${candidate.safetyReason}")
                            }
                            ExchangeSafety.LOG_ONLY -> {
                                Log.runtime(TAG, "会员积分🎐已勾选[${candidate.name}]#${candidate.safetyReason}，仅提醒不自动兑换")
                                memberPointExchangeBenefitToday(candidate.benefitId)
                            }
                            ExchangeSafety.AUTO -> {
                                if (exchangeMemberPointBenefit(candidate)) {
                                    memberPointExchangeBenefitToday(candidate.benefitId)
                                }
                            }
                        }
                    }
                    val nextPageNum = jo.optInt("nextPageNum", 0)
                    if (nextPageNum > 0 && nextPageNum > currentPage) {
                        currentPage = nextPageNum
                    } else {
                        hasNextPage = false
                    }
                }
                IdMapManager.getInstance(MemberBenefitsMap::class.java).save(userId)
                Log.runtime(TAG, "分类[$catName]处理完毕，已执行中间保存")
            }
            // 7. 保存映射表
            IdMapManager.getInstance(MemberBenefitsMap::class.java).save(userId)
            Log.runtime(TAG, "会员积分🎐全部分类任务处理完毕")
            setFlagToday("memberBenefit::refresh")

        } catch (t: Throwable) {
            Log.runtime(TAG, "memberPointExchangeBenefit 运行异常: ${t.message}")
            Log.printStackTrace(TAG, t)
        }
    }

    /**
     * 兑换单个权益（详情复核 → 确认页复核 → 兑换 → 结果回查）
     */
    private fun exchangeMemberPointBenefit(candidate: ExchangeCandidate): Boolean {
        return try {
            // 详情复核
            val detailResp = JSONObject(AntMemberRpcCall.querySingleBenefitDetail(candidate.benefitId, ""))
            if (!ResChecker.checkRes(TAG + "会员积分权益详情查询失败:", detailResp)) {
                Log.runtime(TAG, "会员积分🎐详情查询失败[${candidate.name}]，中止兑换")
                return false
            }
            // 详情复核（通过后用详情数据继续链路）
            var active = candidate
            val detailCandidate = detailResp.optJSONObject("benefitDetail")
                ?.let { buildExchangeCandidate(it) } ?: candidate
            if (detailCandidate.safety != ExchangeSafety.AUTO) {
                Log.runtime(TAG, "会员积分🎐详情复核跳过[${detailCandidate.name}]#${detailCandidate.safetyReason}")
                return false
            }
            active = detailCandidate
            // 确认页复核（通过后用确认页数据下单）
            val confirmResp = JSONObject(AntMemberRpcCall.queryPromoBenefitOrderConfirmInfo(active.benefitId))
            if (!ResChecker.checkRes(TAG + "会员积分兑换确认失败:", confirmResp)) {
                Log.runtime(TAG, "会员积分🎐确认查询失败[${active.name}]，中止兑换")
                return false
            }
            val confirmCandidate = confirmResp.optJSONObject("promoBenefitOrderConfirmInfo")
                ?.let { buildExchangeCandidate(it) } ?: active
            if (confirmCandidate.safety != ExchangeSafety.AUTO) {
                Log.runtime(TAG, "会员积分🎐确认页复核跳过[${confirmCandidate.name}]#${confirmCandidate.safetyReason}")
                return false
            }
            active = confirmCandidate
            if (active.itemId.isEmpty()) {
                Log.runtime(TAG, "会员积分🎐跳过[${active.name}]#缺少 itemId")
                return false
            }
            // 执行兑换
            val resString = AntMemberRpcCall.exchangeBenefit(active.benefitId, active.itemId, "", "")
            val jo = JSONObject(resString)
            val resultCode = jo.optString("resultCode")

            if (resultCode == "BEYOND_BUYING_TIMES") {
                Log.runtime(TAG, "会员权益兑换已达上限，标记任务今日完成")
                memberPointExchangeBenefitToday(active.benefitId)
                return true
            }

            if (!ResChecker.checkRes(TAG + "会员权益兑换失败:", jo)) {
                Log.runtime(TAG, "会员积分🎐兑换失败[${active.name}]#$resString")
                return false
            }
            Log.other("会员积分🎐兑换[${active.name}]#消耗[${active.pointNeeded}积分]")
            // 结果回查
            val orderId = jo.optString("orderId")
            if (orderId.isNotEmpty()) {
                try {
                    val orderResp = JSONObject(
                        AntMemberRpcCall.querySingleExchangeOrderDetail(
                            active.benefitId, active.itemSource.ifEmpty { "PROMO" }, orderId
                        )
                    )
                    if (ResChecker.checkRes(TAG, orderResp)) {
                        val detail = orderResp.optJSONObject("exchangeOrderDetailConfigInfo")
                        val status = detail?.optString("orderStatus").orEmpty()
                            .ifEmpty { detail?.optString("status").orEmpty() }
                        Log.runtime(TAG, "会员积分🎐兑换结果[${active.name}]#${status.ifEmpty { "已提交" }}")
                    }
                } catch (t: Throwable) {
                    Log.printStackTrace(TAG, "exchangeMemberPointBenefit.queryOrderDetail err:", t)
                }
            }
            true
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "exchangeMemberPointBenefit err:", t)
            false
        }
    }

    /**
     * 会员签到
     */
    internal suspend fun doMemberSign(): Unit = CoroutineUtils.run {
        var signDoneToday = hasFlagToday("antMember::memberSign")
        try {
            val uid = UserMap.currentUid
            if (!signDoneToday || !hasFlagToday("antMember::signAddRewardChecked")) {
                if (!canMemberSignInToday(uid)) {
                    signDoneToday = true
                }
                val s = AntMemberRpcCall.queryMemberSigninCalendar(!signDoneToday)
                delay(500)
                val jo = runCatching { JSONObject(s) }.getOrNull()
                if (jo != null && ResChecker.checkRes(TAG, jo)) {
                    if (!signDoneToday) {
                        val currentSigned = jo.optBoolean("currentSigninStatus") || jo.optBoolean("autoSignInSuccess")
                        if (currentSigned) {
                            val signPoint = jo.optString("signinPoint", "0")
                            val signDays = jo.optString("signinSumDay", "-")
                            val signStatus = if (jo.optBoolean("autoSignInSuccess")) "签到成功" else "已签到"
                            Log.other("会员签到📅[${signPoint}积分]#$signStatus${signDays}天")
                            memberSignInToday(uid)
                            signDoneToday = true
                        } else {
                            Log.other("会员签到📅[今日未自动签到]#$s")
                        }
                    }
                    if (claimContinuousSignAddRewards(jo)) {
                        setFlagToday("antMember::signAddRewardChecked")
                    }
                } else if (jo != null && !signDoneToday) {
                    val resultDesc = jo.optString("resultDesc", "")
                    if (resultDesc.contains("已签到") || resultDesc.contains("成功")) {
                        memberSignInToday(uid)
                        signDoneToday = true
                    }
                    Log.other("会员签到📅[$resultDesc]")
                    Log.runtime(s)
                }
            }
            queryPointCert(1, 8)
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            Log.printStackTrace(TAG, "doMemberSign err:", t)
        } finally {
            if (signDoneToday) {
                setFlagToday("antMember::memberSign")
            }
        }
    }

    /**
     * 解析并领取连续签到限时加赠阶段奖励；返回 true 表示无可领项或全部领取成功
     */
    private suspend fun claimContinuousSignAddRewards(calendarJo: JSONObject): Boolean {
        try {
            val taskVo = calendarJo.optJSONObject("conditionSignAddRewardsInfo")
                ?.optJSONObject("userTaskProcessVO") ?: return true
            val taskProcessId = taskVo.optString("taskProcessId")
            val currentCount = taskVo.optInt("currentCount", 0)
            val stages = taskVo.optJSONArray("stageProcessList") ?: return true
            if (taskProcessId.isEmpty()) return true

            var allHandled = true
            for (i in 0 until stages.length()) {
                val stage = stages.optJSONObject(i) ?: continue
                val status = stage.optString("stageStatus").uppercase()
                if (status == "AWARDED") continue
                val targetCount = stage.optInt("stageTargetCount", 0)
                val outBizNo = stage.optString("awardRelatedOutBizNo")
                if (outBizNo.isEmpty()) continue
                val ready = status in setOf("FINISHED", "COMPLETED", "WAIT_AWARD", "CAN_AWARD") ||
                    (targetCount > 0 && currentCount >= targetCount)
                if (!ready) continue

                val awardTips = stage.optString("awardTips")
                    .ifEmpty { stage.optJSONObject("materialMap")?.optString("awardPoint").orEmpty() + "积分" }
                delay(300)
                val resp = AntMemberRpcCall.awardMemberTaskProcess(outBizNo, taskProcessId)
                val awardJo = runCatching { JSONObject(resp) }.getOrNull()
                if (awardJo != null && ResChecker.checkRes(TAG, awardJo)) {
                    Log.other("会员签到🎁[连续${targetCount}天加赠领取成功]#$awardTips")
                } else {
                    allHandled = false
                    Log.error(TAG, "会员签到加赠领取失败[stage=$targetCount]: $resp")
                }
            }
            return allHandled
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            Log.printStackTrace(TAG, "claimContinuousSignAddRewards err:", t)
            return false
        }
    }

    /**
     * 会员任务-逛一逛
     * 单次执行 1
     */
    private suspend fun doAllMemberAvailableTask(): Unit = CoroutineUtils.run {
        try {
            val str = AntMemberRpcCall.queryAllStatusTaskList()
            delay(500)
            val jsonObject = JSONObject(str)
            if (!ResChecker.checkRes(TAG, jsonObject)) {
                Log.error(
                    "$TAG.doAllMemberAvailableTask", "会员任务响应失败: " + jsonObject.optString("resultDesc")
                )
                return@run
            }
            val taskList = collectMemberAvailableTasks(jsonObject)
            val seenAdBizIds = HashSet<String>()
            for (task in taskList) {
                if (task.optJSONObject("lightsAdExtMap") != null) {
                    completeMemberAdTaskItem(task, seenAdBizIds)
                } else {
                    processTask(task, seenAdBizIds)
                }
            }
            claimPendingMemberTaskAwards()
            doSignPageAdTasks(seenAdBizIds)
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "doAllMemberAvailableTask err:", t)
        }
    }

    private fun collectMemberAvailableTasks(root: JSONObject): List<JSONObject> {
        val result = mutableListOf<JSONObject>()
        fun appendArray(arr: JSONArray?) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let(result::add)
            }
        }
        appendArray(root.optJSONArray("availableTaskList"))
        appendArray(root.optJSONArray("availableTaskProcessList"))
        val resultData = root.optJSONObject("resultData") ?: root
        appendArray(resultData.optJSONArray("availableTaskList"))
        appendArray(resultData.optJSONArray("taskProcessVOList"))
        appendArray(resultData.optJSONArray("pureTaskList"))
        appendArray(resultData.optJSONArray("adTaskList"))
        appendArray(resultData.optJSONArray("alipayGrowthTaskList"))
        for (catKey in listOf("categoryTaskList", "categoryTaskVOList")) {
            val cats = resultData.optJSONArray(catKey) ?: continue
            for (i in 0 until cats.length()) {
                appendArray(cats.optJSONObject(i)?.optJSONArray("taskProcessVOList"))
            }
        }
        return result
    }

    private suspend fun claimPendingMemberTaskAwards() {
        try {
            delay(800)
            val processResp = AntMemberRpcCall.queryMemberTaskProcessList()
            val processJo = runCatching { JSONObject(processResp) }.getOrNull() ?: return
            if (!ResChecker.checkRes(TAG, processJo)) return

            val accumulateList = processJo.optJSONArray("availableTaskProcessList")
            if (accumulateList != null) {
                for (i in 0 until accumulateList.length()) {
                    val proc = accumulateList.optJSONObject(i) ?: continue
                    val processId = proc.optString("taskProcessId").ifEmpty { proc.optString("processId") }
                    val stages = proc.optJSONArray("stageProcessList") ?: continue
                    if (processId.isEmpty()) continue
                    for (s in 0 until stages.length()) {
                        val stage = stages.optJSONObject(s) ?: continue
                        val status = stage.optString("stageStatus").uppercase()
                        if (status !in setOf("COMPLETE", "FINISHED", "COMPLETED", "WAIT_AWARD", "CAN_AWARD")) continue
                        val outBizNo = stage.optString("awardRelatedOutBizNo")
                        if (outBizNo.isEmpty()) continue
                        delay(500)
                        val awardJo = runCatching { JSONObject(AntMemberRpcCall.awardMemberTaskProcess(outBizNo, processId)) }.getOrNull()
                        if (awardJo != null && ResChecker.checkRes(TAG, awardJo)) {
                            val awardPoint = stage.optString("awardPoint")
                            Log.other("会员任务V2领奖[阶段奖励]#${awardPoint}积分")
                        }
                    }
                }
            }

            val processList = processJo.optJSONArray("taskProcessList")
            if (processList != null) {
                for (k in 0 until processList.length()) {
                    val proc = processList.optJSONObject(k) ?: continue
                    if (proc.optInt("awardStatus", 0) == 1) {
                        val processId = proc.optString("taskProcessId")
                        val outBizNo = proc.optString("awardRelatedOutBizNo")
                        val taskName = proc.optJSONObject("taskConfigInfo")?.optString("taskName", "未知") ?: "未知"
                        if (processId.isNotEmpty() && outBizNo.isNotEmpty()) {
                            delay(500)
                            val awardJo = runCatching { JSONObject(AntMemberRpcCall.awardMemberTaskProcess(outBizNo, processId)) }.getOrNull()
                            if (awardJo != null && ResChecker.checkRes(TAG, awardJo)) {
                                Log.other(TAG, "会员任务V2领奖[$taskName]成功")
                            }
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            Log.printStackTrace(TAG, "批量领奖 err:", t)
        }
    }

    /**
     * 执行单条广告/短剧任务项（任务墙与新版任务列表复用）
     */
    private suspend fun completeMemberAdTaskItem(
        item: JSONObject,
        seenAdBizIds: MutableSet<String>
    ): Boolean {
        val extInfo = item.optJSONObject("extInfo")
        val configObj = item.optJSONObject("simpleTaskConfig") ?: item.optJSONObject("taskConfigInfo")
        val adExt = item.optJSONObject("lightsAdExtMap") ?: configObj?.optJSONObject("lightsAdExtMap") ?: return false
        val adId = extInfo?.optString("AD_ID").orEmpty().ifEmpty { adExt.optString("adId") }
        val adBizId = extInfo?.optString("ad_biz_id").orEmpty().ifEmpty { adExt.optString("bizId") }
        if (adBizId.isEmpty() || !seenAdBizIds.add(adBizId)) return false

        val periodCur = extInfo?.optString("PERIOD_CURRENT_COUNT")?.toIntOrNull() ?: 0
        val periodTarget = extInfo?.optString("PERIOD_TARGET_COUNT")?.toIntOrNull() ?: 1
        val taskStatus = item.optString("taskStatus").ifEmpty { item.optString("status") }.uppercase()
        if (taskStatus in setOf("FINISHED", "AWARDED", "SUCCESS", "EXPIRED") || periodCur >= periodTarget) {
            return false
        }

        val title = item.optString("title")
            .ifEmpty { configObj?.optString("title").orEmpty() }
            .ifEmpty { configObj?.optString("name").orEmpty() }
            .ifEmpty { adExt.optString("taskTitle", "会员广告任务#$adId") }
        if (adId.isNotEmpty() && hasFlagToday("antMember::adTask::$adId")) return false
        if (TaskBlacklist.isTaskInBlacklist(title)) return false

        val awardNum = item.optInt("awardNum", adExt.optInt("rewardNum", 15))
        val spaceCode = adExt.optString("spaceCode").ifEmpty { "ant_member_xlight_task" }
        val applyRaw = AntMemberRpcCall.applyAdTask(
            adBizId,
            adBizId,
            adId,
            awardNum,
            adExt,
            "TASK_WALL",
            "",
            spaceCode
        )
        val applyJo = runCatching { JSONObject(applyRaw) }.getOrNull()
        if (applyJo == null || !ResChecker.checkRes(TAG, applyJo)) {
            Log.error(TAG, "会员广告任务报名失败[$title]: $applyRaw")
            return false
        }

        val actionType = adExt.optString("actionType")
        val isDramaOrLong = actionType in setOf("215", "240") ||
            title.contains("短剧") || title.contains("5分钟") || title.contains("3集")
        val waitMs = if (isDramaOrLong) {
            val adPosId = adExt.optString("adPositionId", "2020081722100003449")
            val applayerSpaceCode = "adPosId#$adPosId##duration#300##queryTask#true##taskType#280005##useCDCache#true##sceneCode#null##mediaScene#21##rewardNum#$awardNum##video_status_sync#false##bizId#$adBizId##spaceCode#$spaceCode##expCode#SHORT_DRAMA_EPISODE_TASK"
            AntMemberRpcCall.adTaskApplayerQuery(applayerSpaceCode)
            val ms = fansirsqi.xposed.sesame.util.RandomUtil.nextLong(30_000L, 45_000L)
            Log.other(TAG, "会员短剧📺[$title] 已报名，等待${ms / 1000}秒后结算...")
            ms
        } else {
            16_000L
        }

        delay(waitMs)
        tryCompleteXlightInteraction(adExt)
        val finishRaw = AntMemberRpcCall.taskFinish(adBizId, true)
        val finishJo = runCatching { JSONObject(finishRaw) }.getOrNull()
        if (finishJo != null && (finishJo.optBoolean("success") || finishJo.optString("errCode") == "0")) {
            val rewardAmt = finishJo.optJSONObject("extendInfo")
                ?.optJSONObject("rewardInfo")?.optString("rewardAmount")
                ?.ifEmpty { awardNum.toString() } ?: awardNum.toString()
            Log.other("会员任务🎖️[$title]#获得积分$rewardAmt")
            if (adId.isNotEmpty()) setFlagToday("antMember::adTask::$adId")
            AntMemberRpcCall.querySingleTaskProcessDetail(adBizId, adId, spaceCode)
            delay(1000)
            return true
        }
        Log.error(TAG, "会员广告任务结算失败[$title]: $finishRaw")
        delay(1000)
        return false
    }

    /**
     * 执行会员新版任务墙任务（广告浏览、视频及短剧5分钟任务）
     */
    private suspend fun doSignPageAdTasks(seenAdBizIds: MutableSet<String> = HashSet()) {
        try {
            AntMemberRpcCall.querySimpleIndex()
            val session = java.util.UUID.randomUUID().toString()
            var consecutiveNoNewPages = 0
            var completedCount = 0
            for (pageNo in 1..10) {
                if (completedCount >= 20) break
                val resp = AntMemberRpcCall.signPageTaskList(pageNo, session)
                if (resp.isNullOrEmpty()) break
                val jo = runCatching { JSONObject(resp) }.getOrNull() ?: break
                if (!ResChecker.checkRes(TAG, jo)) break
                val resultData = jo.optJSONObject("fetchedData")?.optJSONObject("resultData")
                    ?: jo.optJSONObject("resultData")
                    ?: break

                val candidates = mutableListOf<JSONObject>()
                val categories = resultData.optJSONArray("categoryTaskList")
                if (categories != null) {
                    for (c in 0 until categories.length()) {
                        val list = categories.optJSONObject(c)?.optJSONArray("taskProcessVOList") ?: continue
                        for (j in 0 until list.length()) {
                            list.optJSONObject(j)?.let { candidates.add(it) }
                        }
                    }
                }
                for (key in listOf("adTaskList", "pureTaskList", "taskProcessVOList")) {
                    val arr = resultData.optJSONArray(key) ?: continue
                    for (j in 0 until arr.length()) {
                        arr.optJSONObject(j)?.let { candidates.add(it) }
                    }
                }
                if (candidates.isEmpty()) break

                val exposureIdList = mutableListOf<String>()
                for (item in candidates) {
                    val cfgId = item.optJSONObject("extInfo")?.optString("AD_ID")
                        ?.ifEmpty { item.optJSONObject("lightsAdExtMap")?.optString("adId").orEmpty() }
                        .orEmpty()
                    if (cfgId.isNotEmpty()) exposureIdList.add(cfgId)
                }
                for (chunk in exposureIdList.chunked(8)) {
                    AntMemberRpcCall.reportMemberTaskExposure(JSONArray(chunk))
                }

                val beforeCount = seenAdBizIds.size
                for (item in candidates) {
                    if (completedCount >= 20) break
                    if (completeMemberAdTaskItem(item, seenAdBizIds)) {
                        completedCount++
                    }
                }
                if (seenAdBizIds.size == beforeCount) {
                    consecutiveNoNewPages++
                    if (consecutiveNoNewPages >= 2) break
                } else {
                    consecutiveNoNewPages = 0
                }
            }
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            Log.printStackTrace(TAG, "doSignPageAdTasks err:", t)
        }
    }

    /**
     * 芝麻信用任务
     */
    private suspend fun doAllAvailableSesameTask(): Unit = CoroutineUtils.run {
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
                    val results: IntArray = joinAndFinishSesameTaskWithResult(waitCompleteTaskVOS)
                    completedTasks += results[0]
                    skippedTasks += results[1]
                }

                if (dailyTaskListVO.has("waitJoinTaskVOS")) {
                    val waitJoinTaskVOS = dailyTaskListVO.getJSONArray("waitJoinTaskVOS")
                    totalTasks += waitJoinTaskVOS.length()
                    Log.runtime(
                        TAG, "芝麻信用💳[待加入任务]#开始处理(" + waitJoinTaskVOS.length() + "个)"
                    )
                    val results: IntArray = joinAndFinishSesameTaskWithResult(waitJoinTaskVOS)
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
                val results: IntArray = joinAndFinishSesameTaskWithResult(toCompleteVOS)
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
    private suspend fun handleSmallGoals() {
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
    private suspend fun handleSplitActivity() {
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
    private fun doSesameZmlCheckIn() {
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

    private fun doSesameAlchemyNextDayAward() = CoroutineUtils.run {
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
    private suspend fun collectSesame(withOneClick: Boolean): Unit = CoroutineUtils.run {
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
    private fun handlePointTreasureBox(): Boolean {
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
    private suspend fun processTask(
        task: JSONObject,
        seenAdBizIds: MutableSet<String> = HashSet()
    ): Unit = CoroutineUtils.run {
        val taskConfigInfo = task.optJSONObject("taskConfigInfo")
            ?: task.optJSONObject("simpleTaskConfig")
            ?: task.optJSONObject("taskConfig")
            ?: return@run
        val adExtMap = task.optJSONObject("lightsAdExtMap") ?: taskConfigInfo.optJSONObject("lightsAdExtMap")
        if (adExtMap != null) {
            completeMemberAdTaskItem(task, seenAdBizIds)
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
            val taskList = collectMemberAvailableTasks(jsonObject)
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
     * 黄金票任务入口 (整合签到和提取)
     * @param doSignIn 是否执行签到
     * @param doConsume 是否执行提取
     */
    private fun doGoldTicketTask(doSignIn: Boolean, doConsume: Boolean) {
        try {
            // 1. 获取首页数据 (签到需要)
            var homeResult: JSONObject? = null
            if (doSignIn) {
                val homeRes = AntMemberRpcCall.queryWelfareHome()
                if (homeRes != null) {
                    val homeJson = JSONObject(homeRes)
                    if (ResChecker.checkRes(TAG, homeJson)) {
                        homeResult = homeJson.optJSONObject("result")
                    }
                }
            }

            // 2. 执行签到、任务大奖与猜涨跌
            if (doSignIn && homeResult != null) {
                doGoldTicketSignIn(homeResult)
                val taskModule = homeResult.optJSONObject("taskModule")
                if (taskModule?.optBoolean("canTriggerBigPrize") == true) {
                    val bigRaw = AntMemberRpcCall.goldTicketTriggerBigPrize()
                    val bigJo = runCatching { JSONObject(bigRaw) }.getOrNull()
                    if (bigJo != null && ResChecker.checkRes(TAG, bigJo)) {
                        val amount = bigJo.optJSONObject("result")?.optJSONObject("bigPrizeInfo")?.optString("amount").orEmpty()
                        Log.other("黄金票🎫[任务大奖领取成功]${if (amount.isNotEmpty()) "#${amount}元" else ""}")
                    } else {
                        Log.error(TAG, "黄金票🎫[任务大奖领取失败]: $bigRaw")
                    }
                }
            }
            if (doSignIn && enableGoldTicketGuess?.value == true) {
                doGoldTicketGuess()
            }

            // 3. 执行提取 (提取功能独立，总是需要调用 queryConsumeHome 获取最新余额)
            if (doConsume) {
                doGoldTicketConsume()
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, e)
        }
    }

    /**
     * 黄金票猜涨跌：领昨日猜中奖励 + 按策略提交当日竞猜
     */
    private fun doGoldTicketGuess() {
        val symbol = "1A0001.SH"
        val strategy = goldTicketGuessStrategy?.value ?: 0
        try {
            val queryRaw = AntMemberRpcCall.queryGoldTicketGuess(symbol, null)
            if (queryRaw.isEmpty()) return
            val queryJo = JSONObject(queryRaw)
            val result = queryJo.optJSONObject("result")
            if (result != null && result.opt("isAdmitGoldTickets") == false) {
                Log.runtime(TAG, "黄金票猜涨跌：当前账号暂未开放参与资格")
                return
            }
            if (!ResChecker.checkRes(TAG, queryJo) || result == null || result.opt("success") == false) {
                return
            }

            val reward = result.optJSONObject("reward")
            if (result.optBoolean("isShowReward") && result.optBoolean("rewardSuc") &&
                reward?.optString("guessCorrect") == "CORRECT" && reward.optString("status") == "INIT"
            ) {
                val chipId = reward.optString("chipId")
                if (chipId.isNotEmpty()) {
                    val claimRaw = AntMemberRpcCall.queryGoldTicketGuess(symbol, chipId)
                    val claimJo = runCatching { JSONObject(claimRaw) }.getOrNull()
                    val claimRes = claimJo?.optJSONObject("result")
                    if (claimJo != null && ResChecker.checkRes(TAG, claimJo) && claimRes != null && claimRes.opt("success") != false) {
                        val rewardDay = reward.optString("rewardDay")
                        Log.other("黄金票🎫[猜中奖励领取]#$rewardDay")
                    } else {
                        Log.error(TAG, "黄金票🎫[猜中奖励领取失败]: $claimRaw")
                    }
                }
            }

            val admission = result.opt("isAdmitGoldTickets") as? Boolean ?: return
            val statuses = result.optJSONArray("guessStatus") ?: return
            var direction = ""
            for (i in 0 until statuses.length()) {
                val statusObj = statuses.optJSONObject(i) ?: continue
                if (!statusObj.optBoolean("status", false)) continue
                val guessDay = statusObj.optString("nextGuessDay").ifBlank { statusObj.optString("ratioGuessDay") }
                if (guessDay.isBlank()) continue
                if (hasFlagToday("antMember::goldTicketGuess::$guessDay")) continue

                if (direction.isBlank()) {
                    direction = when (strategy) {
                        0, 1 -> {
                            val rate = result.optJSONObject("dailyRate")
                            val upCount = rate?.optLong("upGuessCount", -1L) ?: -1L
                            val downCount = rate?.optLong("downGuessCount", -1L) ?: -1L
                            val chooseUp = if (strategy == 1 && upCount >= 0 && downCount >= 0 && upCount != downCount) {
                                upCount > downCount
                            } else {
                                Random.nextInt(0, 2) == 0
                            }
                            if (chooseUp) "UP" else "DOWN"
                        }
                        2 -> "UP"
                        3 -> "DOWN"
                        else -> "UP"
                    }
                }
                val submitRaw = AntMemberRpcCall.submitGoldTicketGuess(symbol, guessDay, direction, admission)
                val submitJo = runCatching { JSONObject(submitRaw) }.getOrNull()
                val submitRes = submitJo?.optJSONObject("result")
                if (submitJo != null && ResChecker.checkRes(TAG, submitJo) && submitRes?.optBoolean("success") == true) {
                    setFlagToday("antMember::goldTicketGuess::$guessDay")
                    Log.other("黄金票🎫[猜涨跌]#$guessDay 选择${if (direction == "UP") "涨" else "跌"}")
                } else {
                    Log.error(TAG, "黄金票🎫[猜涨跌提交失败][$guessDay]: $submitRaw")
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "doGoldTicketGuess err:", t)
        }
    }

    /**
     * 黄金票签到逻辑 (使用新接口 welfareCenterTrigger)
     */
    private fun doGoldTicketSignIn(homeResult: JSONObject) {
        try {
            val signObj = homeResult.optJSONObject("sign")
            if (signObj != null) {
                val todayHasSigned = signObj.optBoolean("todayHasSigned", false)
                if (todayHasSigned) {
//                    Log.runtime("黄金票🎫[今日已签到]")
                } else {
                    Log.runtime("黄金票🎫[准备签到]")
                    // 调用新接口进行签到
                    val signRes = AntMemberRpcCall.welfareCenterTrigger("SIGN")
                    val signJson = JSONObject(signRes)

                    if (ResChecker.checkRes(TAG, signJson)) {
                        val signResult = signJson.optJSONObject("result")
                        var amount = ""
                        if (signResult != null && signResult.has("prize")) {
                            amount = signResult.getJSONObject("prize").optString("amount")
                        }
                        Log.other("黄金票🎫[签到成功]#获得: $amount")
                    }
                }
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, e)
        }
    }

    /**
     * 黄金票提取逻辑 (使用新接口 queryConsumeHome 和 submitConsume)
     */
    private fun doGoldTicketConsume() {
        try {
            // 1. 调用新接口 queryConsumeHome 获取最新的资产信息
            val queryRes = AntMemberRpcCall.queryConsumeHome() ?: return
            val queryJson = JSONObject(queryRes)
            if (!ResChecker.checkRes(TAG, queryJson)) return

            val result = queryJson.optJSONObject("result") ?: return

            // 2. 获取余额
            val assetInfo = result.optJSONObject("assetInfo") ?: return

            val availableAmount = assetInfo.optInt("availableAmount", 0)

            // 3. 计算提取数量 (整百提取逻辑)
            val extractAmount = (availableAmount / 100) * 100

            if (extractAmount < 100) {
                // 余额不足是常态，每日只提示一次，避免每轮重复打印
                if (!hasFlagToday("GoldTicket_LowBalance_Logged")) {
                    Log.runtime("黄金票🎫[余额不足] 当前: $availableAmount，最低需100")
                    setFlagToday("GoldTicket_LowBalance_Logged")
                }
                return
            }

            // 4. 获取必要参数 productId 和 bonusAmount
            var productId = ""
            val product = result.optJSONObject("product")
            if (product != null) {
                productId = product.optString("productId")
            } else if (result.has("productList") && result.optJSONArray("productList") != null && (result.optJSONArray(
                    "productList"
                )?.length() ?: 0) > 0
            ) {
                productId = result.optJSONArray("productList")?.optJSONObject(0)?.optString("productId") ?: ""
            }

            if (productId.isEmpty()) {
                Log.error("黄金票🎫[提取异常] 未找到有效的基金ID")
                return
            }

            var bonusAmount = 0
            val bonusInfo = result.optJSONObject("bonusInfo")
            if (bonusInfo != null) {
                bonusAmount = bonusInfo.optInt("bonusAmount", 0)
            }

            // 5. 提交提取
            Log.runtime("黄金票🎫[开始提取] 计划: $extractAmount 份 (持有: $availableAmount)")
            val submitRes = AntMemberRpcCall.submitConsume(extractAmount, productId, bonusAmount)

            if (submitRes != null) {
                val submitJson = JSONObject(submitRes)
                if (ResChecker.checkRes(TAG, submitJson)) {
                    val submitResult = submitJson.optJSONObject("result")
                    val writeOffNo = if (submitResult != null) submitResult.optString("writeOffNo") else ""

                    if (writeOffNo.isNotEmpty()) {
                        val resultRaw = AntMemberRpcCall.queryConsumeResult(writeOffNo)
                        val resultJo = runCatching { JSONObject(resultRaw) }.getOrNull()
                        val state = resultJo?.optJSONObject("result")?.optString("status").orEmpty()
                        Log.other("黄金票🎫[提取已受理]#消耗: $extractAmount 份${if (state.isNotEmpty()) " ($state)" else ""}")
                    } else {
                        Log.error("黄金票🎫[提取失败] 未返回核销码")
                    }
                }
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, e)
        }
    }

    private suspend fun enableGameCenter() {
        try {
            // 1. 查询签到状态并尝试签到
            try {
                val resp = AntMemberRpcCall.querySignInBall()
                val root = JSONObject(resp)
                if (!ResChecker.checkRes(TAG, root)) {
                    val msg = root.optString("errorMsg", root.optString("resultView", resp))
                    Log.error("$TAG.enableGameCenter.signIn", "游戏中心🎮[签到查询失败]#$msg")
                } else {
                    val data = root.optJSONObject("data")

                    // data 为空代表今日已签到，仅跳过签到步骤，继续执行后续任务/领豆/抽奖
                    if (data == null || data.length() == 0) {
                        Log.runtime("$TAG.enableGameCenter.signIn", "游戏中心🎮[今日已签到](data为空)")
                    } else {
                        val signModule = data.optJSONObject("signInBallModule")
                        val signed = signModule != null && signModule.optBoolean("signInStatus", false)
                        if (!signed) {
                            val signResp = AntMemberRpcCall.continueSignIn()
                            delay(300)
                            val signJo = JSONObject(signResp)
                            if (!ResChecker.checkRes(TAG, signJo)) {
                                val msg = signJo.optString(
                                    "errorMsg", signJo.optString("resultView", signResp)
                                )
                                Log.error("$TAG.enableGameCenter.signIn", "游戏中心🎮[签到失败]#$msg")
                            } else {
                                val signData = signJo.optJSONObject("data")
                                var title = ""
                                var desc = ""
                                var type = ""
                                if (signData != null) {
                                    val toast = signData.optJSONObject("autoSignInToastModule")
                                    if (toast != null) {
                                        title = toast.optString("title", "")
                                        desc = toast.optString("desc", "")
                                        type = toast.optString("type", "")
                                    }
                                }
                                val toastSuccess = "SUCCESS".equals(type, ignoreCase = true) && !title.contains("失败") && !desc.contains("失败")
                                if (toastSuccess) {
                                    val sb = StringBuilder()
                                    sb.append("游戏中心🎮[每日签到成功]")
                                    if (title.isNotEmpty()) {
                                        sb.append("#").append(title)
                                    }
                                    if (desc.isNotEmpty()) {
                                        sb.append("#").append(desc)
                                    }
                                    Log.other(sb.toString())
                                } else {
                                    val sb = StringBuilder()
                                    if (title.isNotEmpty()) {
                                        sb.append(title)
                                    }
                                    if (desc.isNotEmpty()) {
                                        if (sb.isNotEmpty()) sb.append(" ")
                                        sb.append(desc)
                                    }
                                    Log.error(
                                        "$TAG.enableGameCenter.signIn", "游戏中心🎮[签到失败]#" + (if (sb.isNotEmpty()) sb.toString() else signResp)
                                    )
                                }
                            }
                        }
                    }
                }
            } catch (th: Throwable) {
                Log.printStackTrace(TAG, "enableGameCenter.signIn err:", th)
            }

            // 2. 查询任务列表,完成平台任务
            try {
                val resp = AntMemberRpcCall.queryGameCenterTaskList()
                val root = JSONObject(resp)
                if (!ResChecker.checkRes(TAG, root)) {
                    val msg = root.optString("errorMsg", root.optString("resultView", resp))
                    Log.error("$TAG.enableGameCenter.tasks", "游戏中心🎮[任务列表查询失败]#$msg")
                } else {
                    val data = root.optJSONObject("data")
                    if (data != null) {
                        val platformTaskModule = data.optJSONObject("platformTaskModule")
                        if (platformTaskModule != null) {
                            val platformTaskList = platformTaskModule.optJSONArray("platformTaskList")
                            if (platformTaskList != null && platformTaskList.length() > 0) {
                                var total = 0
                                var finished = 0
                                var failed = 0
                                var lastFailedTaskId = ""
                                var lastFailedCount = 0

                                for (i in 0..<platformTaskList.length()) {
                                    val task = platformTaskList.optJSONObject(i) ?: continue

                                    val taskId = task.optString("taskId")
                                    val status = task.optString("taskStatus")

                                    if (taskId.isEmpty()) continue
                                    if ("NOT_DONE" != status && "SIGNUP_COMPLETE" != status) {
                                        continue
                                    }

                                    // 如果是上次失败的任务,计数加1
                                    if (taskId == lastFailedTaskId) {
                                        lastFailedCount++
                                        if (lastFailedCount >= 2) {
                                            Log.runtime(
                                                "$TAG.enableGameCenter.tasks", "游戏中心🎮任务[" + task.optString("title") + "]连续失败2次,跳过"
                                            )
                                            continue
                                        }
                                    } else {
                                        // 新任务,重置计数
                                        lastFailedTaskId = taskId
                                        lastFailedCount = 0
                                    }

                                    total++
                                    val title = task.optString("title")
                                    val subTitle = task.optString("subTitle")
                                    val needSignUp = task.optBoolean("needSignUp", false)
                                    val pointAmount = task.optInt("pointAmount", 0)

                                    try {
                                        // needSignUp 为 true 且是首次状态 NOT_DONE:先报名
                                        if (needSignUp && "NOT_DONE" == status) {
                                            val signUpResp = AntMemberRpcCall.doTaskSignup(taskId)
                                            delay(300)
                                            val signUpJo = JSONObject(signUpResp)
                                            if (!ResChecker.checkRes(TAG, signUpJo)) {
                                                val msg = signUpJo.optString(
                                                    "errorMsg", signUpJo.optString("resultView", signUpResp)
                                                )
                                                Log.error(
                                                    "$TAG.enableGameCenter.tasks", "游戏中心🎮任务[$title]报名失败#$msg"
                                                )
                                                failed++
                                                continue
                                            }
                                        }

                                        // 完成任务
                                        val doResp = AntMemberRpcCall.doTaskSend(taskId)
                                        delay(300)
                                        val doJo = JSONObject(doResp)

                                        if (ResChecker.checkRes(TAG, doJo)) {
                                            // 检查返回的任务状态
                                            val doData = doJo.optJSONObject("data")
                                            val resultStatus = if (doData != null) doData.optString(
                                                "taskStatus", ""
                                            ) else ""

                                            if ("SIGNUP_COMPLETE" == resultStatus || "NOT_DONE" == resultStatus) {
                                                // 状态未变更,记为失败
                                                Log.error(
                                                    "$TAG.enableGameCenter.tasks", "游戏中心🎮任务[$title]状态未变更,可能无法完成"
                                                )
                                                failed++
                                            } else {
                                                // 真正完成,重置失败计数
                                                Log.other(
                                                    "游戏中心🎮任务[" + (subTitle.ifEmpty { title }) + "]#完成,奖励" + pointAmount + "玩乐豆" + (if (needSignUp) "(签到任务)" else "")
                                                )
                                                finished++
                                                lastFailedTaskId = ""
                                                lastFailedCount = 0
                                            }
                                        } else {
                                            val msg = doJo.optString(
                                                "errorMsg", doJo.optString("resultView", doResp)
                                            )
                                            Log.error(
                                                "$TAG.enableGameCenter.tasks", "游戏中心🎮任务[$title]完成失败#$msg"
                                            )
                                            failed++
                                        }
                                    } catch (e: Throwable) {
                                        Log.printStackTrace("$TAG.enableGameCenter.tasks.doTask", e)
                                        failed++
                                    }
                                }

                                if (total > 0) {
                                    Log.runtime(
                                        "$TAG.enableGameCenter.tasks", "游戏中心🎮[平台任务处理完成]#待做:$total 完成:$finished 失败:$failed"
                                    )
                                } else {
                                    Log.runtime(
                                        "$TAG.enableGameCenter.tasks", "游戏中心🎮[无待处理的平台任务]"
                                    )
                                }
                            } else {
                                Log.runtime("$TAG.enableGameCenter.tasks", "游戏中心🎮[平台任务列表为空]")
                            }
                        }
                    }
                }
            } catch (th: Throwable) {
                Log.printStackTrace(TAG, "enableGameCenter.tasks err:", th)
            }

            // 3. 查询待收乐豆并使用一键收取接口
            try {
                val resp = AntMemberRpcCall.queryPointBallList()
                val root = JSONObject(resp)
                if (!ResChecker.checkRes(TAG, root)) {
                    val msg = root.optString("errorMsg", root.optString("resultView", resp))
                    Log.error("$TAG.enableGameCenter.point", "游戏中心🎮[查询待收乐豆失败]#$msg")
                } else {
                    val data = root.optJSONObject("data")
                    val pointBallList = data?.optJSONArray("pointBallList")
                    if (pointBallList == null || pointBallList.length() == 0) {
                        Log.runtime("$TAG.enableGameCenter.point", "游戏中心🎮[暂无可领取乐豆]")
                    } else {
                        val batchResp = AntMemberRpcCall.batchReceivePointBall()
                        delay(300)
                        val batchJo = JSONObject(batchResp)
                        if (ResChecker.checkRes(TAG, batchJo)) {
                            val batchData = batchJo.optJSONObject("data")
                            val receiveAmount = batchData?.optInt("receiveAmount", 0) ?: 0
                            val totalAmount = batchData?.optInt("totalAmount", receiveAmount) ?: receiveAmount
                            if (receiveAmount > 0) {
                                Log.other("游戏中心🎮[一键领取乐豆成功]#本次领取" + receiveAmount + " | 当前累计" + totalAmount + "玩乐豆")
                            } else {
                                Log.runtime("$TAG.enableGameCenter.point", "游戏中心🎮[暂无可领取乐豆]")
                            }
                        } else {
                            val msg = batchJo.optString(
                                "errorMsg", batchJo.optString("resultView", batchResp)
                            )
                            Log.error(
                                "$TAG.enableGameCenter.point", "游戏中心🎮[一键领取乐豆失败]#$msg"
                            )
                        }
                    }
                }
            } catch (th: Throwable) {
                Log.printStackTrace(TAG, "enableGameCenter.point err:", th)
            }

            // 4. 游戏中心金币抽奖
            try {
                val resp = AntMemberRpcCall.queryGameCenterHomePage()
                val root = JSONObject(resp)
                if (!ResChecker.checkRes(TAG, root)) {
                    val msg = root.optString("errorMsg", root.optString("resultView", resp))
                    Log.error("$TAG.enableGameCenter.draw", "游戏中心🎮[金币抽奖主页查询失败]#$msg")
                } else {
                    val data = root.optJSONObject("data")
                    val drawGoldCoinModule = data?.optJSONObject("drawGoldCoinModuleVO")
                    if (drawGoldCoinModule != null) {
                        val status = drawGoldCoinModule.optString("status")
                        if ("DRAWN".equals(status, ignoreCase = true)) {
                            Log.runtime("$TAG.enableGameCenter.draw", "游戏中心🎮[金币抽奖今日已抽过]")
                        } else {
                            val drawResp = AntMemberRpcCall.drawGold()
                            delay(300)
                            val drawJo = JSONObject(drawResp)
                            if (ResChecker.checkRes(TAG, drawJo)) {
                                val drawData = drawJo.optJSONObject("data")
                                val popupInfo = drawData?.optJSONObject("popupInfoVO")
                                val mainTitle = popupInfo?.optString("mainTitle")
                                if (!mainTitle.isNullOrEmpty()) {
                                    Log.other("游戏中心🎮[金币抽奖成功]#$mainTitle")
                                } else {
                                    Log.other("游戏中心🎮[金币抽奖成功]#未返回具体奖励描述")
                                }
                            } else {
                                val msg = drawJo.optString("errorMsg", drawJo.optString("resultView", drawResp))
                                Log.error("$TAG.enableGameCenter.draw", "游戏中心🎮[金币抽奖失败]#$msg")
                            }
                        }
                    } else {
                        Log.error("$TAG.enableGameCenter.draw", "游戏中心🎮[获取金币抽奖模块失败]")
                    }
                }
            } catch (th: Throwable) {
                Log.printStackTrace(TAG, "enableGameCenter.draw err:", th)
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, t)
        }
    }

    private fun beanSignIn() {
        try {
            try {
                val signInProcessStr = AntMemberRpcCall.querySignInProcess("AP16242232", "INS_BLUE_BEAN_SIGN")

                var jo = JSONObject(signInProcessStr)
                if (!ResChecker.checkRes(TAG, jo)) {
                    Log.runtime(jo.toString())
                    return
                }

                if (jo.getJSONObject("result").getBoolean("canPush")) {
                    val signInTriggerStr = AntMemberRpcCall.signInTrigger("AP16242232", "INS_BLUE_BEAN_SIGN")

                    jo = JSONObject(signInTriggerStr)
                    if (ResChecker.checkRes(TAG, jo)) {
                        val prizeName = jo.getJSONObject("result").getJSONArray("prizeSendOrderDTOList").getJSONObject(0).getString("prizeName")
                        Log.runtime(TAG, "安心豆🫘[$prizeName]")
                    } else {
                        Log.runtime(jo.toString())
                    }
                }
            } catch (e: NullPointerException) {
                Log.printStackTrace(TAG, "安心豆🫘[RPC桥接失败]#可能是RpcBridge未初始化", e)
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "beanSignIn err:", t)
        }
        // V2: 过滤有效权益
        try {
            val filterResp = AntMemberRpcCall.filterValidBizProperty()
            val filterJo = JSONObject(filterResp)
            if (ResChecker.checkRes(TAG, filterJo)) {
                val validCount = filterJo.optJSONArray("validBizPropertyList")?.length() ?: 0
                Log.runtime(TAG, "安心豆🫘V2有效权益[$validCount]个")
            }
        } catch (_: Exception) {}
    }

    // 安心豆浏览任务订单缓存（进程内 store）
    private val beanBrowseOrders = mutableMapOf<String, String>()

    /**
     * 安心豆浏览任务 V2: 报名(signup) → 发奖(send) → 回查(sendPrizeSendOrderList)
     * 对齐   processBeanBrowseTask 三阶段流程
     */
    private fun processBeanBrowseTask(task: JSONObject) {
        try {
            val taskProcessStatus = task.optString("taskProcessStatus", "")
            task.optString("taskMainType", "")
            task.optString("taskType", "")
            val appletId = task.optString("appletId", "")
            val center = task.optString("taskCenterId", "")
            val orderKey = "$appletId|$center"
            var orderId = beanBrowseOrders[orderKey].orEmpty()

            // 阶段 1: 未报名 → signup
            if (taskProcessStatus == "NONE_SIGNUP" && orderId.isEmpty()) {
                val signupStr = AntMemberRpcCall.beanTaskTrigger(appletId, "AXD_TAK_LIST", center, "signup")
                val signupJo = JSONObject(signupStr)
                if (!ResChecker.checkRes(TAG, signupJo)) return
                orderId = signupJo.optJSONObject("result")?.optString("taskOrderId", "").orEmpty()
                if (orderId.isEmpty()) {
                    Log.error(TAG, "安心豆🫘浏览报名未返回订单:$signupStr")
                    return
                }
                beanBrowseOrders[orderKey] = orderId
                Log.runtime(TAG, "安心豆🫘浏览报名[$orderKey]成功")
            }

            // 阶段 2: send 发奖
            val sentStr = AntMemberRpcCall.beanTaskTrigger(appletId, "AXD_TAK_LIST", center, "send")
            val sentJo = JSONObject(sentStr)
            val accepted = ResChecker.checkRes(TAG, sentJo)
            if (!accepted) return
            val returnedOrder = sentJo.optJSONObject("result")?.optString("taskOrderId", "").orEmpty()
            if (returnedOrder.isNotEmpty()) {
                orderId = returnedOrder
                beanBrowseOrders[orderKey] = orderId
            }

            // 阶段 3: 回查 — 用 beanTaskCenterConsult 查 sendPrizeSendOrderList
            val consultStr = AntMemberRpcCall.beanTaskCenterConsult(center, "AXD_TAK_LIST")
            val consultJo = JSONObject(consultStr)
            if (ResChecker.checkRes(TAG, consultJo)) {
                val data = consultJo.optJSONObject("result")?.optJSONObject("data") ?: JSONObject()
                val awards = data.optJSONArray("sendPrizeSendOrderList") ?: JSONArray()
                for (i in 0 until awards.length()) {
                    val award = awards.optJSONObject(i) ?: continue
                    val extInfo = award.optJSONObject("extInfo") ?: continue
                    val extOrderId = extInfo.optString("TASK_ORDER_ID", "")
                    val sendStatus = award.optString("sendStatus", "")
                    if (extOrderId == orderId && sendStatus == "SUCCESS") {
                        // 发奖已确认 → 从缓存移除
                        beanBrowseOrders.remove(orderKey)
                        Log.runtime(TAG, "安心豆🫘浏览发奖已确认[$orderId]")
                        return
                    }
                }
                // 未查到发奖，保留在缓存等下次重试
                Log.runtime(TAG, "安心豆🫘浏览发奖待确认[$orderId]")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "安心豆浏览任务推进失败:", t)
        }
    }

    /**
     * 遍历安心豆任务中心，对浏览类型任务执行 processBeanBrowseTask
     */
    private fun processAllBeanBrowseTasks() {
        try {
            // 先查任务中心（简化版，不传 taskCenterId 让服务端返回默认）
            val consultStr = AntMemberRpcCall.beanTaskCenterConsult("", "AXD_TAK_LIST")
            val consultJo = JSONObject(consultStr)
            if (!ResChecker.checkRes(TAG, consultJo)) return
            val data = consultJo.optJSONObject("result")?.optJSONObject("data") ?: JSONObject()
            val pendingList = data.optJSONArray("taskDetailList") ?: JSONArray()
            for (i in 0 until pendingList.length()) {
                val task = pendingList.optJSONObject(i) ?: continue
                val taskType = task.optString("taskType", "")
                val taskMainType = task.optString("taskMainType", "")
                // 浏览类任务特征: taskMainType=BROWSE 或 taskType 含 browse
                if (taskMainType == "BROWSE" || taskType.lowercase().contains("browse")) {
                    processBeanBrowseTask(task)
                }
            }
            // 遍历已发奖但可能还没确认的缓存订单
            beanBrowseOrders.entries.toList().forEach { (orderKey, _) ->
                val (appletId, center) = orderKey.split("|", limit = 2)
                if (appletId.isNotEmpty() && center.isNotEmpty()) {
                    // 用 send 触发一次，让服务端走确认流程
                    val sentStr = AntMemberRpcCall.beanTaskTrigger(appletId, "AXD_TAK_LIST", center, "send")
                    val sentJo = JSONObject(sentStr)
                    if (ResChecker.checkRes(TAG, sentJo)) {
                        Log.runtime(TAG, "安心豆🫘浏览重试发奖[$orderKey]")
                    }
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "processAllBeanBrowseTasks err:", t)
        }
    }

    /** 按服务端字段解析浮球广告任务类型 */
    private fun resolveFloatingBallAdType(
        rootJo: JSONObject,
        dataJo: JSONObject?,
        activeTaskInfo: JSONObject?
    ): String {
        val explicit = sequenceOf(
            activeTaskInfo?.optString("adType"),
            activeTaskInfo?.optString("adTaskType"),
            dataJo?.optString("adType"),
            dataJo?.optString("adTaskType"),
            rootJo.optString("adType"),
            rootJo.optString("adTaskType")
        ).firstOrNull { !it.isNullOrBlank() }
        if (!explicit.isNullOrBlank()) return explicit
        val playType = (dataJo?.optString("playType").orEmpty()).ifEmpty { rootJo.optString("playType") }
        return when (playType.lowercase()) {
            "treasure" -> "AD_MIXED_TASK"
            "video" -> "AD_VIDEO_TASK"
            else -> if (dataJo?.optBoolean("openGuessPrice", false) == true ||
                rootJo.optBoolean("openGuessPrice", false)
            ) {
                "AD_MIXED_TASK"
            } else {
                "AD_VIDEO_TASK"
            }
        }
    }

    /**
     * 签到浮窗 V2: 查询并触发签到浮窗（区分 video 与 treasure，避免视频浮球落入宝箱分支触发 PARAM_ILLEGAL）
     */
    private suspend fun doSignFloatingBall() = CoroutineUtils.run {
        try {
            if (hasFlagToday(StatusFlags.FLAG_ANTMEMBER_MEMBER_FLOATING_BALL_FAILED_TODAY)) {
                Log.runtime(TAG, "会员浮球今日已停止请求")
                return@run
            }
            val ballObjects = mutableListOf<JSONObject>()
            val seenBallKeys = HashSet<String>()
            fun collectBallCandidate(candidate: JSONObject?) {
                if (candidate == null) return
                val data = candidate.optJSONObject("data")
                val effective = if (data != null && (data.has("currentTaskInfo") || data.has("playType") || data.has("bizNo"))) data else candidate
                val cur = effective.optJSONObject("currentTaskInfo")
                val nxt = effective.optJSONObject("nextTaskInfo")
                val vid = effective.optJSONObject("currentVideoTaskInfo") ?: effective.optJSONObject("videoTaskInfo")
                val key = sequenceOf(
                    cur?.optString("bizNo"),
                    vid?.optString("bizNo"),
                    effective.optString("bizNo"),
                    candidate.optString("bizNo"),
                    nxt?.optString("bizNo")
                ).firstOrNull { !it.isNullOrBlank() }.orEmpty()
                if (key.isNotEmpty() && seenBallKeys.add(key)) {
                    ballObjects.add(candidate)
                }
            }

            val resp = AntMemberRpcCall.querySignFloatingBall()
            val jo = runCatching { JSONObject(resp) }.getOrNull()
            val isRateLimited = jo?.optInt("error", 0) == 1009 ||
                resp.contains("1009") || resp.contains("人气太旺")
            if (isRateLimited) {
                Log.runtime(TAG, "会员浮球查询触发限流，跳过后续金刚位请求")
                return@run
            }
            if (jo != null && ResChecker.checkRes(TAG, jo)) {
                collectBallCandidate(jo)
            }
            // 补充查询金刚位浮球列表，确保同时存在“开宝箱”与“看视频”时两者都能被发现
            val vajraRaw = AntMemberRpcCall.queryEarnPointVajraPositionInfo()
            val vajraJo = runCatching { JSONObject(vajraRaw) }.getOrNull()
            if (vajraJo != null && ResChecker.checkRes(TAG, vajraJo)) {
                val infoList = vajraJo.optJSONArray("infoList")
                if (infoList != null) {
                    for (i in 0 until infoList.length()) {
                        val ballInfo = infoList.optJSONObject(i)?.optJSONObject("floatingBallInfo") ?: continue
                        collectBallCandidate(ballInfo)
                    }
                }
            }
            if (ballObjects.isEmpty()) {
                if (jo != null && !ResChecker.checkRes(TAG, jo)) {
                    setFlagToday(StatusFlags.FLAG_ANTMEMBER_MEMBER_FLOATING_BALL_FAILED_TODAY)
                }
                return@run
            }
            for (ball in ballObjects) {
                delay(500)
                processSingleFloatingBall(ball)
            }
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            Log.printStackTrace(TAG, "doSignFloatingBall err:", t)
        }
    }

    private suspend fun processSingleFloatingBall(jo: JSONObject) {
        if (jo.optBoolean("allTaskCompleted", false)) return
        val data = jo.optJSONObject("data")
        if (data?.optBoolean("allTaskCompleted", false) == true) return

        val currentTaskInfo = data?.optJSONObject("currentTaskInfo") ?: jo.optJSONObject("currentTaskInfo")
        val nextTaskInfo = data?.optJSONObject("nextTaskInfo") ?: jo.optJSONObject("nextTaskInfo")
        val currentVideoTaskInfo = data?.optJSONObject("currentVideoTaskInfo")
            ?: jo.optJSONObject("currentVideoTaskInfo")
            ?: data?.optJSONObject("videoTaskInfo")
            ?: jo.optJSONObject("videoTaskInfo")
        val playType = (data?.optString("playType").orEmpty()).ifEmpty { jo.optString("playType") }
        val topTaskType = (data?.optString("taskType").orEmpty()).ifEmpty { jo.optString("taskType") }

        val finishedStates = setOf("SUCCESS", "FINISHED", "RECEIVED")
        val inProgressStates = setOf("PROCESSING", "RUNNING", "IN_PROGRESS", "PENDING", "WAITING", "WAIT_COMPLETE")

        val isVideoBall = playType.equals("video", ignoreCase = true) ||
            topTaskType.equals("AD_VIDEO_TASK", ignoreCase = true) ||
            (currentVideoTaskInfo != null && !playType.equals("treasure", ignoreCase = true))

        if (isVideoBall) {
            val videoEndDt = currentVideoTaskInfo?.optLong("endDt", 0L) ?: 0L
            if (videoEndDt > System.currentTimeMillis()) {
                Log.runtime(TAG, "会员视频浮球倒计时未结束，跳过提前触发")
                return
            }
            var currentBizNo = sequenceOf(
                currentVideoTaskInfo?.optString("bizNo"),
                currentTaskInfo?.optString("bizNo"),
                jo.optString("bizNo"),
                data?.optString("bizNo")
            ).firstOrNull { !it.isNullOrBlank() }.orEmpty()
            val visitedBizNos = HashSet<String>()
            for (round in 1..20) {
                if (currentBizNo.isEmpty() || !visitedBizNos.add(currentBizNo)) break
                val adRaw = AntMemberRpcCall.querySignFloatingBallAdTask(currentBizNo, "AD_VIDEO_TASK")
                val adJo = runCatching { JSONObject(adRaw) }.getOrNull() ?: break
                if (!ResChecker.checkRes(TAG, adJo)) break
                if (adJo.optBoolean("allTaskCompleted", false)) {
                    Log.runtime(TAG, "会员视频浮球任务今日已全部完成")
                    break
                }

                val adTask = adJo.optJSONObject("adTask")
                val adExt = adTask?.optJSONObject("lightsAdExtMap")
                val extInfo = adTask?.optJSONObject("extInfo")
                val adBizId = sequenceOf(
                    extInfo?.optString("ad_biz_id"),
                    adExt?.optString("bizId"),
                    adTask?.optString("adBizId")
                ).firstOrNull { !it.isNullOrBlank() }.orEmpty()

                val subTaskInfo = adJo.optJSONObject("videoTaskInfo")
                    ?: adJo.optJSONObject("currentVideoTaskInfo")
                    ?: adJo.optJSONObject("taskInfo")
                    ?: adJo.optJSONObject("currentTaskInfo")
                    ?: adJo.optJSONObject("nextTaskInfo")
                val subBizNo = subTaskInfo?.optString("bizNo").orEmpty()
                val subStatus = subTaskInfo?.optString("taskStatus").orEmpty().uppercase()

                if (adBizId.isNotEmpty() && adExt != null) {
                    val adId = sequenceOf(extInfo?.optString("AD_ID"), adExt.optString("adId"))
                        .firstOrNull { !it.isNullOrBlank() }.orEmpty()
                    val awardNum = adTask.optInt("awardNum", 8)
                    val spaceCode = adExt.optString("spaceCode").ifEmpty { "ant_member_xlight_task" }
                    val applyRaw = AntMemberRpcCall.applyAdTask(
                        adBizId, adBizId, adId, awardNum, adExt, "TASK_WALL", "", spaceCode
                    )
                    val applyJo = runCatching { JSONObject(applyRaw) }.getOrNull()
                    if (applyJo == null || !ResChecker.checkRes(TAG, applyJo)) break
                    delay(16000)
                    tryCompleteXlightInteraction(adExt)
                    AntMemberRpcCall.taskFinish(adBizId, true)
                } else if (subStatus in inProgressStates || subStatus in finishedStates || subBizNo.isEmpty()) {
                    // video 浮球下发 videoTaskInfo(PROCESSING) 需客户端激励视频SDK(xlightDirectPlugin)播放，不可直接触发领取
                    Log.runtime(TAG, "会员视频浮球广告处于${subStatus.ifEmpty { "未就绪" }}状态，跳过直接触发")
                    break
                }

                val triggerBizNo = if (subBizNo.isNotEmpty()) subBizNo else currentBizNo
                val triggerRaw = AntMemberRpcCall.triggerSignFloatingBallByType(triggerBizNo, "AD_VIDEO_TASK")
                val triggerJo = runCatching { JSONObject(triggerRaw) }.getOrNull()
                if (triggerJo == null || !ResChecker.checkRes(TAG, triggerJo)) {
                    Log.error(TAG, "会员视频浮球触发失败(round=$round): $triggerRaw")
                    break
                }
                val curInfo = triggerJo.optJSONObject("currentVideoTaskInfo") ?: triggerJo.optJSONObject("currentTaskInfo")
                val awardNum = curInfo?.optInt("awardNum", 8) ?: 8
                if (curInfo?.optString("taskStatus") == "SUCCESS" || triggerJo.optBoolean("success")) {
                    Log.other("会员视频🎬[第${round}轮领取成功]#${awardNum}积分")
                }
                val nextInfo = triggerJo.optJSONObject("nextVideoTaskInfo") ?: triggerJo.optJSONObject("nextTaskInfo")
                val nextBizNo = nextInfo?.optString("bizNo").orEmpty()
                val nextStatus = nextInfo?.optString("taskStatus").orEmpty().uppercase()
                if (nextBizNo.isNotEmpty() && nextStatus !in finishedStates) {
                    currentBizNo = nextBizNo
                    delay(1500)
                } else {
                    break
                }
            }
            // video 入口外层也带 MULTIPLE_TIMER_TASK / currentTaskInfo，不能继续走宝箱分支
            return
        }

        // 宝箱/多阶段定时浮窗：仅在存在未完成且倒计时已结束的 activeTaskInfo 时触发
        val activeTaskInfo = when {
            currentTaskInfo == null -> nextTaskInfo
            currentTaskInfo.optString("taskStatus").uppercase() in finishedStates &&
                nextTaskInfo != null &&
                nextTaskInfo.optString("taskStatus").uppercase() !in finishedStates -> nextTaskInfo
            else -> currentTaskInfo
        }
        val chestStatus = activeTaskInfo?.optString("taskStatus").orEmpty().uppercase()
        val chestEndDt = activeTaskInfo?.optLong("endDt", 0L) ?: 0L
        if (activeTaskInfo == null || chestStatus in finishedStates) {
            return
        }
        val chestBizNo = sequenceOf(
            activeTaskInfo.optString("bizNo"),
            jo.optString("bizNo"),
            data?.optString("bizNo"),
            data?.optString("templateId")
        ).firstOrNull { !it.isNullOrBlank() }.orEmpty()
        if (chestBizNo.isEmpty()) return
        if (chestEndDt > System.currentTimeMillis()) {
            Log.runtime(TAG, "会员宝箱浮窗倒计时未结束，跳过提前触发")
            return
        }
        val effectiveTaskType = topTaskType.ifEmpty { "MULTIPLE_TIMER_TASK" }
        val chestAdType = resolveFloatingBallAdType(jo, data, activeTaskInfo)
        val triggerResp = AntMemberRpcCall.triggerSignFloatingBallByType(chestBizNo, effectiveTaskType)
        val triggerJo = runCatching { JSONObject(triggerResp) }.getOrNull()
        if (triggerJo != null && ResChecker.checkRes(TAG, triggerJo)) {
            val completedTask = triggerJo.optJSONObject("currentTaskInfo")
            val chestAward = completedTask?.optInt("awardNum", activeTaskInfo.optInt("awardNum", 1))
                ?: activeTaskInfo.optInt("awardNum", 1)
            Log.other("会员积分💎开宝箱✅#${chestAward}积分")
            val visitedChestAdBizIds = HashSet<String>()
            for (chestRound in 1..10) {
                delay(500)
                val adResp = AntMemberRpcCall.querySignFloatingBallAdTask(chestBizNo, chestAdType)
                val adJo = runCatching { JSONObject(adResp) }.getOrNull() ?: break
                if (!ResChecker.checkRes(TAG, adJo)) break
                if (adJo.optBoolean("allTaskCompleted", false)) {
                    Log.runtime(TAG, "会员宝箱浮窗广告任务今日已全部完成")
                    break
                }
                val adTask = adJo.optJSONObject("adTask") ?: break
                val adExt = adTask.optJSONObject("lightsAdExtMap")
                val extInfo = adTask.optJSONObject("extInfo")
                val adBizId = sequenceOf(
                    extInfo?.optString("ad_biz_id"),
                    adExt?.optString("bizId"),
                    adTask.optString("adBizId")
                ).firstOrNull { !it.isNullOrBlank() }.orEmpty()
                if (adBizId.isEmpty() || adExt == null || !visitedChestAdBizIds.add(adBizId)) break
                val adId = sequenceOf(
                    extInfo?.optString("AD_ID"),
                    adExt.optString("adId")
                ).firstOrNull { !it.isNullOrBlank() }.orEmpty()
                val awardNum = adTask.optInt("awardNum", 8)
                val spaceCode = adExt.optString("spaceCode").ifEmpty { "HYBXCJG_REWARD_LIST_20260413155741" }
                val applyRaw = AntMemberRpcCall.applyAdTask(
                    adBizId, adBizId, adId, awardNum, adExt, "TASK_WALL", "", spaceCode
                )
                val applyJo = runCatching { JSONObject(applyRaw) }.getOrNull()
                if (applyJo != null && ResChecker.checkRes(TAG, applyJo)) {
                    delay(16000)
                    tryCompleteXlightInteraction(adExt)
                    val finishRaw = AntMemberRpcCall.taskFinish(adBizId, true)
                    val finishJo = runCatching { JSONObject(finishRaw) }.getOrNull()
                    if (finishJo != null && (finishJo.optBoolean("success") || finishJo.optString("errCode") == "0")) {
                        val rewardAmt = finishJo.optJSONObject("extendInfo")
                            ?.optJSONObject("rewardInfo")?.optString("rewardAmount")
                            ?.ifEmpty { awardNum.toString() } ?: awardNum.toString()
                        Log.other("会员积分💎开宝箱[第${chestRound}轮完成]#${rewardAmt}积分")
                        AntMemberRpcCall.querySingleTaskProcessDetail(adBizId, adId, spaceCode)
                    } else {
                        Log.error(TAG, "会员宝箱任务完成上报失败(round=$chestRound): $finishRaw")
                        break
                    }
                } else {
                    Log.error(TAG, "会员宝箱广告报名失败(round=$chestRound): $applyRaw")
                    break
                }
            }
        } else {
            val resultCode = triggerJo?.optString("resultCode").orEmpty()
            if (resultCode != "PARAM_ILLEGAL") {
                setFlagToday(StatusFlags.FLAG_ANTMEMBER_MEMBER_FLOATING_BALL_FAILED_TODAY)
            }
            Log.error(TAG, "会员浮窗触发失败: $triggerResp")
        }
    }

    /**
     * 尝试通过 XLightRpcCall 拉取广告互动并完成 interaction.finish
     */
    private fun tryCompleteXlightInteraction(adExt: JSONObject?) {
        if (adExt == null) return
        try {
            val diversionSpaceCode = adExt.optString("diversion_space_code")
            if (diversionSpaceCode.isEmpty()) return
            val pageUrl = "https://render.alipay.com/p/yuyan/180020010001256918/rewarded-ad-v2.html?caprMode=sync&spaceCode=$diversionSpaceCode"
            val pageFrom = "ch_url-https://render.alipay.com/p/yuyan/180020380000000023/home-page.html"
            val session = java.util.UUID.randomUUID().toString()
            val xlightRaw = XLightRpcCall.xlightPlugin(pageUrl, pageFrom, session, diversionSpaceCode)
            val xlightJo = runCatching { JSONObject(xlightRaw) }.getOrNull() ?: return
            val playingResult = xlightJo.optJSONObject("resData")?.optJSONObject("playingResult")
                ?: xlightJo.optJSONObject("playingResult") ?: return
            val playingBizId = playingResult.optString("playingBizId")
            if (playingBizId.isEmpty()) return
            val eventInfo = playingResult.optJSONObject("eventRewardDetail")
                ?.optJSONArray("eventRewardInfoList")?.optJSONObject(0)
            if (eventInfo != null) {
                XLightRpcCall.finishTask(playingBizId, eventInfo, "TASK_WALL", "AD_TASK")
            } else {
                AntMemberRpcCall.adTaskInteractionFinish(playingBizId, "browseComponent")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "tryCompleteXlightInteraction err:", t)
        }
    }

    /**
     * 查询游戏中心入口
     */
    private fun doQueryGameEntrance() {
        try {
            val resp = AntMemberRpcCall.queryGameEntranceInfo()
            val jo = JSONObject(resp)
            if (ResChecker.checkRes(TAG, jo)) {
                val hasGame = jo.optJSONObject("data")?.optBoolean("hasGameEntrance", false) ?: false
                if (hasGame) {
                    //Log.runtime(TAG, "会员🎮V2游戏中心入口可用")
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "doQueryGameEntrance err:", t)
        }
    }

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
                if (isTaskInBlacklist(title)) continue
                if (task.optBoolean("shareAssist", false)) continue

                if (bizType == "LIFE_RECORD") {
                    attempts++
                    val recordId = joinSesameTask(templateId, title)
                    if (recordId.isEmpty()) continue

                    reportGameDurationIfNeeded(task, title)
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

                if (isTaskInBlacklist(title)) continue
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
                    reportGameDurationIfNeeded(task, title)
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
    private suspend fun doSesameAlchemy(): Unit = CoroutineUtils.run {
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
            if (isTaskInBlacklist(title) || isTaskInBlacklist(templateId)) {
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

    private suspend fun doZhimaTree(): Unit = CoroutineUtils.run {
        try {
            // 1. 执行首页常规任务 (包括浏览任务和复访任务)，并缓存首页结果与净化值基线
            val homeResult = doHomeTasks()
            val baselineScore = homeResult?.optLong("purificationScore", -1L) ?: -1L

            // 2. 执行常规列表任务 (赚净化值列表)，并缓存广告位结果
            val rentTaskDetailObj = doRentGreenTasks()

            // 3. 循环完成广告位任务 (homeSpaceResultList / spaceResultList)，服务端每次刷新下发新 bizId
            doZhimaTreeAdTasks(homeResult, rentTaskDetailObj, baselineScore)

            // 4. 消耗净化值进行净化
            doPurification()
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, t)
        }
    }

    /**
     * 处理首页返回的任务 (含浏览任务和状态列表任务)
     */
    private suspend fun doHomeTasks(): JSONObject? {
        try {
            val res = AntMemberRpcCall.zhimaTreeHomePage() ?: return null

            val json = JSONObject(res)
            if (ResChecker.checkRes(TAG, json)) {
                val result = json.optJSONObject("extInfo") ?: return null
                val queryResult = result.optJSONObject("zhimaTreeHomePageQueryResult") ?: return null

                // 1. 处理 browseTaskList (如：芝麻树首页每日_浏览任务)
                val browseList = queryResult.optJSONArray("browseTaskList")
                if (browseList != null) {
                    for (i in 0..<browseList.length()) {
                        processSingleTask(browseList.getJSONObject(i), "home.browseTaskList")
                    }
                }

                // 2. 处理 taskStatusList (如：芝麻树复访任务70净化值)
                val statusList = queryResult.optJSONArray("taskStatusList")
                if (statusList != null) {
                    for (i in 0..<statusList.length()) {
                        processSingleTask(statusList.getJSONObject(i), "home.taskStatusList")
                    }
                }
                return queryResult
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, e)
        }
        return null
    }

    /**
     * 处理赚净化值列表任务
     */
    private suspend fun doRentGreenTasks(): JSONObject? {
        try {
            val res = AntMemberRpcCall.queryRentGreenTaskList() ?: return null

            val json = JSONObject(res)
            if (ResChecker.checkRes(TAG, json)) {
                val extInfo = json.optJSONObject("extInfo") ?: return null

                val taskDetailListObj = extInfo.optJSONObject("taskDetailList") ?: return null

                val tasks = taskDetailListObj.optJSONArray("taskDetailList")
                if (tasks != null) {
                    for (i in 0..<tasks.length()) {
                        processSingleTask(tasks.getJSONObject(i), "rent.taskDetailList")
                    }
                }
                return taskDetailListObj
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, e)
        }
        return null
    }

    /**
     * 芝麻树广告浏览任务标识（列表解析结果）
     */
    private data class ZhimaTreeAdTaskRef(
        val title: String,
        val rewardText: String,
        val bizId: String,
        val spaceCode: String,
        val taskType: String,
        val pageFullUrl: String,
        val referToken: String,
        val diversionSpaceCode: String,
        val defaultDurationSeconds: Int
    )

    private enum class ZhimaTreeAdOutcome {
        COMPLETED,
        ALREADY_DONE,
        FAILED_RETRYABLE,
        FAILED_FATAL,
        VIDEO_UNAVAILABLE
    }

    /**
     * 循环执行芝麻树广告位任务（每次刷新返回新 bizId，无剩余次数字段，单轮设上限防止无限运行）
     */
    private suspend fun doZhimaTreeAdTasks(
        initialHomeResult: JSONObject?,
        initialRentTaskDetailObj: JSONObject?,
        baselineScore: Long
    ) {
        val seenBizIds = mutableSetOf<String>()
        var currentRent = initialRentTaskDetailObj
        var currentHome = initialHomeResult
        var completedCount = 0
        var consecutiveFailures = 0
        var videoDisabled = false

        while (completedCount < MAX_ZHIMA_TREE_AD_TASKS_PER_RUN && consecutiveFailures < 2) {
            val candidates = collectZhimaTreeAdRefs(currentRent, currentHome, seenBizIds, videoDisabled)
            val ref = candidates.firstOrNull()
            if (ref == null) {
                break
            }
            seenBizIds.add(ref.bizId)

            val outcome = finishZhimaTreeAdTask(ref)
            when (outcome) {
                ZhimaTreeAdOutcome.COMPLETED -> {
                    completedCount++
                    consecutiveFailures = 0
                }
                ZhimaTreeAdOutcome.ALREADY_DONE -> {
                    consecutiveFailures = 0
                }
                ZhimaTreeAdOutcome.VIDEO_UNAVAILABLE -> {
                    videoDisabled = true
                    continue
                }
                ZhimaTreeAdOutcome.FAILED_RETRYABLE,
                ZhimaTreeAdOutcome.FAILED_FATAL -> {
                    consecutiveFailures++
                }
            }

            if (completedCount >= MAX_ZHIMA_TREE_AD_TASKS_PER_RUN || consecutiveFailures >= 2) {
                break
            }
            delay(1000)
            // 每完成一个任务后刷新赚净化值列表获取新一批 bizId
            currentRent = queryRentTaskDetailObjOrNull()
            currentHome = if (currentRent == null) queryZhimaTreeHomeResultOrNull() else null
        }

        if (completedCount > 0 && baselineScore >= 0) {
            val finalScore = queryZhimaTreeHomeResultOrNull()?.optLong("purificationScore", -1L) ?: -1L
            if (finalScore >= 0) {
                val gained = finalScore - baselineScore
                Log.other("芝麻树🌳[广告任务汇总] 本轮完成${completedCount}次 净化值=$finalScore (${if (gained >= 0) "+$gained" else "$gained"})")
            } else {
                Log.other("芝麻树🌳[广告任务汇总] 本轮完成${completedCount}次")
            }
        }
    }

    private fun queryRentTaskDetailObjOrNull(): JSONObject? = try {
        val res = AntMemberRpcCall.queryRentGreenTaskList() ?: return null
        val json = JSONObject(res)
        if (ResChecker.checkRes(TAG, json)) {
            json.optJSONObject("extInfo")?.optJSONObject("taskDetailList")
        } else {
            null
        }
    } catch (t: Throwable) {
        Log.printStackTrace(TAG, t)
        null
    }

    private fun queryZhimaTreeHomeResultOrNull(): JSONObject? = try {
        val res = AntMemberRpcCall.zhimaTreeHomePage() ?: return null
        val json = JSONObject(res)
        if (ResChecker.checkRes(TAG, json)) {
            json.optJSONObject("extInfo")?.optJSONObject("zhimaTreeHomePageQueryResult")
        } else {
            null
        }
    } catch (t: Throwable) {
        Log.printStackTrace(TAG, t)
        null
    }

    private fun collectZhimaTreeAdRefs(
        rentTaskDetailObj: JSONObject?,
        homeResult: JSONObject?,
        seenBizIds: Set<String>,
        skipVideo: Boolean
    ): List<ZhimaTreeAdTaskRef> {
        val results = mutableListOf<ZhimaTreeAdTaskRef>()
        val localSeen = mutableSetOf<String>()
        fun appendFrom(spaceResultList: JSONArray?) {
            if (spaceResultList == null) return
            for (i in 0..<spaceResultList.length()) {
                val spaceResult = spaceResultList.optJSONObject(i) ?: continue
                val listSpaceCode = spaceResult.optString("spaceCode")
                val spaceObjectList = spaceResult.optJSONArray("spaceObjectList") ?: continue
                for (j in 0..<spaceObjectList.length()) {
                    val spaceObject = spaceObjectList.optJSONObject(j) ?: continue
                    val adTask = extractZhimaTreeAdTaskContent(spaceObject)
                    val ref = buildZhimaTreeAdTaskRef(adTask, listSpaceCode) ?: continue
                    if (skipVideo && ref.taskType == "400000") continue
                    if (ref.bizId in seenBizIds || !localSeen.add(ref.bizId)) continue
                    results.add(ref)
                }
            }
        }
        // 优先使用赚净化值列表的广告位，缺失时回退首页广告位
        appendFrom(rentTaskDetailObj?.optJSONArray("spaceResultList"))
        if (results.isEmpty()) {
            appendFrom(homeResult?.optJSONArray("homeSpaceResultList"))
        }
        // 优先执行耗时更短的 280000 (5s) / 280001 (15s)，其次激励视频 400000 (15s)
        return results.sortedBy {
            when (it.taskType) {
                "280000" -> 0
                "280001" -> 1
                "400000" -> 2
                else -> 3
            }
        }
    }

    /**
     * 取广告位对象内容，content 缺失时用对象本身
     */
    private fun extractZhimaTreeAdTaskContent(spaceObject: JSONObject): JSONObject =
        when (val content = spaceObject.opt("content")) {
            is JSONObject -> content
            is String -> parseJsonObjectOrNull(content) ?: spaceObject
            else -> spaceObject
        }

    /**
     * 解析广告任务的业务号、浏览配置、激励视频参数与奖励文案，关键字段缺失时返回 null
     */
    private fun buildZhimaTreeAdTaskRef(adTask: JSONObject, listSpaceCode: String): ZhimaTreeAdTaskRef? {
        val logExtMap = adTask.optJSONObject("logExtMap")
        val schemaJson = parseJsonObjectOrNull(adTask.optString("schemaJson"))
        val clickThroughUrl = adTask.optString("clickThroughUrl")
            .ifBlank { schemaJson?.optString("url").orEmpty() }
        val taskType = logExtMap?.optString("taskType").orEmpty()
            .ifBlank { schemaJson?.optString("adTaskType").orEmpty() }
        val rewardAmount = schemaJson?.optString("taskRewardAmount").orEmpty()
            .ifBlank { adTask.optString("rewardNum") }
            .ifBlank { logExtMap?.optString("rewardNum").orEmpty() }
        val spaceCode = resolveAdTaskSpaceCode(logExtMap, clickThroughUrl, listSpaceCode, rewardAmount).orEmpty()
        val bizId = logExtMap?.optString("bizId").orEmpty()
            .ifBlank { adTask.optString("xlightBizId") }
            .ifBlank { adTask.optString("bizId") }
            .ifBlank { schemaJson?.optString("adBizId").orEmpty() }
            .ifBlank { extractQueryParam(clickThroughUrl, "bizId").orEmpty() }
            .ifBlank { extractAdRenderConfigValue(spaceCode, "bizId") }
        if (bizId.isEmpty()) return null
        val title = schemaJson?.optString("taskMainTitle").orEmpty()
            .ifBlank { schemaJson?.optString("title").orEmpty() }
            .ifBlank { adTask.optString("title") }
            .ifBlank { "芝麻树广告浏览任务" }
        val renderRewardAmount = rewardAmount.ifBlank { extractAdRenderConfigValue(spaceCode, "rewardNum") }
        val rewardText = when {
            renderRewardAmount.isEmpty() -> "奖励已领取"
            renderRewardAmount.contains("净化") || renderRewardAmount.contains("能量") -> renderRewardAmount
            else -> renderRewardAmount + "净化值"
        }
        val nestedPageUrl = extractRawQueryParam(clickThroughUrl, "url")
            ?.let { decodeOncePreservingPlus(it) }
            .orEmpty()
        val diversionSpaceCode = logExtMap?.optString("diversion_space_code").orEmpty()
            .ifBlank { extractRawQueryParam(nestedPageUrl, "spaceCode")?.let { decodeOncePreservingPlus(it) }.orEmpty() }
            .ifBlank { extractQueryParam(clickThroughUrl, "spaceCode").orEmpty() }
        // 仅解码一次并保留 Base64 中的 '+'，避免 URLDecoder 将 '+' 误转为空格破坏 referToken
        val referToken = extractRawQueryParam(nestedPageUrl, "referToken")
            ?.let { decodeOncePreservingPlus(it) }
            .orEmpty()
            .ifBlank {
                extractRawQueryParam(clickThroughUrl, "referToken")
                    ?.let { decodeOncePreservingPlus(decodeOncePreservingPlus(it)) }
                    .orEmpty()
            }
        val durationFromSpaceCode = extractDurationFromSpaceCode(spaceCode)
        val defaultDurationSeconds = when {
            durationFromSpaceCode > 0 -> durationFromSpaceCode
            taskType == "280000" -> 5
            taskType == "280001" || taskType == "400000" -> 15
            else -> 8
        }
        return ZhimaTreeAdTaskRef(
            title = title,
            rewardText = rewardText,
            bizId = bizId,
            spaceCode = spaceCode,
            taskType = taskType,
            pageFullUrl = nestedPageUrl,
            referToken = referToken,
            diversionSpaceCode = diversionSpaceCode,
            defaultDurationSeconds = defaultDurationSeconds
        )
    }

    private fun extractDurationFromSpaceCode(spaceCode: String): Int {
        val fromHash = extractAdRenderConfigValue(spaceCode, "duration").toIntOrNull()
        if (fromHash != null && fromHash > 0) return fromHash
        val marker = "_duration="
        val idx = spaceCode.indexOf(marker)
        if (idx >= 0) {
            val raw = spaceCode.substring(idx + marker.length).takeWhile { it.isDigit() }
            raw.toIntOrNull()?.takeIf { it > 0 }?.let { return it }
        }
        return 0
    }

    /**
     * 完成单个广告任务：
     * - 400000（激励视频）：xlightDirectPlugin(回退 xlightPlugin) 取 playBizId → 等待 rewardTime → interaction.finish → task.finish(无 extendInfo)
     * - 280000 / 280001（浏览任务）：applayer.query 取 duration → 等待 duration → task.finish(含空 extendInfo)
     */
    private suspend fun finishZhimaTreeAdTask(ref: ZhimaTreeAdTaskRef): ZhimaTreeAdOutcome {
        return try {
            if (ref.taskType == "400000") {
                return finishZhimaTreeVideoAdTask(ref)
            }
            if (ref.spaceCode.isEmpty()) {
                Log.error(TAG, "芝麻树🌳[广告任务缺少浏览配置] ${ref.title} - bizId=${ref.bizId}")
                return ZhimaTreeAdOutcome.FAILED_FATAL
            }
            val layerRes = AntMemberRpcCall.adTaskApplayerQuery(ref.spaceCode)
                ?: return ZhimaTreeAdOutcome.FAILED_RETRYABLE
            val layerJo = JSONObject(layerRes)
            if (!isAdRpcSuccess(layerJo)) {
                if (isAdTaskRetryable(layerJo)) {
                    Log.runtime(TAG, "芝麻树🌳[广告浏览配置暂时不可用] ${ref.title} - $layerRes")
                    return ZhimaTreeAdOutcome.FAILED_RETRYABLE
                }
                Log.error(TAG, "芝麻树🌳[广告浏览配置失败] ${ref.title} - $layerRes")
                return ZhimaTreeAdOutcome.FAILED_FATAL
            }
            val durationSeconds = layerJo.optJSONObject("resultData")
                ?.optInt("duration", 0)
                ?.takeIf { it > 0 } ?: ref.defaultDurationSeconds
            delay(durationSeconds * 1000L + 600L)
            val finishRes = AntMemberRpcCall.taskFinish(ref.bizId, true)
                ?: return ZhimaTreeAdOutcome.FAILED_RETRYABLE
            handleAdTaskFinishResult(ref, finishRes)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, t)
            ZhimaTreeAdOutcome.FAILED_RETRYABLE
        }
    }

    private suspend fun finishZhimaTreeVideoAdTask(ref: ZhimaTreeAdTaskRef): ZhimaTreeAdOutcome {
        val spaceCode = ref.diversionSpaceCode.ifBlank { "COMMON_INCENTIVE_VIDEO_DIVERSION" }
        val sourceId = "2021002135657012"
        val pageFrom = "ch_appid-$sourceId"
        val pageFullUrl = ref.pageFullUrl.ifBlank {
            "https://render.alipay.com/p/yuyan/180020010001256918/rewarded-ad.html?a=b&spaceCode=$spaceCode"
        }

        val (playBizId, rewardTime) = fetchZhimaTreeVideoPlayInfo(
            spaceCode,
            ref.referToken,
            pageFullUrl,
            sourceId,
            pageFrom
        )
        if (playBizId.isEmpty()) {
            Log.runtime(TAG, "芝麻树🌳[激励视频跳过] 未获取到 playBizId: ${ref.title}")
            return ZhimaTreeAdOutcome.VIDEO_UNAVAILABLE
        }
        val waitSeconds = if (rewardTime > 0) rewardTime else ref.defaultDurationSeconds
        delay(waitSeconds * 1000L + 700L)

        val interactRes = AntMemberRpcCall.adTaskInteractionFinish(playBizId, "browseComponent")
        val interactJo = parseJsonObjectOrNull(interactRes)
        if (interactJo == null || !isAdRpcSuccess(interactJo)) {
            Log.runtime(TAG, "芝麻树🌳[激励视频互动上报未成功] ${ref.title} - $interactRes")
        }
        val finishRes = AntMemberRpcCall.taskFinish(ref.bizId, false)
            ?: return ZhimaTreeAdOutcome.FAILED_RETRYABLE
        return handleAdTaskFinishResult(ref, finishRes)
    }

    private fun fetchZhimaTreeVideoPlayInfo(
        spaceCode: String,
        referToken: String,
        pageFullUrl: String,
        sourceId: String,
        pageFrom: String
    ): Pair<String, Int> {
        val directRaw = XLightRpcCall.xlightDirectPlugin(spaceCode, referToken, pageFullUrl, sourceId, pageFrom)
        parseXlightPlayInfo(directRaw)?.let { return it }
        Log.debug(TAG, "芝麻树🌳[激励视频] xlightDirectPlugin 未返回 playBizId: ${directRaw.take(240)}")

        val session = java.util.UUID.randomUUID().toString()
        val fallbackRaw = XLightRpcCall.xlightPlugin(
            pageUrl = pageFullUrl,
            pageFrom = pageFrom,
            session = session,
            spaceCode = spaceCode,
            adComponentType = "REWARDED",
            referToken = referToken.takeIf { it.isNotEmpty() }
        )
        return parseXlightPlayInfo(fallbackRaw) ?: run {
            Log.debug(TAG, "芝麻树🌳[激励视频] xlightPlugin 未返回 playBizId: ${fallbackRaw.take(240)}")
            "" to 0
        }
    }

    private fun parseXlightPlayInfo(raw: String?): Pair<String, Int>? {
        val jo = parseJsonObjectOrNull(raw) ?: return null
        val playingResult = jo.optJSONObject("resData")?.optJSONObject("playingResult")
            ?: jo.optJSONObject("playingResult")
        val playingBizId = playingResult?.optString("playingBizId").orEmpty()
        if (playingBizId.isNotEmpty()) {
            return playingBizId to 15
        }
        val spaceInfoList = jo.optJSONArray("spaceInfoResult") ?: return null
        for (i in 0..<spaceInfoList.length()) {
            val spaceInfo = spaceInfoList.optJSONObject(i) ?: continue
            var rewardTime = 0
            val extEntries = spaceInfo.optJSONObject("extInfo")?.optJSONArray("entries")
            if (extEntries != null) {
                for (k in 0..<extEntries.length()) {
                    val entry = extEntries.optJSONObject(k) ?: continue
                    if ("rewardTime" == entry.optString("key")) {
                        rewardTime = entry.optString("value").toIntOrNull() ?: 0
                    }
                }
            }
            val objects = spaceInfo.optJSONArray("spaceObjectList") ?: continue
            for (j in 0..<objects.length()) {
                val obj = objects.optJSONObject(j) ?: continue
                val content = extractZhimaTreeAdTaskContent(obj)
                val playBizId = content.optJSONObject("bizExtMap")?.optString("xlightPlayBizId").orEmpty()
                if (playBizId.isNotEmpty()) {
                    return playBizId to rewardTime
                }
            }
        }
        return null
    }

    private fun handleAdTaskFinishResult(ref: ZhimaTreeAdTaskRef, finishRes: String): ZhimaTreeAdOutcome {
        val finishJo = parseJsonObjectOrNull(finishRes) ?: run {
            Log.error(TAG, "芝麻树🌳[广告任务响应解析失败] ${ref.title} - $finishRes")
            return ZhimaTreeAdOutcome.FAILED_RETRYABLE
        }
        return when {
            isAdTaskAlreadyFinished(finishJo) -> {
                Log.runtime(TAG, "芝麻树🌳[广告任务已完成] ${ref.title}")
                ZhimaTreeAdOutcome.ALREADY_DONE
            }
            isAdRpcSuccess(finishJo) -> {
                val rewardAmt = finishJo.optJSONObject("extendInfo")
                    ?.optJSONObject("rewardInfo")
                    ?.optString("rewardAmount").orEmpty()
                val rewardText = if (rewardAmt.isNotEmpty()) "${rewardAmt}净化值" else ref.rewardText
                Log.other("芝麻树🌳[广告任务完成] ${ref.title} #$rewardText")
                ZhimaTreeAdOutcome.COMPLETED
            }
            isAdTaskRetryable(finishJo) -> {
                Log.runtime(TAG, "芝麻树🌳[广告任务暂时未完成] ${ref.title} - $finishRes")
                ZhimaTreeAdOutcome.FAILED_RETRYABLE
            }
            else -> {
                Log.error(TAG, "芝麻树🌳[广告任务上报失败] ${ref.title} - $finishRes")
                ZhimaTreeAdOutcome.FAILED_FATAL
            }
        }
    }

    /**
     * 芝麻树任务执行上下文（跳转参数与租赁来源标识）
     */
    private data class ZhimaTreeActionContext(
        val chInfo: String,
        val refer: String,
        val playInfo: String,
        val appId: String,
        val taskChannel: String,
        val sourceName: String
    )

    /**
     * 解析任务自带的跳转上下文，字段缺失时回退默认常量
     */
    private fun resolveZhimaTreeActionContext(task: JSONObject, sourceName: String): ZhimaTreeActionContext {
        val taskBaseInfo = task.optJSONObject("taskBaseInfo") ?: JSONObject()
        val taskMaterial = task.optJSONObject("taskMaterial")
        val morphoDetail = task.optJSONObject("taskExtProps")?.opt("TASK_MORPHO_DETAIL")?.let { detail ->
            when (detail) {
                is JSONObject -> detail
                is String -> parseJsonObjectOrNull(detail)
                else -> null
            }
        }

        val urlCandidates = linkedSetOf<String>()
        sequenceOf(
            taskMaterial?.optString("jumpUrl").orEmpty(),
            morphoDetail?.optString("jumpUrl").orEmpty(),
            task.optString("actionUrl"),
            task.optString("targetUrl").ifBlank { taskMaterial?.optString("targetUrl").orEmpty() },
            task.optString("schema").ifBlank { taskMaterial?.optString("schema").orEmpty() },
            taskBaseInfo.optString("appletSchema")
        ).map { it.trim() }.filter { it.isNotBlank() }.forEach { urlCandidates.add(it) }

        val explicitChInfo = sequenceOf(
            task.optString("chInfo"),
            taskBaseInfo.optString("chInfo"),
            taskMaterial?.optString("chInfo").orEmpty(),
            morphoDetail?.optString("chInfo").orEmpty(),
            task.optJSONObject("taskParticipateExtInfo")?.optString("chInfo").orEmpty()
        ).map { it.trim() }.firstOrNull { it.isNotBlank() } ?: ""
        val derivedChInfo = urlCandidates.asSequence()
            .mapNotNull { extractQueryParam(it, "chInfo") }
            .map { it.trim() }
            .firstOrNull { it.isNotBlank() && (it.startsWith("ch_url-") || it.startsWith("ch_appid-")) } ?: ""
        val chInfo = explicitChInfo.ifBlank { derivedChInfo }.ifBlank { AntMemberRpcCall.ZHIMATREE_CH_INFO }

        val refer = sequenceOf(
            task.optString("refer"),
            taskBaseInfo.optString("refer"),
            taskMaterial?.optString("refer").orEmpty(),
            morphoDetail?.optString("refer").orEmpty(),
            task.optJSONObject("taskParticipateExtInfo")?.optString("refer").orEmpty()
        ).map { it.trim() }.firstOrNull { it.isNotBlank() }
            ?: buildZhimaTreeReferFromChInfo(chInfo)

        val playInfo = sequenceOf(
            task.optString("playInfo"),
            taskBaseInfo.optString("playInfo"),
            taskMaterial?.optString("playInfo").orEmpty(),
            morphoDetail?.optString("playInfo").orEmpty(),
            task.optJSONObject("taskParticipateExtInfo")?.optString("playInfo").orEmpty()
        ).map { it.trim() }.firstOrNull { it.isNotBlank() }
            ?: AntMemberRpcCall.ZHIMATREE_PLAY_INFO

        val appId = sequenceOf(
            taskBaseInfo.optString("appId"),
            task.optString("appId"),
            taskMaterial?.optString("appId").orEmpty(),
            morphoDetail?.optString("appId").orEmpty(),
            extractSesameAppId(chInfo)
        ).map { it.trim() }.firstOrNull { it.isNotBlank() }
            ?: urlCandidates.asSequence().map { extractSesameAppId(it) }
                .map { it.trim() }.firstOrNull { it.isNotBlank() }
            ?: ""

        val taskChannel = task.optString("taskChannel").trim()
            .ifBlank { taskBaseInfo.optString("taskChannel").trim() }
            .ifBlank { taskMaterial?.optString("taskChannel").orEmpty().trim() }
            .ifBlank { morphoDetail?.optString("taskChannel").orEmpty().trim() }

        return ZhimaTreeActionContext(chInfo, refer, playInfo, appId, taskChannel, sourceName)
    }

    private fun buildZhimaTreeReferFromChInfo(chInfo: String): String {
        if (chInfo.isEmpty() || chInfo.contains("://") || chInfo.contains("caprMode=") || chInfo.startsWith("alipays://")) {
            return AntMemberRpcCall.ZHIMATREE_REFER
        }
        return "https://render.alipay.com/p/yuyan/180020010001288004/zmTree.html?caprMode=sync&chInfo=$chInfo"
    }

    /**
     * 从 chInfo/跳转链接中提取纯数字小程序 appId
     */
    private fun extractSesameAppId(text: String): String {
        val rawText = text.trim()
        if (rawText.isEmpty()) return ""
        if (rawText.all { it.isDigit() }) return rawText
        UrlUtil.getParamValue(rawText, "appId")?.trim()
            ?.takeIf { it.isNotBlank() && it.all(Char::isDigit) }?.let { return it }
        val hostSuffix = ".hybrid.alipay-eco.com"
        val hostIndex = rawText.indexOf(hostSuffix)
        if (hostIndex <= 0) return ""
        val schemeIndex = rawText.lastIndexOf("://", hostIndex)
        val hostStart = if (schemeIndex >= 0) schemeIndex + 3 else 0
        val host = rawText.substring(hostStart, hostIndex).trim()
        return host.takeIf { it.isNotBlank() && it.all(Char::isDigit) } ?: ""
    }

    /**
     * 处理单个任务对象的逻辑
     */
    private suspend fun processSingleTask(task: JSONObject, sourceName: String) {
        try {
            val sendCampTriggerType = task.optString("sendCampTriggerType")
            if ("EVENT_TRIGGER" == sendCampTriggerType) {
                // 不处理事件触发类型的任务
                return
            }

            val taskBaseInfo = task.optJSONObject("taskBaseInfo") ?: return

            var taskId = taskBaseInfo.optString("appletId")
            // 有些任务ID在taskId字段，有些在appletId，做个兼容
            if (taskId == null || taskId.isEmpty()) {
                taskId = task.optString("taskId")
            }

            var title = taskBaseInfo.optString("appletName")
            if (title.isEmpty()) title = taskBaseInfo.optString("title", taskId)

            val status = task.optString("taskProcessStatus")

            // 过滤掉明显无法自动完成的任务（如包含邀请、下单、开通），但保留复访任务
            if (title.contains("邀请") || title.contains("下单") || title.contains("开通")) {
                return
            }

            // 解析奖励信息.
            val prizeName = getPrizeName(task)
            val context = resolveZhimaTreeActionContext(task, sourceName)

            if ("NOT_DONE" == status || "SIGNUP_COMPLETE" == status) {
                // SIGNUP_COMPLETE 通常表示已报名但未做，或者对于复访任务表示可以去完成
                Log.runtime("芝麻树🌳[开始任务] " + title + (if (prizeName.isEmpty()) "" else " ($prizeName)"))
                performTask(taskId, title, prizeName, context)
                // 任务完成
            } else if ("TO_RECEIVE" == status) {
                // 待领取状态
                if (doTaskAction(taskId, "receive", context)) {
                    val logMsg = "芝麻树🌳[领取奖励] " + title + " #" + (prizeName.ifEmpty { "奖励已领取" })
                    Log.forest(logMsg) // 输出到 forest
                }
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, e)
        }
    }

    /**
     * 执行任务动作：去完成 -> 等待 -> 领取
     */
    private suspend fun performTask(taskId: String?, title: String, prizeName: String, context: ZhimaTreeActionContext): Boolean {
        return try {
            // 发送"去完成"指令
            if (doTaskAction(taskId, "send", context)) {
                val waitTime = 16000L // 默认等待16秒，覆盖大多数浏览任务

                delay(waitTime)

                // 发送"领取"指令
                if (doTaskAction(taskId, "receive", context)) {
                    val logMsg = "芝麻树🌳[完成任务] " + title + " #" + (prizeName.ifEmpty { "奖励已领取" })
                    Log.forest(logMsg) // 这里输出到 forest
                    return true
                }
            }
            false
        } catch (e: Exception) {
            Log.printStackTrace(TAG, e)
            false
        }
    }

    /**
     * 获取任务奖励名称
     */
    private fun getPrizeName(task: JSONObject): String {
        var prizeName = ""
        try {
            var prizes = task.optJSONArray("validPrizeDetailDTO")
            if (prizes == null || prizes.length() == 0) {
                prizes = task.optJSONArray("prizeDetailDTOList")
            }

            if (prizes != null && prizes.length() > 0) {
                val prizeBase = prizes.getJSONObject(0).optJSONObject("prizeBaseInfoDTO")
                if (prizeBase != null) {
                    val rawName = prizeBase.optString("prizeName", "")

                    if (rawName.contains("能量")) {
                        val p = Pattern.compile("(森林)?能量(\\d+g?)")
                        val m = p.matcher(rawName)
                        if (m.find()) {
                            prizeName = m.group(0) ?: ""
                        } else {
                            prizeName = rawName
                        }
                    } else if (rawName.contains("净化值")) {
                        val p = Pattern.compile("(\\d+净化值|净化值\\d+)")
                        val m = p.matcher(rawName)
                        if (m.find()) {
                            prizeName = m.group(1) ?: ""
                        } else {
                            prizeName = rawName
                        }
                    } else {
                        prizeName = rawName
                    }
                }
            }

            // 如果没找到 PrizeDTO，尝试从 taskExtProps 解析
            if (prizeName.isEmpty()) {
                val taskExtProps = task.optJSONObject("taskExtProps")
                if (taskExtProps != null && taskExtProps.has("TASK_MORPHO_DETAIL")) {
                    val detail = JSONObject(taskExtProps.getString("TASK_MORPHO_DETAIL"))
                    val `val` = detail.optString("finishOneTaskGetPurificationValue", "")
                    if (!`val`.isEmpty() && "0" != `val`) {
                        prizeName = `val` + "净化值"
                    }
                }
            }
        } catch (_: Exception) {
        }
        return prizeName
    }

    private fun doTaskAction(taskId: String?, stageCode: String?, context: ZhimaTreeActionContext?): Boolean {
        try {
            // 租赁来源且渠道为 RENT 的任务需携带小程序与用户标识
            val carryRentContext = context != null &&
                    context.sourceName == "rent.taskDetailList" &&
                    context.taskChannel.equals("RENT", ignoreCase = true)
            val chInfo = context?.chInfo ?: AntMemberRpcCall.ZHIMATREE_CH_INFO
            val refer = context?.refer ?: AntMemberRpcCall.ZHIMATREE_REFER
            val playInfo = context?.playInfo ?: AntMemberRpcCall.ZHIMATREE_PLAY_INFO
            val appletId = if (carryRentContext) context?.appId ?: "" else ""
            val userId = if (carryRentContext) UserMap.currentUid ?: "" else ""
            val s = AntMemberRpcCall.rentGreenTaskFinish(taskId, stageCode, chInfo, refer, playInfo, appletId, userId)
                ?: return false
            val json = JSONObject(s)
            return ResChecker.checkRes(TAG, json)
        } catch (e: Exception) {
            Log.printStackTrace(TAG, e)
            return false
        }
    }

    /**
     * 净化区域（服务端下发的可清理区域）
     */
    private data class ZhimaTreeClearArea(val clearArea: String, val sort: Int)

    /**
     * 从首页 garbageMap 提取可清理区域，按排序去重
     */
    private fun extractZhimaTreeClearAreas(homeResult: JSONObject): List<ZhimaTreeClearArea> {
        val garbageMap = homeResult.optJSONObject("garbageMap") ?: return emptyList()
        val areas = mutableListOf<ZhimaTreeClearArea>()
        val seenAreas = linkedSetOf<String>()
        fun add(clearArea: String, sort: Int) {
            if (clearArea.isBlank() || !seenAreas.add(clearArea)) return
            areas.add(ZhimaTreeClearArea(clearArea, sort))
        }
        val typeKeys = garbageMap.keys()
        while (typeKeys.hasNext()) {
            val typeList = garbageMap.optJSONArray(typeKeys.next()) ?: continue
            for (typeIndex in 0 until typeList.length()) {
                val group = typeList.optJSONObject(typeIndex) ?: continue
                val groupArea = group.optString("subType")
                val groupSort = group.optInt("subShowSort", Int.MAX_VALUE)
                val garbageSubList = group.optJSONArray("garbageSubList")
                if (garbageSubList == null || garbageSubList.length() == 0) {
                    add(groupArea, groupSort)
                    continue
                }
                for (subIndex in 0 until garbageSubList.length()) {
                    val garbage = garbageSubList.optJSONObject(subIndex) ?: continue
                    val clearArea = garbage.optString("trashSubType").ifBlank { groupArea }
                    val sort = garbage.optInt("trashClearSort", garbage.optInt("trashSubShowSort", groupSort))
                    add(clearArea, sort)
                }
            }
        }
        return areas.sortedWith(compareBy<ZhimaTreeClearArea> { it.sort }.thenBy { it.clearArea })
    }

    /**
     * 净化逻辑
     */
    private suspend fun doPurification(): Unit = CoroutineUtils.run {
        try {
            val homeRes = AntMemberRpcCall.zhimaTreeHomePage() ?: return@run

            val homeJson = JSONObject(homeRes)
            if (!ResChecker.checkRes(TAG, homeJson)) return@run

            val result = homeJson.optJSONObject("extInfo")?.optJSONObject("zhimaTreeHomePageQueryResult")
            if (result == null) return@run

            // 获取净化分数（兼容 currentCleanNum）
            val score = result.optInt("purificationScore", result.optInt("currentCleanNum", 0))
            var treeCode = "ZHIMA_TREE"

            // 尝试获取 remainPurificationClickNum（每次净化消耗 50g）
            var clicks = score / 50 // 默认兜底：按分数计算
            if (result.has("trees") && result.getJSONArray("trees").length() > 0) {
                val tree = result.getJSONArray("trees").getJSONObject(0)
                treeCode = tree.optString("treeCode", "ZHIMA_TREE")
                // 若服务端明确提供剩余点击次数，则优先使用
                if (tree.has("remainPurificationClickNum")) {
                    clicks = max(0, tree.optInt("remainPurificationClickNum", clicks))
                }
            }

            if (clicks <= 0) {
                Log.runtime("芝麻树🌳[无需净化] 净化值不足（当前: " + score + "g，可点击: " + clicks + "次）")
                return@run
            }

            val clearAreas = extractZhimaTreeClearAreas(result)
            val targetAreas = if (clearAreas.isNotEmpty()) {
                clearAreas.take(clicks)
            } else {
                // 未返回 garbageMap 时允许不带 clearArea 净化，单轮上限防止积攒过多一次耗时过长
                List(min(clicks, MAX_ZHIMA_TREE_DIRECT_PURIFY_CLICKS)) {
                    ZhimaTreeClearArea("", it)
                }
            }
            Log.runtime("芝麻树🌳[开始净化] 可点击 $clicks 次，本轮执行 ${targetAreas.size} 次")

            for ((index, area) in targetAreas.withIndex()) {
                val res = AntMemberRpcCall.zhimaTreeCleanAndPush(treeCode, area.clearArea) ?: break

                val json = JSONObject(res)
                if (!ResChecker.checkRes(TAG, json)) break

                val ext = json.optJSONObject("extInfo") ?: continue
                val cleanResult = ext.optJSONObject("zhimaTreeCleanAndPushResult")

                // 优先从标准路径取分数
                var newScore = cleanResult?.optInt("purificationScore", -1) ?: -1
                // 兼容旧结构：直接在 extInfo 顶层
                if (newScore == -1) {
                    newScore = ext.optInt("purificationScore", score - (index + 1) * 50)
                }

                val currentTreeInfo = cleanResult?.optJSONObject("currentTreeInfo")
                val growth = currentTreeInfo?.optInt("scoreSummary", -1) ?: -1
                val remainClicks = currentTreeInfo?.optInt("remainPurificationClickNum", -1) ?: -1

                val areaSuffix = if (area.clearArea.isNotEmpty()) "#${area.clearArea}" else ""
                var log = "芝麻树🌳[净化]第" + (index + 1) + "次" + areaSuffix + " | 剩:" + newScore + "g"
                if (growth != -1) log += "|成长:$growth"
                if (remainClicks != -1) log += "|剩余次数:$remainClicks"
                Log.forest("$log ✅")

                if (remainClicks == 0) {
                    break
                }

                delay(1500)
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, e)
        }
    }


    /**
     * 查询 + 自动领取贴纸
     */
    @SuppressLint("DefaultLocale")
    fun queryAndCollectStickers() {
        try {
            if (hasFlagToday(StatusFlags.FLAG_ANTMEMBER_STICKER)) {
                Log.runtime(TAG, "今日已兑换贴纸，跳过")
                return
            }
            val year = SimpleDateFormat("yyyy",Locale.ENGLISH).format(Date())
            val month = SimpleDateFormat("MM",Locale.ENGLISH).format(Date())

            val queryResp = AntMemberRpcCall.queryStickerCanReceive(year, month)

            val queryJson = JSONObject(queryResp)
            if (!ResChecker.checkRes(TAG, queryJson)) {
                Log.error(TAG, "查询贴纸失败：$queryJson")
                return
            }

            val canReceivePageList = queryJson.optJSONArray("canReceivePageList") ?: return

            // 用于存储 ID -> Name 的映射
            val stickerNameMap = mutableMapOf<String, String>()
            val allStickerIds = mutableListOf<String>()

            for (i in 0 until canReceivePageList.length()) {
                val page = canReceivePageList.optJSONObject(i)
                val stickerList = page?.optJSONArray("stickerCanReceiveList") ?: continue
                for (j in 0 until stickerList.length()) {
                    val stickerObj = stickerList.optJSONObject(j) ?: continue
                    val id = stickerObj.optString("id")
                    val name = stickerObj.optString("name")
                    if (!id.isNullOrEmpty()) {
                        allStickerIds.add(id)
                        stickerNameMap[id] = name ?: "未知贴纸"
                    }
                }
            }

            if (allStickerIds.isEmpty()) {
                Log.runtime(TAG, "贴纸扫描：暂无可领取的贴纸")
                //  Status.setFlagToday(StatusFlags.FLAG_AntMember_STICKER)
                return
            }

            // 2. 领取阶段
            val collectResp = AntMemberRpcCall.receiveSticker(year, month, allStickerIds)

            val collectJson = JSONObject(collectResp)
            if (!ResChecker.checkRes(TAG, collectJson)) {
                Log.error(TAG, "领取贴纸失败：$collectJson")
                return
            }

            // 3. 结果解析与比对输出
            val specialList = collectJson.optJSONArray("specialStickerList")
            val obtainedIds = collectJson.optJSONArray("obtainedConfigId")

            Log.runtime(TAG, "贴纸领取成功，总数：${obtainedIds?.length() ?: 0}")

            if (specialList != null && specialList.length() > 0) {
                for (i in 0 until specialList.length()) {
                    val special = specialList.optJSONObject(i) ?: continue

                    // 获取领取结果中的 recordId
                    val recordId = special.optString("stickerRecordId")
                    // 从我们之前的 Map 中根据 ID 找到对应的 Name
                    val stickerName = stickerNameMap[recordId] ?: "特殊贴纸"

                    val ranking = special.optString("rankingText")

                    // 仅对特殊贴纸进行 other 输出，显示真实的贴纸名称
                    Log.other(TAG, "获得特殊贴纸 → $stickerName ($ranking)")
                }
            }

            // 标记今日完成
            setFlagToday(StatusFlags.FLAG_ANTMEMBER_STICKER)

        } catch (e: Exception) {
            Log.printStackTrace("$TAG stickerAutoCollect err", e)
        }
    }

    // === 账单拼贴世界（积木世界） ===

    fun runBillBlockWorld() {
        try {
            var home = queryBlockWorldHome() ?: return
            var attempts = 0
            while (attempts++ < 30) {
                if (home.pendingBlocks.isNotEmpty()) {
                    val block = home.pendingBlocks.first()
                    val pos = findBlockWorldFreePos(home, block) ?: run {
                        Log.runtime(TAG, "账单拼贴世界⏭️无法放置贴纸")
                        return
                    }
                    if (!collectBlockWorldBlock(block.recordId, pos.first, pos.second)) return
                    home = queryBlockWorldHome() ?: return
                    continue
                }
                val mergePair = findBlockWorldMergePair(home)
                if (mergePair != null) {
                    val (main, merged) = mergePair
                    if (!mergeBlockWorldBlocks(main.recordId, listOf(merged.recordId),
                            merged.posX ?: 0, merged.posY ?: 0)) return
                    home = queryBlockWorldHome() ?: return
                    continue
                }
                val chapter = home.chapters.firstOrNull { it.id == home.canvas.chapterId }
                if (chapter != null && chapter.isCompleted && !chapter.isRewarded) {
                    if (!advanceBlockWorldChapter(chapter.id)) return
                    home = queryBlockWorldHome() ?: return
                    continue
                }
                // 同步画布
                if (home.placedBlocks.any { it.hasValidPos }) {
                    syncBlockWorldCanvas(home)
                }
                Log.runtime(TAG, "账单拼贴世界✅处理完成")
                return
            }
        } catch (e: Exception) {
            Log.printStackTrace("$TAG runBillBlockWorld err", e)
        }
    }

    private data class BwCanvas(val chapterId: String, val seasonId: String, val width: Int, val length: Int)
    private data class BwBlock(val recordId: String, val configId: String, val level: Int,
                                val width: Int, val length: Int, val posX: Int?, val posY: Int?) {
        val hasValidPos get() = posX != null && posY != null
    }
    private data class BwChapter(val id: String, val isCompleted: Boolean, val isRewarded: Boolean)
    private data class BwHome(val canvas: BwCanvas, val chapters: List<BwChapter>,
                               val pendingBlocks: List<BwBlock>, val placedBlocks: List<BwBlock>)

    private fun queryBlockWorldHome(): BwHome? {
        val res = JSONObject(AntMemberRpcCall.queryBillBlockWorldHome())
        if (!isBlockWorldSuccess(res)) return null
        val data = res.optJSONObject("data") ?: return null
        val cj = data.optJSONObject("canvas") ?: return null
        val canvas = BwCanvas(cj.optString("currentChapterId"), cj.optString("seasonId"),
            cj.optInt("canvasWidth"), cj.optInt("canvasLength"))
        if (canvas.chapterId.isBlank() || canvas.seasonId.isBlank()) return null
        return BwHome(canvas,
            chapters = parseBwChapters(data.optJSONArray("chapterTasks")),
            pendingBlocks = parseBwBlocks(data.optJSONArray("pendingBlocks"), false),
            placedBlocks = parseBwBlocks(data.optJSONArray("placedBlocks"), true))
    }

    private fun parseBwChapters(arr: JSONArray?): List<BwChapter> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val c = arr.optJSONObject(i) ?: return@mapNotNull null
            BwChapter(c.optString("chapterId"),
                c.optBoolean("completed") || c.optString("status").uppercase() in setOf("COMPLETED", "REWARDED"),
                c.optString("status").uppercase() == "REWARDED")
        }
    }

    private fun parseBwBlocks(arr: JSONArray?, includePos: Boolean): List<BwBlock> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val b = arr.optJSONObject(i) ?: return@mapNotNull null
            val rid = b.optString("blockRecordId")
            if (rid.isBlank()) return@mapNotNull null
            BwBlock(rid, b.optString("blockConfigId"), b.optInt("level"),
                b.optInt("width"), b.optInt("length"),
                if (includePos && b.has("posX")) b.optInt("posX") else null,
                if (includePos && b.has("posY")) b.optInt("posY") else null)
        }
    }

    private fun findBlockWorldFreePos(home: BwHome, block: BwBlock): Pair<Int, Int>? {
        if (block.width <= 0 || block.length <= 0) return null
        val maxX = home.canvas.width - block.width
        val maxY = home.canvas.length - block.length
        if (maxX < 0 || maxY < 0) return null
        val occupied = mutableSetOf<Pair<Int, Int>>()
        home.placedBlocks.forEach { b ->
            val px = b.posX ?: return@forEach
            val py = b.posY ?: return@forEach
            for (x in px until px + b.width) for (y in py until py + b.length) occupied.add(x to y)
        }
        var best: Pair<Int, Int>? = null
        var bestArea = Int.MAX_VALUE
        for (x in 0..maxX) for (y in 0..maxY) {
            var overlaps = false
            for (dx in 0 until block.width) for (dy in 0 until block.length) {
                if ((x + dx to y + dy) in occupied) { overlaps = true; break }
            }
            if (overlaps) continue
            val area = (x + block.width) * (y + block.length)
            if (area < bestArea) { best = x to y; bestArea = area }
        }
        return if (best != null) Pair(best.first, best.second) else null
    }

    private fun findBlockWorldMergePair(home: BwHome): Pair<BwBlock, BwBlock>? {
        val valid = home.placedBlocks.filter { it.configId.isNotBlank() && it.level > 0 && it.hasValidPos }
        for (i in valid.indices) for (j in i + 1 until valid.size) {
            if (valid[i].configId == valid[j].configId && valid[i].level == valid[j].level) return valid[i] to valid[j]
        }
        return null
    }

    private fun collectBlockWorldBlock(recordId: String, posX: Int, posY: Int): Boolean {
        val res = JSONObject(AntMemberRpcCall.collectBillBlockWorldBlock(recordId, posX, posY))
        return isBlockWorldSuccess(res).also { if (!it) Log.runtime(TAG, "账单拼贴世界❌放置贴纸失败") }
    }

    private fun mergeBlockWorldBlocks(mainId: String, mergedIds: List<String>, posX: Int, posY: Int): Boolean {
        val res = JSONObject(AntMemberRpcCall.mergeBillBlockWorldBlocks(mainId, mergedIds, posX, posY))
        return isBlockWorldSuccess(res)
    }

    private fun syncBlockWorldCanvas(home: BwHome) {
        val positions = JSONArray()
        home.placedBlocks.filter { it.hasValidPos }.forEach { b ->
            positions.put(JSONObject().put("blockRecordId", b.recordId).put("posX", b.posX).put("posY", b.posY))
        }
        AntMemberRpcCall.syncBillBlockWorldCanvas(home.canvas.seasonId, positions)
    }

    private fun advanceBlockWorldChapter(chapterId: String): Boolean {
        val res = JSONObject(AntMemberRpcCall.advanceBillBlockWorldChapter(chapterId))
        return isBlockWorldSuccess(res)
    }

    private fun isBlockWorldSuccess(res: JSONObject): Boolean =
        res.optBoolean("success") && res.optInt("resultCode", -1) == 200

    companion object {
        private val TAG: String = AntMember::class.java.simpleName
        private const val MAX_ZHIMA_TREE_AD_TASKS_PER_RUN = 20
        private const val MAX_ZHIMA_TREE_DIRECT_PURIFY_CLICKS = 10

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
        private suspend fun queryPointCert(page: Int, pageSize: Int) {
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

        /**
         * 反复解码 URL 组件直至稳定，最多 3 轮
         */
        private fun decodeUrlComponentRepeated(value: String?, maxRounds: Int = 3): String {
            var current = value?.trim().orEmpty()
            if (current.isEmpty()) return ""
            repeat(maxRounds) {
                val decoded = try {
                    URLDecoder.decode(current, "UTF-8")
                } catch (_: Throwable) {
                    return current
                }
                if (decoded == current) return current
                current = decoded
            }
            return current
        }

        private fun parseJsonObjectOrNull(raw: String?): JSONObject? {
            val value = raw?.trim().orEmpty()
            if (value.isEmpty() || !value.startsWith("{")) return null
            return try {
                JSONObject(value)
            } catch (_: Throwable) {
                null
            }
        }

        /**
         * 从未解码 URL 中按原始边界提取查询参数值（避免破坏内层嵌套参数）
         */
        private fun extractRawQueryParam(rawUrl: String?, name: String): String? {
            val url = rawUrl?.takeIf { it.isNotBlank() } ?: return null
            val queryStart = url.indexOf('?')
            if (queryStart < 0) return null
            val regex = Regex("(?:^|&)" + Regex.escape(name) + "=([^&]*)")
            return regex.find(url.substring(queryStart + 1))
                ?.groupValues?.getOrNull(1)
                ?.takeIf { it.isNotEmpty() }
        }

        /**
         * 单次 URL 解码并保留字面量 '+'（用于 Base64 referToken 与单次解包的嵌套 URL）
         */
        private fun decodeOncePreservingPlus(raw: String): String {
            return try {
                URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8")
            } catch (_: Throwable) {
                raw
            }
        }

        private fun isAdRpcSuccess(response: JSONObject): Boolean =
            response.optBoolean("success") ||
                    response.optBoolean("isSuccess") ||
                    "0" == response.optString("errCode") ||
                    "SUCCESS".equals(response.optString("resultCode"), true) ||
                    "SUCCESS".equals(response.optString("errorCode"), true) ||
                    "SUCCESS".equals(response.optString("memo"), true) ||
                    (response.opt("resultCode") as? Int == 200)

        /**
         * 从 URL（含编码态）中提取指定查询参数值
         */
        private fun extractQueryParam(rawUrl: String?, name: String): String? {
            val url = rawUrl?.takeIf { it.isNotBlank() } ?: return null
            val marker = "$name="
            for (candidate in listOf(url, decodeUrlComponentRepeated(url))) {
                val startIndex = candidate.indexOf(marker)
                if (startIndex < 0) continue
                val valueStart = startIndex + marker.length
                val valueEnd = candidate.indexOf('&', valueStart).takeIf { it >= 0 } ?: candidate.length
                val decodedValue = decodeUrlComponentRepeated(candidate.substring(valueStart, valueEnd))
                if (decodedValue.isNotBlank()) return decodedValue
            }
            return null
        }

        private fun buildAdTaskSpaceCodeFromRenderConfigKey(rawRenderConfigKey: String?): String? {
            val decoded = decodeUrlComponentRepeated(rawRenderConfigKey)
            if (decoded.isEmpty()) return null
            return decoded.takeIf { it.contains("adPosId#") || it.contains("_duration=") }
        }

        /**
         * 从渲染配置串中提取指定键值
         */
        private fun extractAdRenderConfigValue(rawRenderConfigKey: String?, key: String): String {
            val renderConfigKey = buildAdTaskSpaceCodeFromRenderConfigKey(rawRenderConfigKey)
                ?: decodeUrlComponentRepeated(rawRenderConfigKey)
            if (renderConfigKey.isEmpty()) return ""
            val prefix = "$key#"
            return renderConfigKey.split("##")
                .firstOrNull { it.startsWith(prefix) }
                ?.substring(prefix.length) ?: ""
        }

        private fun extractAdTaskSpaceCodeFromCdpQueryParams(rawUrl: String?): String? {
            val rawParams = extractQueryParam(rawUrl, "cdpQueryParams")
                ?: extractQueryParam(rawUrl, "useCdpQueryParams")
                ?: return null
            val params = parseJsonObjectOrNull(rawParams) ?: return null
            return buildAdTaskSpaceCodeFromRenderConfigKey(params.optString("spaceCode"))
                ?: buildAdTaskSpaceCodeFromRenderConfigKey(params.optString("renderConfigKey"))
        }

        private fun buildAdTaskSpaceCodeFromLogExtMap(
            logExtMap: JSONObject?,
            fallbackSpaceCode: String?,
            fallbackRewardNum: String?
        ): String? {
            if (logExtMap == null) return null
            val adPositionId = logExtMap.optString("adPositionId")
            val taskType = logExtMap.optString("taskType")
            val mediaScene = logExtMap.optString("mediaScene").ifBlank { logExtMap.optString("ch") }
            val rewardNum = logExtMap.optString("rewardNum").ifBlank { fallbackRewardNum.orEmpty() }
            val spaceCode = logExtMap.optString("spaceCode").ifBlank { fallbackSpaceCode.orEmpty() }
            if (adPositionId.isEmpty() || taskType.isEmpty() || mediaScene.isEmpty() ||
                rewardNum.isEmpty() || spaceCode.isEmpty()
            ) {
                return null
            }
            val sceneCode = logExtMap.optString("sceneCode").ifBlank { "null" }
            val expCode = logExtMap.optString("expCode").ifBlank { "null" }
            val durationSegment = if (taskType == "280001") "##duration#15" else ""
            return "adPosId#$adPositionId$durationSegment##taskType#$taskType##sceneCode#$sceneCode" +
                    "##mediaScene#$mediaScene##rewardNum#$rewardNum##spaceCode#$spaceCode##expCode#$expCode"
        }

        private fun resolveAdTaskSpaceCode(
            logExtMap: JSONObject?,
            actionUrl: String?,
            fallbackSpaceCode: String?,
            fallbackRewardNum: String?
        ): String? {
            val candidates = listOf(
                logExtMap?.optString("renderConfigKey"),
                extractQueryParam(actionUrl, "renderConfigKey"),
                extractAdTaskSpaceCodeFromCdpQueryParams(actionUrl),
                logExtMap?.optString("spaceCode"),
                fallbackSpaceCode
            )
            for (candidate in candidates) {
                buildAdTaskSpaceCodeFromRenderConfigKey(candidate)?.let { return it }
            }
            return buildAdTaskSpaceCodeFromLogExtMap(logExtMap, fallbackSpaceCode, fallbackRewardNum)
        }

        /**
         * 解析广告任务浏览配置 spaceCode，解析失败返回 null 表示直接上报
         */
        private fun resolveSesameAdTaskSpaceCode(task: JSONObject, logExtMap: JSONObject): String? {
            if ("LJCS" == task.optString("rewardType")) {
                val ch = logExtMap.optString("ch")
                val adPositionId = logExtMap.optString("adPositionId")
                if (ch.isNotBlank() && adPositionId.isNotBlank()) {
                    return "${ch}_${adPositionId}_duration=5"
                }
            }
            return resolveAdTaskSpaceCode(
                logExtMap,
                task.optString("actionUrl"),
                null,
                task.optString("rewardAmount")
            )
        }

        private fun isAdTaskFinishSuccess(response: JSONObject): Boolean =
            ResChecker.checkRes(TAG, response) ||
                    "0" == response.optString("errCode") ||
                    "SUCCESS".equals(response.optString("resultCode"), true) ||
                    "SUCCESS".equals(response.optString("errorCode"), true)

        private fun isAdTaskAlreadyFinished(response: JSONObject): Boolean {
            val resultCode = response.optString(
                "resultCode", response.optString("errorCode", response.optString("errCode", ""))
            )
            return resultCode in setOf(
                "TASK_ALREADY_FINISHED", "TASK_HAS_FINISHED", "REPEAT_FINISH", "REPEAT_REWARD"
            )
        }

        private fun isAdTaskRetryable(response: JSONObject): Boolean {
            val code = response.optString(
                "errorCode", response.optString("resultCode", response.optString("errCode", ""))
            )
            var explicit: Boolean? = null
            for (key in listOf("retryable", "retriable", "canRetry", "needRetry")) {
                if (response.has(key) && !response.isNull(key)) {
                    explicit = response.optBoolean(key, false)
                    break
                }
            }
            if (explicit == null) {
                explicit = response.optJSONObject("resData")?.let { nested ->
                    for (key in listOf("retryable", "retriable", "canRetry", "needRetry")) {
                        if (nested.has(key) && !nested.isNull(key)) {
                            return@let nested.optBoolean(key, false)
                        }
                    }
                    null
                }
            }
            if (explicit == true) return true
            return code in setOf(
                "OP_REPEAT_CHECK", "SYSTEM_BUSY", "NETWORK_ERROR", "COLLECT_CREDIT_FEEDBACK_FAILED"
            )
        }

        /**
         * 广告任务奖励展示文案
         */
        private fun formatSesameAdTaskReward(task: JSONObject): String {
            val rewardAmount = task.optInt("rewardAmount", 0)
            return when (task.optString("rewardType", "ZML")) {
                "LJCS" -> "${rewardAmount}次炼金次数"
                "ZML" -> "${rewardAmount}粒"
                else -> {
                    val rewardType = task.optString("rewardType")
                    if (rewardType.isEmpty()) "${rewardAmount}粒" else "$rewardAmount$rewardType"
                }
            }
        }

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
        private suspend fun reportGameDurationIfNeeded(task: JSONObject, taskTitle: String) {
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
        private suspend fun joinAndFinishSesameTaskWithResult(taskList: JSONArray): IntArray {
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

        private const val MERCHANT_EXAM_TASK_CODE = "JYMWDDJF_TASK"
        private const val MERCHANT_EXAM_PRODUCE_CHANNEL = "GW_MRCHSERVEBASE_DEFAULT"
        private const val MERCHANT_UNCLOSED_AD_TASK_CODE = "SYH_RTB_SHOW_TASK_INDEX_1"

        /**
         * 商家服务开通检查
         */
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

        /**
         * 商家开门打卡签到
         */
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

        /**
         * 商家开门打卡报名
         */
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

        /**
         * 商家积分签到
         */
        internal fun doMerchantSign(): Boolean = CoroutineUtils.run {
            var handled = false
            try {
                if (doMerchantZcjSignIn()) {
                    handled = true
                }
                val homeBeforeSign = queryMerchantHomePage("签到前")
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
                    queryMerchantHomePage("签到后")
                    Log.other("商家服务🏬[每日签到]#获得积分$reward")
                    return@run true
                } else {
                    val homeAfterSign = queryMerchantHomePage("签到后")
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

        private fun queryMerchantHomePage(scene: String): JSONObject? = CoroutineUtils.run {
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

        /**
         * 招财金签到
         */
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

        /**
         * 收集商家积分球
         */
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
                    if (ballId.isEmpty()) {
                        continue
                    }
                    val ballName = pointBall.optString("name", "积分球")
                    val receiveResp = JSONObject(AntMemberRpcCall.ballReceive(ballId))
                    if (!ResChecker.checkRes(TAG, receiveResp)) {
                        continue
                    }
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
        }        /**
         * 商家积分任务
         */
        internal suspend fun doMerchantMoreTask(): Unit = CoroutineUtils.run {
            try {
                var orderTaskCode = ""
                for (round in 1..4) {
                    var progressChanged = false
                    val taskList = mutableListOf<JSONObject>()

                    // 1. 查询 taskMoreQuery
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

                    // 2. 查询 taskServiceQuery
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

                    // 3. 处理任务列表
                    for (task in taskList) {
                        val taskCode = task.optString("taskCode")
                        if (taskCode == MERCHANT_UNCLOSED_AD_TASK_CODE) {
                            continue
                        }
                        val title = task.optString("title", task.optString("taskName", "商家任务"))
                        val status = task.optString("status").uppercase(Locale.ROOT)
                        val reward = task.optString("reward", task.optString("point", ""))

                        // 领取奖励 (NEED_RECEIVE 或者 PROCESSING/EXCHANGE_PENDING 带有 pointBallId/bizId)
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
                            // 报名任务
                            val jo = JSONObject(AntMemberRpcCall.taskReceive(taskCode))
                            if (ResChecker.checkRes(TAG, jo)) {
                                Log.other("商家服务🏬[$title]#领取任务")
                                progressChanged = true
                                delay(300)
                            }
                        } else if (status in setOf("PROCESSING", "PROCESS", "WAIT_COMPLETE", "EXCHANGE_PENDING")) {
                            // 完成任务
                            if (taskCode == MERCHANT_EXAM_TASK_CODE) {
                                // 答题任务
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
                                // 常规任务：动态 actionCodes 匹配
                                val actionCodes = resolveMerchantActionCodes(task)
                                for (actionCode in actionCodes) {
                                    val queryActivity = JSONObject(AntMemberRpcCall.actioncode(actionCode))
                                    if (!ResChecker.checkRes(TAG, queryActivity)) {
                                        continue
                                    }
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

                    if (!progressChanged) {
                        break
                    }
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
            addMerchantActionCodeCandidate(candidates, when (taskCode) {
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
            })
            return candidates.toList()
        }

        private fun addMerchantActionCodeCandidates(candidates: LinkedHashSet<String>, actionCode: String?) {
            val normalizedActionCode = actionCode.orEmpty().trim()
            if (normalizedActionCode.isEmpty()) {
                return
            }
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
    }

    /**
     * 商家服务整体执行工作流
     */
    internal suspend fun runMerchantWorkflow() {
        val needKmdkSignIn =
            merchantKmdk?.value == true &&
                !hasFlagToday(StatusFlags.FLAG_ANTMEMBER_MERCHANT_KMDK_SIGNIN_DONE) &&
                TimeUtil.isNowAfterTimeStr("0600") &&
                TimeUtil.isNowBeforeTimeStr("1200")
        val needKmdkSignUp =
            merchantKmdk?.value == true &&
                !hasFlagToday(StatusFlags.FLAG_ANTMEMBER_MERCHANT_KMDK_SIGNUP_DONE)
        val needMerchantSign =
            merchantSign?.value == true &&
                !hasFlagToday(StatusFlags.FLAG_ANTMEMBER_MERCHANT_SIGN_DONE)
        val needMerchantMoreTask =
            merchantMoreTask?.value == true &&
                !hasFlagToday(StatusFlags.FLAG_ANTMEMBER_MERCHANT_MORE_TASK_DONE)
        val needMerchantActivity =
            merchantMoreTask?.value == true &&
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
        if (merchantKmdk?.value == true && (needKmdkSignIn || needKmdkSignUp)) {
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

    /**
     * 商家服务活动中心浏览任务
     */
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
                        autoAddToBlacklist(taskId, desc, errCode, errMsg)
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
                        autoAddToBlacklist(taskId, desc, errCode, errMsg)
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
            if (t is kotlinx.coroutines.CancellationException) throw t
            Log.printStackTrace(TAG, "runMerchantActivityTasks err:", t)
        }
    }

    /**
     * 芝麻粒兑换道具
     * 仿照会员积分兑换逻辑：遍历列表更新Map，同时匹配用户设置进行兑换
     */
    private suspend fun doSesameGrainExchange(): Unit = CoroutineUtils.run {
        // 每日只运行一次，避免重复请求
        if (hasFlagToday("sesameGrainExchange::done")) {
            return@run
        }

        try {
            val userId = UserMap.currentUid
            // 获取用户在配置中选中的商品ID列表（白名单）
            val targetIds = sesameGrainExchangeList!!.value
            // 限制最大页数，防止无限循环（抓包看大概也就3-5页）
            val maxPage = 10
            val pageSize = 99 //适当调整pageSize 减少请求

            // 标签遍历：先查全部商品，再从响应 tabList 发现其余标签
            val pendingTabs = mutableListOf<String?>(null)
            val scannedTabs = linkedSetOf<String>()
            var tabIndex = 0
            while (tabIndex < pendingTabs.size) {
                val tab = pendingTabs[tabIndex++]
                val tabKey = tab ?: ""
                if (!scannedTabs.add(tabKey)) continue
                var currentPage = 1
                val seenItemIds = linkedSetOf<String>()

                while (currentPage <= maxPage) {
                    // 稍微延时，避免请求过快被风控
                    GlobalThreadPools.sleepCompat(1500L)
                    // 调用 RPC 获取列表
                    val jo = JSONObject(AntMemberRpcCall.queryExchangeList(currentPage, pageSize, tab))
                    if (!ResChecker.checkRes(TAG, jo)) {//一次失败直接return不要break
                        Log.error(TAG, "芝麻粒商品列表校验失败: $jo")
                        return@run
                    }

                    val data = jo.optJSONObject("data") ?: return@run //没数据也return

                    // 发现新标签加入待扫描队列
                    val tabList = data.optJSONArray("tabList")
                    if (tabList != null) {
                        for (i in 0 until tabList.length()) {
                            val discoveredTab = tabList.optJSONObject(i)?.optString("tab")?.trim().orEmpty()
                                .ifEmpty { tabList.optString(i) }
                            if (discoveredTab.isNotBlank() && discoveredTab != "all" &&
                                !scannedTabs.contains(discoveredTab) && !pendingTabs.contains(discoveredTab)
                            ) {
                                pendingTabs.add(discoveredTab)
                            }
                        }
                    }

                    val list = data.optJSONArray("awardTemplateList") ?: return@run
                    val seenCount = seenItemIds.size

                    // 遍历当前页的商品
                    for (i in 0 until list.length()) {
                        val item = list.getJSONObject(i)
                        val name = item.optString("awardName", "未知商品")
                        val id = item.optString("awardTemplateId")
                        val pointNeeded = item.optString("point", "0")
                        val remainingBudget = item.optInt("remainingBudget", 0) // 库存
                        if (id.isEmpty()) continue
                        seenItemIds.add(id)
                        // 1. 核心步骤：记录 ID 和 名称 的映射关系
                        // 这样下次进入设置界面，就能看到中文名称了
                        IdMapManager.getInstance(SesameGiftMap::class.java).add(id, name)
                        // 2. 检查是否在用户的待兑换列表里（白名单）
                        val inWhiteList = targetIds.contains(id)
                        if (!inWhiteList) {
                            // 如果没勾选，就跳过，不做处理
                            continue
                        }
                        // 3. 检查库存
                        if (remainingBudget <= 0) {
                            Log.runtime(TAG, "跳过[$name]: 库存不足")
                            continue
                        }
                        // 4. 执行兑换 (这里不加每日限制判断了，只要有库存且勾选了就尝试兑换)
                        Log.runtime(TAG, "准备兑换[$name], ID: $id, 需芝麻粒: $pointNeeded")
                        if (exchangeSesameGift(id, name, pointNeeded)) {
                            // 兑换成功后，稍微等待一下
                            delay(2000)
                        }
                    }

                    val hasNext = data.optBoolean("hasNext", false)
                    // 分页未前进时终止当前标签，防止死循环
                    if (hasNext && (list.length() == 0 || seenItemIds.size == seenCount)) {
                        Log.error(TAG, "芝麻粒兑换分页未前进: tab=$tabKey page=$currentPage，停止当前标签")
                        break
                    }
                    if (!hasNext) break
                    currentPage++
                }
            }

            // 保存映射关系到本地文件 sesame_gift.json
            IdMapManager.getInstance(SesameGiftMap::class.java).save(userId)
            Log.runtime(TAG, "芝麻粒兑换任务处理完毕，商品列表已更新")
            // 标记今日已完成
            setFlagToday("sesameGrainExchange::done")

        } catch (t: Throwable) {//这里
            Log.printStackTrace(TAG, "doSesameGrainExchange 运行异常:", t)
        }
    }

    /**
     * 执行具体的芝麻粒兑换请求：详情确认 → 兑换 → 结果回查
     */
    private fun exchangeSesameGift(templateId: String, name: String, point: String): Boolean {
        try {
            // 兑换前查询详情确认当前状态
            val detailJo = JSONObject(AntMemberRpcCall.queryAwardDetail(templateId))
            if (!ResChecker.checkRes(TAG, detailJo)) {
                Log.error(TAG, "芝麻粒兑换详情查询失败[$name]")
                return false
            }
            val template = detailJo.optJSONObject("data")?.optJSONObject("awardTemplateVO")
            if (template == null) {
                Log.error(TAG, "芝麻粒兑换详情缺少 awardTemplateVO[$name]")
                return false
            }
            if (template.optBoolean("hasTaken", false) || template.optBoolean("hasFinished", false)) {
                Log.other("芝麻粒兑换🛒[$name]已领取或已完成")
                return true
            }

            // 执行兑换
            val resString = AntMemberRpcCall.obtainAward(templateId)
            val jo = JSONObject(resString)
            if (!ResChecker.checkRes(TAG, jo)) {
                val errorMsg = jo.optString("resultView", resString)
                // 如果是“积分不足”等错误，也会在这里打印
                Log.error(TAG, "兑换失败[$name]: $errorMsg")
                return false
            }
            val recordId = jo.optJSONObject("data")?.optString("awardRecordId", "").orEmpty()
            if (recordId.isEmpty()) {
                Log.error(TAG, "芝麻粒兑换未返回 awardRecordId[$name]")
                return false
            }

            // 回查兑换结果确认到账
            val awardDetail = JSONObject(AntMemberRpcCall.queryMyAwardDetail(recordId))
            if (!ResChecker.checkRes(TAG, awardDetail) || awardDetail.optJSONObject("data") == null) {
                Log.error(TAG, "芝麻粒兑换结果未确认[$name] recordId=$recordId")
                return false
            }
            Log.other("芝麻粒兑换🛒[成功] $name #消耗${point}粒")
            return true
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "exchangeSesameGift 错误:", t)
        }
        return false
    }
}