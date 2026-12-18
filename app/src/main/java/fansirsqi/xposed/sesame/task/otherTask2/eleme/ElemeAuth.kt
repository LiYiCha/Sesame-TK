package fansirsqi.xposed.sesame.task.otherTask2.eleme

import android.webkit.CookieManager
import fansirsqi.xposed.sesame.hook.internal.AuthCodeHelper
import fansirsqi.xposed.sesame.util.DataStore
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.maps.UserMap
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 饿了么授权服务：管理饿了么小程序会话 Cookie，支持 72 小时无感刷新与多账号隔离
 */
object ElemeAuth {
    private const val TAG = "ElemeAuth"

    /** 饿了么外卖支付宝小程序 AppId */
    const val APP_ID = "2021005151656223"

    private const val KEY_COOKIE = "Eleme_Cookie"
    private const val KEY_EXPIRES = "Eleme_Cookie_Expires"
    private const val KEY_USER_ID = "Eleme_UserId"
    private const val KEY_APP_TOKEN = "Eleme_App_Token"
    private const val KEY_UMT = "Eleme_Umt"
    private const val KEY_UTDID = "Eleme_Utdid"
    private const val KEY_ELE_UA = "Eleme_EleUa"
    private const val KEY_HTTP_UA = "Eleme_HttpUa"

    /** 默认小程序 User-Agent */
    /**
     * 换票兜底 UA：结构严格对齐 tb.log 抓包中支付宝小程序 WebView 的真实 User-Agent。
     * 旧值（UCBrowser/16.3.8 + GCanvas + Nebula SDK）与业务请求用的 [ElemeMtopUtil.httpUa] 是两套指纹，
     * 同一会话出现两种 UA 属明显异常特征，故统一为同一结构。
     */
    const val DEFAULT_UA = "Mozilla/5.0 (Linux; Android 16; V2238A Build/BP2A.250605.031.A3; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/126.0.6478.122 MYWeb/1.11.126.260911211123 UWS/3.22.2.9999 UCBS/3.22.2.9999_220000000000 Mobile Safari/537.36 NebulaSDK/1.8.100112 Nebula AlipayDefined(nt:WIFI,ws:384|0|2.8125) AliApp(AP/12.12.30.8000) AlipayClient/12.12.30.8000 Language/zh-Hans isConcaveScreen/false Region/CNAriver/12.12.30.8000"

    /** 换票请求实际使用的 UA：统一通过 ElemeMtopUtil 获取动态设备指纹与支付宝版本 */
    private fun currentUa(): String {
        return ElemeMtopUtil.getActiveProfile().httpUa()
    }

    /** 提前 30 分钟刷新避免边界失效 */
    private const val EXPIRE_MARGIN_MS = 30 * 60 * 1000L

    @Volatile
    private var memoryUid: String? = null
    @Volatile
    private var memoryCookie: String = ""
    @Volatile
    private var memoryExpiresAt: Long = 0L
    @Volatile
    private var memoryAppToken: String = ""
    @Volatile
    private var memoryUmt: String = ""
    @Volatile
    private var memoryUtdid: String = ""
    @Volatile
    private var memoryEleUa: String = ""
    @Volatile
    private var memoryHttpUa: String = ""

    fun getUidKey(prefix: String): String {
        val uid = UserMap.currentUid
        return if (!uid.isNullOrEmpty()) "${prefix}_$uid" else prefix
    }

    private fun isAnyElemeSwitchEnabled(): Boolean {
        return runCatching {
            ElemeTask.elemeLuckyStar.value ||
                ElemeTask.elemeFreeOrder.value ||
                ElemeTask.elemeBurstRed.value ||
                ElemeTask.elemeOrchard.value
        }.getOrDefault(false)
    }

    /**
     * 外部网络捕获注入真实小程序免单凭证 appToken
     */
    @Synchronized
    fun saveCapturedAppToken(token: String) {
        if (token.isBlank() || !isAnyElemeSwitchEnabled()) return
        if (token == getAppToken()) return
        memoryAppToken = token
        DataStore.put(getUidKey(KEY_APP_TOKEN), token)
        Log.other("饿了么", "[授权] 已自动同步真机小程序免单凭证(appToken)")
    }

