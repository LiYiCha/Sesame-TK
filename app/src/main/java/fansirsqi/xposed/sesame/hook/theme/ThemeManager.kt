package fansirsqi.xposed.sesame.hook.theme

import fansirsqi.xposed.sesame.hook.context.AppContext
import fansirsqi.xposed.sesame.util.JsonUtil
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.maps.UserMap
import java.io.File
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 主题管理器
 *
 * 负责处理主题的导出、删除、更新操作
 * 不需要Hook，只需要文件替换
 */
object ThemeManager {

    private const val TAG = "ThemeManager"

    // 支付宝内部存储路径 (动态获取，支持分身应用)
    val INTERNAL_STORAGE_PATH: String
        get() = AppContext.getAppContext()?.let { File(it.filesDir, "skin_center_dir").absolutePath }
            ?: "/data/data/com.eg.android.AlipayGphone/files/skin_center_dir"

    // 外部存储路径（SD卡）
    private val EXTERNAL_STORAGE_PATH: String
        get() = "${android.os.Environment.getExternalStorageDirectory().absolutePath}/Android/media/com.eg.android.AlipayGphone/YC_THEME"

    // 主题文件夹路径
    private const val THEMES_FOLDER = "themes"
    private const val EXPORTED_THEMES_FOLDER = "exported_themes"
    const val KEY_AUTO_EXPORT_ENABLED = "Theme_AutoExport_Enabled"
    private const val KEY_AUTO_EXPORTED_IDS = "Theme_AutoExported_Ids"
    private const val KEY_DETECTED_THEME_SNAPSHOT = "Theme_Detected_Snapshot"

    data class DetectedThemeSnapshot(
        val userId: String = "",
        val themeId: String = "",
        val themeName: String = "",
        val isCustomApplied: Boolean = false,
        val exported: Boolean = false,
        val autoExportedCount: Int = 0,
        val lastCheckTimeMs: Long = 0L
    )

    @JvmStatic
    fun getDetectedThemeSnapshot(): DetectedThemeSnapshot = runCatching {
        val raw = fansirsqi.xposed.sesame.util.DataStore.get(KEY_DETECTED_THEME_SNAPSHOT, String::class.java).orEmpty()
        if (raw.isEmpty()) return@runCatching DetectedThemeSnapshot()
        val obj = org.json.JSONObject(raw)
        DetectedThemeSnapshot(
            userId = obj.optString("userId"),
            themeId = obj.optString("themeId"),
            themeName = obj.optString("themeName"),
            isCustomApplied = obj.optBoolean("isCustomApplied", false),
            exported = obj.optBoolean("exported", false),
            autoExportedCount = obj.optInt("autoExportedCount", 0),
            lastCheckTimeMs = obj.optLong("lastCheckTimeMs", 0L)
        )
    }.getOrDefault(DetectedThemeSnapshot())

    private fun saveDetectedThemeSnapshot(snapshot: DetectedThemeSnapshot) {
        runCatching {
            val obj = org.json.JSONObject()
                .put("userId", snapshot.userId)
                .put("themeId", snapshot.themeId)
                .put("themeName", snapshot.themeName)
                .put("isCustomApplied", snapshot.isCustomApplied)
                .put("exported", snapshot.exported)
                .put("autoExportedCount", snapshot.autoExportedCount)
                .put("lastCheckTimeMs", snapshot.lastCheckTimeMs)
            fansirsqi.xposed.sesame.util.DataStore.put(KEY_DETECTED_THEME_SNAPSHOT, obj.toString())
        }
    }

    private fun resolveThemeDisplayName(themeDir: File): String {
        val infoFile = File(themeDir, "theme_info.json")
        if (infoFile.isFile) {
            runCatching {
                val obj = org.json.JSONObject(infoFile.readText())
                val name = obj.optString("name").trim()
                if (name.isNotEmpty()) return name
            }
        }
        return themeDir.name
    }

    @JvmStatic
    fun isAutoExportEnabled(): Boolean = runCatching {
        fansirsqi.xposed.sesame.util.DataStore.get(KEY_AUTO_EXPORT_ENABLED, Boolean::class.java) ?: false
    }.getOrDefault(false)

    @JvmStatic
    fun setAutoExportEnabled(enabled: Boolean) {
        runCatching {
            fansirsqi.xposed.sesame.util.DataStore.put(KEY_AUTO_EXPORT_ENABLED, enabled)
        }.onFailure {
            Log.debug(TAG, "保存自动导出主题开关失败: ${it.message}")
        }
    }

