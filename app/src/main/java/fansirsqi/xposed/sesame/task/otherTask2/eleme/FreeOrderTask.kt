package fansirsqi.xposed.sesame.task.otherTask2.eleme

import fansirsqi.xposed.sesame.data.Status
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.Notify
import fansirsqi.xposed.sesame.util.RandomUtil
import org.json.JSONObject
import java.util.concurrent.locks.ReentrantLock

/**
 * 饿了么天天免单（ETMD）自动化任务（1:1 对齐 shangou_daily.js 逻辑）：
 * 1. 免单签到打卡（querysigninfo -> recordsignin v1.1）
 * 2. 免单任务（Collection 2602, bizScene=ETMD，走统一任务引擎）
 * 3. 主会场抽免单（et.md.homepage 读机会数 -> icondraw 开奖）
 */
object FreeOrderTask {
    private const val TAG = "FreeOrderTask"

    const val FLAG_SIGNIN = "Eleme_SignIn_Done"
    const val FLAG_LOTTERY_DONE = "Eleme_LuckyStar_Lottery_Done"
    const val FLAG_ETMD_SIGNIN = "Eleme_Etmd_SignIn_Done"
    const val FLAG_ETMD_WON = "Eleme_Etmd_Won_Done"
    const val FLAG_ORDER_FREE = "Eleme_OrderFree_Done"

    private val lock = ReentrantLock()

    fun handle() {
        if (!ElemeTask.elemeFreeOrder.value) return
        if (!lock.tryLock()) return

        try {
            val initCookie = ElemeAuth.ensureCookie()
            if (initCookie.isEmpty() || !ElemeAuth.isBound()) {
                Log.other("饿了么", "[抽免单] 未获取到有效登录凭证或账号未绑定，本轮跳过，请在支付宝打开饿了么小程序完成授权")
                return
            }

            val cookie = ElemeAuth.validateOrRefreshCookie(initCookie)
            if (cookie.isNullOrEmpty()) {
                Log.other("饿了么", "[抽免单] ⚠️ 饿了么会话校验未通过且自动刷新失败，请在支付宝手动打开饿了么小程序完成授权")
                return
            }

            // 1. 免单签到打卡
            runEtmdSignIn(cookie)

            // 2. 免单任务（Collection 2602, bizScene=ETMD）
            Log.other("饿了么", "[抽免单] · 开始免单任务…")
            val taskRes = LuckyStarRpcCall.runTaskScene(
                cookie = cookie,
                bizScene = LuckyStarRpcCall.ETMD_BIZ_SCENE,
                collectionId = LuckyStarRpcCall.ETMD_COLLECTION_ID,
                label = "[抽免单]",
                rewardUnit = "免单卡"
            )
            Log.other(
                "饿了么",
                "[抽免单] 📋 任务汇总: 完成 ${taskRes.actedCount} 项｜领奖 ${taskRes.claimedCount} 项" +
                    (if (taskRes.rewardTotal > 0) "｜获免单卡 ${taskRes.rewardTotal} 张" else "")
            )

            // 3. 拉取免单主会场并统一开奖
            if (Status.hasFlagToday(FLAG_ETMD_WON)) {
                Log.other("饿了么", "[抽免单] 🎯 今日已成功抽中免单，跳过抽奖环节")
                return
            }

            Thread.sleep(RandomUtil.nextGaussianLong(400, 800))
            val mainPageResp = LuckyStarRpcCall.queryEtmdHomepage(cookie, modules = "[\"mainPage\"]")
            val etmdHomeData = mainPageResp?.optJSONObject("data") ?: mainPageResp
            val mainPageData = etmdHomeData?.optJSONObject("mainPage")?.optJSONObject("data")
                ?: etmdHomeData?.optJSONObject("mainPage")

            var currentUnionParams = LuckyStarRpcCall.ETMD_DEFAULT_UNION_PARAMS
            var availableDraws = 0
            if (mainPageData != null) {
                val union = mainPageData.optString("unionParams")
                if (union.isNotEmpty()) currentUnionParams = union
                val homeText = mainPageData.toString()
                val chanceMatch = Regex("可抽(\\d+)次").find(homeText)
                    ?: Regex("当前还有(\\d+)次").find(homeText)
                    ?: Regex("还有(\\d+)次").find(homeText)
                    ?: Regex("(\\d+)次抽奖机会").find(homeText)
                availableDraws = chanceMatch?.groupValues?.get(1)?.toIntOrNull()
                    ?: mainPageData.optJSONObject("popupShareWinV2")
                        ?.optJSONObject("freeCardInfo")?.optInt("count")
                    ?: 0
            }

            val totalDraws = maxOf(availableDraws, taskRes.rewardTotal)
            if (totalDraws > 0) {
                Log.other("饿了么", "[抽免单] 当前可用抽免单机会: ${totalDraws} 次，开始开奖...")
                runDrawLottery(cookie, currentUnionParams, totalDraws)
            } else {
                val tips = mainPageData?.optString("mainCardTips").orEmpty().ifEmpty { "今日 0 次机会" }
                Log.other("饿了么", "[抽免单] ℹ️ 免单抽奖: $tips")
            }
        } catch (t: Throwable) {
            val msg = "[抽免单] ❌ 执行异常: ${t.message}"
            Log.error(TAG, msg)
            Log.other("饿了么", msg)
        } finally {
            lock.unlock()
        }
    }