    /**
     * 读取免单凭证 appToken（优先内存，其次本地存储）
     */
    fun getAppToken(): String {
        if (memoryAppToken.isNotEmpty()) return memoryAppToken
        val disk = DataStore.get(getUidKey(KEY_APP_TOKEN), String::class.java).orEmpty()
        if (disk.isNotEmpty()) {
            memoryAppToken = disk
            return disk
        }
        return ""
    }

    /**
     * 外部网络捕获注入真实设备与风控请求头（x-umt / x-utdid / x-ele-ua / User-Agent）
     */
    @Synchronized
    fun saveCapturedHeaders(headersMap: Map<*, *>) {
        if (!isAnyElemeSwitchEnabled() || headersMap.isEmpty()) return
        fun findHeader(name: String): String {
            for ((k, v) in headersMap) {
                if (k?.toString().equals(name, ignoreCase = true)) {
                    return v?.toString()?.trim().orEmpty()
                }
            }
            return ""
        }

        val changed = mutableListOf<String>()
        findHeader("x-umt").takeIf { it.isNotEmpty() && it != getUmt() }?.let {
            memoryUmt = it
            DataStore.put(getUidKey(KEY_UMT), it)
            changed.add("x-umt")
        }
        findHeader("x-utdid").takeIf { it.isNotEmpty() && it != getUtdid() }?.let {
            memoryUtdid = it
            DataStore.put(getUidKey(KEY_UTDID), it)
            changed.add("x-utdid")
        }
        findHeader("x-ele-ua").takeIf { it.isNotEmpty() && it != getEleUa() }?.let {
            memoryEleUa = it
            DataStore.put(getUidKey(KEY_ELE_UA), it)
            changed.add("x-ele-ua")
        }
        findHeader("user-agent").takeIf { it.isNotEmpty() && it != getCapturedHttpUa() }?.let {
            memoryHttpUa = it
            DataStore.put(getUidKey(KEY_HTTP_UA), it)
            changed.add("User-Agent")
        }
        if (changed.isNotEmpty()) {
            Log.other("饿了么", "[授权] 已自动同步真机请求参数: ${changed.joinToString(", ")}")
        }
    }

    fun getUmt(): String = memoryUmt.ifEmpty {
        DataStore.get(getUidKey(KEY_UMT), String::class.java).orEmpty().also { memoryUmt = it }
    }

    fun getUtdid(): String = memoryUtdid.ifEmpty {
        DataStore.get(getUidKey(KEY_UTDID), String::class.java).orEmpty().also { memoryUtdid = it }
    }

    fun getEleUa(): String = memoryEleUa.ifEmpty {
        DataStore.get(getUidKey(KEY_ELE_UA), String::class.java).orEmpty().also { memoryEleUa = it }
    }

    fun getCapturedHttpUa(): String = memoryHttpUa.ifEmpty {
        DataStore.get(getUidKey(KEY_HTTP_UA), String::class.java).orEmpty().also { memoryHttpUa = it }
    }

    /**
     * 外部网络捕获注入真实 Cookie
     */
    @Synchronized
    fun saveCapturedCookie(captured: String) {
        if (captured.isBlank() || !isAnyElemeSwitchEnabled()) return
        if (!captured.contains("SID=") && !captured.contains("sid=") && !captured.contains("user_id=")) return
        if (captured == peekCookie()) return

        val keyCookie = getUidKey(KEY_COOKIE)
        val keyExpires = getUidKey(KEY_EXPIRES)
        val now = System.currentTimeMillis()
        val expires = now + 72 * 3600 * 1000L

        memoryCookie = captured
        memoryExpiresAt = expires
        memoryUid = UserMap.currentUid

        DataStore.put(keyCookie, captured)
        DataStore.put(keyExpires, expires)
        Log.other("饿了么", "[授权] 已自动同步捕获的真机饿了么会话凭据")
    }