    /**
     * 智能识别目标应用当前主题并记录展示快照；仅在自动导出开关开启时导出新官方主题。
     */
    @JvmStatic
    fun autoExportNewThemesIfEnabled(targetUserId: String? = null): Int {
        if (!isAutoExportEnabled()) return 0
        return try {
            val userId = targetUserId ?: getCurrentUserId() ?: return 0
            val userThemeDir = File(INTERNAL_STORAGE_PATH, userId)
            val themeSourceDir = File(userThemeDir, "theme")
            if (!themeSourceDir.isDirectory) return 0

            val allThemeDirs = themeSourceDir.listFiles { file -> file.isDirectory } ?: return 0
            if (allThemeDirs.isEmpty()) return 0

            val latestThemeDir = allThemeDirs.maxByOrNull { it.lastModified() }
            val exportDir = File(EXTERNAL_STORAGE_PATH, EXPORTED_THEMES_FOLDER)
            val targetUserDir = File(exportDir, userId)
            val ltpSourceDir = File(userThemeDir, "ltp")
            val hasLtp = ltpSourceDir.isDirectory

            val exportedIds = loadAutoExportedIds().toMutableSet()
            var newCount = 0
            var recordChanged = false

            for (themeDir in allThemeDirs) {
                // 跳过带有 theme_info.json 的模块导入主题，避免反向重复导出
                if (File(themeDir, "theme_info.json").exists()) continue
                val themeId = themeDir.name
                val recordKey = "${userId}_$themeId"
                if (exportedIds.contains(recordKey)) continue

                val themeTargetDir = File(targetUserDir, themeId)
                // 目标目录已存在且非空时直接记为已导出，避免重复复制
                if (themeTargetDir.isDirectory && !themeTargetDir.list().isNullOrEmpty()) {
                    exportedIds.add(recordKey)
                    recordChanged = true
                    continue
                }

                try {
                    targetUserDir.mkdirs()
                    copyDirectory(themeDir, themeTargetDir)
                    if (hasLtp) {
                        copyDirectory(ltpSourceDir, File(themeTargetDir, "ltp"))
                    }
                    exportedIds.add(recordKey)
                    recordChanged = true
                    newCount++
                    Log.debug(TAG, "✓ 自动导出新主题: $themeId")
                } catch (e: Exception) {
                    Log.debug(TAG, "✗ 自动导出主题失败 ($themeId): ${e.message}")
                }
            }

            if (recordChanged) {
                saveAutoExportedIds(exportedIds)
            }

            if (latestThemeDir != null) {
                val latestId = latestThemeDir.name
                val latestTarget = File(targetUserDir, latestId)
                val latestExported = exportedIds.contains("${userId}_$latestId") ||
                    (latestTarget.isDirectory && !latestTarget.list().isNullOrEmpty())
                saveDetectedThemeSnapshot(
                    DetectedThemeSnapshot(
                        userId = userId,
                        themeId = latestId,
                        themeName = resolveThemeDisplayName(latestThemeDir),
                        isCustomApplied = File(latestThemeDir, "theme_info.json").exists(),
                        exported = latestExported,
                        autoExportedCount = exportedIds.size,
                        lastCheckTimeMs = System.currentTimeMillis()
                    )
                )
            }

            if (newCount > 0) {
                showToast("已自动导出 $newCount 个新主题")
            }
            newCount
        } catch (e: Exception) {
            Log.debug(TAG, "自动导出主题异常: ${e.message}")
            0
        }
    }

    private fun loadAutoExportedIds(): Set<String> = runCatching {
        val raw = fansirsqi.xposed.sesame.util.DataStore.get(KEY_AUTO_EXPORTED_IDS, String::class.java).orEmpty()
        raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }.getOrDefault(emptySet())

    private fun saveAutoExportedIds(ids: Set<String>) {
        runCatching {
            fansirsqi.xposed.sesame.util.DataStore.put(KEY_AUTO_EXPORTED_IDS, ids.joinToString(","))
        }
    }
    private const val SELECTED_THEME_FILE = "selected_theme"

    // SCCacheInfoModel 的候选类路径（不同版本包路径可能不同）
    private val SC_CACHE_MODEL_CLASSES = arrayOf(
        "com.alipay.mobile.skincenter.model.SCCacheInfoModel",
        "com.alipay.mobile.skincenter.manage.SCCacheInfoModel"
    )

    // SCInnerManager 中存放 SCCacheInfoModel 的实例字段名（本版 e，旧版 g）。
    // 该类还有 b(SCMetaModel Map)/f/g 等 ConcurrentHashMap，key 同为场景名，不能靠 key 猜
    private val CACHE_MAP_FIELD_NAMES = listOf("e", "g")

    // 官方换肤广播（SCConstants.SKIN_THEME_UPDATED），UI 层接收后走 SkinStyleHelper 应用新皮肤
    private const val ACTION_SKIN_THEME_UPDATED = "com.alipay.skincenter.skinUpdated.theme"

    /**
     * 获取当前用户ID
     *
     * 优先从 UserMap 获取，如果失败则扫描 skin_center_dir 目录
     */
    private fun getCurrentUserId(): String? {
        try {
            // 优先从 UserMap 获取
            val userId = UserMap.currentUid
            if (userId != null && userId.isNotEmpty()) {
                return userId
            }

            // 备用方案：扫描 skin_center_dir 目录
            val skinCenterDir = File(INTERNAL_STORAGE_PATH)
            if (!skinCenterDir.exists() || !skinCenterDir.isDirectory) {
                Log.debug(TAG, "skin_center_dir 目录不存在")
                return null
            }

            // 查找第一个数字开头的目录（用户ID通常是数字）
            val userDirs = skinCenterDir.listFiles { file ->
                file.isDirectory && file.name.isNotEmpty() && file.name.all { it.isDigit() }
            }

            if (userDirs != null && userDirs.isNotEmpty()) {
                val foundUserId = userDirs[0].name
                Log.debug(TAG, "从文件系统扫描到用户ID: $foundUserId")
                return foundUserId
            }

            Log.debug(TAG, "未找到用户ID目录")
            return null
        } catch (e: Exception) {
            Log.debug(TAG, "获取用户ID失败: ${e.message}")
            return null
        }
    }

    /**
     * 立即直接导出主题
     *
     * 响应 UI 层导出操作，由 IPC 广播触发，无需等待特定页面
     */
    fun exportThemesDirectly(targetUserId: String? = null): Pair<Boolean, String> {
        return try {
            val userId = targetUserId ?: getCurrentUserId()
            if (userId == null) {
                return Pair(false, "无法获取用户ID")
            }
            val userThemeDir = File(INTERNAL_STORAGE_PATH, userId)
            if (!userThemeDir.exists()) {
                return Pair(false, "主题目录不存在: ${userThemeDir.absolutePath}")
            }
            executeExportOperation(userId, userThemeDir)
        } catch (e: Exception) {
            Pair(false, "导出失败: ${e.message}")
        }
    }

    /**
     * 删除自定义主题
     *
     * 响应 UI 层删除操作，由 IPC 广播触发
     * 只删除带 theme_info.json 的导入主题目录，不动支付宝官方皮肤缓存
     */
    fun deleteThemeCacheDirectly(targetUserId: String? = null): Pair<Boolean, String> {
        return try {
            val userId = targetUserId ?: getCurrentUserId()
            if (userId == null) {
                return Pair(false, "无法获取用户ID")
            }
            val themeBaseDir = File(File(INTERNAL_STORAGE_PATH, userId), "theme")
            if (!themeBaseDir.isDirectory) {
                return Pair(false, "主题目录不存在: ${themeBaseDir.absolutePath}")
            }
            val customThemes = themeBaseDir.listFiles { file ->
                file.isDirectory && File(file, "theme_info.json").exists()
            }
            if (customThemes.isNullOrEmpty()) {
                return Pair(false, "没有可删除的自定义主题")
            }
            var deletedCount = 0
            customThemes.forEach { theme ->
                if (theme.deleteRecursively()) {
                    Log.debug(TAG, "✓ 已删除自定义主题: ${theme.name}")
                    deletedCount++
                } else {
                    Log.debug(TAG, "✗ 删除自定义主题失败: ${theme.name}")
                }
            }
            Log.debug(TAG, "✓ 自定义主题删除完成: $deletedCount/${customThemes.size}")
            Pair(true, "已删除 $deletedCount 个自定义主题")
        } catch (e: Exception) {
            Pair(false, "删除失败: ${e.message}")
        }
    }

