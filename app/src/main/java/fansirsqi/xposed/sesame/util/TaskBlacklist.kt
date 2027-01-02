package fansirsqi.xposed.sesame.util

import com.fasterxml.jackson.core.type.TypeReference
import java.util.concurrent.ConcurrentHashMap

/**
 * 通用任务黑名单管理器
 * 支持永久黑名单（协议风控/事件规则任务永久拦截）与当日黑名单（频率超限任务次日重试）
 */
object TaskBlacklist {
    private const val TAG = "TaskBlacklist"
    private const val PERMANENT_KEY = "task_blacklist_permanent"
    private const val DAILY_KEY = "task_blacklist_daily"
    private const val REASONS_KEY = "task_blacklist_reasons"
    private const val REASON_LIMIT_KEY = "task_blacklist_reason_limit"

    /** 原因记录默认保留条数 */
    private const val DEFAULT_REASON_LIMIT = 300

    /** 原因记录上限可调范围，UI 与数据层共用 */
    const val MIN_REASON_LIMIT = 20
    const val MAX_REASON_LIMIT = 5000

    /** 原因文本尾部的时间戳：[yyyy-MM-dd HH:mm] */
    private val REASON_TIME_REGEX = Regex("""\[(\d{4}-\d{2}-\d{2} \d{2}:\d{2})]$""")

    private val cachedPermanent = ConcurrentHashMap.newKeySet<String>()
    private val cachedDaily = ConcurrentHashMap.newKeySet<String>()
    @Volatile
    private var cachedDailyDate: String = ""
    @Volatile
    private var isCacheLoaded: Boolean = false