    private fun runEtmdSignIn(cookie: String) {
        if (Status.hasFlagToday(FLAG_ETMD_SIGNIN)) return
        try {
            val signInfoResp = LuckyStarRpcCall.queryEtmdSignInfo(cookie)
            val signData = signInfoResp?.optJSONObject("data") ?: signInfoResp
            val signed = signData?.optBoolean("signIn", false) ?: false
            val extInfo = signData?.optJSONObject("extInfo")
            val copyId = extInfo?.optString("copyId").orEmpty()

            if (signed) {
                Status.setFlagToday(FLAG_ETMD_SIGNIN)
                val dayIdx = signData?.optInt("index", 1) ?: 1
                Log.other("饿了么", "[抽免单] ℹ️ 免单签到: 今日已签到（连签第 $dayIdx 天）")
                return
            }

            if (copyId.isEmpty()) {
                Log.other("饿了么", "[抽免单] ⚠️ 免单签到查询失败（未获取到 copyId）")
                return
            }

            Thread.sleep(RandomUtil.nextGaussianLong(400, 800))
            val signRes = LuckyStarRpcCall.recordEtmdSignIn(cookie, copyId)
            when {
                signRes.isSuccess -> {
                    Status.setFlagToday(FLAG_ETMD_SIGNIN)
                    val ext = signRes.data?.optJSONObject("ext")
                    val continuous = ext?.optString("continuousSignInDays")?.takeIf { it.isNotEmpty() } ?: "1"
                    val prizeValue = signRes.data?.optJSONArray("stageReward")?.optJSONObject(0)
                        ?.optString("prizeValue")?.takeIf { it.isNotEmpty() } ?: "1"
                    Log.other("饿了么", "[抽免单] ✅ 签到成功: 连签第 $continuous 天，+$prizeValue 次机会")
                }
                Regex("REPEAT|ALREADY|HAS_SIGN|已签到", RegexOption.IGNORE_CASE)
                    .containsMatchIn("${signRes.errorCode} ${signRes.errorMsg}") -> {
                    Status.setFlagToday(FLAG_ETMD_SIGNIN)
                    Log.other("饿了么", "[抽免单] ℹ️ 免单签到: 今日已签到")
                }
                else -> {
                    Log.other("饿了么", "[抽免单] ❌ 签到失败: ${signRes.errorCode}::${signRes.errorMsg}")
                }
            }
        } catch (e: Throwable) {
            Log.error(TAG, "免单签到异常: ${e.message}")
        }
    }

