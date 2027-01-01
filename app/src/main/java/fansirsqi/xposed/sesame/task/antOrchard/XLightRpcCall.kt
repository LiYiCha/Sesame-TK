package fansirsqi.xposed.sesame.task.antOrchard

import fansirsqi.xposed.sesame.hook.RequestManager
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder

object XLightRpcCall {

    // 固定 SDK 信息
    private const val AD_COMPONENT_TYPE = "FEEDS"
    private const val AD_COMPONENT_VERSION = "4.30.57"
    private const val ENABLE_FUSION = true
    private const val NETWORK_TYPE = "WIFI"
    private const val PAGE_NO = 1
    private const val UNION_APP_ID = "2060090000304921"
    private const val XLIGHT_RUNTIME_SDK_VERSION = "4.30.57"
    private const val XLIGHT_SDK_TYPE = "h5"
    private const val XLIGHT_SDK_VERSION = "4.30.57"

    /**
     * 调用 xlightPlugin（统一封装，支持自定义组件类型、referToken 与 extMap）
     */
    @JvmOverloads
    fun xlightPlugin(
        pageUrl: String,
        pageFrom: String,
        session: String,
        spaceCode: String,
        adComponentType: String = AD_COMPONENT_TYPE,
        referToken: String? = null,
        extMap: JSONObject? = null
    ): String {
        return try {
            val referInfo = JSONObject()
            if (!referToken.isNullOrEmpty()) {
                referInfo.put("referToken", referToken)
            }

            val positionRequest = JSONObject().apply {
                put("extMap", extMap ?: JSONObject())
                put("referInfo", referInfo)
                put("searchInfo", JSONObject())
                put("spaceCode", spaceCode)
            }

            val sdkPageInfo = JSONObject().apply {
                put("adComponentType", adComponentType)
                put("adComponentVersion", AD_COMPONENT_VERSION)
                put("enableFusion", ENABLE_FUSION)
                put("networkType", NETWORK_TYPE)
                put("pageFrom", pageFrom)
                put("pageNo", PAGE_NO)
                put("pageUrl", pageUrl)
                put("session", session)
                put("unionAppId", UNION_APP_ID)
                put("usePlayLink", "true")
                put("xlightRuntimeSDKversion", XLIGHT_RUNTIME_SDK_VERSION)
                put("xlightSDKType", XLIGHT_SDK_TYPE)
                put("xlightSDKVersion", XLIGHT_SDK_VERSION)
            }

            val args = JSONArray().apply {
                put(JSONObject().apply {
                    put("positionRequest", positionRequest)
                    put("sdkPageInfo", sdkPageInfo)
                })
            }

            RequestManager.requestString(
                "com.alipay.adexchange.ad.facade.xlightPlugin",
                args.toString()
            )
        } catch (e: Exception) {
            e.printStackTrace()
            ""
        }
    }

    /**
     * 调用 xlightDirectPlugin（激励视频广告位直连拉取，返回 xlightPlayBizId 与 rewardTime）
     */
    @JvmOverloads
    fun xlightDirectPlugin(
        spaceCode: String,
        referToken: String,
        pageFullUrl: String,
        sourceId: String,
        pageFrom: String,
        adComponentType: String = "REWARDED",
        unionAppId: String = "20000067"
    ): String {
        return try {
            val extEntries = JSONArray().apply {
                put(JSONObject().put("key", "sourceId").put("value", sourceId))
                put(JSONObject().put("key", "orientation").put("value", "portrait"))
                if (referToken.isNotEmpty()) {
                    put(JSONObject().put("key", "referToken").put("value", referToken))
                }
                put(JSONObject().put("key", "Referrer").put("value", sourceId))
                put(JSONObject().put("key", "chInfo").put("value", pageFrom))
            }
            val positionRequest = JSONObject().apply {
                put("extMap", JSONObject().put("entries", extEntries))
                put("spaceCode", spaceCode)
            }
            val sdkPageInfo = JSONObject().apply {
                put("adComponentType", adComponentType)
                put("orientation", "portrait")
                put("pageFrom", pageFrom)
                put("pageFullUrl", pageFullUrl)
                put("unionAppId", unionAppId)
                put("xlightSDKType", "nativeAdSdk")
                put("xlightSDKVersion", "1")
            }
            val sessionEntries = JSONArray().apply {
                put(JSONObject().put("key", "network").put("value", "wifi"))
            }
            val args = JSONArray().apply {
                put(JSONObject().put("positionRequestList", JSONArray().put(positionRequest))
                    .put("sdkPageInfo", sdkPageInfo)
                    .put("sessionInfo", JSONObject().put("entries", sessionEntries)))
            }
            RequestManager.requestString(
                "com.alipay.adexchange.ad.facade.xlightDirectPlugin",
                args.toString()
            )
        } catch (e: Exception) {
            e.printStackTrace()
            ""
        }
    }

