package fansirsqi.xposed.sesame.task.antStall

import fansirsqi.xposed.sesame.data.Status
import fansirsqi.xposed.sesame.data.StatusFlags
import fansirsqi.xposed.sesame.util.GlobalThreadPools
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.ResChecker
import fansirsqi.xposed.sesame.util.maps.UserMap
import org.json.JSONArray
import org.json.JSONObject

/**
 * 蚂蚁新村肥料收集/丢弃、应收金币结算与贴罚单执行器。
 */
internal class AntStallManureHelper(private val host: AntStall) {

    private val TAG: String = AntStall.TAG

    /**
     * @brief 收集肥料
     */
    fun collectManure() {
        try {
            val response = AntStallRpcCall.queryManureInfo()
            val json = JSONObject(response)

            if (!json.optBoolean("success")) {
                Log.error(TAG, "collectManure err: $response")
                return
            }

            val astManureInfoVO = json.getJSONObject("astManureInfoVO")
            if (astManureInfoVO.optBoolean("hasManure")) {
                val manure = astManureInfoVO.getInt("manure")
                val collectResponse = AntStallRpcCall.collectManure()
                val collectJson = JSONObject(collectResponse)

                if (ResChecker.checkRes(TAG, collectJson)) {
                    Log.farm("蚂蚁新村⛪获得肥料${manure}g")
                }
            } else {
                Log.runtime(TAG, "没有可收取的肥料。")
            }

        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "collectManure err:", t)
        }
    }

    /**
     * @brief 丢肥料批量处理
     */
    private fun throwManure(dynamicList: JSONArray) {
        // 前置检查:如果今日已达上限,直接跳过
        if (Status.hasFlagToday(StatusFlags.FLAG_ANTSTALL_THROW_MANURE_LIMIT)) {
            return
        }

        try {
            val response = AntStallRpcCall.throwManure(dynamicList)
            val json = JSONObject(response)

            // 先于ResChecker判断特定业务错误码
            val resultCode = json.optString("resultCode")
            if (resultCode == "B_OVER_LIMIT_COUNT_OF_THROW_TO_FRIEND") {
                Log.runtime(TAG, "检测到今日丢肥料次数已达上限,停止后续尝试")
                Status.setFlagToday(StatusFlags.FLAG_ANTSTALL_THROW_MANURE_LIMIT)
                return
            }

            // 正常的响应检查
            if (ResChecker.checkRes(TAG, json)) {
                Log.farm("蚂蚁新村⛪打肥料成功")
            }

        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "throwManure err:", t)
        } finally {
            GlobalThreadPools.sleepCompat(1000)
        }
    }

    /**
     * @brief 丢肥料主流程
     */
    fun throwManure() {
        try {
            val response = AntStallRpcCall.dynamicLoss()
            val json = JSONObject(response)

            if (!ResChecker.checkRes(TAG, json)) {
                Log.error(TAG, "throwManure err: $response")
                return
            }

            val astLossDynamicVOS = json.getJSONArray("astLossDynamicVOS")
            var dynamicList = JSONArray()

            for (i in 0 until astLossDynamicVOS.length()) {
                val lossDynamic = astLossDynamicVOS.getJSONObject(i)

                if (lossDynamic.has("specialEmojiVO")) continue

                val objectId = lossDynamic.getString("objectId")
                var isThrowManure = host.stallThrowManureList.value.contains(objectId)

                if (host.stallThrowManureType.value == AntStall.StallThrowManureType.DONT_THROW) {
                    isThrowManure = !isThrowManure
                }

                if (!isThrowManure) continue

                val dynamic = JSONObject().apply {
                    put("bizId", lossDynamic.getString("bizId"))
                    put("bizType", lossDynamic.getString("bizType"))
                }
                dynamicList.put(dynamic)

                if (dynamicList.length() == 5) {
                    throwManure(dynamicList)
                    dynamicList = JSONArray()
                }
            }

            if (dynamicList.length() > 0) {
                throwManure(dynamicList)
            }

        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "throwManure err:", t)
        }
    }

    /**
     * @brief 结算应收金币
     */
    fun settleReceivable() {
        try {
            val response = AntStallRpcCall.settleReceivable()
            val json = JSONObject(response)

            if (ResChecker.checkRes(TAG, json)) {
                Log.farm("蚂蚁新村⛪收取应收金币")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "settleReceivable err:", t)
        }
    }

    /**
     * @brief 贴罚单
     */
    fun pasteTicket() {
        try {
            if (!Status.canPasteTicketTime()) {
                Log.runtime(TAG, "未到贴罚单时间或今日已贴完。")
                return
            }

            Log.runtime(TAG, "开始巡逻,寻找可贴罚单的好友...")

            while (true) {
                try {
                    val response = AntStallRpcCall.nextTicketFriend()
                    val json = JSONObject(response)

                    if (!json.optBoolean("success")) {
                        Log.error(
                            TAG,
                            "pasteTicket.nextTicketFriend err: ${json.optString("resultDesc")}"
                        )
                        return
                    }

                    if (json.getInt("canPasteTicketCount") == 0) {
                        Log.runtime(TAG, "蚂蚁新村👍[今日罚单已贴完]")
                        Status.pasteTicketTime()
                        return
                    }

                    val friendId = json.optString("friendUserId")
                    if (friendId.isEmpty()) {
                        Log.runtime(TAG, "没有更多可贴罚单的好友了。")
                        return
                    }

                    var isStallTicket = host.stallTicketList.value.contains(friendId)
                    if (host.stallTicketType.value == AntStall.StallTicketType.DONT_TICKET) {
                        isStallTicket = !isStallTicket
                    }

                    if (!isStallTicket) continue

                    // 访问好友主页
                    val homeResponse = AntStallRpcCall.friendHome(friendId)
                    val homeJson = JSONObject(homeResponse)

                    if (!homeJson.optBoolean("success")) {
                        Log.error(
                            TAG,
                            "pasteTicket.friendHome err: ${homeJson.optString("resultDesc")}"
                        )
                        return
                    }

                    val seatsMap = homeJson.getJSONObject("seatsMap")
                    val keys = seatsMap.keys()

                    while (keys.hasNext()) {
                        try {
                            val key = keys.next()
                            val propertyValue = seatsMap.get(key)

                            if (propertyValue !is JSONObject || propertyValue.length() == 0) {
                                continue
                            }

                            if (propertyValue.getBoolean("canOpenShop") ||
                                propertyValue.getString("status") != "BUSY" ||
                                !propertyValue.getBoolean("overTicketProtection")
                            ) {
                                continue
                            }

                            val rentLastUser = propertyValue.getString("rentLastUser")
                            val ticketResponse = AntStallRpcCall.ticket(
                                propertyValue.getString("rentLastBill"),
                                propertyValue.getString("seatId"),
                                propertyValue.getString("rentLastShop"),
                                rentLastUser,
                                propertyValue.getString("userId")
                            )

                            val ticketJson = JSONObject(ticketResponse)
                            if (!ticketJson.optBoolean("success")) {
                                Log.error(
                                    TAG,
                                    "pasteTicket.ticket err: ${ticketJson.optString("resultDesc")}"
                                )
                                return
                            }

                            Log.farm("蚂蚁新村🚫在[${UserMap.getMaskName(friendId)}]贴罚单")

                        } finally {
                            GlobalThreadPools.sleepCompat(1000)
                        }
                    }

                } finally {
                    GlobalThreadPools.sleepCompat(1500)
                }
            }

        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "pasteTicket err:", t)
        }
    }
}