    private val chinaDateFormat = ThreadLocal.withInitial {
        java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.CHINA)
    }
    private val chinaReasonTimeFormat = ThreadLocal.withInitial {
        java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.CHINA)
    }

    private fun today(): String =
        chinaDateFormat.get()!!.format(java.util.Date())

    private fun ensureInit() {
        try {
            if (!DataStore.isLoaded()) {
                DataStore.init(Files.CONFIG_DIR)
            }
        } catch (_: Throwable) {}
    }

    /**
     * 读取永久黑名单集合
     */
    private fun loadPermanent(): MutableSet<String> {
        if (isCacheLoaded && cachedPermanent.isNotEmpty()) {
            return cachedPermanent.toMutableSet()
        }
        ensureInit()
        return try {
            val raw = DataStore.getOrCreate(PERMANENT_KEY, object : TypeReference<Any>() {})
            val set = when (raw) {
                is Set<*> -> raw.map { it.toString().trim() }.filter { it.isNotEmpty() }.toMutableSet()
                is List<*> -> raw.map { it.toString().trim() }.filter { it.isNotEmpty() }.toMutableSet()
                else -> mutableSetOf()
            }
            cachedPermanent.clear()
            cachedPermanent.addAll(set)
            isCacheLoaded = true
            set
        } catch (e: Exception) {
            mutableSetOf()
        }
    }

    private fun savePermanent(entries: Set<String>) {
        ensureInit()
        try {
            cachedPermanent.clear()
            cachedPermanent.addAll(entries)
            DataStore.put(PERMANENT_KEY, entries)
        } catch (e: Exception) {
            Log.error(TAG, "保存永久黑名单失败: ${e.message}")
        }
    }

    /**
     * 读取当日黑名单集合（跨天自动清理临时限频任务）
     */
    private fun loadDaily(): MutableSet<String> {
        val curToday = today()
        if (isCacheLoaded && cachedDailyDate == curToday) {
            return cachedDaily.toMutableSet()
        }
        ensureInit()
        return try {
            val raw = DataStore.getOrCreate(DAILY_KEY, object : TypeReference<Any>() {})
            if (raw is Map<*, *>) {
                val date = raw["date"]?.toString() ?: return mutableSetOf()
                if (date != curToday) {
                    cachedDaily.clear()
                    cachedDailyDate = curToday
                    return mutableSetOf()
                }
                val set = when (val entries = raw["entries"]) {
                    is Set<*> -> entries.map { it.toString().trim() }.filter { it.isNotEmpty() }.toMutableSet()
                    is List<*> -> entries.map { it.toString().trim() }.filter { it.isNotEmpty() }.toMutableSet()
                    else -> mutableSetOf()
                }
                cachedDaily.clear()
                cachedDaily.addAll(set)
                cachedDailyDate = curToday
                set
            } else {
                mutableSetOf()
            }
        } catch (e: Exception) {
            mutableSetOf()
        }
    }

    private fun saveDaily(entries: Set<String>) {
        ensureInit()
        val curToday = today()
        try {
            cachedDaily.clear()
            cachedDaily.addAll(entries)
            cachedDailyDate = curToday
            DataStore.put(DAILY_KEY, mapOf("date" to curToday, "entries" to entries))
        } catch (e: Exception) {
            Log.error(TAG, "保存当日黑名单失败: ${e.message}")
        }
    }

    /**
     * 获取全量合并黑名单（默认预置 + 永久黑名单 + 当日黑名单）
     */
    @JvmStatic
    fun getBlacklist(): Set<String> {
        return try {
            defaultBlacklist + loadPermanent() + loadDaily()
        } catch (e: Exception) {
            defaultBlacklist
        }
    }

    @JvmStatic
    fun getPermanentList(): Set<String> = loadPermanent()

    @JvmStatic
    fun getDailyList(): Set<String> = loadDaily()

    /**
     * 判断任务是否在黑名单中
     * @param taskInfo 任务ID或任务标题
     */
    @JvmStatic
    fun isTaskInBlacklist(taskInfo: String?): Boolean {
        if (taskInfo.isNullOrBlank()) return false
        val cleanInfo = taskInfo.trim()

        val allBlacklist = getBlacklist()
        for (item in allBlacklist) {
            val cleanItem = item.trim()
            if (cleanItem.isBlank()) continue

            // 1. 完全匹配（任务ID或任务全名相同）
            if (cleanInfo.equals(cleanItem, ignoreCase = true)) return true

            // 2. 安全模糊匹配：
            // - 仅允许任务标题包含黑名单关键字（cleanInfo.contains(cleanItem)），严禁反向包含，防止短任务名被长规则误杀
            // - 关键字长度必须 >= 3 字符，避免单个字（如"去"、"1"、"逛"）导致大面积误杀正常任务
            if (cleanItem.length >= 3 && cleanInfo.contains(cleanItem, ignoreCase = true)) {
                return true
            }
        }
        return false
    }

    /**
     * 手动添加到永久黑名单
     */
    @JvmStatic
    @JvmOverloads
    fun addToBlacklist(taskId: String, taskTitle: String = "") {
        val cleanId = taskId.trim()
        val cleanTitle = taskTitle.trim()
        if (cleanId.isBlank() && cleanTitle.isBlank()) return

        val idIn = cleanId.isNotEmpty() && isTaskInBlacklist(cleanId)
        val titleIn = cleanTitle.isNotEmpty() && isTaskInBlacklist(cleanTitle)
        if ((cleanId.isEmpty() || idIn) && (cleanTitle.isEmpty() || titleIn)) {
            return
        }

        val current = loadPermanent()
        var changed = false
        if (cleanId.isNotBlank() && current.add(cleanId)) changed = true
        if (cleanTitle.isNotBlank() && current.add(cleanTitle)) changed = true
        if (changed) {
            savePermanent(current)
            val info = if (cleanTitle.isNotBlank()) "$cleanId - $cleanTitle" else cleanId
            Log.runtime(TAG, "任务[$info]已加入永久黑名单")
        }
    }

    /**
     * 从黑名单中移除
     */
    @JvmStatic
    @JvmOverloads
    fun removeFromBlacklist(taskId: String, taskTitle: String = "") {
        try {
            val perm = loadPermanent()
            val daily = loadDaily()
            var changed = false
            if (taskId.isNotBlank()) {
                if (perm.remove(taskId.trim())) changed = true
                if (daily.remove(taskId.trim())) changed = true
                removeReason(taskId.trim())
            }
            if (taskTitle.isNotBlank()) {
                if (perm.remove(taskTitle.trim())) changed = true
                if (daily.remove(taskTitle.trim())) changed = true
                removeReason(taskTitle.trim())
            }
            if (changed) {
                savePermanent(perm)
                saveDaily(daily)
                val info = if (taskTitle.isNotBlank()) "$taskId - $taskTitle" else taskId
                Log.runtime(TAG, "任务[$info]已从黑名单移除")
            }
        } catch (e: Exception) {
            Log.error(TAG, "从黑名单移除异常: ${e.message}")
        }
    }

    /**
     * 清空黑名单
     */
    @JvmStatic
    fun clearBlacklist() {
        try {
            savePermanent(emptySet())
            saveDaily(emptySet())
            clearAllReasons()
            Log.runtime(TAG, "已清空任务黑名单")
        } catch (e: Exception) {
            Log.error(TAG, "清空任务黑名单异常: ${e.message}")
        }
    }

    /**
     * 根据执行错误特征自动加入黑名单
     */
    @JvmStatic
    @JvmOverloads
    fun autoAddToBlacklist(taskId: String, taskTitle: String = "", errorCode: String, errorMsg: String = "") {
        val cleanId = taskId.trim()
        val cleanTitle = taskTitle.trim()
        if (cleanId.isBlank() && cleanTitle.isBlank()) return

        // 核心：若任务ID或标题已经在黑名单中，直接退出，不写盘、不输出重复日志
        val idIn = cleanId.isNotEmpty() && isTaskInBlacklist(cleanId)
        val titleIn = cleanTitle.isNotEmpty() && isTaskInBlacklist(cleanTitle)
        if ((cleanId.isEmpty() || idIn) && (cleanTitle.isEmpty() || titleIn)) {
            return
        }

        // 1. 不支持 RPC 调用（协议风控）
        val isUnsupportedRpc = errorCode == "400000040" ||
                errorMsg.contains("不支持rpc调用") ||
                errorMsg.contains("不支持rpc")

        // 2. promoprod 促销平台事件规则任务（如下单、跑腿、搬家等不可通过 trigger 完成的任务）
        val isPromoProdEvent = errorCode == "10000005" ||
                errorMsg.contains("promoprod不允许完成事件规则任务") ||
                errorMsg.contains("不允许完成事件规则任务")

        // 3. 报名记录不存在或已过期
        val isSignupRecordMissing = errorCode == "10002901" ||
                errorMsg.contains("任务报名记录不存在或已过期") ||
                errorMsg.contains("任务报名记录不存在")

        // 4. 事件模板不存在或参数非法
        val isTemplateNotExist = errorCode == "PROMISE_TEMPLATE_NOT_EXIST" ||
                errorMsg.contains("事件模板不存在") ||
                errorMsg.contains("模板不存在") ||
                errorMsg.contains("生活记录模板不存在")
        val isInvalidArgument = errorCode == "ILLEGAL_ARGUMENT" ||
                errorCode == "TASK_ID_INVALID" ||
                errorMsg.contains("参数错误") ||
                errorMsg.contains("不是有效的入参")

        // 5. 安全策略或无配置
        val isSecurityReject = errorCode == "400000001" ||
                errorMsg.contains("安全策略拦截") ||
                errorMsg.contains("任务全局配置不存在")

        // 6. 频率限制（当日限频，次日可重试）
        val isRateLimit = errorCode == "OP_REPEAT_CHECK" || errorMsg.contains("操作太频繁")

        // 7. 阿里百川/饿了么风控行为受限 (405)
        val isRiskRestricted = errorCode == "405" ||
                errorCode.contains("405") ||
                errorMsg.contains("405") ||
                errorMsg.contains("行为受限")

        // 8. 三方打点防作弊过滤 (417)
        val isRiskFiltered = errorCode == "417" ||
                errorCode.contains("417") ||
                errorMsg.contains("417") ||
                errorMsg.contains("防止作弊") ||
                errorMsg.contains("三方打点")

        // 9. 任务Token解析失败或需客户端交互
        val isTokenFailed = errorMsg.contains("task token analysis failed") ||
                errorMsg.contains("token analysis failed")

        val isPermanent = isUnsupportedRpc || isPromoProdEvent || isSignupRecordMissing || isTemplateNotExist || isInvalidArgument || isSecurityReject || isRiskRestricted || isRiskFiltered || isTokenFailed
        val shouldAdd = isPermanent || isRateLimit

        if (shouldAdd) {
            val reason = when {
                isRiskRestricted -> "风控拦截(405::行为受限)"
                isRiskFiltered -> "防作弊过滤(417::三方打点mtop入口过滤)"
                isTokenFailed -> "任务Token解析失败(需客户端交互)"
                isUnsupportedRpc -> "接口不支持RPC调用"
                isPromoProdEvent -> "不允许RPC完成事件规则任务(需真实交易)"
                isSignupRecordMissing -> "任务报名记录不存在或已过期"
                isTemplateNotExist -> "事件模板不存在"
                isInvalidArgument -> "任务参数无效或已下架"
                isSecurityReject -> "安全策略拦截"
                isRateLimit -> "操作太频繁(当日限频)"
                else -> "执行异常: $errorCode - $errorMsg"
            }

            var updated = false
            if (isPermanent) {
                val perm = loadPermanent()
                if (cleanId.isNotBlank() && perm.add(cleanId)) updated = true
                if (cleanTitle.isNotBlank() && perm.add(cleanTitle)) updated = true
                if (updated) savePermanent(perm)
            } else {
                val daily = loadDaily()
                if (cleanId.isNotBlank() && daily.add(cleanId)) updated = true
                if (cleanTitle.isNotBlank() && daily.add(cleanTitle)) updated = true
                if (updated) saveDaily(daily)
            }

            // 仅在真实产生新增时打印日志，避免每次启动刷屏
            if (updated) {
                if (cleanId.isNotBlank()) saveReason(cleanId, reason)
                if (cleanTitle.isNotBlank()) saveReason(cleanTitle, reason)
                val display = if (cleanTitle.isNotBlank()) "$cleanId - $cleanTitle" else cleanId
                Log.runtime(TAG, "🛡️ 任务[$display]因【$reason】已自动加入黑名单，后续跳过执行")
            }
        }
    }

    // ==================== 原因字典：读取 / 写入 / 清理 ====================

    /** 原因记录保留上限（条），可在黑名单页面调整 */
    @JvmStatic
    fun getReasonLimit(): Int {
        ensureInit()
        val stored = try {
            DataStore.get(REASON_LIMIT_KEY, Int::class.java)
        } catch (_: Exception) {
            null
        }
        return (stored ?: DEFAULT_REASON_LIMIT).coerceIn(MIN_REASON_LIMIT, MAX_REASON_LIMIT)
    }

    /** 调整原因记录保留上限，并立即清理一次 */
    @JvmStatic
    fun setReasonLimit(limit: Int) {
        ensureInit()
        try {
            DataStore.put(REASON_LIMIT_KEY, limit.coerceIn(MIN_REASON_LIMIT, MAX_REASON_LIMIT))
            pruneReasons()
        } catch (e: Exception) {
            Log.error(TAG, "保存原因记录上限失败: ${e.message}")
        }
    }

    /** 原因字典快照：清理后的记录 + 保留上限 */
    data class ReasonSnapshot(
        val reasons: Map<String, String>,
        val limit: Int
    ) {
        val count: Int get() = reasons.size
    }

    /** 原因字典读写锁，避免并发任务互相覆盖记录 */
    private val reasonLock = Any()

    /**
     * 一次性读取原因字典：清理孤儿/超限后返回快照，供页面展示与统计。
     */
    @JvmStatic
    fun getReasonSnapshot(): ReasonSnapshot = synchronized(reasonLock) {
        val limit = getReasonLimit()
        val map = readReasons()
        if (map.isNotEmpty() && pruneReasonMap(map, limit)) {
            writeReasons(map)
        }
        ReasonSnapshot(reasons = map, limit = limit)
    }

    /**
     * 清理孤儿原因（对应任务已不在永久/当日名单）并裁剪到保留上限。
     * 仅在确有变化时写盘，避免无意义的 IO。
     */
    @JvmStatic
    fun pruneReasons() {
        synchronized(reasonLock) {
            val limit = getReasonLimit()
            val map = readReasons()
            if (map.isNotEmpty() && pruneReasonMap(map, limit)) {
                writeReasons(map)
            }
        }
    }

    private fun readReasons(): MutableMap<String, String> {
        ensureInit()
        return try {
            val raw = DataStore.getOrCreate(REASONS_KEY, object : TypeReference<Any>() {})
            if (raw is Map<*, *>) {
                raw.entries.associate { it.key.toString() to it.value.toString() }.toMutableMap()
            } else {
                mutableMapOf()
            }
        } catch (_: Exception) {
            mutableMapOf()
        }
    }

    private fun writeReasons(map: Map<String, String>) {
        ensureInit()
        try {
            DataStore.put(REASONS_KEY, map)
        } catch (_: Exception) {
        }
    }

    /**
     * 原地清理原因字典，返回是否有变更。
     * - 孤儿记录：任务已不在永久/当日名单，直接移除
     * - 超出上限：按时间戳倒序保留最近 N 条
     */
    internal fun pruneReasonMap(map: MutableMap<String, String>, limit: Int): Boolean =
        pruneReasonEntries(map, loadPermanent() + loadDaily(), limit)

    internal fun pruneReasonEntries(
        map: MutableMap<String, String>,
        active: Set<String>,
        limit: Int
    ): Boolean {
        var changed = false

        val iterator = map.keys.iterator()
        while (iterator.hasNext()) {
            val key = iterator.next()
            if (active.none { it.equals(key, ignoreCase = true) }) {
                iterator.remove()
                changed = true
            }
        }

        if (map.size > limit) {
            val kept = map.entries
                .sortedByDescending { extractReasonTime(it.value) }
                .take(limit)
                .associate { it.key to it.value }
            map.clear()
            map.putAll(kept)
            changed = true
        }
        return changed
    }

    internal fun extractReasonTime(value: String): String =
        REASON_TIME_REGEX.find(value)?.groupValues?.getOrNull(1) ?: ""

    private fun saveReason(taskInfo: String, reason: String) {
        val time = chinaReasonTimeFormat.get()!!.format(java.util.Date())
        synchronized(reasonLock) {
            val limit = getReasonLimit()
            val map = readReasons()
            map[taskInfo] = "$reason [$time]"
            // 仅在超限时做完整清理，避免每次自动拉黑都扫描名单
            if (map.size > limit) {
                pruneReasonMap(map, limit)
            }
            writeReasons(map)
        }
    }

    private fun removeReason(taskInfo: String) {
        synchronized(reasonLock) {
            val map = readReasons()
            if (map.remove(taskInfo) != null) {
                writeReasons(map)
            }
        }
    }

    private fun clearAllReasons() {
        synchronized(reasonLock) {
            writeReasons(emptyMap())
        }
    }

    /**
     * 获取指定任务被加入黑名单的原因及记录时间
     */
    @JvmStatic
    fun getReason(taskInfo: String): String? = synchronized(reasonLock) {
        readReasons()[taskInfo]
    }

    /**
     * 获取所有任务黑名单的原因字典映射
     */
    @JvmStatic
    fun getAllReasons(): Map<String, String> = synchronized(reasonLock) {
        readReasons()
    }
}
