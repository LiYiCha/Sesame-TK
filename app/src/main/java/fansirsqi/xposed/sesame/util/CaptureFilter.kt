package fansirsqi.xposed.sesame.util

import org.json.JSONArray
import org.json.JSONObject

/**
 * 抓包/RPC 黑名单过滤统一管理（单一数据源）
 *
 * - 支持规则分类（系统推送/日志埋点/安全风控/容器检查/定位/自定义）
 * - 记录每条规则的来源（系统预设/用户添加）、请求名称、作用说明、添加时间与启用状态
 * - 结构化存储于 DataStore[RULES_KEY]，同时同步启用关键词到 DataStore[KEY] 以兼容旧读取方
 */
object CaptureFilter {
    private const val TAG = "CaptureFilter"

    /** 兼容旧版：已启用关键词逗号分隔串 */
    const val KEY = "CaptureFilter"

    /** 新版结构化规则 JSON 数组 */
    const val RULES_KEY = "CaptureFilter_Rules"

    private const val KEY_FILTER_VERSION = "CaptureFilter_Version"
    private const val CURRENT_FILTER_VERSION = 3
    private const val CACHE_TTL_MS = 2_000L

    enum class Category(val title: String) {
        SYSTEM_PUSH("系统推送/配置"),
        LOG_TELEMETRY("日志/埋点/监控"),
        SECURITY_RISK("安全/风控/审计"),
        CONTAINER_CHECK("容器检查"),
        LOCATION("定位服务"),
        CUSTOM("自定义");

        companion object {
            fun fromName(name: String?): Category =
                entries.firstOrNull { it.name == name } ?: CUSTOM
        }
    }

    enum class Source(val title: String) {
        PRESET("预设"),
        USER("自定义");

        companion object {
            fun fromName(name: String?): Source =
                entries.firstOrNull { it.name == name } ?: USER
        }
    }

    data class CaptureFilterRule(
        val keyword: String,
        val category: Category,
        val source: Source,
        val title: String,
        val purpose: String,
        val addedAtMs: Long,
        val enabled: Boolean = true
    )

    private val PRESET_RULES: List<CaptureFilterRule> = listOf(
        // 系统推送/配置
        preset("alipay.pushcore", Category.SYSTEM_PUSH, "支付宝推送核心", "长连接推送通道心跳与状态同步，无业务数据"),
        preset("alipay.mappconfig", Category.SYSTEM_PUSH, "小程序配置拉取", "客户端远程开关与资源配置刷新"),
        preset("alipay.client.interfere.config.get", Category.SYSTEM_PUSH, "客户端干预配置", "下发弹窗/灰度干预策略，非业务接口"),
        preset("alipay.client.getDynamicBundle", Category.SYSTEM_PUSH, "动态包拉取", "检查热更新与动态资源包版本"),
        preset("alipay.client.getUnionResource", Category.SYSTEM_PUSH, "联合资源拉取", "客户端静态/营销资源下发"),
        // 日志/埋点/监控
        preset("log.alipay.com", Category.LOG_TELEMETRY, "支付宝日志上报", "客户端运行日志回传"),
        preset("mdap.alipay.com", Category.LOG_TELEMETRY, "MDAP 埋点上报", "用户行为与性能统计埋点"),
        preset("diagnose.alipay.com", Category.LOG_TELEMETRY, "诊断日志上报", "异常与卡顿诊断数据上传"),
        preset("uploadlog", Category.LOG_TELEMETRY, "日志上传接口", "通用日志文件上传"),
        preset("log.upload", Category.LOG_TELEMETRY, "日志上传服务", "通用客户端日志回传"),
        preset("behavior.logs", Category.LOG_TELEMETRY, "行为日志", "点击/曝光行为批量上报"),
        preset("behaviorlog", Category.LOG_TELEMETRY, "行为日志", "客户端行为轨迹上报"),
        preset("diagnose", Category.LOG_TELEMETRY, "诊断上报", "调试/崩溃诊断信息"),
        preset("reportactive", Category.LOG_TELEMETRY, "活跃度上报", "前台/启动活跃统计"),
        preset("monitor", Category.LOG_TELEMETRY, "监控上报", "性能与错误监控探针"),
        preset("telemetry", Category.LOG_TELEMETRY, "遥测上报", "通用遥测统计请求"),
        preset("app-monitor.ele.me", Category.LOG_TELEMETRY, "饿了么监控上报", "前端异常与接口耗时统计"),
        preset("metis-er.ele.me", Category.LOG_TELEMETRY, "饿了么错误追踪", "错误日志与指标收集"),
        preset("gm.mmstat.com", Category.LOG_TELEMETRY, "阿里黄金令箭埋点", "页面浏览/点击统计埋点"),
        preset("arms-retcode.aliyuncs.com", Category.LOG_TELEMETRY, "ARMS 前端监控", "阿里云前端性能与报错回传"),
        preset("spm/burydata", Category.LOG_TELEMETRY, "SPM 埋点上报", "第三方活动页曝光/点击埋点"),
        preset("mussel-ems", Category.LOG_TELEMETRY, "饿了么指标配置", "前端监控采样配置文件"),
        preset("miniapp.rpc.feedback.report", Category.LOG_TELEMETRY, "小程序反馈上报", "小程序异常与行为回传"),
        // 安全/风控/审计
        preset("wireless.audit", Category.SECURITY_RISK, "无线审计上报", "客户端环境审计信息回传"),
        preset("ynuf.aliapp.org", Category.SECURITY_RISK, "阿里设备指纹脚本", "UMID/风控指纹探针请求"),
        preset("w-he51.ele.me", Category.SECURITY_RISK, "饿了么风控探针", "设备与环境风控检测请求"),
        // 容器检查
        preset("tinyappcontainercheck", Category.CONTAINER_CHECK, "小程序容器校验", "打开小程序时的容器安全/版本高频检查"),
        preset("appcontainerhighlevelcheck", Category.CONTAINER_CHECK, "H5 容器高级校验", "WebView 跳转前的页面策略高频检查"),
        // 定位服务
        preset("locate.service", Category.LOCATION, "定位服务请求", "背景定位坐标轮询与逆地理查询")
    )