    /**
     * 立即直接应用（更新）主题
     *
     * 响应 UI 层更新操作，由 IPC 广播触发
     */
    fun applyThemeDirectly(targetUserId: String? = null): Pair<Boolean, String> {
        return try {
            val userId = targetUserId ?: getCurrentUserId()
            if (userId == null) {
                return Pair(false, "无法获取用户ID")
            }
            val userThemeDir = File(INTERNAL_STORAGE_PATH, userId)
            if (!userThemeDir.exists()) {
                return Pair(false, "主题目录不存在: ${userThemeDir.absolutePath}")
            }
            // 静默执行，结果由 UI 层提示
            applyTheme(userId, userThemeDir, quiet = true)
            Pair(true, "主题更新已执行")
        } catch (e: Exception) {
            Pair(false, "更新失败: ${e.message}")
        }
    }

    /**
     * 补发一次主题重绘通知。
     *
     * 两个调用场景：冷启动真实注入后补发（ThemeHookV2），以及 UI 手动「通知UI刷新」。
     * 无 Context 说明当前进程不是支付宝进程（UI 进程主动操作时），返回失败让调用方走广播兜底。
     * 这里只读持久层 JSON 走 reloadAndNotifySkinCenter，不复制文件。
     */
    fun notifyAppliedThemeForRender(): Pair<Boolean, String> {
        val context = AppContext.getAppContext()
        // AppContext 只在支付宝进程内被 hook 填充，UI 进程为 null，返回失败让调用方走广播
        if (context == null) {
            Log.debug(TAG, "✗ 通知UI刷新失败: 当前进程无 AppContext")
            return Pair(false, "当前进程无法直接执行")
        }
        val userId = getRuntimeUserId() ?: getCurrentUserId() ?: run {
            Log.debug(TAG, "✗ 通知UI刷新失败: 无用户ID")
            return Pair(false, "通知UI刷新失败: 无用户ID")
        }
        val mergedJson = try {
            context.getSharedPreferences("prefs_skincenter_file", android.content.Context.MODE_PRIVATE)
                .getString("cached_skin_info_v2$userId", null)
        } catch (e: Exception) {
            Log.debug(TAG, "⚠️ 读取持久层主题缓存失败: ${e.message}")
            null
        }
        reloadAndNotifySkinCenter(mergedJson)
        return Pair(true, "已通知UI刷新")
    }

    /**
     * 执行导出操作
     *
     * 将支付宝内部的主题导出到SD卡（追加模式）
     * 每个主题包含自己的 ltp 资源，形成独立的主题包
     */
    private fun executeExportOperation(userId: String, userThemeDir: File): Pair<Boolean, String> {
        try {
            if (!userThemeDir.exists()) {
                Log.debug(TAG, "✗ 主题导出失败: 目录不存在")
                showToast("主题导出失败: 目录不存在")
                return Pair(false, "目录不存在")
            }

            val exportDir = File(EXTERNAL_STORAGE_PATH, EXPORTED_THEMES_FOLDER)
            exportDir.mkdirs()
            val targetDir = File(exportDir, userId)
            targetDir.mkdirs()

            // 获取 ltp 源目录
            val ltpSourceDir = File(userThemeDir, "ltp")
            val hasLtp = ltpSourceDir.exists() && ltpSourceDir.isDirectory

            // 导出 theme 目录下的每个主题
            val themeSourceDir = File(userThemeDir, "theme")
            if (!themeSourceDir.exists() || !themeSourceDir.isDirectory) {
                Log.debug(TAG, "✗ 主题导出失败: theme 目录不存在")
                showToast("主题导出失败: theme 目录不存在")
                return Pair(false, "theme 目录不存在")
            }

            val themeDirs = themeSourceDir.listFiles { file -> file.isDirectory }
            if (themeDirs == null || themeDirs.isEmpty()) {
                Log.debug(TAG, "✗ 主题导出失败: 未找到主题目录")
                showToast("主题导出失败: 未找到主题目录")
                return Pair(false, "未找到主题目录")
            }

            var exportedCount = 0
            themeDirs.forEach { themeDir ->
                try {
                    val themeId = themeDir.name
                    val themeTargetDir = File(targetDir, themeId)

                    // 复制主题资源
                    copyDirectory(themeDir, themeTargetDir)

                    // 将 ltp 复制到主题目录中
                    if (hasLtp) {
                        val ltpTargetDir = File(themeTargetDir, "ltp")
                        copyDirectory(ltpSourceDir, ltpTargetDir)
                    }

                    Log.debug(TAG, "✓ 已导出主题: $themeId")
                    exportedCount++
                } catch (e: Exception) {
                    Log.debug(TAG, "✗ 导出主题失败 (${themeDir.name}): ${e.message}")
                }
            }

            if (exportedCount > 0) {
                val message = "✓ 主题导出成功\n已导出 $exportedCount 个主题"
                Log.debug(TAG, message)
                showToast(message)
                return Pair(true, message)
            } else {
                val message = "✗ 主题导出失败: 没有成功导出任何主题"
                Log.debug(TAG, message)
                showToast(message)
                return Pair(false, message)
            }
        } catch (e: Exception) {
            val message = "✗ 主题导出失败: ${e.message}"
            Log.debug(TAG, message)
            showToast(message)
            return Pair(false, message)
        }
    }