    /**
     * 完成广告互动任务（带 playEventInfo）
     */
    @JvmOverloads
    fun finishTask(
        playBizId: String,
        playEventInfo: JSONObject,
        iepTaskSceneCode: String,
        iepTaskType: String,
        playEndingStatus: String? = null
    ): String {
        return try {
            val extendInfo = JSONObject().apply {
                put("iepTaskSceneCode", iepTaskSceneCode)
                put("iepTaskType", iepTaskType)
                if (!playEndingStatus.isNullOrEmpty()) {
                    put("playEndingStatus", playEndingStatus)
                }
            }

            val args = JSONObject().apply {
                put("extendInfo", extendInfo)
                put("playBizId", playBizId)
                put("playEventInfo", playEventInfo)
                put("source", "adx")
            }

            RequestManager.requestString(
                "com.alipay.adtask.biz.mobilegw.service.interaction.finish",
                JSONArray().put(args).toString()
            )
        } catch (e: Exception) {
            e.printStackTrace()
            ""
        }
    }

    /**
     * 广告互动完成上报（无 playEventInfo）
     */
    @JvmOverloads
    fun interactionFinish(playBizId: String, source: String? = "browseComponent"): String {
        return try {
            val args = JSONObject().apply {
                put("playBizId", playBizId)
                put("source", source?.ifEmpty { "browseComponent" } ?: "browseComponent")
            }
            RequestManager.requestString(
                "com.alipay.adtask.biz.mobilegw.service.interaction.finish",
                JSONArray().put(args).toString()
            )
        } catch (e: Exception) {
            e.printStackTrace()
            ""
        }
    }

    /**
     * 广告任务完成上报 (task.finish)
     */
    @JvmOverloads
    fun adTaskFinish(bizId: String, includeExtendInfo: Boolean = true): String {
        return try {
            val args = JSONObject().apply {
                put("bizId", bizId)
                if (includeExtendInfo) {
                    put("extendInfo", JSONObject())
                }
            }
            RequestManager.requestString(
                "com.alipay.adtask.biz.mobilegw.service.task.finish",
                JSONArray().put(args).toString()
            )
        } catch (e: Exception) {
            e.printStackTrace()
            ""
        }
    }

    /**
     * 广告任务浏览层配置查询 (applayer.query)
     */
    fun adTaskApplayerQuery(spaceCode: String): String {
        return try {
            val args = JSONObject().put("spaceCode", spaceCode)
            RequestManager.requestString(
                "com.alipay.adtask.biz.mobilegw.service.applayer.query",
                JSONArray().put(args).toString()
            )
        } catch (e: Exception) {
            e.printStackTrace()
            ""
        }
    }

}