    private val PRESET_MAP: Map<String, CaptureFilterRule> by lazy {
        PRESET_RULES.associateBy { it.keyword.lowercase() }
    }

    /** 兼容外部只读访问预设关键词列表 */
    val DEFAULT_NOISE: List<String> = PRESET_RULES.map { it.keyword }

    private val STATIC_EXTENSIONS = setOf(
        ".png", ".jpg", ".jpeg", ".webp", ".gif", ".svg", ".ico",
        ".css", ".woff", ".woff2", ".ttf", ".otf", ".mp3", ".mp4"
    )

    private val NOISE_PAYLOAD_KEYS = listOf(
        "\"currentBattery\"",
        "\"isCharging\"",
        "\"brightness\"",
        "\"appMode\"",
        "\"safeArea\"",
        "\"locationAuthorized\"",
        "\"bluetoothAuthorized\"",
        "\"microphoneAuthorized\"",
        "\"cameraAuthorized\"",
        "\"notificationAuthorized\"",
        "\"phoneCalendarAuthorized\"",
        "\"signalStrength\"",
        "\"networkAvailable\"",
        "\"statusBarHeight\"",
        "\"availableMemory\"",
        "\"totalMemory\"",
        "\"contactsDicArray\"",
        "\"generalWua\"",
        "\"hcEaExtraLbsInfo\""
    )

    private val BRIDGE_ACK_KEYS = setOf(
        "success", "status", "error", "errNo", "errno", "errorMessage", "message",
        "time", "configKey", "enabled", "language", "availableMemory", "currentMemory",
        "isLowMemory", "lowMemoryThreshold", "maxMemory", "totalMemory",
        "contactsDicArray", "generalWua", "abi", "brand", "model", "performance"
    )

    private val cacheLock = Any()

    @Volatile
    private var cachedRules: List<CaptureFilterRule>? = null

    @Volatile
    private var cacheExpiresAtMs: Long = 0L

    private fun preset(keyword: String, category: Category, title: String, purpose: String) =
        CaptureFilterRule(
            keyword = keyword,
            category = category,
            source = Source.PRESET,
            title = title,
            purpose = purpose,
            addedAtMs = 0L,
            enabled = true
        )

    /**
     * 判断 URL 是否为静态资源（图片、字体、多媒体等）
     */
    fun isStaticResource(url: String?): Boolean {
        if (url.isNullOrEmpty()) return false
        val clean = url.substringBefore('?').substringBefore('#').lowercase()
        return STATIC_EXTENSIONS.any { clean.endsWith(it) }
    }

    /**
     * 判断 URL 是否为噪音上报或监控请求
     */
    fun isNoiseUrl(url: String?): Boolean {
        if (url.isNullOrEmpty()) return false
        if (isStaticResource(url)) return true
        val lower = url.lowercase()
        return PRESET_RULES.any { lower.contains(it.keyword.lowercase()) } || isFiltered(url)
    }

    /**
     * 判断 Payload 是否为设备传感器/状态轮询噪音
     */
    fun isNoisePayload(payload: String?): Boolean {
        if (payload.isNullOrBlank()) return false
        return NOISE_PAYLOAD_KEYS.any { payload.contains(it) }
    }