    /**
     * 自动恢复主题（如果缺失）
     */
    fun restoreThemeIfMissing(userId: String) {
        try {
            val selectedThemeFile = File(EXTERNAL_STORAGE_PATH, SELECTED_THEME_FILE)
            if (!selectedThemeFile.exists()) return

            val selectedThemeId = selectedThemeFile.readText().trim()
            if (selectedThemeId.isEmpty()) return

            val userThemeDir = File(INTERNAL_STORAGE_PATH, userId)
            val themeBaseDir = File(userThemeDir, "theme")
            val targetThemeDir = File(themeBaseDir, selectedThemeId)

            // 检查目标主题目录是否存在，以及核心配置文件是否存在
            if (!targetThemeDir.exists() || !File(targetThemeDir, "theme_info.json").exists()) {
                Log.debug(TAG, "⚠️ 当前选中主题文件丢失或不完整 ($selectedThemeId)，尝试自动恢复...")
                applyTheme(userId, userThemeDir, quiet = true)
            }
        } catch (e: Exception) {
            Log.debug(TAG, "⚠️ 检查自动恢复时出错: ${e.message}")
        }
    }

    /**
     * 选中主题文件是否完整存在于支付宝内部目录
     *
     * 供 ThemeHookV2 的删除拦截使用：只有我们的主题确实还在时才阻止官方清理，
     * 避免主题已丢失时官方清理被拦住而永远无法重新下载/恢复。
     */
    fun isSelectedThemeIntact(targetUserId: String? = null): Boolean {
        return try {
            val uid = targetUserId?.takeIf { it.isNotEmpty() } ?: getCurrentUserId() ?: return false
            val selectedThemeId = File(EXTERNAL_STORAGE_PATH, SELECTED_THEME_FILE)
                .takeIf { it.exists() }?.readText()?.trim().orEmpty()
            if (selectedThemeId.isEmpty()) return false
            val themeDir = File(File(File(INTERNAL_STORAGE_PATH, uid), "theme"), selectedThemeId)
            themeDir.isDirectory &&
                    File(themeDir, "theme_info.json").exists() &&
                    !themeDir.listFiles().isNullOrEmpty()
        } catch (e: Exception) {
            Log.debug(TAG, "⚠️ 检查选中主题完整性失败: ${e.message}")
            false
        }
    }

    /**
     * 执行更新/应用操作
     *
     * @param userId 用户ID
     * @param userThemeDir 用户主题基础目录
     * @param quiet 是否静默模式（不显示 Toast）
     */
    @Synchronized
    fun applyTheme(userId: String, userThemeDir: File, quiet: Boolean = false) {
        try {
            val selectedThemeFile = File(EXTERNAL_STORAGE_PATH, SELECTED_THEME_FILE)
            if (!selectedThemeFile.exists()) {
                Log.debug(TAG, "✗ 主题更新失败: 未选择主题")
                if (!quiet) showToast("主题更新失败: 未选择主题")
                return
            }

            val selectedThemeId = selectedThemeFile.readText().trim()
            if (selectedThemeId.isEmpty()) {
                Log.debug(TAG, "✗ 主题更新失败: 主题ID为空")
                if (!quiet) showToast("主题更新失败: 主题ID为空")
                return
            }

            val sourceThemeDir = File(EXTERNAL_STORAGE_PATH, "$THEMES_FOLDER/$selectedThemeId")
            if (!sourceThemeDir.exists()) {
                Log.debug(TAG, "✗ 主题更新失败: 主题不存在")
                if (!quiet) showToast("主题更新失败: 主题不存在")
                return
            }

            // 创建theme基础目录
            val themeBaseDir = File(userThemeDir, "theme")
            if (!themeBaseDir.exists()) {
                themeBaseDir.mkdirs()
            }

            // 步骤0: 目标目录已完整时跳过「先删后拷」。
            // 自动恢复路径与 UI 的 UPDATE 广播可能并发进入本方法，
            // 无脑 deleteRecursively + copyDirectory 会互相删除，把目录再次清空。
            val targetThemeDir = File(themeBaseDir, selectedThemeId)
            if (isThemeDirComplete(targetThemeDir)) {
                Log.debug(TAG, "✓ 主题文件已完整存在，跳过重复拷贝: ${targetThemeDir.absolutePath}")
            } else {
                // 步骤1: 清空 theme 目录下除目标主题外的所有目录（含官方残留目录），
                // 避免多主题共存触发官方缓存校验清理，导致目录被删或主题回退
                try {
                    themeBaseDir.listFiles { file -> file.isDirectory }?.forEach { oldTheme ->
                        if (oldTheme.name != selectedThemeId) {
                            oldTheme.deleteRecursively()
                            Log.debug(TAG, "✓ 已清理其他主题目录: ${oldTheme.name}")
                        }
                    }
                } catch (e: Exception) {
                    Log.debug(TAG, "⚠️ 清理其他主题目录失败: ${e.message}")
                }

                //*** *** 步骤2: 导入新主题文件
                try {
                    if (targetThemeDir.exists()) {
                        targetThemeDir.deleteRecursively()
                    }

                    copyDirectory(sourceThemeDir, targetThemeDir)
                    Log.debug(TAG, "✓ 已复制主题文件到: ${targetThemeDir.absolutePath}")
                } catch (e: Exception) {
                    Log.debug(TAG, "✗ 复制主题文件失败: ${e.message}")
                    if (!quiet) showToast("主题更新失败: ${e.message}")
                    return
                }
            }

            try {

                // 读取并更新 theme_info.json
                val themeInfoFile = File(targetThemeDir, "theme_info.json")
                if (!themeInfoFile.exists()) {
                    Log.debug(TAG, "✗ theme_info.json 不存在，无法构建缓存条目")
                    if (!quiet) showToast("主题更新失败: theme_info.json 不存在")
                    return
                }

                // 手动解析 JSON，避免 Jackson 反序列化 Kotlin data class 的问题
                val json = JsonUtil.parseObject(themeInfoFile.readText(), Map::class.java) as Map<String, Any>
                val themeInfo = ThemeInfo.fromMap(json)
                // versionLimit 是官方 downloadScenesRes 的准入闸门：
                // compareWalletVersion(currentVersionName, versionLimit) < 0 直接 return false。
                // 固化的版本号在支付宝升级后必然失配，这里按运行时版本对齐。
                val updatedThemeInfo = themeInfo.copy(
                    userId = userId,
                    cacheTime = System.currentTimeMillis() / 1000,
                    versionLimit = currentWalletVersion() ?: themeInfo.versionLimit
                )
                themeInfoFile.writeText(JsonUtil.formatJson(updatedThemeInfo))

                //*** *** 步骤3: 更新 SharedPreferences（key 为 cached_skin_info_v2<userId>，与 SCInnerManager 读取格式一致）
                val mergedJson = updateSharedPreferences(userId, selectedThemeId, updatedThemeInfo)

                if (mergedJson == null) {
                    Log.debug(TAG, "✗ 主题缓存写入失败，终止主题应用")
                    showToast("主题更新失败: 缓存写入失败")
                    return
                }

                // 步骤4: 重载 SkinCenter 内存缓存并通知 UI 应用主题
                reloadAndNotifySkinCenter(mergedJson)

                Log.debug(TAG, "✅ 主题切换成功: ${updatedThemeInfo.name} (主题ID=$selectedThemeId, MD5=${updatedThemeInfo.md5})")
                if (!quiet) showToast("主题已切换:${updatedThemeInfo.name}")

            } catch (e: Exception) {
                Log.debug(TAG, "✗ 主题更新失败: ${e.message}")
                Log.printStackTrace(TAG, e)
                if (!quiet) showToast("主题更新失败: ${e.message}")
            }
        } catch (e: Exception) {
            Log.debug(TAG, "✗ 主题更新失败: ${e.message}")
            Log.printStackTrace(TAG, e)
            if (!quiet) showToast("主题更新失败: ${e.message}")
        }
    }

