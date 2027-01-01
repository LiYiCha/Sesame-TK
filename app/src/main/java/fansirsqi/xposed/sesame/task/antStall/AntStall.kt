package fansirsqi.xposed.sesame.task.antStall

import android.util.Base64
import fansirsqi.xposed.sesame.data.Status
import fansirsqi.xposed.sesame.data.StatusFlags
import fansirsqi.xposed.sesame.entity.AlipayUser
import fansirsqi.xposed.sesame.model.ModelFields
import fansirsqi.xposed.sesame.model.ModelGroup
import fansirsqi.xposed.sesame.model.modelFieldExt.BooleanModelField
import fansirsqi.xposed.sesame.model.modelFieldExt.ChoiceModelField
import fansirsqi.xposed.sesame.model.modelFieldExt.IntegerModelField
import fansirsqi.xposed.sesame.model.modelFieldExt.SelectModelField
import fansirsqi.xposed.sesame.task.ModelTask
import fansirsqi.xposed.sesame.util.GlobalThreadPools
import fansirsqi.xposed.sesame.util.JsonUtil
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.RandomUtil
import fansirsqi.xposed.sesame.util.ResChecker
import fansirsqi.xposed.sesame.util.TimeCounter
import fansirsqi.xposed.sesame.util.TimeUtil
import fansirsqi.xposed.sesame.util.maps.UserMap
import org.json.JSONArray
import org.json.JSONObject
import java.util.LinkedList
import java.util.Queue

/**
 * @file AntStall.kt
 * @brief 蚂蚁新村任务模块
 * @author Constanline
 * @since 2023/08/22
 */
class AntStall : ModelTask() {
    private val taskHelper by lazy { AntStallTaskHelper(this) }
    private val manureHelper by lazy { AntStallManureHelper(this) }

    /**
     * @brief 摊位数据类
     * @property userId 用户ID
     * @property hot 热度值
     */
    private data class Seat(val userId: String, val hot: Int)

    // 配置字段
    private lateinit var stallAutoOpen: BooleanModelField
    private lateinit var stallOpenType: ChoiceModelField
    private lateinit var stallOpenList: SelectModelField
    private lateinit var stallAutoClose: BooleanModelField
    private lateinit var stallAutoTicket: BooleanModelField
    internal lateinit var stallTicketType: ChoiceModelField
    internal lateinit var stallTicketList: SelectModelField
    internal lateinit var stallAutoTask: BooleanModelField
    internal lateinit var stallReceiveAward: BooleanModelField
    private lateinit var stallWhiteList: SelectModelField
    private lateinit var stallBlackList: SelectModelField
    private lateinit var stallAllowOpenReject: BooleanModelField
    private lateinit var stallAllowOpenTime: IntegerModelField
    private lateinit var stallSelfOpenTime: IntegerModelField
    private lateinit var stallDonate: BooleanModelField
    internal lateinit var stallInviteRegister: BooleanModelField
    private lateinit var stallThrowManure: BooleanModelField
    internal lateinit var stallThrowManureType: ChoiceModelField
    internal lateinit var stallThrowManureList: SelectModelField
    private lateinit var stallInviteShop: BooleanModelField
    private lateinit var stallInviteShopType: ChoiceModelField
    private lateinit var stallInviteShopList: SelectModelField
    private lateinit var roadmap: BooleanModelField
    internal lateinit var stallInviteRegisterList: SelectModelField
    internal lateinit var assistFriendList: SelectModelField

    override fun getName(): String = "新村"

    override fun getGroup(): ModelGroup = ModelGroup.STALL

    override fun getIcon(): String = "AntStall.png"