    private fun runDrawLottery(cookie: String, unionParams: String, initialCount: Int) {
        var count = initialCount
        var draws = 0
        var maxDraws = 10
        while (count > 0 && maxDraws > 0) {
            maxDraws--
            Thread.sleep(RandomUtil.nextGaussianLong(900, 1500))
            val drawRes = LuckyStarRpcCall.drawEtmdIcon(cookie, unionParams = unionParams)
            val dataObj = (drawRes.data?.optJSONObject("data") ?: drawRes.data)
                ?: (drawRes.rawJson?.optJSONObject("data")?.let { it.optJSONObject("data") ?: it })
            val floatIcon = dataObj?.optJSONObject("floatIcon")
            val typeEnum = floatIcon?.optString("typeEnum").orEmpty()
            val btnText = floatIcon?.optString("buttonText").orEmpty()
            val innerCode = dataObj?.optString("errorCode").orEmpty().ifEmpty { drawRes.errorCode }
            val innerMsg = dataObj?.optString("errorMessage").orEmpty()
                .ifEmpty { dataObj?.optString("errorMsg").orEmpty() }
                .ifEmpty { drawRes.errorMsg }

            if (drawRes.isSuccess && (innerCode.isEmpty() || innerCode == "0" || innerCode == "SUCCESS")) {
                draws++
                val drawResult = dataObj?.optJSONObject("popupShareWinV2")?.optString("drawResult").orEmpty()
                if (drawResult == "NOT_DRAWN") {
                    Log.other("饿了么", "[抽免单] 🎲 第 $draws 次抽奖: 未中奖 ($btnText)")
                } else {
                    val prizeLabel = parseDrawPrize(dataObj)
                    Log.other("饿了么", "[抽免单] 🎁 第 $draws 次抽奖: $prizeLabel")
                    if (prizeLabel.contains("免单") && !prizeLabel.contains("未抽")) {
                        Status.setFlagToday(FLAG_ETMD_WON)
                        Notify.sendPrizeNotification("🎉 饿了么免单中奖通知", "恭喜在天天抽免单中命中【$prizeLabel】！")
                        break
                    }
                }
            } else if (innerCode == "23" || innerMsg.contains("NO_COUPON_LEFT") || innerMsg.contains("NO_COUPON")) {
                draws++
                Log.other("饿了么", "[抽免单] 🎲 第 $draws 次抽奖: 未中奖 (谢谢惠顾 / NO_COUPON_LEFT)")
                if (typeEnum == "NO_WIN_NO_CHANCE") {
                    Log.other("饿了么", "[抽免单] ℹ️ 抽奖次数已用完 ($btnText)")
                    break
                }
            } else if (innerCode == "25" || innerMsg.contains("机会") || innerMsg.contains("CHANCE")) {
                Log.other("饿了么", "[抽免单] ℹ️ 抽奖机会已用尽")
                break
            } else {
                Log.other("饿了么", "[抽免单] ❌ 抽免单失败: $innerCode::$innerMsg")
                break
            }

            if (typeEnum == "NO_WIN_NO_CHANCE") break
            val mainCards = dataObj?.optJSONArray("mainCard")
                ?: dataObj?.optJSONObject("popupShareWinV2")?.optJSONArray("mainCard")
            val subBtnText = mainCards?.optJSONObject(0)
                ?.optJSONObject("button")?.optString("subButtonText").orEmpty()
            val remainMatch = Regex("(\\d+)次").find(subBtnText)
            count = remainMatch?.groupValues?.get(1)?.toIntOrNull() ?: (count - 1)
            if (count <= 0) break
        }
    }

    /** 对齐 shangou_daily.js parseDrawPrize */
    private fun parseDrawPrize(dataObj: JSONObject?): String {
        if (dataObj == null) return "已抽"
        val win = dataObj.optJSONObject("popupShareWinV2")
        val cards = dataObj.optJSONArray("mainCard")
            ?: win?.optJSONArray("mainCard")
            ?: dataObj.optJSONArray("cardList")
        val first = cards?.optJSONObject(0)
        val name = win?.optString("prizeName")?.takeIf { it.isNotEmpty() }
            ?: first?.optString("couponName")?.takeIf { it.isNotEmpty() }
            ?: first?.optString("cardName")?.takeIf { it.isNotEmpty() }
            ?: dataObj.optString("prizeName")?.takeIf { it.isNotEmpty() }
            ?: ElemeMtopUtil.extractPrizeDesc(dataObj)
        val amount = win?.optString("prizeValue")?.takeIf { it.isNotEmpty() }
            ?: first?.optString("amount")?.takeIf { it.isNotEmpty() }
            ?: first?.optString("number")?.takeIf { it.isNotEmpty() && it != "0" }
            ?: ""
        if (name.isEmpty()) return "已抽（服务端未回奖品名）"
        return if (amount.isNotEmpty()) "$name ×$amount" else name
    }
}