    /**
     * 主题目录是否完整（目录存在 + theme_info.json + 至少一个资源文件）
     */
    private fun isThemeDirComplete(themeDir: File): Boolean {
        if (!themeDir.isDirectory) return false
        if (!File(themeDir, "theme_info.json").exists()) return false
        return themeDir.listFiles { file -> file.name != "theme_info.json" }?.isNotEmpty() == true
    }

/**
     * 复制目录
     *
     * 递归复制整个目录及其内容
     */
    private fun copyDirectory(source: File, destination: File) {
        if (!source.exists()) return

        if (source.isDirectory) {
            // 创建目标目录
            if (!destination.exists()) {
                destination.mkdirs()
            }

            // 复制所有子文件和子目录
            source.listFiles()?.forEach { file ->
                val destFile = File(destination, file.name)
                if (file.isDirectory) {
                    copyDirectory(file, destFile)
                } else {
                    copyFile(file, destFile)
                }
            }
        } else {
            // 复制单个文件
            copyFile(source, destination)
        }
    }

    /**
     * 复制文件
     *
     * 将源文件复制到目标位置
     * 使用缓冲区优化大文件复制性能
     *
     * @throws Exception 复制失败时抛出异常
     */
    private fun copyFile(source: File, destination: File) {
        source.inputStream().use { input ->
            destination.outputStream().use { output ->
                // 使用 32KB 缓冲区，提升大文件复制性能
                input.copyTo(output, bufferSize = 32 * 1024)
            }
        }
    }