    override fun getFields(): ModelFields {
        return ModelFields().apply {
            addField(BooleanModelField("stallAutoOpen", "摆摊 | 开启", false).also {
                stallAutoOpen = it
            })
            addField(
                ChoiceModelField(
                    "stallOpenType",
                    "摆摊 | 动作",
                    StallOpenType.OPEN,
                    StallOpenType.nickNames
                ).also { stallOpenType = it })
            addField(
                SelectModelField(
                    "stallOpenList",
                    "摆摊 | 好友列表",
                    LinkedHashSet(),
                    AlipayUser::getList
                ).also { stallOpenList = it })
            addField(
                BooleanModelField(
                    "stallAutoClose",
                    "收摊 | 开启",
                    false
                ).also { stallAutoClose = it })
            addField(
                IntegerModelField(
                    "stallSelfOpenTime",
                    "收摊 | 摆摊时长(分钟)",
                    120
                ).also { stallSelfOpenTime = it })
            addField(
                BooleanModelField(
                    "stallAutoTicket",
                    "贴罚单 | 开启",
                    false
                ).also { stallAutoTicket = it })
            addField(
                ChoiceModelField(
                    "stallTicketType",
                    "贴罚单 | 动作",
                    StallTicketType.DONT_TICKET,
                    StallTicketType.nickNames
                ).also { stallTicketType = it })
            addField(
                SelectModelField(
                    "stallTicketList",
                    "贴罚单 | 好友列表",
                    LinkedHashSet(),
                    AlipayUser::getList
                ).also { stallTicketList = it })
            addField(
                BooleanModelField(
                    "stallThrowManure",
                    "丢肥料 | 开启",
                    false
                ).also { stallThrowManure = it })
            addField(
                ChoiceModelField(
                    "stallThrowManureType",
                    "丢肥料 | 动作",
                    StallThrowManureType.DONT_THROW,
                    StallThrowManureType.nickNames
                ).also { stallThrowManureType = it })
            addField(
                SelectModelField(
                    "stallThrowManureList",
                    "丢肥料 | 好友列表",
                    LinkedHashSet(),
                    AlipayUser::getList
                ).also { stallThrowManureList = it })
            addField(
                BooleanModelField(
                    "stallInviteShop",
                    "邀请摆摊 | 开启",
                    false
                ).also { stallInviteShop = it })
            addField(
                ChoiceModelField(
                    "stallInviteShopType",
                    "邀请摆摊 | 动作",
                    StallInviteShopType.INVITE,
                    StallInviteShopType.nickNames
                ).also { stallInviteShopType = it })
            addField(
                SelectModelField(
                    "stallInviteShopList",
                    "邀请摆摊 | 好友列表",
                    LinkedHashSet(),
                    AlipayUser::getList
                ).also { stallInviteShopList = it })
            addField(
                BooleanModelField(
                    "stallAllowOpenReject",
                    "请走小摊 | 开启",
                    false
                ).also { stallAllowOpenReject = it })
            addField(
                IntegerModelField(
                    "stallAllowOpenTime",
                    "请走小摊 | 允许摆摊时长(分钟)",
                    121
                ).also { stallAllowOpenTime = it })
            addField(
                SelectModelField(
                    "stallWhiteList",
                    "请走小摊 | 白名单(超时也不赶)",
                    LinkedHashSet(),
                    AlipayUser::getList
                ).also { stallWhiteList = it })
            addField(
                SelectModelField(
                    "stallBlackList",
                    "请走小摊 | 黑名单(不超时也赶)",
                    LinkedHashSet(),
                    AlipayUser::getList
                ).also { stallBlackList = it })
            addField(BooleanModelField("stallAutoTask", "自动任务", false).also {
                stallAutoTask = it
            })
            addField(
                BooleanModelField(
                    "stallReceiveAward",
                    "自动领奖",
                    false
                ).also { stallReceiveAward = it })
            addField(BooleanModelField("stallDonate", "自动捐赠", false).also { stallDonate = it })
            addField(BooleanModelField("roadmap", "自动进入下一村", false).also { roadmap = it })
            addField(
                BooleanModelField(
                    "stallInviteRegister",
                    "邀请 | 邀请好友开通新村",
                    false
                ).also { stallInviteRegister = it })
            addField(
                SelectModelField(
                    "stallInviteRegisterList",
                    "邀请 | 好友列表",
                    LinkedHashSet(),
                    AlipayUser::getList
                ).also { stallInviteRegisterList = it })
            addField(
                SelectModelField(
                    "assistFriendList",
                    "助力好友列表",
                    LinkedHashSet(),
                    AlipayUser::getList
                ).also { assistFriendList = it })
        }
    }

