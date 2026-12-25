package fansirsqi.xposed.sesame.util

import android.content.Context
import android.content.pm.PackageManager
import fansirsqi.xposed.sesame.data.ViewAppInfo
import fansirsqi.xposed.sesame.hook.context.AppContext
import java.io.BufferedReader
import java.io.File
import java.io.FileReader

/**
 * Xposed 框架及运行管线探测器
 * 所有方法均具备严格的异常防御，绝不导致宿主或模块进程闪退。
 */
object XpFrameworkDetector {
    private const val TAG = "XpFrameworkDetector"

    @Volatile
    private var detectedFramework: String = ""

    @Volatile
    private var detectedPipeline: String = "" // "libxposed" 或 "xposed_init"

    /**
     * 设置由现代 LibXposed 管线提供的框架信息
     */
    @JvmStatic
    fun setLibXposedFramework(frameworkName: String?, frameworkVersion: String?, apiVersion: Int) {
        runCatching {
            detectedPipeline = "libxposed"
            val name = frameworkName?.takeIf { it.isNotBlank() } ?: "LibXposed"
            val ver = frameworkVersion?.takeIf { it.isNotBlank() }?.let { " $it" } ?: ""
            val api = if (apiVersion > 0) " (API $apiVersion)" else ""
            val summary = "$name$ver$api"
            detectedFramework = summary
            ViewAppInfo.xpFrameworkVersion = summary
            val env = getEnvironmentSummary()
            ViewAppInfo.xpEnvSummary = env
            Files.saveXpEnv(env)
        }
    }

    /**
     * 探测传统 Xposed 管线下的框架环境
     */
    @JvmStatic
    fun detectTraditional(classLoader: ClassLoader?, context: Context? = null): String {
        return runCatching {
            var framework = detectFrameworkName(classLoader, context)
            val bridgeVersion = getBridgeVersion()
            if (bridgeVersion > 0) {
                framework = "$framework (v$bridgeVersion)"
            }
            if (detectedPipeline != "libxposed") {
                detectedPipeline = "xposed_init"
                detectedFramework = framework
                ViewAppInfo.xpFrameworkVersion = framework
            } else if (context != null) {
                // libxposed 管线拿到 context 后，补做宿主 APK 修补模式识别（区分 NPatch/LSPatch 本地与集成模式）
                val patchInfo = detectPatchFromHostApk(context)
                if (patchInfo != null && !detectedFramework.contains("本地模式") && !detectedFramework.contains("集成模式")) {
                    detectedFramework = patchInfo
                    ViewAppInfo.xpFrameworkVersion = patchInfo
                } else if (patchInfo == null && !detectedFramework.contains("Root")) {
                    val rootHint = detectRootEnvironment(context)
                    if (rootHint != null &&
                        (detectedFramework.contains("LSPosed", ignoreCase = true) ||
                            detectedFramework.contains("Vector", ignoreCase = true))
                    ) {
                        detectedFramework = "$detectedFramework [$rootHint]"
                        ViewAppInfo.xpFrameworkVersion = detectedFramework
                    }
                }
            }
            val env = getEnvironmentSummary()
            ViewAppInfo.xpEnvSummary = env
            Files.saveXpEnv(env)
            framework
        }.getOrDefault("Xposed (传统管线)").also {
            if (detectedFramework.isBlank()) {
                detectedFramework = it
                ViewAppInfo.xpFrameworkVersion = it
            }
        }
    }

    /**
     * 获取当前探测结果摘要（保证安全非空，不抛异常）
     */
    @JvmStatic
    fun getFrameworkSummary(): String {
        return runCatching {
            if (detectedFramework.isNotBlank()) {
                return@runCatching detectedFramework
            }
            val stored = ViewAppInfo.xpFrameworkVersion
            if (!stored.isNullOrBlank()) {
                return@runCatching stored
            }
            val envFromFile = Files.getXpEnv()
            if (!envFromFile.isNullOrBlank()) {
                val parts = envFromFile.split("|").map { it.trim() }
                if (parts.size >= 2 && parts[1].isNotBlank()) {
                    return@runCatching parts[1]
                }
                return@runCatching envFromFile
            }
            "未激活 / 未检测到"
        }.getOrDefault("未激活 / 未检测到")
    }