    /**
     * 判断未关联请求的小程序 BridgeCallback 回调载荷是否为纯系统/UI确认回包（如 {"success":true}），
     * 仅作用于 ARIVER_RPC 未匹配到请求源的 "unknown" 回包，避免误伤正常匹配请求的业务响应。
     */
    fun isBridgeAckPayload(payload: String?): Boolean {
        if (payload.isNullOrBlank() || payload.length > 512) return false
        val trimmed = payload.trim()
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) return false
        return runCatching {
            val json = JSONObject(trimmed)
            if (json.length() == 0) return@runCatching true
            val keys = json.keys()
            while (keys.hasNext()) {
                if (keys.next() !in BRIDGE_ACK_KEYS) return@runCatching false
            }
            true
        }.getOrDefault(false)
    }

    /**
     * 获取全部结构化黑名单规则（带短时内存缓存，兼容旧版逗号分隔格式自动迁移）
     */
    fun getRules(): List<CaptureFilterRule> {
        val now = System.currentTimeMillis()
        val cached = cachedRules
        if (cached != null && now < cacheExpiresAtMs) return cached
        synchronized(cacheLock) {
            val doubleCheck = cachedRules
            if (doubleCheck != null && System.currentTimeMillis() < cacheExpiresAtMs) return doubleCheck
            val loaded = loadRulesFromStore()
            cachedRules = loaded
            cacheExpiresAtMs = System.currentTimeMillis() + CACHE_TTL_MS
            return loaded
        }
    }

    /**
     * 获取当前已启用的过滤关键词列表
     */
    fun getKeywords(): List<String> = getRules().filter { it.enabled }.map { it.keyword }

    /**
     * 判断文本是否命中已启用的过滤规则（子串匹配，忽略大小写）
     */
    fun isFiltered(text: String?): Boolean {
        if (text.isNullOrEmpty()) return false
        val lower = text.lowercase()
        val rules = getRules()
        return rules.any { rule ->
            rule.enabled && rule.keyword.isNotBlank() && lower.contains(rule.keyword.lowercase())
        }
    }

    /**
     * 新增关键词（兼容旧调用）
     */
    fun add(keyword: String): Boolean = addRule(
        keyword = keyword,
        category = Category.CUSTOM,
        title = "",
        purpose = ""
    )

    /**
     * 新增结构化黑名单规则（自动按大小写去重）
     */
    fun addRule(
        keyword: String,
        category: Category = Category.CUSTOM,
        title: String = "",
        purpose: String = "",
        source: Source = Source.USER,
        enabled: Boolean = true
    ): Boolean {
        val kw = keyword.trim()
        if (kw.isEmpty()) return false
        val current = getRules()
        if (current.any { it.keyword.equals(kw, ignoreCase = true) }) return true
        val presetMatch = PRESET_MAP[kw.lowercase()]
        val rule = CaptureFilterRule(
            keyword = kw,
            category = if (category == Category.CUSTOM && presetMatch != null) presetMatch.category else category,
            source = source,
            title = title.trim().ifEmpty { presetMatch?.title ?: "" },
            purpose = purpose.trim().ifEmpty { presetMatch?.purpose ?: "" },
            addedAtMs = if (source == Source.PRESET) 0L else System.currentTimeMillis(),
            enabled = enabled
        )
        return persistRules(current + rule)
    }

    /**
     * 更新已有规则的关键词、分类、名称、作用或启用状态
     */
    fun updateRule(
        oldKeyword: String,
        newKeyword: String,
        category: Category,
        title: String,
        purpose: String,
        enabled: Boolean
    ): Boolean {
        val targetKw = newKeyword.trim()
        if (targetKw.isEmpty()) return false
        val current = getRules()
        val idx = current.indexOfFirst { it.keyword.equals(oldKeyword.trim(), ignoreCase = true) }
        if (idx < 0) return false
        if (!oldKeyword.equals(targetKw, ignoreCase = true) &&
            current.any { it.keyword.equals(targetKw, ignoreCase = true) }
        ) {
            return false
        }
        val old = current[idx]
        val updated = current.toMutableList()
        updated[idx] = old.copy(
            keyword = targetKw,
            category = category,
            title = title.trim(),
            purpose = purpose.trim(),
            enabled = enabled
        )
        return persistRules(updated)
    }

    /**
     * 切换单条规则启用状态
     */
    fun setRuleEnabled(keyword: String, enabled: Boolean): Boolean {
        val current = getRules()
        val idx = current.indexOfFirst { it.keyword.equals(keyword.trim(), ignoreCase = true) }
        if (idx < 0) return false
        if (current[idx].enabled == enabled) return true
        val updated = current.toMutableList()
        updated[idx] = current[idx].copy(enabled = enabled)
        return persistRules(updated)
    }

    /**
     * 移除规则（支持删除任意预设或自定义规则）
     */
    fun remove(keyword: String): Boolean {
        val current = getRules()
        val updated = current.filter { !it.keyword.equals(keyword.trim(), ignoreCase = true) }
        if (updated.size == current.size) return false
        return persistRules(updated)
    }

    /**
     * 恢复为默认推荐预设（清空自定义规则）
     */
    fun resetToDefault(): Boolean = persistRules(PRESET_RULES)

    private fun loadRulesFromStore(): List<CaptureFilterRule> {
        return try {
            val rulesRaw = DataStore.get(RULES_KEY, String::class.java)
            if (!rulesRaw.isNullOrBlank()) {
                val parsed = decodeRules(rulesRaw)
                val ver = runCatching { DataStore.get(KEY_FILTER_VERSION, Int::class.java) ?: 1 }.getOrDefault(1)
                if (ver < CURRENT_FILTER_VERSION) {
                    val existing = parsed.map { it.keyword.lowercase() }.toSet()
                    val added = PRESET_RULES.filter { it.keyword.lowercase() !in existing }
                    val merged = if (added.isNotEmpty()) parsed + added else parsed
                    persistRulesInternal(merged)
                    return merged
                }
                return parsed
            }
            if (rulesRaw != null && rulesRaw.isBlank()) {
                return emptyList()
            }

            // 兼容旧版 DataStore[KEY]（逗号分隔关键词）
            val legacyRaw = DataStore.get(KEY, String::class.java)
            val migrated = when {
                legacyRaw == null -> PRESET_RULES
                legacyRaw.isBlank() -> emptyList()
                else -> {
                    val items = legacyRaw.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                    val list = items.map { kw ->
                        PRESET_MAP[kw.lowercase()] ?: CaptureFilterRule(
                            keyword = kw,
                            category = Category.CUSTOM,
                            source = Source.USER,
                            title = "",
                            purpose = "",
                            addedAtMs = System.currentTimeMillis(),
                            enabled = true
                        )
                    }.toMutableList()
                    val ver = runCatching { DataStore.get(KEY_FILTER_VERSION, Int::class.java) ?: 1 }.getOrDefault(1)
                    if (ver < CURRENT_FILTER_VERSION) {
                        val existing = list.map { it.keyword.lowercase() }.toSet()
                        list.addAll(PRESET_RULES.filter { it.keyword.lowercase() !in existing })
                    }
                    list
                }
            }
            persistRulesInternal(migrated)
            migrated
        } catch (t: Throwable) {
            Log.error(TAG, "loadRulesFromStore err: ${t.message}")
            PRESET_RULES
        }
    }

    private fun persistRules(rules: List<CaptureFilterRule>): Boolean {
        return synchronized(cacheLock) {
            persistRulesInternal(rules)
        }
    }

    private fun persistRulesInternal(rules: List<CaptureFilterRule>): Boolean {
        return try {
            DataStore.put(RULES_KEY, encodeRules(rules))
            DataStore.put(KEY, rules.filter { it.enabled }.joinToString(",") { it.keyword })
            runCatching { DataStore.put(KEY_FILTER_VERSION, CURRENT_FILTER_VERSION) }
            cachedRules = rules
            cacheExpiresAtMs = System.currentTimeMillis() + CACHE_TTL_MS
            true
        } catch (t: Throwable) {
            Log.error(TAG, "persistRules err: ${t.message}")
            false
        }
    }

    private fun encodeRules(rules: List<CaptureFilterRule>): String {
        val arr = JSONArray()
        rules.forEach { rule ->
            arr.put(
                JSONObject().apply {
                    put("keyword", rule.keyword)
                    put("category", rule.category.name)
                    put("source", rule.source.name)
                    put("title", rule.title)
                    put("purpose", rule.purpose)
                    put("addedAtMs", rule.addedAtMs)
                    put("enabled", rule.enabled)
                }
            )
        }
        return arr.toString()
    }

    private fun decodeRules(raw: String): List<CaptureFilterRule> {
        val arr = JSONArray(raw)
        val out = ArrayList<CaptureFilterRule>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val kw = obj.optString("keyword").trim()
            if (kw.isEmpty()) continue
            val presetMatch = PRESET_MAP[kw.lowercase()]
            out.add(
                CaptureFilterRule(
                    keyword = kw,
                    category = Category.fromName(obj.optString("category").ifEmpty { presetMatch?.category?.name }),
                    source = Source.fromName(obj.optString("source").ifEmpty { presetMatch?.source?.name }),
                    title = obj.optString("title", presetMatch?.title.orEmpty()),
                    purpose = obj.optString("purpose", presetMatch?.purpose.orEmpty()),
                    addedAtMs = obj.optLong("addedAtMs", presetMatch?.addedAtMs ?: 0L),
                    enabled = obj.optBoolean("enabled", true)
                )
            )
        }
        return out
    }
}