    override fun runJava() {
        try {
            val tc = TimeCounter(TAG)
            Log.debug(TAG, "执行开始-$name")

            val homeResponse = AntStallRpcCall.home()
            val homeJson = JSONObject(homeResponse)

            if (!ResChecker.checkRes(TAG, homeJson)) {
                Log.runtime(TAG, "home err: $homeResponse")
                return
            }

            // 检查是否已注册
            if (!homeJson.getBoolean("hasRegister") || homeJson.getBoolean("hasQuit")) {
                Log.farm("蚂蚁新村⛪请先开启蚂蚁新村")
                return
            }

            // 收取应收金币
            val astReceivableCoinVO = homeJson.getJSONObject("astReceivableCoinVO")
            if (astReceivableCoinVO.optBoolean("hasCoin")) {
                settleReceivable()
                tc.countDebug("收金币")
            }

            // 丢肥料
            if (stallThrowManure.value) {
                throwManure()
                tc.countDebug("丢肥料")
            }

            val seatsMap = homeJson.getJSONObject("seatsMap")

            // 收取金币
            settle(seatsMap)
            tc.countDebug("收取金币")

            // 收肥料
            collectManure()
            tc.countDebug("收肥料")

            // 请走操作
            sendBack(seatsMap)
            tc.countDebug("请走")

            // 收摊
            if (stallAutoClose.value) {
                closeShop()
                tc.countDebug("收摊")
            }

            // 摆摊
            if (stallAutoOpen.value) {
                openShop()
                tc.countDebug("摆摊")
            }

            // 自动任务
            if (stallAutoTask.value) {
                taskList()
                tc.countDebug("自动任务第一次")
                GlobalThreadPools.sleepCompat(500)
                taskList()
                tc.countDebug("自动任务第二次")
            }

            // 新村助力
            assistFriend()
            tc.countDebug("新村助力")

            // 自动捐赠
            if (stallDonate.value && Status.canStallDonateToday()) {
                donate()
                tc.countDebug("自动捐赠")
            }

            // 进入下一村
            if (roadmap.value) {
                roadmap()
                tc.countDebug("自动进入下一村")
            }

            // 贴罚单
            if (stallAutoTicket.value) {
                pasteTicket()
                tc.countDebug("贴罚单")
            }

        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "home err:", t)
        } finally {
            Log.debug(TAG, "执行结束-$name")
        }
    }

    /**
     * @brief 请走小摊
     */
    private fun sendBack(
        billNo: String,
        seatId: String,
        shopId: String,
        shopUserId: String,
        sentUserId: MutableSet<String>
    ) {
        try {
            val preResponse = AntStallRpcCall.shopSendBackPre(billNo, seatId, shopId, shopUserId)
            val preJson = JSONObject(preResponse)

            if (!ResChecker.checkRes(TAG, preJson)) {
                Log.error(TAG, "sendBackPre err: $preResponse")
                return
            }

            val income = preJson.getJSONObject("astPreviewShopSettleVO").getJSONObject("income")
            val amount = income.getDouble("amount").toInt()

            val sendBackResponse = AntStallRpcCall.shopSendBack(seatId)
            val sendBackJson = JSONObject(sendBackResponse)

            if (ResChecker.checkRes(TAG, sendBackJson)) {
                val amountText = if (amount > 0) "获得金币$amount" else ""
                Log.farm("蚂蚁新村⛪请走[${UserMap.getMaskName(shopUserId)}]的小摊$amountText")
            } else {
                Log.error(TAG, "sendBack err: $sendBackResponse")
            }

            if (stallInviteShop.value) {
                inviteOpen(seatId, sentUserId)
            }

        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "sendBack err:", t)
        }
    }

    /**
     * @brief 邀请开店
     */
    private fun inviteOpen(seatId: String, sentUserId: MutableSet<String>) {
        try {
            val response = AntStallRpcCall.rankInviteOpen()
            val json = JSONObject(response)

            if (!ResChecker.checkRes(TAG, json)) {
                Log.error(TAG, "inviteOpen err: $response")
                return
            }

            val friendRankList = json.getJSONArray("friendRankList")
            for (i in 0 until friendRankList.length()) {
                val friend = friendRankList.getJSONObject(i)
                val friendUserId = friend.getString("userId")

                var isInviteShop = stallInviteShopList.value.contains(friendUserId)
                if (stallInviteShopType.value == StallInviteShopType.DONT_INVITE) {
                    isInviteShop = !isInviteShop
                }

                if (!isInviteShop || sentUserId.contains(friendUserId)) {
                    continue
                }

                if (friend.getBoolean("canInviteOpenShop")) {
                    val inviteResponse = AntStallRpcCall.oneKeyInviteOpenShop(friendUserId, seatId)
                    if (inviteResponse.isEmpty()) {
                        Log.runtime(TAG, "邀请[${UserMap.getMaskName(friendUserId)}]开店返回空,跳过")
                        continue
                    }

                    val inviteJson = JSONObject(inviteResponse)
                    if (ResChecker.checkRes(TAG, inviteJson)) {
                        Log.farm("蚂蚁新村⛪邀请[${UserMap.getMaskName(friendUserId)}]开店成功")
                        sentUserId.add(friendUserId)
                        return
                    } else {
                        Log.runtime(
                            TAG,
                            "邀请[${UserMap.getMaskName(friendUserId)}]开店失败: ${
                                inviteJson.optString("errorMessage")
                            }"
                        )
                    }
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "inviteOpen err:", t)
        }
    }

    /**
     * @brief 处理摊位请走逻辑
     */
    private fun sendBack(seatsMap: JSONObject) {
        try {
            val sentUserId = mutableSetOf<String>()

            // 记录已占用的用户
            for (i in 1..2) {
                val seat = seatsMap.getJSONObject("GUEST_0$i")
                if (seat.getString("status") == "BUSY") {
                    val rentLastUser = seat.optString("rentLastUser")
                    if (rentLastUser.isNotEmpty()) {
                        sentUserId.add(rentLastUser)
                    }
                }
            }

            // 处理每个摊位
            for (i in 1..2) {
                val seat = seatsMap.getJSONObject("GUEST_0$i")
                val seatId = seat.getString("seatId")

                // 摊位空闲时尝试邀请
                if (seat.getString("status") == "FREE") {
                    if (stallInviteShop.value) {
                        Log.runtime(TAG, "摊位[$i]空闲,尝试邀请好友...")
                        inviteOpen(seatId, sentUserId)
                    }
                    continue
                }

                if (!stallAllowOpenReject.value) {
                    continue
                }

                val rentLastUser = seat.optString("rentLastUser")
                if (rentLastUser.isEmpty()) {
                    continue
                }

                // 白名单跳过
                if (stallWhiteList.value.contains(rentLastUser)) {
                    Log.runtime(
                        TAG,
                        "好友[${UserMap.getMaskName(rentLastUser)}]在白名单中,跳过请走。"
                    )
                    continue
                }

                val rentLastBill = seat.getString("rentLastBill")
                val rentLastShop = seat.getString("rentLastShop")

                // 黑名单直接赶走
                if (stallBlackList.value.contains(rentLastUser)) {
                    Log.runtime(
                        TAG,
                        "好友[${UserMap.getMaskName(rentLastUser)}]在黑名单中,立即请走。"
                    )
                    sendBack(rentLastBill, seatId, rentLastShop, rentLastUser, sentUserId)
                    continue
                }

                // 超时判断
                val bizStartTime = seat.getLong("bizStartTime")
                val endTime = bizStartTime + stallAllowOpenTime.value * 60 * 1000L

                if (System.currentTimeMillis() > endTime) {
                    Log.runtime(TAG, "好友[${UserMap.getMaskName(rentLastUser)}]摆摊超时,立即请走。")
                    sendBack(rentLastBill, seatId, rentLastShop, rentLastUser, sentUserId)
                } else {
                    val taskId = "SB|$seatId"
                    if (!hasChildTask(taskId)) {
                        addChildTask(ChildModelTask(taskId, "SB", {
                            if (stallAllowOpenReject.value) {
                                sendBack(
                                    rentLastBill,
                                    seatId,
                                    rentLastShop,
                                    rentLastUser,
                                    sentUserId
                                )
                            }
                        }, endTime))
//                        Log.runtime(TAG, "添加蹲点请走⛪在[${TimeUtil.getCommonDate(endTime)}]执行")
                    }
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "sendBack err:", t)
        }
    }

    /**
     * @brief 结算金币
     */
    private fun settle(seatsMap: JSONObject) {
        try {
            val seat = seatsMap.getJSONObject("MASTER")
            if (!seat.has("coinsMap")) return

            val coinsMap = seat.getJSONObject("coinsMap")
            val master = coinsMap.getJSONObject("MASTER")
            val assetId = master.getString("assetId")
            val settleCoin = master.getJSONObject("money").getDouble("amount").toInt()
            val fullShow = master.getBoolean("fullShow")

            if (fullShow || settleCoin > 100) {
                val response = AntStallRpcCall.settle(assetId, settleCoin)
                val json = JSONObject(response)
                if (ResChecker.checkRes(TAG, json)) {
                    Log.farm("蚂蚁新村⛪[收取金币]#$settleCoin")
                } else {
                    Log.error(TAG, "settle err: $response")
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "settle err:", t)
        }
    }

    /**
     * @brief 收摊
     */
    private fun closeShop() {
        try {
            val response = AntStallRpcCall.shopList()
            val json = JSONObject(response)

            if (!ResChecker.checkRes(TAG, json)) {
                Log.error(TAG, "closeShop err: $response")
                return
            }

            val astUserShopList = json.getJSONArray("astUserShopList")
            if (astUserShopList.length() == 0) {
                Log.runtime(TAG, "没有正在摆摊的小摊可收。")
                return
            }

            Log.runtime(TAG, "检查 ${astUserShopList.length()} 个小摊的收摊时间...")

            for (i in 0 until astUserShopList.length()) {
                val shop = astUserShopList.getJSONObject(i)
                if (shop.getString("status") != "OPEN") continue

                val rentLastEnv = shop.getJSONObject("rentLastEnv")
                val gmtLastRent = rentLastEnv.getLong("gmtLastRent")
                val shopTime = gmtLastRent + stallSelfOpenTime.value * 60 * 1000L
                val shopId = shop.getString("shopId")
                val rentLastBill = shop.getString("rentLastBill")
                val rentLastUser = shop.getString("rentLastUser")

                if (System.currentTimeMillis() > shopTime) {
                    Log.runtime(TAG, "小摊[$shopId]摆摊时间已到,执行收摊。")
                    shopClose(shopId, rentLastBill, rentLastUser)
                } else {
                    val taskId = "SH|$shopId"
                    if (!hasChildTask(taskId)) {
                        addChildTask(ChildModelTask(taskId, "SH", {
                            if (stallAutoClose.value) {
                                shopClose(shopId, rentLastBill, rentLastUser)
                            }
                            GlobalThreadPools.sleepCompat(300L)
                            if (stallAutoOpen.value) {
                                openShop()
                            }
                        }, shopTime))
//                        Log.runtime(TAG, "添加蹲点收摊⛪在[${TimeUtil.getCommonDate(shopTime)}]执行")
                    }
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "closeShop err:", t)
        }
    }

    /**
     * @brief 摆摊
     */
    private fun openShop() {
        try {
            val response = AntStallRpcCall.shopList()
            val json = JSONObject(response)

            if (!ResChecker.checkRes(TAG, json)) {
                Log.error(TAG, "openShop err: $response")
                return
            }

            val astUserShopList = json.getJSONArray("astUserShopList")
            val shopIds: Queue<String> = LinkedList()

            for (i in 0 until astUserShopList.length()) {
                val shop = astUserShopList.getJSONObject(i)
                if (shop.getString("status") == "FREE") {
                    shopIds.add(shop.getString("shopId"))
                }
            }

            if (shopIds.isEmpty()) {
                Log.runtime(TAG, "没有空闲的小摊可用于摆摊。")
                return
            }

            Log.runtime(TAG, "找到 ${shopIds.size} 个空闲小摊,开始寻找好友村庄...")
            rankCoinDonate(shopIds)

        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "openShop err:", t)
        }
    }

    /**
     * @brief 获取好友排行榜
     */
    private fun rankCoinDonate(shopIds: Queue<String>) {
        try {
            val response = AntStallRpcCall.rankCoinDonate()
            val json = JSONObject(response)

            if (!ResChecker.checkRes(TAG, json)) {
                Log.error(TAG, "rankCoinDonate err: $response")
                return
            }

            val friendRankList = json.getJSONArray("friendRankList")
            val seats = mutableListOf<Seat>()

            for (i in 0 until friendRankList.length()) {
                val friendRank = friendRankList.getJSONObject(i)
                if (!friendRank.getBoolean("canOpenShop")) continue

                val userId = friendRank.getString("userId")
                var isStallOpen = stallOpenList.value.contains(userId)
                if (stallOpenType.value == StallOpenType.CLOSE) {
                    isStallOpen = !isStallOpen
                }

                if (isStallOpen) {
                    val hot = friendRank.getInt("hot")
                    seats.add(Seat(userId, hot))
                }
            }

            friendHomeOpen(seats, shopIds)

        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "rankCoinDonate err:", t)
        }
    }

    /**
     * @brief 在好友村庄开店
     */
    private fun openShop(seatId: String, userId: String, shopId: String) {
        try {
            val response = AntStallRpcCall.shopOpen(seatId, userId, shopId)
            val json = JSONObject(response)

            if (json.optString("resultCode") == "SUCCESS") {
                Log.farm("蚂蚁新村⛪在[${UserMap.getMaskName(userId)}]家摆摊")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "openShop err:", t)
        }
    }

    /**
     * @brief 访问好友主页并开店
     */
    private fun friendHomeOpen(seats: List<Seat>, shopIds: Queue<String>) {
        val sortedSeats = seats.sortedByDescending { it.hot }
        val currentUid = UserMap.currentUid

        for (seat in sortedSeats) {
            val shopId = shopIds.poll() ?: return
            val userId = seat.userId

            try {
                val response = AntStallRpcCall.friendHome(userId)
                val json = JSONObject(response)

                if (json.optString("resultCode") != "SUCCESS") {
                    Log.error(TAG, "新村摆摊失败: $response")
                    return
                }

                val seatsMap = json.getJSONObject("seatsMap")

                // 检查是否已占用摊位
                val guest1 = seatsMap.getJSONObject("GUEST_01")
                val rentUser1 = guest1.optString("rentLastUser")
                val guest2 = seatsMap.getJSONObject("GUEST_02")
                val rentUser2 = guest2.optString("rentLastUser")

                if (currentUid == rentUser1 || currentUid == rentUser2) {
                    Log.runtime(TAG, "已在[${UserMap.getMaskName(userId)}]家摆摊,跳过")
                    continue
                }

                // 尝试在第一个摊位开店
                if (guest1.getBoolean("canOpenShop")) {
                    openShop(guest1.getString("seatId"), userId, shopId)
                } else if (guest2.getBoolean("canOpenShop")) {
                    openShop(guest2.getString("seatId"), userId, shopId)
                }

            } catch (t: Throwable) {
                Log.printStackTrace(TAG, t)
            }
        }
    }

    /**
     * @brief 关闭商店
     */
    private fun shopClose(shopId: String, billNo: String, userId: String) {
        try {
            val preResponse = AntStallRpcCall.preShopClose(shopId, billNo)
            val preJson = JSONObject(preResponse)

            if (!ResChecker.checkRes(TAG, preJson)) {
                Log.error(TAG, "shopClose err: $preResponse")
                return
            }

            val income = preJson.getJSONObject("astPreviewShopSettleVO").getJSONObject("income")
            val closeResponse = AntStallRpcCall.shopClose(shopId)
            val closeJson = JSONObject(closeResponse)

            if (ResChecker.checkRes(TAG, closeJson)) {
                Log.farm(
                    "蚂蚁新村⛪收取在[${UserMap.getMaskName(userId)}]的摊位获得${
                        income.getString(
                            "amount"
                        )
                    }"
                )
            } else {
                Log.error(TAG, "shopClose err: $closeResponse")
            }

        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "shopClose err:", t)
        }
    }

    private fun taskList() = taskHelper.taskList()

    private fun inviteRegister(): Boolean = taskHelper.inviteRegister()

    private fun assistFriend() = taskHelper.assistFriend()

    /**
     * @brief 捐赠项目
     */
    private fun donate() {
        try {
            val response = AntStallRpcCall.projectList()
            val json = JSONObject(response)

            if (json.optString("resultCode", "") != "SUCCESS") return

            // 检查余额
            val userInfo = json.optJSONObject("astUserInfoVO")
            if (userInfo != null) {
                val currentCoinAmount = userInfo.optJSONObject("currentCoin")
                    ?.optDouble("amount", 0.0) ?: 0.0

                if (currentCoinAmount < 15000) {
                    return
                }
            }

            // 查找在线项目
            val projects = json.optJSONArray("astProjectVOS") ?: return

            for (i in 0 until projects.length()) {
                val project = projects.optJSONObject(i) ?: continue

                if (project.optString("status", "") == "ONLINE") {
                    val projectId = project.optString("projectId", "")

                    // 获取项目详情
                    val detailResponse = AntStallRpcCall.projectDetail(projectId)
                    val detailJson = JSONObject(detailResponse)

                    if (detailJson.optString("resultCode", "") == "SUCCESS") {
                        // 执行捐赠
                        val donateResponse = AntStallRpcCall.projectDonate(projectId)
                        val donateJson = JSONObject(donateResponse)

                        val astProjectVO = donateJson.optJSONObject("astProjectVO")
                        if (astProjectVO != null) {
                            val title = astProjectVO.optString("title", "未知项目")

                            if (donateJson.optString("resultCode", "") == "SUCCESS") {
                                Log.farm("蚂蚁新村⛪[捐赠:$title]")
                                Status.setStallDonateToday()
                            }
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "donate err:", t)
        }
    }

    /**
     * @brief 进入下一村
     */
    private fun roadmap() {
        try {
            val response = AntStallRpcCall.roadmap()
            val json = JSONObject(response)

            if (!ResChecker.checkRes(TAG, json)) return

            val roadList = json.getJSONArray("roadList")
            var hasNewVillage = false

            for (i in 0 until roadList.length()) {
                val road = roadList.getJSONObject(i)

                if (road.getString("status") != "NEW") continue

                hasNewVillage = true
                val villageName = road.getString("villageName")
                val flagKey = "stall::roadmap::$villageName"

                if (Status.hasFlagToday(flagKey)) {
                    Log.runtime(TAG, "今日已进入[$villageName],跳过重复打卡。")
                    continue
                }

                Log.farm("蚂蚁新村⛪[进入:$villageName]成功")
                Status.setFlagToday(flagKey)
                break
            }

            if (!hasNewVillage) {
                Log.runtime(TAG, "所有村庄都已解锁,无需进入下一村。")
            }

        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "roadmap err:", t)
        }
    }

    private fun collectManure() = manureHelper.collectManure()

    private fun throwManure() = manureHelper.throwManure()

    private fun settleReceivable() = manureHelper.settleReceivable()

    private fun pasteTicket() = manureHelper.pasteTicket()

    /**
     * @brief 摆摊操作类型
     */
    interface StallOpenType {
        companion object {
            const val OPEN = 0
            const val CLOSE = 1
            val nickNames = arrayOf("选中摆摊", "选中不摆摊")
        }
    }

    /**
     * @brief 贴罚单操作类型
     */
    interface StallTicketType {
        companion object {
            const val TICKET = 0
            const val DONT_TICKET = 1
            val nickNames = arrayOf("选中贴罚单", "选中不贴罚单")
        }
    }

    /**
     * @brief 丢肥料操作类型
     */
    interface StallThrowManureType {
        companion object {
            const val THROW = 0
            const val DONT_THROW = 1
            val nickNames = arrayOf("选中丢肥料", "选中不丢肥料")
        }
    }

    /**
     * @brief 邀请摆摊操作类型
     */
    interface StallInviteShopType {
        companion object {
            const val INVITE = 0
            const val DONT_INVITE = 1
            val nickNames = arrayOf("选中邀请", "选中不邀请")
        }
    }

    companion object {
        internal const val TAG = "AntStall"

        /**
         * @brief 任务类型列表
         */
        internal val TASK_TYPE_LIST = listOf(
            "ANTSTALL_NORMAL_OPEN_NOTICE",  // 开启摊新村收益提醒
            "tianjiashouye",                 // 添加首页
            "ANTSTALL_ELEME_VISIT",          // 去饿了么果园逛一逛
            "ANTSTALL_TASK_diantao202311",   // 去点淘赚元宝提现
            "ANTSTALL_TASK_nongchangleyuan"  // 农场乐园
        )
    }
}