    /**
     * 获取环境完整日志描述（用于冷启动日志与UI卡片展示）
     */
    @JvmStatic
    fun getEnvironmentSummary(): String {
        return runCatching {
            if (detectedFramework.isNotBlank()) {
                val pipeline = when (detectedPipeline) {
                    "libxposed" -> "现代管线 (libxposed)"
                    "xposed_init" -> "传统管线 (xposed_init)"
                    else -> "自动探测"
                }
                return@runCatching "$pipeline | $detectedFramework"
            }
            val inMemory = ViewAppInfo.xpEnvSummary
            if (inMemory.isNotBlank() && inMemory != "未激活 / 未检测到") {
                return@runCatching inMemory
            }
            val fileSaved = Files.getXpEnv()
            if (!fileSaved.isNullOrBlank()) {
                ViewAppInfo.xpEnvSummary = fileSaved
                return@runCatching fileSaved
            }
            // 尝试在当前进程轻量探测一次（避免在模块自身进程内有框架却未初始化的漏检）
            val runtimeFw = detectFrameworkName(XpFrameworkDetector::class.java.classLoader, null)
            if (runtimeFw != "Xposed" && runtimeFw != "未知框架") {
                val summary = "传统管线 (xposed_init) | $runtimeFw"
                ViewAppInfo.xpEnvSummary = summary
                Files.saveXpEnv(summary)
                return@runCatching summary
            }
            "未激活 / 未检测到"
        }.getOrDefault("未激活 / 未检测到")
    }

    @JvmStatic
    fun getLogDescription(): String {
        return runCatching {
            val summary = getEnvironmentSummary()
            "[XP环境] $summary"
        }.getOrDefault("[XP环境] 未检测到活跃框架")
    }

    private fun detectFrameworkName(classLoader: ClassLoader?, context: Context?): String {
        // 1. 优先读取宿主 APK 内 NPatch / LSPatch 的真实配置文件（区分本地模式与集成模式）
        if (context != null) {
            val patchInfo = detectPatchFromHostApk(context)
            if (patchInfo != null) return patchInfo
        }

        // 2. 检查当前进程内存 maps 中是否有注入的 SO 文件
        runCatching {
            val mapFw = detectFromProcMaps()
            if (mapFw != null) return mapFw
        }

        // 3. 检查 ClassLoader 类名特征
        runCatching {
            var curCl = classLoader ?: XpFrameworkDetector::class.java.classLoader
            while (curCl != null) {
                val clName = curCl.javaClass.name
                if (clName.contains("NPClassLoader", ignoreCase = true)) return "NPatch (免Root内置)"
                if (clName.contains("LSPClassLoader", ignoreCase = true)) return "LSPatch (免Root内置)"
                if (clName.contains("VectorClassLoader", ignoreCase = true)) return "NPatch / Vector"
                curCl = curCl.parent
            }
        }

        // 4. 检查注入类（依次检查传入 ClassLoader、自身 ClassLoader、上下文 ClassLoader）
        val loaders = listOfNotNull(
            classLoader,
            XpFrameworkDetector::class.java.classLoader,
            Thread.currentThread().contextClassLoader,
            ClassLoader.getSystemClassLoader()
        )

        for (loader in loaders) {
            if (hasClass(loader, "npatch.loader.HookLoader")) {
                return "NPatch (免Root内置)"
            }
            if (hasClass(loader, "org.lsposed.lspatch.loader.HookLoader") ||
                hasClass(loader, "org.lsposed.lspatch.loader.LSPClassLoader")
            ) {
                return "NPatch / LSPatch (免Root内置)"
            }
            if (hasClass(loader, "org.lsposed.lspd.core.Startup") ||
                hasClass(loader, "org.lsposed.lspd.service.LSPService")
            ) {
                return formatRootFramework("LSPosed", context)
            }
            if (hasClass(loader, "org.meowcat.edxposed.EdXposed") ||
                hasClass(loader, "com.solohsu.android.edxp.EdXposed")
            ) {
                return "EdXposed"
            }
            if (hasClass(loader, "com.swift.sandhook.SandHook")) {
                return "SandHook"
            }
            if (hasClass(loader, "me.weishu.exp.Bridge")) {
                return "TaiChi (太极)"
            }
        }

        // 5. 检查全局常见系统类
        if (hasClass("org.lsposed.lspd.core.Startup") || hasClass("org.lsposed.lspd.service.LSPService")) {
            return formatRootFramework("LSPosed", context)
        }
        if (hasClass("org.meowcat.edxposed.EdXposed") || hasClass("com.solohsu.android.edxp.EdXposed")) {
            return "EdXposed"
        }
        if (hasClass("com.swift.sandhook.SandHook")) {
            return "SandHook"
        }
        if (hasClass("me.weishu.exp.Bridge")) {
            return "TaiChi (太极)"
        }
        if (hasClass("de.robv.android.xposed.XposedBridge")) {
            return "Xposed"
        }

        return "未知框架"
    }