    /**
     * 获取有效的 Cookie，若过期或不存在则自动刷新（支持多账号数据隔离）
     */
    @JvmStatic
    @JvmOverloads
    @Synchronized
    fun ensureCookie(force: Boolean = false): String {
        val currentUid = UserMap.currentUid
        if (currentUid != memoryUid) {
            memoryUid = currentUid
            memoryCookie = ""
            memoryExpiresAt = 0L
        }

        val keyCookie = getUidKey(KEY_COOKIE)
        val keyExpires = getUidKey(KEY_EXPIRES)
        val now = System.currentTimeMillis()

        if (!force) {
            if (memoryCookie.isNotEmpty() && memoryExpiresAt - now > EXPIRE_MARGIN_MS) {
                return memoryCookie
            }
            val diskCookie = DataStore.get(keyCookie, String::class.java)
            val diskExpires = DataStore.get(keyExpires, Long::class.java) ?: 0L
            if (!diskCookie.isNullOrEmpty() && diskExpires - now > EXPIRE_MARGIN_MS) {
                memoryCookie = diskCookie
                memoryExpiresAt = diskExpires
                return memoryCookie
            }
            // 尝试读取 WebView 宿主本地 Cookie
            val webviewCookie = getWebviewCookie()
            if (!webviewCookie.isNullOrEmpty() && (webviewCookie.contains("SID=") || webviewCookie.contains("sid="))) {
                memoryCookie = webviewCookie
                memoryExpiresAt = now + 72 * 3600 * 1000L
                DataStore.put(keyCookie, memoryCookie)
                DataStore.put(keyExpires, memoryExpiresAt)
                Log.other("饿了么", "[授权] 已读取本地 WebView Cookie 并初始化缓存")
                return memoryCookie
            }
        }

        // 调用 authCode 登录刷新
        val refreshed = refresh()
        if (refreshed.isNotEmpty()) {
            return refreshed
        }

        // 仅在非强制刷新模式下尽力而为返回现有 Cookie
        if (!force) {
            val fallback = memoryCookie.ifEmpty { DataStore.get(keyCookie, String::class.java).orEmpty() }
            if (fallback.isNotEmpty()) {
                return fallback
            }
        }
        return ""
    }

    /**
     * 仅只读读取缓存 Cookie
     */
    fun peekCookie(): String {
        val currentUid = UserMap.currentUid
        if (currentUid == memoryUid && memoryCookie.isNotEmpty()) return memoryCookie
        return DataStore.get(getUidKey(KEY_COOKIE), String::class.java).orEmpty()
    }

    /**
     * 标记 Cookie 失效并彻底清除磁盘与内存缓存
     */
    @Synchronized
    fun invalidate() {
        memoryCookie = ""
        memoryExpiresAt = 0L
        DataStore.put(getUidKey(KEY_COOKIE), "")
        DataStore.put(getUidKey(KEY_EXPIRES), 0L)
    }

    /**
     * 校验会话状态并在失效时自动换票刷新自愈
     * @return 有效的会话 Cookie，若刷新失败或仍未登录则返回 null（调用方应立即优雅退出）
     */
    fun validateOrRefreshCookie(initialCookie: String): String? {
        val checkResult = LuckyStarRpcCall.checkLoginResult(initialCookie)
        if (checkResult.isSuccess && !checkResult.isNotLogin) {
            return initialCookie
        }

        // 网络/传输失败不是会话失效：不清凭据、不换票，本轮直接跳过
        if (!checkResult.isNotLogin && isTransportFailure(checkResult)) {
            Log.other("饿了么", "[授权] 会话校验无响应（网络异常），保留本地凭据，本轮不刷新 token")
            return null
        }

        // 服务端响应了但只是业务失败（限流/活动异常等），登录态仍然有效
        if (!checkResult.isNotLogin) {
            Log.runtime(TAG, "会话校验业务失败但非未登录，继续使用现有凭据: ${checkResult.errorCode} ${checkResult.errorMsg}")
            return initialCookie
        }

        Log.other("饿了么", "[授权] 检测到当前饿了么会话已失效，开始自动换票刷新自愈...")
        invalidate()
        val newCookie = ensureCookie(force = true)
        if (newCookie.isEmpty()) {
            Log.other("饿了么", "[授权] ⚠️ 自动换票刷新会话失败，请在支付宝手动打开并授权饿了么小程序")
            return null
        }

        val recheckResult = LuckyStarRpcCall.checkLoginResult(newCookie)
        if (recheckResult.isSuccess && !recheckResult.isNotLogin) {
            Log.other("饿了么", "[授权] ✅ 饿了么会话已自动自愈刷新成功")
            return newCookie
        } else {
            Log.other("饿了么", "[授权] ⚠️ 换票后会话校验仍未通过，请在支付宝手动打开饿了么小程序完成登录")
            return null
        }
    }

