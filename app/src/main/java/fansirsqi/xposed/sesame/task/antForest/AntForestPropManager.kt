package fansirsqi.xposed.sesame.task.antForest

import android.annotation.SuppressLint
import fansirsqi.xposed.sesame.data.Status
import fansirsqi.xposed.sesame.entity.VitalityStore.Companion.getNameById
import fansirsqi.xposed.sesame.hook.Toast
import fansirsqi.xposed.sesame.task.antForest.Privilege.youthPrivilege
import fansirsqi.xposed.sesame.util.GlobalThreadPools
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.ResChecker
import fansirsqi.xposed.sesame.util.TimeFormatter
import fansirsqi.xposed.sesame.util.TimeUtil
import fansirsqi.xposed.sesame.util.maps.UserMap
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.Objects
import java.util.function.Consumer
import java.util.function.Supplier

/**
 * 蚂蚁森林背包查询、活力值兑换、道具赠送与道具卡使用管理器。
 */
internal class AntForestPropManager(private val host: AntForest) {

    private var cachedBagObject: JSONObject? = null
    private var lastQueryPropListTime: Long = 0

    @JvmRecord
    private data class PropConfig(
        val propName: String?,
        val propTypes: Array<String>?,
        val condition: Supplier<Boolean?>?,
        val exchangeFunction: Supplier<Boolean?>?,
        val endTimeUpdater: Consumer<Long?>?
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (javaClass != other?.javaClass) return false
            other as PropConfig
            if (propName != other.propName) return false
            if (!propTypes.contentEquals(other.propTypes)) return false
            if (condition != other.condition) return false
            if (exchangeFunction != other.exchangeFunction) return false
            if (endTimeUpdater != other.endTimeUpdater) return false
            return true
        }