    /**
     * 基于宿主 APK 内真实 assets/npatch/config.json（或 assets/lspatch/config.json）区分本地模式与集成模式。
     * useManager = true -> 本地模式（Manager 动态加载）；false -> 集成模式（模块已内置 APK）。
     */
    private fun detectPatchFromHostApk(context: Context): String? {
        val configs = listOf(
            "npatch" to "NPatch",
            "lspatch" to "LSPatch"
        )
        for ((dirName, label) in configs) {
            runCatching {
                val raw = context.assets.open("$dirName/config.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
                val json = org.json.JSONObject(raw)
                val hasUseManager = json.has("useManager")
                val modeText = when {
                    hasUseManager && json.optBoolean("useManager", false) -> "本地模式"
                    hasUseManager -> "集成模式"
                    !context.assets.list("$dirName/modules").isNullOrEmpty() -> "集成模式"
                    else -> "免Root"
                }
                val lspCfg = json.optJSONObject("lspConfig")
                val ver = lspCfg?.optString("VERSION_NAME").orEmpty().takeIf { it.isNotBlank() }
                val core = lspCfg?.optString("CORE_VERSION_NAME").orEmpty().takeIf { it.isNotBlank() }
                val extra = listOfNotNull(ver, core).joinToString(" / ")
                return@runCatching if (extra.isNotEmpty()) "$label ($modeText · $extra)" else "$label ($modeText)"
            }.getOrNull()?.let { return it }

            runCatching {
                val modules = context.assets.list("$dirName/modules")
                if (!modules.isNullOrEmpty()) return "$label (集成模式)"
                val files = context.assets.list(dirName)
                if (!files.isNullOrEmpty()) return "$label (本地模式)"
            }
        }

        return runCatching {
            val appInfo = context.packageManager.getApplicationInfo(context.packageName, PackageManager.GET_META_DATA)
            val factory = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                appInfo.appComponentFactory.orEmpty()
            } else {
                ""
            }
            val meta = appInfo.metaData
            when {
                factory.contains("npatch", ignoreCase = true) || meta?.containsKey("npatch") == true -> "NPatch (免Root)"
                factory.contains("lspatch", ignoreCase = true) || meta?.containsKey("lspatch") == true -> "LSPatch (免Root)"
                else -> null
            }
        }.getOrNull()
    }

    private fun formatRootFramework(name: String, context: Context?): String {
        val rootHint = detectRootEnvironment(context)
        return if (rootHint != null) "$name ($rootHint)" else "$name (Root)"
    }

    /**
     * 轻量只读探测 Root 环境（不执行 su 命令，避免阻塞启动或弹出授权框）
     */
    private fun detectRootEnvironment(context: Context?): String? {
        if (context != null) {
            val pm = context.packageManager
            val managers = listOf(
                "me.weishu.kernelsu" to "Root · KernelSU",
                "me.bmax.apatch" to "Root · APatch",
                "com.topjohnwu.magisk" to "Root · Magisk",
                "io.github.vvb2060.magisk" to "Root · Magisk"
            )
            for ((pkg, label) in managers) {
                val installed = runCatching {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, 0)
                    true
                }.getOrDefault(false)
                if (installed) return label
            }
        }
        val suPaths = listOf("/system/bin/su", "/system/xbin/su", "/sbin/su", "/debug_ramdisk/su")
        if (suPaths.any { runCatching { File(it).exists() }.getOrDefault(false) }) {
            return "Root"
        }
        return null
    }

    private fun detectFromProcMaps(): String? {
        val mapsFile = File("/proc/self/maps")
        if (!mapsFile.canRead()) return null
        BufferedReader(FileReader(mapsFile)).use { reader ->
            var line: String?
            while (reader.readLine().also { line = it } != null) {
                val str = line ?: continue
                if (str.contains("libnpatch.so")) return "NPatch (免Root内置)"
                if (str.contains("liblspatch.so")) return "LSPatch (免Root内置)"
                if (str.contains("libvector.so")) return "NPatch / Vector"
                if (str.contains("liblspd.so")) return "LSPosed (Root)"
                if (str.contains("libsandhook.so")) return "SandHook"
                if (str.contains("libedxp.so")) return "EdXposed"
            }
        }
        return null
    }

    private fun hasClass(className: String): Boolean {
        return try {
            Class.forName(className)
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun hasClass(classLoader: ClassLoader, className: String): Boolean {
        return try {
            classLoader.loadClass(className)
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun getBridgeVersion(): Int {
        return try {
            val clazz = Class.forName("de.robv.android.xposed.XposedBridge")
            val field = clazz.getField("XPOSED_BRIDGE_VERSION")
            field.getInt(null)
        } catch (_: Throwable) {
            0
        }
    }
}