    /**
     * 获取并校验当前账号可用 Cookie，未绑定或刷新失败时输出日志并返回 null
     */
    @JvmStatic
    fun resolveValidatedCookie(subTag: String = "[授权]"): String? {
        val initCookie = ensureCookie()
        if (initCookie.isEmpty() || !isBound()) {
            Log.other("饿了么", "$subTag 未获取到有效登录凭证或账号未绑定，请在支付宝打开饿了么小程序完成授权")
            return null
        }
        val cookie = validateOrRefreshCookie(initCookie)
        if (cookie.isNullOrEmpty()) {
            Log.other("饿了么", "$subTag ⚠️ 饿了么会话校验未通过且自动刷新失败，请在支付宝手动打开饿了么小程序完成授权")
            return null
        }
        return cookie
    }

    /**
     * 区分网络/解析失败与真正的会话失效，避免无网络时误清凭据、误换票
     */
    private fun isTransportFailure(result: ElemeMtopUtil.MtopResult): Boolean {
        if (result.rawJson != null) return false
        val msg = result.errorMsg
        return msg.contains("网络请求失败") || msg.contains("未收到响应") || msg.contains("解析 JSON")
    }

    /**
     * 判断当前账号是否具备有效饿了么凭据
     */
    @JvmStatic
    fun isBound(): Boolean {
        val cookie = peekCookie()
        return cookie.contains("USERID=") || cookie.contains("user_id=") || cookie.contains("SID=") || cookie.contains("sid=") || cookie.contains("bindTag=existed")
    }

    /**
     * CK 凭据状态结构化信息（供账号状态弹窗展示）
     */
    data class CookieStatus(
        val exists: Boolean,   // 是否存在凭据
        val valid: Boolean,    // 是否处于有效期内（已含 30 分钟提前刷新余量）
        val expiresAt: Long,   // 有效期截止时间戳（0 表示未知）
        val source: String     // 凭据来源：内存缓存 / 磁盘缓存 / 未获取
    )

    /**
     * 获取当前账号 CK 凭据的结构化状态（只读，不触发网络刷新）
     */
    @JvmStatic
    fun getCookieStatus(): CookieStatus {
        val currentUid = UserMap.currentUid
        val now = System.currentTimeMillis()
        // 内存缓存优先
        if (currentUid == memoryUid && memoryCookie.isNotEmpty()) {
            return CookieStatus(true, memoryExpiresAt - now > EXPIRE_MARGIN_MS, memoryExpiresAt, "内存缓存")
        }
        // 磁盘缓存（跨进程共享的持久化凭据）
        val diskCookie = DataStore.get(getUidKey(KEY_COOKIE), String::class.java).orEmpty()
        val diskExpires = DataStore.get(getUidKey(KEY_EXPIRES), Long::class.java) ?: 0L
        if (diskCookie.isNotEmpty()) {
            return CookieStatus(true, diskExpires - now > EXPIRE_MARGIN_MS, diskExpires, "磁盘缓存")
        }
        return CookieStatus(false, false, 0L, "未获取")
    }