object UrlUtil {
    /**
     * 从原始URL中提取指定参数的完整值(支持多层嵌套)
     * @param url 原始URL
     * @param key 要提取的参数名
     * @return 完整的参数值(已解码)
     */
    fun getParamValue(url: String, key: String): String? {
        if (url.isEmpty()) return null

        try {
            // 先多次解码展开
            var decoded = url
            repeat(5) {
                val temp = decode(decoded)
                if (temp == decoded) return@repeat
                decoded = temp
            }

            // 找到查询字符串部分
            val queryStart = decoded.indexOf("?")
            if (queryStart == -1) return null

            val query = decoded.substring(queryStart + 1)

            // 使用正则表达式精确匹配参数,避免截断
            val pattern = Regex("(?:^|&)$key=([^&]*)")
            val match = pattern.find(query)

            return match?.groupValues?.get(1)?.let { decode(it) }
        } catch (e: Exception) {
            e.printStackTrace()
            return null
        }
    }

    /**
     * 提取URL中指定参数后面的完整嵌套URL
     * @param url 原始URL
     * @param key 触发参数名(比如"url")
     * @return 完整的嵌套URL(已解码)
     */
    fun getFullNestedUrl(url: String, key: String): String? {
        if (url.isEmpty()) return null

        try {
            // 先解码原始URL
            var decoded = url
            repeat(5) {
                val temp = decode(decoded)
                if (temp == decoded) return@repeat
                decoded = temp
            }

            // 查找key=的位置
            val searchKey = "$key="
            val keyIndex = decoded.indexOf(searchKey)
            if (keyIndex == -1) return null

            // 从key=之后开始提取
            val startIndex = keyIndex + searchKey.length
            val remaining = decoded.substring(startIndex)

            // 找到参数值的结束位置
            var endIndex = remaining.length

            // 如果是URL类型,需要找到完整URL的边界
            if (remaining.startsWith("http://") || remaining.startsWith("https://")) {
                // 查找下一个顶层&符号(在URL外部的&)
                // 策略: 检测到&后,判断其后是否跟着已知的顶层参数名
                val topLevelParams = listOf("canPullDown=", "showOptionMenu=", "iepTaskType=",
                    "iepTaskSceneCode=", "canDoTask=", "awardCount=", "doneTimes=")

                for (i in remaining.indices) {
                    if (remaining[i] == '&') {
                        // 检查&后面是否是顶层参数
                        val afterAmp = remaining.substring(i + 1)
                        if (topLevelParams.any { afterAmp.startsWith(it) }) {
                            endIndex = i
                            break
                        }
                    }
                }
            } else {
                // 非URL类型,找第一个&
                val ampIndex = remaining.indexOf("&")
                if (ampIndex != -1) {
                    endIndex = ampIndex
                }
            }

            val value = remaining.substring(0, endIndex)

            // 再次解码确保完全展开
            var result = value
            repeat(5) {
                val temp = decode(result)
                if (temp == result) return@repeat // 替代break，终止当前repeat迭代
                result = temp
            }


            return result
        } catch (e: Exception) {
            e.printStackTrace()
            return null
        }
    }

    /**
     * 从完整URL中提取指定参数
     * @param fullUrl 完整的URL
     * @param key 参数名
     * @return 参数值
     */
    fun extractParamFromUrl(fullUrl: String, key: String): String? {
        if (fullUrl.isEmpty()) return null

        try {
            val queryStart = fullUrl.indexOf("?")
            if (queryStart == -1) return null

            val query = fullUrl.substring(queryStart + 1)

            // 使用正则精确匹配
            val pattern = Regex("(?:^|&)$key=([^&]*)")
            val match = pattern.find(query)

            return match?.groupValues?.get(1)?.let { decode(it) }
        } catch (e: Exception) {
            e.printStackTrace()
            return null
        }
    }

    /**
     * 安全解码URL
     */
    fun decode(url: String): String {
        return try {
            URLDecoder.decode(url, "UTF-8")
        } catch (e: Exception) {
            url
        }
    }

    /**
     * 批量解码直到稳定
     */
    fun decodeUntilStable(url: String): String {
        var current = url
        var last: String
        var count = 0
        do {
            last = current
            current = decode(current)
            count++
        } while (current != last && count < 10)
        return current
    }
}