        override fun hashCode(): Int {
            var result = propName?.hashCode() ?: 0
            result = 31 * result + (propTypes?.contentHashCode() ?: 0)
            result = 31 * result + (condition?.hashCode() ?: 0)
            result = 31 * result + (exchangeFunction?.hashCode() ?: 0)
            result = 31 * result + (endTimeUpdater?.hashCode() ?: 0)
            return result
        }
    }

    fun handleVitalityExchange() {
        try {
            Vitality.initVitality("SC_ASSETS")
            val exchangeList = host.vitalityExchangeList!!.value
            for (entry in exchangeList.entries) {
                val skuId = entry.key
                val count = entry.value
                if (count == null || count <= 0) {
                    Log.runtime(TAG, "无效的count值: skuId=$skuId, count=$count")
                    continue
                }
                while (Status.canVitalityExchangeToday(skuId, count)) {
                    if (!Vitality.handleVitalityExchange(skuId)) {
                        Log.runtime(TAG, "活力值兑换失败: " + getNameById(skuId))
                        break
                    }
                    GlobalThreadPools.sleepCompat(1000L)
                }
            }
        } catch (t: Throwable) {
            host.handleException("handleVitalityExchange", t)
        }
    }

    fun exchangeEnergyShield(): Boolean {
        val spuId = "CR20230517000497"
        val skuId = "CR20230516000370"
        if (!Status.canVitalityExchangeToday(skuId, 1)) {
            return false
        }
        return Vitality.VitalityExchange(spuId, skuId, "保护罩")
    }

    fun exchangeStealthCard(): Boolean {
        val skuId = "SK20230521000206"
        val spuId = "SP20230521000082"
        if (!Status.canVitalityExchangeToday(skuId, 1)) {
            return false
        }
        return Vitality.VitalityExchange(spuId, skuId, "隐身卡")
    }

    fun exchangeDoubleCard(): Boolean {
        if (Vitality.handleVitalityExchange("SK20240805004754")) {
            return true
        }
        return Vitality.handleVitalityExchange("CR20230516000363")
    }

    fun shouldRenewShield(shieldEnd: Long, nowMillis: Long, propExpireTime: Long? = null): Boolean =
        AntForestPropPolicy.shouldRenewShield(shieldEnd, nowMillis, propExpireTime)

    @SuppressLint("DefaultLocale")
    fun shouldRenewEnergyBomb(bombEnd: Long, nowMillis: Long): Boolean {
        val status = AntForestPropPolicy.evaluateRenewWindow(
            endTime = bombEnd,
            nowMillis = nowMillis,
            renewThresholdMs = AntForestPropPolicy.BOMB_RENEW_THRESHOLD_MS,
            maxDurationAfterRenewMs = AntForestPropPolicy.BOMB_MAX_DURATION_MS,
            renewDurationMs = TimeFormatter.ONE_DAY_MS
        )
        return when (status) {
            AntForestPropPolicy.RenewStatus.ANOMALOUS_PAST -> {
                Log.runtime(TAG, "[炸弹卡] ⚠️ 检测到异常时间数据(${TimeUtil.getCommonDate(bombEnd)})，跳过检查")
                false
            }
            AntForestPropPolicy.RenewStatus.EXPIRED -> {
                Log.runtime(TAG, "[炸弹卡] 已过期，立即续写；end=${TimeUtil.getCommonDate(bombEnd)}, now=${TimeUtil.getCommonDate(nowMillis)}")
                true
            }
            AntForestPropPolicy.RenewStatus.INACTIVE -> {
                Log.runtime(TAG, "[炸弹卡] 未生效，尝试使用")
                true
            }
            AntForestPropPolicy.RenewStatus.NEED_RENEW -> {
                Log.runtime(
                    TAG,
                    String.format(
                        "[炸弹卡] 🔄 需要续写 - 剩余时间[%s] ≤ 续写阈值[%s]",
                        TimeFormatter.formatRemainingTime(bombEnd - nowMillis),
                        TimeFormatter.formatRemainingTime(AntForestPropPolicy.BOMB_RENEW_THRESHOLD_MS)
                    )
                )
                true
            }
            AntForestPropPolicy.RenewStatus.NO_NEED -> {
                Log.runtime(
                    TAG,
                    String.format(
                        "[炸弹卡] ✅ 无需续写 - 剩余时间[%s] > 续写阈值[%s]",
                        TimeFormatter.formatRemainingTime(bombEnd - nowMillis),
                        TimeFormatter.formatRemainingTime(AntForestPropPolicy.BOMB_RENEW_THRESHOLD_MS)
                    )
                )
                false
            }
        }
    }

    @SuppressLint("DefaultLocale")
    fun shouldRenewDoubleCard(doubleEnd: Long, nowMillis: Long): Boolean {
        val status = AntForestPropPolicy.evaluateRenewWindow(
            endTime = doubleEnd,
            nowMillis = nowMillis,
            renewThresholdMs = AntForestPropPolicy.DOUBLE_RENEW_THRESHOLD_MS
        )
        return when (status) {
            AntForestPropPolicy.RenewStatus.ANOMALOUS_PAST -> {
                Log.runtime(TAG, "[双击卡] ⚠️ 检测到异常时间数据(${TimeUtil.getCommonDate(doubleEnd)})，跳过检查")
                false
            }
            AntForestPropPolicy.RenewStatus.EXPIRED -> {
                Log.runtime(TAG, "[双击卡] 已过期，立即续写；end=${TimeUtil.getCommonDate(doubleEnd)}, now=${TimeUtil.getCommonDate(nowMillis)}")
                true
            }
            AntForestPropPolicy.RenewStatus.INACTIVE -> {
                Log.runtime(TAG, "[双击卡] 未生效，尝试使用")
                true
            }
            AntForestPropPolicy.RenewStatus.NEED_RENEW -> {
                Log.runtime(
                    TAG,
                    String.format(
                        "[双击卡] 🔄 需要续写 - 剩余时间[%s] ≤ 续写阈值[%s]",
                        TimeFormatter.formatRemainingTime(doubleEnd - nowMillis),
                        TimeFormatter.formatRemainingTime(AntForestPropPolicy.DOUBLE_RENEW_THRESHOLD_MS)
                    )
                )
                true
            }
            AntForestPropPolicy.RenewStatus.NO_NEED -> {
                Log.runtime(
                    TAG,
                    String.format(
                        "[双击卡] ✅ 无需续写 - 剩余时间[%s] > 续写阈值[%s]",
                        TimeFormatter.formatRemainingTime(doubleEnd - nowMillis),
                        TimeFormatter.formatRemainingTime(AntForestPropPolicy.DOUBLE_RENEW_THRESHOLD_MS)
                    )
                )
                false
            }
        }
    }

    fun giveProp() {
        val set = host.whoYouWantToGiveTo!!.value
        if (!set.isEmpty()) {
            for (userId in set) {
                if (host.selfId != userId) {
                    giveProp(userId)
                    break
                }
            }
        }
    }

    fun giveProp(targetUserId: String?) {
        try {
            do {
                val propListJo = JSONObject(AntForestRpcCall.queryPropList(true))
                if (ResChecker.checkRes(TAG + "查询道具列表失败:", propListJo)) {
                    val forestPropVOList = propListJo.optJSONArray("forestPropVOList")
                    if (forestPropVOList != null && forestPropVOList.length() > 0) {
                        val propJo = forestPropVOList.getJSONObject(0)
                        val giveConfigId = propJo.getJSONObject("giveConfigVO").getString("giveConfigId")
                        val holdsNum = propJo.optInt("holdsNum", 0)
                        val propName = propJo.getJSONObject("propConfigVO").getString("propName")
                        val propId = propJo.getJSONArray("propIdList").getString(0)
                        val giveResultJo = JSONObject(
                            AntForestRpcCall.giveProp(giveConfigId, propId, targetUserId)
                        )
                        if (ResChecker.checkRes(TAG + "赠送道具失败:", giveResultJo)) {
                            Log.forest("赠送道具🎭[" + UserMap.getMaskName(targetUserId) + "]#" + propName)
                            GlobalThreadPools.sleepCompat(1500)
                        } else {
                            val rt = giveResultJo.getString("resultDesc")
                            Log.runtime(rt)
                            Log.runtime(giveResultJo.toString())
                            if (rt.contains("异常")) {
                                return
                            }
                        }
                        if (holdsNum <= 1 && forestPropVOList.length() == 1) {
                            break
                        }
                    }
                } else {
                    Log.runtime(TAG, "赠送道具查询结果" + propListJo.getString("resultDesc"))
                }
            } while (true)
        } catch (th: Throwable) {
            Log.printStackTrace(TAG, "giveProp err", th)
        }
    }

    fun queryPropList(): JSONObject? = queryPropList(false)

    @Synchronized
    fun queryPropList(forceRefresh: Boolean): JSONObject? {
        val now = System.currentTimeMillis()
        if (!forceRefresh && cachedBagObject != null && now - lastQueryPropListTime < 5000) {
            return cachedBagObject
        }
        try {
            val response = AntForestRpcCall.queryPropList(false)
            if (response.isNullOrBlank()) {
                return null
            }
            val bagObject = JSONObject(response)
            if (bagObject.optBoolean("success")) {
                cachedBagObject = bagObject
                lastQueryPropListTime = now
                return bagObject
            } else {
                Log.runtime(TAG, "刷新背包失败: " + bagObject.optString("resultDesc"))
            }
        } catch (th: Throwable) {
            host.handleException("queryPropList", th)
        }
        return null
    }

    fun findPropBag(bagObject: JSONObject?, propType: String): JSONObject? {
        if (Objects.isNull(bagObject)) {
            return null
        }
        try {
            val forestPropVOList = bagObject!!.getJSONArray("forestPropVOList")
            for (i in 0..<forestPropVOList.length()) {
                val forestPropVO = forestPropVOList.getJSONObject(i)
                val propConfigVO = forestPropVO.getJSONObject("propConfigVO")
                val currentPropType = propConfigVO.getString("propType")
                if (propType == currentPropType) {
                    return forestPropVO
                }
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, "findPropBag err", e)
        }
        return null
    }

    fun showBag() {
        val bagObject = queryPropList(true)
        if (Objects.isNull(bagObject)) {
            return
        }
        try {
            val forestPropVOList = bagObject?.optJSONArray("forestPropVOList") ?: return
            val logBuilder = StringBuilder("\n======= 背包道具列表 =======\n")
            for (i in 0..<forestPropVOList.length()) {
                val prop = forestPropVOList.optJSONObject(i) ?: continue
                val propConfig = prop.optJSONObject("propConfigVO") ?: continue
                val propName = propConfig.optString("propName")
                val propType = prop.optString("propType")
                val holdsNum = prop.optInt("holdsNum")
                val expireTime = prop.optLong("recentExpireTime", 0)
                logBuilder.append("道具: ").append(propName)
                    .append(" | 数量: ").append(holdsNum)
                    .append(" | 类型: ").append(propType)
                if (expireTime > 0) {
                    val formattedDate = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
                        .format(Date(expireTime))
                    logBuilder.append(" | 过期时间: ").append(formattedDate)
                }
                logBuilder.append("\n")
            }
            logBuilder.append("==========================")
            Log.runtime(TAG, logBuilder.toString())
        } catch (e: Exception) {
            Log.printStackTrace(TAG, "showBag err", e)
        }
    }

    fun usePropBag(propJsonObj: JSONObject?, needRefreshHome: Boolean = true): Boolean {
        if (propJsonObj == null) {
            Log.runtime(TAG, "要使用的道具不存在！")
            return false
        }
        try {
            val propId = propJsonObj.getJSONArray("propIdList").getString(0)
            val propConfigVO = propJsonObj.getJSONObject("propConfigVO")
            val propType = propConfigVO.getString("propType")
            val holdsNum = propJsonObj.optInt("holdsNum")
            val propName = propConfigVO.getString("propName")
            AntForestPropHelpers.propEmoji(propName)
            val propExpireTime = propJsonObj.optLong("recentExpireTime", 0L).takeIf { it > 0L } ?: Long.MAX_VALUE
            if (propExpireTime <= System.currentTimeMillis()) {
                Log.runtime(TAG, "道具[$propName]已过期，跳过使用")
                return false
            }
            val previousShieldEnd = host.shieldEndTime
            val jo: JSONObject?
            val propGroup = AntForestRpcCall.getPropGroup(propType)
            val isRenewable = propGroup == "shield" || AntForestPropHelpers.isRenewableProp(propType)
            Log.runtime(
                TAG,
                "道具 $propName (类型: $propType), 是否可续用: $isRenewable, 当前持有数量: $holdsNum"
            )
            if (isRenewable) {
                val checkResponseStr = AntForestRpcCall.consumeProp(propGroup, propId, propType, false)
                val checkResponse = JSONObject(checkResponseStr)
                val resData = checkResponse.optJSONObject("resData") ?: checkResponse
                val status = resData.optString("usePropStatus")
                if (status.startsWith("NEED_CONFIRM") ||
                    ("REPLACE" == status && resData.optJSONObject("userPropVO") == null)
                ) {
                    if (propGroup == "shield" &&
                        !shouldRenewShield(host.shieldEndTime, System.currentTimeMillis(), propExpireTime)
                    ) {
                        Log.runtime(TAG, "保护罩已不满足当前续用条件，停止二次确认")
                        return false
                    }
                    Log.runtime(TAG, propName + "需要二次确认，发送确认请求...")
                    GlobalThreadPools.sleepCompat(2000)
                    val confirmResponseStr = AntForestRpcCall.consumeProp(propGroup, propId, propType, true)
                    jo = JSONObject(confirmResponseStr)
                } else {
                    jo = checkResponse
                }
            } else {
                val consumeResponse = AntForestRpcCall.consumeProp2(propGroup, propId, propType)
                jo = JSONObject(consumeResponse)
            }

            if (ResChecker.checkRes(TAG + "使用道具失败:", jo)) {
                val userProp = jo.optJSONObject("userPropVO")
                val reportedEndTime = userProp?.optLong("endTime", 0L) ?: 0L
                if (propGroup == "shield" && reportedEndTime > System.currentTimeMillis()) {
                    host.shieldEndTime = reportedEndTime
                }
                if (needRefreshHome) {
                    host.updateSelfHomePage()
                }
                if (propGroup == "shield") {
                    val confirmNow = System.currentTimeMillis()
                    if (host.shieldEndTime <= maxOf(previousShieldEnd, confirmNow)) {
                        Log.error(TAG, "道具[$propName]响应成功但生效状态未确认，停止本轮使用")
                        return false
                    }
                }
                val usedPropName = userProp?.optString("propName")?.takeIf { it.isNotBlank() } ?: propName
                Log.runtime(TAG, "已使用$usedPropName")
                return true
            } else {
                val errorData = jo.optJSONObject("resData") ?: jo
                val resultDesc = errorData.optString("resultDesc", "未知错误")
                Log.runtime("使用道具失败: $resultDesc")
                Toast.show(resultDesc)
                return false
            }
        } catch (th: Throwable) {
            Log.printStackTrace(TAG, "usePropBag err", th)
            return false
        }
    }

    fun useDoubleCard(bagObject: JSONObject) {
        try {
            if (!Status.canDoubleToday(host.doubleCountLimit?.value ?: 0)) {
                Log.runtime(TAG, "双击卡使用条件检查: 今日次数已达上限")
                return
            }
            if (!bagObject.optBoolean("success")) {
                Log.runtime(TAG, "背包数据异常，无法使用双击卡$bagObject")
                return
            }
            val forestPropVOList = bagObject.optJSONArray("forestPropVOList") ?: return

            var hasProp = false
            for (i in 0..<forestPropVOList.length()) {
                val prop = forestPropVOList.optJSONObject(i)
                if (prop != null && "doubleClick" == prop.optString("propGroup")) {
                    hasProp = true
                    break
                }
            }

            if (!hasProp && host.doubleCardConstant!!.value) {
                Log.runtime(TAG, "背包中没有双击卡，尝试兑换...")
                if (exchangeDoubleCard()) {
                    val newBagObject = queryPropList()
                    if (newBagObject != null && newBagObject.optJSONArray("forestPropVOList") != null) {
                        useDoubleCard(newBagObject)
                        return
                    }
                }
            }

            val doubleClickProps: MutableList<JSONObject> = ArrayList()
            val choice = host.doubleCard!!.value
            for (i in 0..<forestPropVOList.length()) {
                val prop = forestPropVOList.optJSONObject(i)
                if (prop != null && "doubleClick" == prop.optString("propGroup")) {
                    if (choice == AntForest.ApplyPropType.ALL) {
                        doubleClickProps.add(prop)
                    } else if (choice == AntForest.ApplyPropType.ONLY_LIMIT_TIME) {
                        val propType = prop.optString("propType")
                        if (propType.contains("LIMIT_TIME") || propType.contains("DAYS")) {
                            doubleClickProps.add(prop)
                        }
                    }
                }
            }
            if (doubleClickProps.isEmpty()) {
                Log.runtime(TAG, "根据设置，背包中没有需要使用的双击卡")
                return
            }

            Collections.sort(doubleClickProps) { p1: JSONObject?, p2: JSONObject? ->
                val expireTime1 = p1!!.optLong("recentExpireTime", Long.MAX_VALUE)
                val expireTime2 = p2!!.optLong("recentExpireTime", Long.MAX_VALUE)
                expireTime1.compareTo(expireTime2)
            }

            Log.runtime(TAG, "扫描到" + doubleClickProps.size + "种双击卡，将按过期顺序尝试使用...")

            var success = false
            for (propObj in doubleClickProps) {
                val propType = propObj.optString("propType")
                val propName = propObj.optJSONObject("propConfigVO")?.optString("propName") ?: ""

                if ("ENERGY_DOUBLE_CLICK" == propType && !host.hasDoubleCardTime()) {
                    continue
                }

                if ("LIMIT_TIME_ENERGY_DOUBLE_CLICK" == propType && choice == AntForest.ApplyPropType.ONLY_LIMIT_TIME) {
                    val expireTime = propObj.optLong("recentExpireTime", 0)
                    if (expireTime > 0 && (expireTime - System.currentTimeMillis() > 2 * 24 * 60 * 60 * 1000L)) {
                        continue
                    }
                }

                Log.runtime(TAG, "尝试使用卡: $propName")
                if (usePropBag(propObj)) {
                    host.doubleEndTime = System.currentTimeMillis() + 5 * TimeFormatter.ONE_MINUTE_MS
                    Status.doubleToday()
                    success = true
                    break
                }
            }

            if (!success) {
                Log.runtime(TAG, "所有可用的双击卡均不满足使用条件")
            }
        } catch (th: Throwable) {
            host.handleException("useDoubleCard", th)
        }
    }

    fun useStealthCard(bagObject: JSONObject?): Boolean {
        val config = PropConfig(
            "隐身卡",
            arrayOf("LIMIT_TIME_STEALTH_CARD", "STEALTH_CARD"),
            null,
            { exchangeStealthCard() },
            { time: Long? -> host.stealthEndTime = time!! + TimeFormatter.ONE_DAY_MS }
        )
        return usePropTemplate(bagObject, config, host.stealthCardConstant!!.value)
    }

    fun useShieldCard(bagObject: JSONObject?) {
        try {
            val now = System.currentTimeMillis()
            val choice = host.shieldCard?.value ?: AntForest.ApplyPropType.CLOSE
            Log.runtime(TAG, "尝试使用保护罩...")

            val shieldTypes = listOf(
                "LIMIT_TIME_ENERGY_SHIELD_TREE",
                "LIMIT_TIME_ENERGY_SHIELD",
                "ENERGY_SHIELD_YONGJIU",
                "RUIHE_ENERGY_SHIELD",
                "PK_SEASON1_ENERGY_SHIELD_TREE",
                "ENERGY_SHIELD"
            )

            val availableShields: MutableList<JSONObject> = ArrayList()
            val forestPropVOList = bagObject?.optJSONArray("forestPropVOList")

            if (forestPropVOList != null) {
                for (i in 0..<forestPropVOList.length()) {
                    val prop = forestPropVOList.optJSONObject(i) ?: continue
                    val propType = prop.optJSONObject("propConfigVO")?.optString("propType") ?: ""
                    if (!shieldTypes.contains(propType)) {
                        continue
                    }
                    val expireTime = prop.optLong("recentExpireTime", 0L).takeIf { it > 0L } ?: Long.MAX_VALUE
                    if (expireTime <= now ||
                        (choice == AntForest.ApplyPropType.ONLY_LIMIT_TIME && expireTime == Long.MAX_VALUE) ||
                        !shouldRenewShield(host.shieldEndTime, now, expireTime)
                    ) {
                        continue
                    }
                    availableShields.add(prop)
                }
            }

            if (availableShields.isEmpty()) {
                if (!shouldRenewShield(host.shieldEndTime, now, Long.MAX_VALUE)) {
                    Log.runtime(TAG, "保护罩未到正常续用时机，且无需要提前使用的临期库存")
                    return
                }
                if (host.youthPrivilege?.value == true) {
                    Log.runtime(TAG, "尝试通过青春特权获取保护罩...")
                    if (youthPrivilege()) {
                        val freshBag = host.querySelfHome()
                        val freshPropList = freshBag?.optJSONArray("forestPropVOList")
                        if (freshPropList != null) {
                            for (i in 0..<freshPropList.length()) {
                                val prop = freshPropList.optJSONObject(i) ?: continue
                                val propType = prop.optJSONObject("propConfigVO")?.optString("propType") ?: ""
                                if ("LIMIT_TIME_ENERGY_SHIELD_TREE" == propType) {
                                    availableShields.add(prop)
                                }
                            }
                        }
                    }
                }

                if (availableShields.isEmpty() && host.shieldCardConstant?.value == true) {
                    Log.runtime(TAG, "尝试通过活力值兑换保护罩...")
                    if (exchangeEnergyShield()) {
                        val exchangeBag = host.querySelfHome()
                        val exchangePropList = exchangeBag?.optJSONArray("forestPropVOList")
                        if (exchangePropList != null) {
                            for (i in 0..<exchangePropList.length()) {
                                val prop = exchangePropList.optJSONObject(i) ?: continue
                                val propType = prop.optJSONObject("propConfigVO")?.optString("propType") ?: ""
                                if ("LIMIT_TIME_ENERGY_SHIELD" == propType) {
                                    availableShields.add(prop)
                                }
                            }
                        }
                    }
                }
            }

            val shieldObj = availableShields.minByOrNull {
                it.optLong("recentExpireTime", 0L).takeIf { expiry -> expiry > 0L } ?: Long.MAX_VALUE
            }
            if (shieldObj != null) {
                val propName = shieldObj.optJSONObject("propConfigVO")?.optString("propName")
                    ?: shieldObj.optJSONObject("propConfigVO")?.optString("propType") ?: ""
                Log.runtime(TAG, "尝试使用保护罩: $propName")
                if (usePropBag(shieldObj)) {
                    Log.runtime(TAG, "保护罩使用成功: $propName")
                } else {
                    Log.runtime(TAG, "保护罩使用未确认: $propName，等待下轮状态回查")
                }
                return
            }
            Log.runtime(TAG, "背包中未找到符合设置的可用保护罩")
        } catch (th: Throwable) {
            Log.printStackTrace(TAG, "useShieldCard err", th)
        }
    }

    fun useBubbleBoostCard(bag: JSONObject? = queryPropList()) {
        try {
            val selfHomeObj = host.querySelfHome()
            if (selfHomeObj == null) {
                Log.runtime(TAG, "无法获取自己主页信息，跳过使用加速卡")
                return
            }
            val serverTime = selfHomeObj.optLong("now", System.currentTimeMillis())
            val bubbles = selfHomeObj.optJSONArray("bubbles")
            var hasWaitingBubbles = false
            if (bubbles != null && bubbles.length() > 0) {
                for (i in 0..<bubbles.length()) {
                    val bubble = bubbles.getJSONObject(i)
                    val bubbleCount = bubble.getInt("fullEnergy")
                    if (bubbleCount <= 0) {
                        continue
                    }
                    val produceTime = bubble.optLong("produceTime", 0L)
                    if (produceTime > 0 && produceTime > serverTime) {
                        hasWaitingBubbles = true
                        break
                    }
                }
            }
            if (!hasWaitingBubbles) {
                Log.runtime(TAG, "自己当前没有未来才会成熟的能量球，不使用加速卡")
                return
            }

            var jo = findPropBag(bag, "LIMIT_TIME_ENERGY_BUBBLE_BOOST")
            if (jo == null) {
                youthPrivilege()
                jo = findPropBag(queryPropList(), "LIMIT_TIME_ENERGY_BUBBLE_BOOST")
                if (jo == null) {
                    jo = findPropBag(bag, "BUBBLE_BOOST")
                }
            }
            if (jo != null) {
                val propName = jo.getJSONObject("propConfigVO").getString("propName")
                if (usePropBag(jo, needRefreshHome = false)) {
                    Log.forest("使用加速卡🌪[$propName]")
                    host.collectSelfEnergyImmediately("加速卡")
                }
            } else {
                Log.runtime(TAG, "背包中无可用加速卡")
            }
        } catch (th: Throwable) {
            Log.printStackTrace(TAG, "useBubbleBoostCard err", th)
        }
    }

    fun userobExpandCard(bag: JSONObject? = queryPropList()): Boolean {
        var used = false
        try {
            var jo = findPropBag(bag, "VITALITY_ROB_EXPAND_CARD_1.1_3DAYS")
            if (jo != null && usePropBag(jo)) {
                host.robExpandCardEndTime = System.currentTimeMillis() + 1000 * 60 * 5
                used = true
            }
            jo = findPropBag(bag, "SHAMO_ROB_EXPAND_CARD_1.5_1DAYS")
            if (jo != null && usePropBag(jo)) {
                host.robExpandCardEndTime = System.currentTimeMillis() + 1000 * 60 * 5
                used = true
            }
        } catch (th: Throwable) {
            Log.printStackTrace(TAG, "userobExpandCard err", th)
        }
        return used
    }

    suspend fun useEnergyRainChanceCard() {
        try {
            if (Status.hasFlagToday("AntForest::useEnergyRainChanceCard")) {
                return
            }
            val propTypes = arrayOf("LIMIT_TIME_ENERGY_RAIN_CHANCE", "ENERGY_RAIN_CHANCE")
            for (propType in propTypes) {
                while (true) {
                    val jo = findPropBag(queryPropList(true), propType) ?: break
                    if (usePropBag(jo)) {
                        Log.runtime(TAG, "成功使用一个能量雨道具: $propType")
                        delay(2000)
                    } else {
                        break
                    }
                }

                if (propType == "LIMIT_TIME_ENERGY_RAIN_CHANCE") {
                    val skuInfo = Vitality.findSkuInfoBySkuName("能量雨次卡")
                    if (skuInfo != null) {
                        val skuId = skuInfo.getString("skuId")
                        if (Status.canVitalityExchangeToday(skuId, 1)) {
                            if (Vitality.VitalityExchange(
                                    skuInfo.getString("spuId"),
                                    skuId,
                                    "限时能量雨机会"
                                )
                            ) {
                                delay(1000)
                                val joExchanged = findPropBag(queryPropList(true), propType)
                                if (joExchanged != null && usePropBag(joExchanged)) {
                                    delay(1000)
                                }
                            }
                        }
                    }
                }
            }
            Status.setFlagToday("AntForest::useEnergyRainChanceCard")
            Log.runtime(TAG, "所有能量雨卡已处理完毕")
        } catch (th: Throwable) {
            Log.printStackTrace(TAG, "useEnergyRainChanceCard err", th)
        }
    }

    fun useEnergyBombCard(bagObject: JSONObject?) {
        try {
            Log.runtime(TAG, "尝试使用炸弹卡...")
            var jo = findPropBag(bagObject, "ENERGY_BOMB_CARD")
            if (jo == null) {
                Log.runtime(TAG, "背包中没有炸弹卡，尝试兑换...")
                val skuInfo = Vitality.findSkuInfoBySkuName("能量炸弹卡")
                if (skuInfo == null) {
                    Log.runtime(TAG, "活力值商店中未找到炸弹卡。")
                    return
                }

                val skuId = skuInfo.getString("skuId")
                if (Status.canVitalityExchangeToday(skuId, 1)) {
                    if (Vitality.VitalityExchange(
                            skuInfo.getString("spuId"),
                            skuId,
                            "能量炸弹卡"
                        )
                    ) {
                        jo = findPropBag(queryPropList(), "ENERGY_BOMB_CARD")
                    }
                } else {
                    Log.runtime(TAG, "今日炸弹卡兑换次数已达上限。")
                }
            }

            if (jo != null) {
                Log.runtime(TAG, "找到炸弹卡，准备使用: $jo")
                if (usePropBag(jo)) {
                    host.updateSelfHomePage()
                    Log.runtime(TAG, "能量炸弹卡使用成功，已刷新结束时间")
                }
            } else {
                Log.runtime(TAG, "背包中未找到任何可用炸弹卡。")
                host.updateSelfHomePage()
            }
        } catch (th: Throwable) {
            Log.printStackTrace(TAG, "useEnergyBombCard err", th)
        }
    }

    private fun usePropTemplate(bagObject: JSONObject?, config: PropConfig, constantMode: Boolean): Boolean {
        try {
            if (config.condition != null && !config.condition.get()!!) {
                Log.runtime(TAG, "不满足使用" + config.propName + "的条件")
                return false
            }
            Log.runtime(TAG, "尝试使用" + config.propName + "...")
            var propObj: JSONObject? = null
            for (propType in config.propTypes!!) {
                propObj = findPropBag(bagObject, propType)
                if (propObj != null) break
            }
            if (propObj == null && constantMode && config.exchangeFunction != null) {
                Log.runtime(TAG, "背包中没有" + config.propName + "，尝试兑换...")
                if (config.exchangeFunction.get() == true) {
                    for (propType in config.propTypes) {
                        propObj = findPropBag(queryPropList(), propType)
                        if (propObj != null) break
                    }
                }
            }
            if (propObj != null) {
                if ("双击卡" == config.propName) {
                    val propType = propObj.optString("propType")
                    if ("ENERGY_DOUBLE_CLICK" == propType && !host.hasDoubleCardTime()) {
                        Log.runtime(TAG, "跳过双击卡[$propType]，当前不在指定使用时间段内")
                        return false
                    }
                }
                Log.runtime(TAG, "找到" + config.propName + "，准备使用: " + propObj)
                if (usePropBag(propObj)) {
                    config.endTimeUpdater?.accept(System.currentTimeMillis())
                    return true
                }
                return false
            } else {
                Log.runtime(TAG, "背包中未找到任何可用的" + config.propName)
                return false
            }
        } catch (th: Throwable) {
            host.handleException("use" + config.propName, th)
            return false
        }
    }

    companion object {
        private val TAG: String = AntForest.TAG
    }
}