    /**
     * 通过 auth_code 调用 eaLogin.do 换取饿了么 72 小时登录凭据
     */
    private fun refresh(): String {
        var conn: HttpURLConnection? = null
        try {
            Log.other("饿了么", "[授权] 开始申请饿了么授权码 [$APP_ID]...")
            val authCode = AuthCodeHelper.getAuthCode(APP_ID)
            if (authCode.isNullOrEmpty()) {
                Log.other("饿了么", "[授权] 获取饿了么授权码失败")
                return ""
            }

            Log.other("饿了么", "[授权] 获取授权码成功，换取会话凭据...")
            val postData = "appEntrance=alipay_sg&appId=$APP_ID&appName=eleme" +
                    "&authorizationCode=${URLEncoder.encode(authCode, "UTF-8")}" +
                    "&isMobile=true&lang=zh_CN&needPassWebViewCookie=false&returnUrl=&type=alipay_mini_program"
            val url = URL("https://ipassport.ele.me/mini_program/eaLogin.do?_bx-m=0.0.15")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10000
                readTimeout = 10000
                doOutput = true
                doInput = true
                setRequestProperty("Connection", "close")
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded;charset=UTF-8")
                setRequestProperty("User-Agent", currentUa())
                setRequestProperty("Referer", "https://$APP_ID.hybrid.alipay-eco.com/")
                setRequestProperty("Origin", "https://$APP_ID.hybrid.alipay-eco.com")
            }

            conn.outputStream.use { it.write(postData.toByteArray(Charsets.UTF_8)) }

            val respCode = conn.responseCode
            val stream = if (respCode in 200..299) conn.inputStream else conn.errorStream
            val respText = stream?.bufferedReader()?.use { it.readText() }.orEmpty()

            val setCookies = conn.headerFields["Set-Cookie"] ?: conn.headerFields["set-cookie"] ?: emptyList()
            val cookieMap = mutableMapOf<String, String>()

            // 载入历史 cookie 做基础融合
            val existing = peekCookie()
            if (existing.isNotEmpty()) {
                existing.split(";").forEach { item ->
                    val pair = item.trim().split("=", limit = 2)
                    if (pair.size == 2) {
                        cookieMap[pair[0].trim()] = pair[1].trim()
                    }
                }
            }

            // 合并 Set-Cookie
            for (header in setCookies) {
                val parts = header.split(";")
                if (parts.isNotEmpty()) {
                    val kv = parts[0].trim().split("=", limit = 2)
                    if (kv.size == 2) {
                        cookieMap[kv[0].trim()] = kv[1].trim()
                    }
                }
            }

            val json = runCatching { JSONObject(respText) }.getOrNull()
            val contentObj = json?.optJSONObject("content")
            val dataObj = contentObj?.optJSONObject("data") ?: json?.optJSONObject("data")

            // 如果返回了 iframeRedirectUrl，尝试跟随请求获取跳转 Cookie
            val iframeRedirect = dataObj?.optBoolean("iframeRedirect", false) ?: false
            val iframeUrl = dataObj?.optString("iframeRedirectUrl").orEmpty()
            if (iframeRedirect && iframeUrl.isNotEmpty()) {
                Log.other("饿了么", "[授权] 检测到绑定验证引导，跟随链接获取凭据...")
                followRedirectForCookies(iframeUrl, cookieMap)
            }

            // 从 content.data 提取所有票据并压入 Cookie
            if (dataObj != null) {
                val it = dataObj.keys()
                while (it.hasNext()) {
                    val key = it.next()
                    val value = dataObj.optString(key)
                    if (value.isNotEmpty() && value != "null" && !key.contains("Redirect")) {
                        cookieMap[key] = value
                    }
                }
            }

            val expires = dataObj?.optLong("expires") ?: (System.currentTimeMillis() + 72 * 3600 * 1000L)
            val userId = dataObj?.optString("USERID")?.takeIf { it.isNotEmpty() }
                ?: dataObj?.optString("user_id")?.takeIf { it.isNotEmpty() }
                ?: dataObj?.optString("userId").orEmpty()
            val sid = dataObj?.optString("SID")?.takeIf { it.isNotEmpty() }
                ?: dataObj?.optString("sid").orEmpty()

            if (sid.isNotEmpty()) {
                cookieMap["SID"] = sid
                cookieMap["sid"] = sid
            }
            if (userId.isNotEmpty()) {
                cookieMap["USERID"] = userId
                cookieMap["user_id"] = userId
            }

            val finalCookie = cookieMap.entries.joinToString("; ") { "${it.key}=${it.value}" }
            if (finalCookie.isNotEmpty() && (cookieMap.containsKey("SID") || cookieMap.containsKey("sid") || cookieMap.containsKey("USERID") || cookieMap.containsKey("user_id"))) {
                memoryCookie = finalCookie
                memoryExpiresAt = expires
                val keyCookie = getUidKey(KEY_COOKIE)
                val keyExpires = getUidKey(KEY_EXPIRES)
                val keyUserId = getUidKey(KEY_USER_ID)
                val keyUsername = getUidKey("Eleme_Username")

                DataStore.put(keyCookie, finalCookie)
                DataStore.put(keyExpires, expires)
                if (userId.isNotEmpty()) DataStore.put(keyUserId, userId)
                val username = dataObj?.optString("username").orEmpty()
                if (username.isNotEmpty()) DataStore.put(keyUsername, username)

                Log.runtime(TAG, "已成功刷新饿了么登录态，有效期至: ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date(expires))}")
                return finalCookie
            } else {
                if (iframeRedirect) {
                    invalidate()
                    Log.runtime(TAG, "换取登录态失败(当前账号未绑定饿了么或存在冲突待确认)，自动关闭任务: 响应: $respText")
                } else {
                    Log.other("饿了么", "[授权] 换取登录态未返回有效 Cookie: $respText")
                }
            }
        } catch (t: Throwable) {
            Log.other("饿了么", "[授权] 刷新饿了么登录态异常: ${t.message}")
        } finally {
            conn?.disconnect()
        }
        return ""
    }

    private fun followRedirectForCookies(urlStr: String, cookieMap: MutableMap<String, String>) {
        var conn: HttpURLConnection? = null
        try {
            val url = URL(urlStr)
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10000
                readTimeout = 10000
                instanceFollowRedirects = false
                setRequestProperty("Connection", "close")
                setRequestProperty("User-Agent", currentUa())
                if (cookieMap.isNotEmpty()) {
                    setRequestProperty("Cookie", cookieMap.entries.joinToString("; ") { "${it.key}=${it.value}" })
                }
            }
            val headers = conn.headerFields["Set-Cookie"] ?: conn.headerFields["set-cookie"] ?: emptyList()
            for (header in headers) {
                val parts = header.split(";")
                if (parts.isNotEmpty()) {
                    val kv = parts[0].trim().split("=", limit = 2)
                    if (kv.size == 2) {
                        cookieMap[kv[0].trim()] = kv[1].trim()
                    }
                }
            }
        } catch (_: Throwable) {
        } finally {
            conn?.disconnect()
        }
    }

    private fun getWebviewCookie(): String? {
        return runCatching {
            CookieManager.getInstance().getCookie("https://waimai-guide.ele.me")
                ?: CookieManager.getInstance().getCookie(".ele.me")
        }.getOrNull()
    }

    /**
     * 饿了么绑定账号单行描述（供账号状态弹窗置顶展示）
     * 形如「饿了么绑定: 账***号 (UID: 100***923)」，未获取到账号时明确标注未绑定
     */
    @JvmStatic
    fun getElemeAccountLine(): String {
        val elemeUser = DataStore.get(getUidKey("Eleme_Username"), String::class.java).orEmpty()
        val elemeUid = DataStore.get(getUidKey(KEY_USER_ID), String::class.java).orEmpty()
        return if (elemeUser.isNotEmpty() || elemeUid.isNotEmpty()) {
            val userStr = if (elemeUser.isNotEmpty()) mask(elemeUser, 3, 3) else "账号已同步"
            val uidStr = if (elemeUid.isNotEmpty()) mask(elemeUid, 3, 3) else "未知"
            "饿了么绑定: $userStr (UID: $uidStr)"
        } else {
            "饿了么绑定: 未绑定（请在支付宝打开饿了么小程序完成授权）"
        }
    }

    private fun mask(str: String?, prefixLen: Int = 3, suffixLen: Int = 3): String {
        if (str.isNullOrEmpty()) return ""
        if (str.length <= prefixLen + suffixLen) return str
        val prefix = str.take(prefixLen)
        val suffix = str.takeLast(suffixLen)
        return "$prefix***$suffix"
    }
}