    /**
     * 显示 Toast 提示
     *
     * @param message 提示消息
     */
    private fun showToast(message: String) {
        try {
            val context = AppContext.getAppContext()
            if (context != null) {
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
                }
            }
        } catch (e: Exception) {
            Log.debug(TAG, "Toast 显示失败: ${e.message}")
        }
    }

    /**
     * 更新 SharedPreferences
     *
     * 按 SCInnerManager 的读取格式写入：
     * - key: "cached_skin_info_v2" + userId（无分隔符直接拼接，见 SCCommonUtil.putString）
     * - value: 全场景合并 JSON {aptrip/atmospheric_aptrip/emoji/ltp/theme/widget}，只替换 theme 场景，不覆盖其它场景
     * - 另写 "cached_skin_theme" + userId = skinId
     *
     * @return 合并后的完整缓存 JSON 字符串（供内存手动填充兜底使用），失败返回 null
     */
    private fun updateSharedPreferences(userId: String, themeId: String, themeInfo: ThemeInfo): String? {
        try {
            val context = AppContext.getAppContext()
            if (context == null) {
                Log.debug(TAG, "✗ 无法获取 Context")
                return null
            }

            val runtimeUserId = getRuntimeUserId()
            if (runtimeUserId == null) {
                Log.debug(TAG, "✗ 获取支付宝运行时用户ID失败，终止主题缓存写入")
                return null
            }
            val effectiveUserId = runtimeUserId

            // 构造 theme 场景缓存条目（字段与官方缓存格式一致）
            val themeEntry = mapOf(
                "cacheTime" to (System.currentTimeMillis() / 1000),
                "diyExpiredTime" to 0L,
                "expireDate" to themeInfo.expireDate,
                "isDiySkin" to false,
                "materialId" to "",
                "md5" to themeInfo.md5,
                "name" to themeInfo.name,
                "skinId" to themeInfo.skinId,
                "skinType" to themeInfo.skinType,
                "usageScene" to "theme",
                "userId" to effectiveUserId,
                "userSkinId" to themeId,
                "versionLimit" to themeInfo.versionLimit
            )

            val prefs = context.getSharedPreferences("prefs_skincenter_file", android.content.Context.MODE_PRIVATE)
            val cacheKey = "cached_skin_info_v2$effectiveUserId"

            // 读取旧缓存并合并，避免冲掉 aptrip/ltp/widget 等其它场景
            val merged: LinkedHashMap<String, Any> = try {
                val existing = prefs.getString(cacheKey, null)
                if (!existing.isNullOrEmpty()) {
                    LinkedHashMap(JsonUtil.parseObject(existing, Map::class.java) as Map<String, Any>)
                } else {
                    LinkedHashMap()
                }
            } catch (e: Exception) {
                Log.debug(TAG, "⚠️ 解析旧缓存失败，将只写入 theme 场景: ${e.message}")
                LinkedHashMap()
            }
            merged["theme"] = themeEntry

            val json = JsonUtil.formatJson(merged)
            prefs.edit()
                .putString(cacheKey, json)
                .putString("cached_skin_theme$effectiveUserId", themeInfo.skinId)
                .apply()

            return json
        } catch (e: Exception) {
            Log.debug(TAG, "✗ 更新 SharedPreferences 失败: ${e.message}")
            Log.printStackTrace(TAG, e)
            return null
        }
    }

    /**
     * 重载 SkinCenter 内存缓存并通知 UI 应用主题
     *
     * 链路对齐支付宝官方流程：
     * 1. 拿 SCInnerManager 单例（类型扫描定位，避免硬编码混淆名跨版本失效）
     * 2. 调读缓存方法（本版为 G()，旧版为 K()，即 readSkinInfoFromLocalCache）把 prefs 刷新进内存
     * 3. 读缓存失败时手动填充缓存 Map（等价实现）
     * 4. 调 notifyThemeSkin（本版为 C(String)，旧版为 G(String)）触发主题应用
     * 5. 兜底调稳定的 AntSkinRenderManager.notifySkinChanged() 刷新已注册的渲染视图
     *
     * @param mergedJson 合并后的完整缓存 JSON，手动填充兜底时使用，可为 null
     */
    private fun reloadAndNotifySkinCenter(mergedJson: String?) {
        val classLoader = AppContext.getClassLoader()
        if (classLoader == null) {
            Log.debug(TAG, "✗ 无法获取 ClassLoader")
            return
        }

        val managerClass = try {
            classLoader.loadClass("com.alipay.mobile.skincenter.manage.SCInnerManager")
        } catch (e: Exception) {
            Log.debug(TAG, "✗ 无法加载 SCInnerManager: ${e.message}")
            return
        }

        // 1. 定位单例
        val instance = findSingletonInstance(managerClass)
        if (instance == null) {
            Log.debug(TAG, "✗ 无法定位 SCInnerManager 单例，内存注入与 notifyThemeSkin 均无法执行")
            notifySkinChanged()
            return
        }

        // 2. 从 prefs 重载内存缓存（G()=本版 / K()=旧版 readSkinInfoFromLocalCache）
        val reloaded = listOf("G", "K").any { name ->
            runCatching {
                val method = managerClass.getDeclaredMethod(name)
                method.isAccessible = true
                method.invoke(instance)
                true
            }.getOrElse { false }
        }

        // 3. 重载失败时手动填充缓存 Map（等价实现：解析 JSON 为 SCCacheInfoModel 后按场景写入）
        if (!reloaded && mergedJson != null) {
            if (!manualPopulateCache(managerClass, instance, mergedJson)) {
                Log.debug(TAG, "✗ 手动填充内存缓存失败")
            }
        } else if (!reloaded) {
            Log.debug(TAG, "✗ 内存缓存重载失败且无合并 JSON 可用于兜底")
        }

        // 3.5 构建 SCMetaModel 渲染元数据（对齐官方 m(scene, model, true)，渲染层依赖它取新皮肤 meta）
        buildMetaModel(managerClass, instance, mergedJson)

        // 4. 触发主题应用（C(String)=本版 / G(String)=旧版 notifyThemeSkin）
        val notified = listOf("C", "G").any { name ->
            runCatching {
                val method = managerClass.getDeclaredMethod(name, String::class.java)
                method.isAccessible = true
                method.invoke(instance, null as Any?)
                true
            }.getOrElse { false }
        }
        if (!notified) {
            Log.debug(TAG, "✗ 未找到 notifyThemeSkin 入口（C/G 均失败），主题无法触发官方应用链路")
        }

        // 4.5 门检探针：反射调 v("theme", 空Map) 实测官方门检结果。
        // v() 被我们 hook 恒 true 时必然返回 true；返回 false 说明 hooks 未安装且官方门检拒绝了当前缓存——
        // 此时 C() 虽然调用成功，官方内部会静默放弃应用主题
        val gateOk = checkEnableSkinGate(managerClass, instance)

        // 5. 兜底：notifySkinChanged 名称未混淆，刷新已注册的渲染视图
        notifySkinChanged()

        // 6. 兜底：手动发送 skinUpdated.theme 本地广播（官方 UI 换肤的最终触发器，C() 链路静默失败时由它驱动刷新）
        sendThemeUpdatedBroadcast(mergedJson)

        // 成功链路合并为一行，失败分支各自单独报错
        Log.debug(TAG, "🎨 当前主题生效中")
    }

    /**
     * 门检探针：调用官方 v("theme", map)=hasEnableSkin 实测门检结果
     *
     * - 返回 true：hooks 已安装（恒 true）或官方门检真实通过，C() 链路能走通
     * - 返回 false：hooks 未安装（开关未开/安装失败），官方门检拒绝当前缓存，
     *   C() 内部会静默放弃应用主题——只有广播兜底能驱动 UI 刷新
     * - 反射失败：本版方法名漂移（v/y 均不存在），同样意味着门检未被接管
     *
     * @return 门检是否通过（false/null 会单独打日志）
     */
    private fun checkEnableSkinGate(managerClass: Class<*>, instance: Any): Boolean {
        val gateResult = runCatching {
            val method = managerClass.getDeclaredMethod("v", String::class.java, Map::class.java)
            method.isAccessible = true
            method.invoke(instance, "theme", HashMap<String, Any>()) as? Boolean
        }.getOrElse {
            runCatching {
                val method = managerClass.getDeclaredMethod("y", String::class.java, Map::class.java)
                method.isAccessible = true
                method.invoke(instance, "theme", HashMap<String, Any>()) as? Boolean
            }.getOrNull()
        }
        return when (gateResult) {
            true -> true
            false -> {
                Log.debug(TAG, "✗ 门检探针: hasEnableSkin(theme)=false，官方门检拒绝当前缓存（hooks 未安装或被绕过）")
                false
            }
            else -> {
                Log.debug(TAG, "✗ 门检探针: 未找到 hasEnableSkin 方法（v/y 均失败），门检状态未知")
                false
            }
        }
    }

    /**
     * 构建 SCMetaModel 渲染元数据
     *
     * 对齐官方链路：SCInnerManager.m(scene, model, true) 在 notifyThemeSkin 之前调用，
     * 渲染层通过 SCMetaModel 获取新皮肤的 meta 信息，缺失会导致广播发出后渲染层拿不到资源路径
     *
     * @return 是否构建成功
     */
    private fun buildMetaModel(managerClass: Class<*>, instance: Any, mergedJson: String?): Boolean {
        return try {
            // theme 场景模型：优先取内存缓存，缺失时用宿主 fastjson 从合并 JSON 解析
            val themeModel = findCacheMap(managerClass, instance)?.get("theme")
                ?: parseThemeModelFromJson(mergedJson)
            if (themeModel == null) {
                Log.debug(TAG, "✗ 无法获取 theme 场景缓存模型，跳过 SCMetaModel 构建")
                return false
            }
            val mMethod = managerClass.getDeclaredMethod(
                "m", String::class.java, themeModel.javaClass, Boolean::class.javaPrimitiveType
            )
            mMethod.isAccessible = true
            mMethod.invoke(instance, "theme", themeModel, true)
            true
        } catch (e: Exception) {
            Log.debug(TAG, "⚠️ 构建 SCMetaModel 失败（版本签名可能不同）: ${e.message}")
            false
        }
    }

    /**
     * 用宿主 fastjson 从合并缓存 JSON 解析 theme 场景的 SCCacheInfoModel
     */
    private fun parseThemeModelFromJson(mergedJson: String?): Any? {
        if (mergedJson.isNullOrEmpty()) return null
        return try {
            val classLoader = AppContext.getClassLoader() ?: return null
            val modelClass = SC_CACHE_MODEL_CLASSES.firstNotNullOfOrNull {
                runCatching { classLoader.loadClass(it) }.getOrNull()
            } ?: return null
            val parseMethod = classLoader.loadClass("com.alibaba.fastjson.JSON")
                .getMethod("parseObject", String::class.java, Class::class.java)
            val root = JsonUtil.parseObject(mergedJson, Map::class.java) as? Map<*, *> ?: return null
            val themeJson = root["theme"] ?: return null
            parseMethod.invoke(null, JsonUtil.formatJson(themeJson), modelClass)
        } catch (e: Exception) {
            Log.debug(TAG, "⚠️ 解析 theme 缓存模型失败: ${e.message}")
            null
        }
    }

    /**
     * 识别 SCInnerManager 中按场景存放缓存模型的 Map
     *
     * 优先按已确认的字段名取（本版 e，旧版 g）；字段名漂移时按 value 类型兜底。
     * 不能按「key 是否为场景名」判断——SCMetaModel 缓存 Map(b) 的 key 同样是场景名。
     */
    private fun findCacheMap(managerClass: Class<*>, instance: Any): MutableMap<Any?, Any?>? {
        val instanceFields = managerClass.declaredFields
            .filter { !Modifier.isStatic(it.modifiers) && it.type == ConcurrentHashMap::class.java }

        for (name in CACHE_MAP_FIELD_NAMES) {
            val field = instanceFields.firstOrNull { it.name == name } ?: continue
            field.isAccessible = true
            val map = field.get(instance) as? MutableMap<Any?, Any?>
            if (map != null) return map
        }

        val cacheInfoClass = AppContext.getClassLoader()?.let { cl ->
            SC_CACHE_MODEL_CLASSES.firstNotNullOfOrNull { runCatching { cl.loadClass(it) }.getOrNull() }
        }
        for (field in instanceFields) {
            field.isAccessible = true
            val map = field.get(instance) as? MutableMap<Any?, Any?> ?: continue
            val values = map.values
            if (cacheInfoClass != null && values.isNotEmpty() && values.all { cacheInfoClass.isInstance(it) }) {
                return map
            }
        }
        return null
    }

    /**
     * 手动发送 skinUpdated.theme 本地广播
     *
     * 对齐官方 c/a Runnable 的收尾动作：通过 LocalBroadcastManager 发送
     * "com.alipay.skincenter.skinUpdated.theme"（extras 与官方一致：
     * skinId/userSkinId/hasEnableSkin/materialId），UI 层接收后走
     * SkinStyleHelper 应用新皮肤，是换肤生效的最终触发器
     */
    private fun sendThemeUpdatedBroadcast(mergedJson: String?) {
        try {
            val root = mergedJson?.let {
                JsonUtil.parseObject(it, Map::class.java) as? Map<*, *>
            }?.get("theme") as? Map<*, *> ?: run {
                Log.debug(TAG, "✗ 广播兜底失败: 合并缓存 JSON 中无 theme 场景数据")
                return
            }

            val context = AppContext.getAppContext()
            val classLoader = AppContext.getClassLoader()
            if (context == null || classLoader == null) {
                Log.debug(TAG, "✗ 广播兜底失败: context=${context != null}, classLoader=${classLoader != null}")
                return
            }

            val intent = android.content.Intent(ACTION_SKIN_THEME_UPDATED).apply {
                putExtra("skinId", root["skinId"] as? String ?: "")
                putExtra("userSkinId", root["userSkinId"] as? String ?: "")
                putExtra("hasEnableSkin", true)
                putExtra("materialId", root["materialId"] as? String ?: "")
            }

            val lbmClass = runCatching {
                classLoader.loadClass("android.support.v4.content.LocalBroadcastManager")
            }.getOrNull() ?: run {
                Log.debug(TAG, "✗ 未找到 LocalBroadcastManager，广播兜底无法执行")
                return
            }
            val lbm = lbmClass.getMethod("getInstance", android.content.Context::class.java)
                .invoke(null, context)
            lbmClass.getMethod("sendBroadcast", android.content.Intent::class.java)
                .invoke(lbm, intent)
        } catch (e: Exception) {
            Log.debug(TAG, "✗ 发送 skinUpdated.theme 广播失败: ${e.message}")
        }
    }

    /**
     * 反射获取支付宝运行时的当前用户ID（SCCommonUtil.getCurrentUserId()）
     *
     * 官方 v()/I() 会校验缓存 userId 与运行时用户一致，不一致则静默拒绝换肤，
     * 因此写入缓存的 userId 必须以运行时取值为准
     */
    private fun getRuntimeUserId(): String? {
        return try {
            val classLoader = AppContext.getClassLoader() ?: return null
            val utilClass = classLoader.loadClass("com.alipay.mobile.skincenter.util.SCCommonUtil")
            val method = utilClass.getMethod("getCurrentUserId")
            method.isAccessible = true
            method.invoke(null) as? String
        } catch (e: Exception) {
            Log.debug(TAG, "⚠️ 反射获取运行时 userId 失败: ${e.message}")
            null
        }
    }

    /**
     * 写入缓存的 userId 必须与官方运行时取值一致
     *
     * 官方 hasEnableSkin 会比对缓存 model.userId 与 SCCommonUtil.getCurrentUserId()，
     * 多账号下 skin_center_dir 扫描到的目录未必是当前登录账号。
     * 取不到运行时 uid 时退回调用方传入的值。
     */
    fun resolveEffectiveUserId(fallback: String): String =
        getRuntimeUserId()?.takeIf { it.isNotEmpty() } ?: fallback

    /**
     * 当前支付宝版本号
     *
     * 取值方式与官方 SCCommonUtil.currentVersionName() 一致（PackageManager.versionName）。
     * 仅接受纯数字分段的形式：官方 compareWalletVersion 逐段 Integer.parseInt，
     * 出现非数字段会抛 NumberFormatException。
     *
     * 必须在支付宝进程内调用，模块 UI 进程读到的是模块自身版本，会返回 null。
     */
    fun currentWalletVersion(): String? {
        cachedWalletVersion?.let { return it }
        val version = try {
            val context = AppContext.getAppContext()
            @Suppress("DEPRECATION")
            context?.packageManager
                ?.getPackageInfo(context.packageName, 0)
                ?.versionName
        } catch (t: Throwable) {
            Log.debug(TAG, "⚠️ 读取支付宝版本号失败: ${t.message}")
            null
        }?.takeIf { name ->
            name.isNotBlank() && name.split(".").all { it.toIntOrNull() != null }
        }
        if (version != null) {
            cachedWalletVersion = version
            Log.debug(TAG, "✓ 支付宝版本号: $version")
        }
        return version
    }

    @Volatile
    private var cachedWalletVersion: String? = null

    /**
     * 按类型定位 SCInnerManager 单例
     *
     * 优先扫静态字段（类型为自身），其次扫无参静态方法（返回类型为自身）
     */
    private fun findSingletonInstance(managerClass: Class<*>): Any? {
        try {
            for (field in managerClass.declaredFields) {
                if (Modifier.isStatic(field.modifiers) && field.type == managerClass) {
                    field.isAccessible = true
                    return field.get(null)
                }
            }
            for (method in managerClass.declaredMethods) {
                if (Modifier.isStatic(method.modifiers) && method.parameterTypes.isEmpty() && method.returnType == managerClass) {
                    return method.invoke(null)
                }
            }
        } catch (e: Exception) {
            Log.debug(TAG, "✗ 定位单例异常: ${e.message}")
        }
        return null
    }

    /**
     * 手动填充内存缓存（读缓存方法调用失败时的兜底）
     *
     * 1. 用宿主 fastjson 把各场景 JSON 解析为 SCCacheInfoModel
     * 2. 写入缓存 Map（识别依据见 findCacheMap：按字段名/值类型定位，不靠 key 猜）
     * 3. 置位"缓存已加载" AtomicBoolean 标记
     */
    private fun manualPopulateCache(managerClass: Class<*>, instance: Any, mergedJson: String): Boolean {
        return try {
            val classLoader = AppContext.getClassLoader() ?: return false
            val fastjsonClass = classLoader.loadClass("com.alibaba.fastjson.JSON")
            val parseMethod = fastjsonClass.getMethod("parseObject", String::class.java, Class::class.java)
            val modelClass = SC_CACHE_MODEL_CLASSES.firstNotNullOfOrNull { classLoader.loadClass(it) }
                ?: run {
                    Log.debug(TAG, "✗ 无法加载 SCCacheInfoModel")
                    return false
                }

            val root = JsonUtil.parseObject(mergedJson, Map::class.java) as? Map<*, *> ?: return false
            val sceneModels = root.entries.mapNotNull { (scene, value) ->
                try {
                    scene as String to parseMethod.invoke(null, JsonUtil.formatJson(value), modelClass)
                } catch (e: Exception) {
                    Log.debug(TAG, "⚠️ 解析场景 $scene 失败: ${e.message}")
                    null
                }
            }
            if (sceneModels.isEmpty()) return false

            val cacheMap = findCacheMap(managerClass, instance)
            if (cacheMap == null) {
                Log.debug(TAG, "✗ 未找到缓存 Map 字段")
                return false
            }
            sceneModels.forEach { (scene, model) -> cacheMap[scene] = model }

            // 置位"缓存已加载"标记
            managerClass.declaredFields
                .firstOrNull { !Modifier.isStatic(it.modifiers) && it.type == AtomicBoolean::class.java }
                ?.let { field ->
                    field.isAccessible = true
                    (field.get(instance) as? AtomicBoolean)?.set(true)
                }
            true
        } catch (e: Exception) {
            Log.debug(TAG, "✗ 手动填充异常: ${e.message}")
            Log.printStackTrace(TAG, e)
            false
        }
    }

    /**
     * 通知皮肤更换
     *
     * 调用 AntSkinRenderManager.notifySkinChanged() 实现动态刷新
     */
    private fun notifySkinChanged() {
        try {
            val classLoader = AppContext.getClassLoader()
            if (classLoader == null) {
                Log.debug(TAG, "✗ 无法获取 ClassLoader")
                return
            }

            val antSkinRenderManagerClass = classLoader.loadClass("com.alipay.mobile.skincenter.manage.AntSkinRenderManager")
            val notifySkinChangedMethod = antSkinRenderManagerClass.getDeclaredMethod("notifySkinChanged")
            notifySkinChangedMethod.invoke(null)
        } catch (e: Exception) {
            Log.debug(TAG, "✗ 通知 UI 刷新失败: ${e.message}")
            Log.printStackTrace(TAG, e)
        }
    }

}
