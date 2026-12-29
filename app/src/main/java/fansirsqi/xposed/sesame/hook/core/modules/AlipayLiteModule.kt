package fansirsqi.xposed.sesame.hook.core.modules

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import fansirsqi.xposed.sesame.data.General
import fansirsqi.xposed.sesame.hook.core.HookModule
import fansirsqi.xposed.sesame.util.DataStore
import fansirsqi.xposed.sesame.util.Files
import fansirsqi.xposed.sesame.util.GlobalThreadPools
import fansirsqi.xposed.sesame.util.Log
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 支付宝官方极速模式（低端机降级路径）：
 * 1. 提前拦截 TaskGradeController / TaskDegradeLowDeviceUtil / NewDegradeController 判定开关
 * 2. 将 jisu_pattern_state_key 写入 "T"，并调用 TaskDegradeLowDeviceUtil.mockToLowPhone(SharedPreferences)
 */
class AlipayLiteModule : HookModule {

    override fun onHandleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        if (lpparam.packageName != General.PACKAGE_NAME) return
        // 在 Application.attach 之前读取开关并抢先挂载控制器 Hook，避免启动初始化阶段漏拦
        ensureDataStoreReady()
        if (!isEnabled()) return
        installMethodHooks(lpparam.classLoader)
    }

    override fun onPostAppAttach(context: Context, classLoader: ClassLoader) {
        if (context.packageName != General.PACKAGE_NAME) return
        val appCtx = context.applicationContext ?: context
        cachedAppContext = appCtx
        if (DataStore.isLoaded()) {
            handleAttachWithState(appCtx, classLoader, DataStore.get(KEY_ENABLED, Boolean::class.java) == true)
            return
        }
        GlobalThreadPools.execute {
            ensureDataStoreReady()
            handleAttachWithState(appCtx, classLoader, isEnabled())
        }
    }

    private fun handleAttachWithState(appCtx: Context, classLoader: ClassLoader, enabled: Boolean) {
        if (!enabled) {
            restoreLowEndPrefsIfNeeded(appCtx, classLoader)
            if (disabledLogged.compareAndSet(false, true)) {
                Log.runtime(TAG, "极速模式未开启，跳过应用")
            }
            return
        }
        if (startLogged.compareAndSet(false, true)) {
            Log.runtime(TAG, "极速模式开关已开启，正在应用 ($KEY_JISU_PATTERN=T)")
        }
        installMethodHooks(classLoader)
        installOnCreateHookIfNeeded()
        applyOfficialMock(appCtx, classLoader)
    }

    companion object {
        private const val TAG = "AlipayLiteModule"
        const val KEY_ENABLED = "AlipayLite_Enabled"

        private const val CLS_GRADE_CONTROLLER = "com.alipay.mobile.framework.degrade.TaskGradeController"
        private const val CLS_LOW_DEVICE = "com.alipay.mobile.framework.degrade.TaskDegradeLowDeviceUtil"
        private const val CLS_NEW_DEGRADE = "com.alipay.mobile.framework.degrade.down.NewDegradeController"
        private const val CLS_SP_UTIL = "com.alipay.mobile.quinox.utils.SharedPreferenceUtil"

        private const val KEY_JISU_PATTERN = "jisu_pattern_state_key"
        private const val KEY_LOW_DEVICE = "task_grade_device_low"
        private const val KEY_MOCK = "task_grade_device_mock"
        private const val KEY_SCORE = "task_grade_device_score"
        private const val KEY_UV_RATE = "task_grade_device_uv_rate"
        private const val KEY_PLAYER_SCORE = "task_grade_device_player_score"
        private const val FLAG_ON = "T"
        private const val FLAG_OFF = "F"

        private data class ConstantHookSpec(
            val className: String,
            val methodName: String,
            val returnType: Class<*>,
            val value: Any
        )

        private val CONSTANT_HOOKS = listOf(
            ConstantHookSpec(CLS_GRADE_CONTROLLER, "getJiSuPatternValue", java.lang.Boolean.TYPE, true),
            ConstantHookSpec(CLS_GRADE_CONTROLLER, "isJiSuPatternSwitchOpen", java.lang.Boolean.TYPE, true),
            ConstantHookSpec(CLS_LOW_DEVICE, "isLowDevice", java.lang.Boolean.TYPE, true),
            ConstantHookSpec(CLS_LOW_DEVICE, "getDeviceGradeInfo", String::class.java, FLAG_ON),
            ConstantHookSpec(CLS_LOW_DEVICE, "getDeviceScore", Integer.TYPE, 0),
            ConstantHookSpec(CLS_NEW_DEGRADE, "isLowDevice", java.lang.Boolean.TYPE, true),
            ConstantHookSpec(CLS_NEW_DEGRADE, "readLowDeviceFlag", java.lang.Boolean.TYPE, true)
        )

        private val hookedTargets: MutableSet<String> = Collections.newSetFromMap(ConcurrentHashMap())
        private val missingTargets: MutableSet<String> = Collections.newSetFromMap(ConcurrentHashMap())
        private val onCreateHooked = AtomicBoolean(false)
        private val subProcessHooked = AtomicBoolean(false)
        private val mockApplied = AtomicBoolean(false)
        private val startLogged = AtomicBoolean(false)
        private val disabledLogged = AtomicBoolean(false)

        @Volatile
        private var cachedAppContext: Context? = null

        private fun ensureDataStoreReady() {
            runCatching {
                DataStore.init(Files.CONFIG_DIR)
                if (!DataStore.isLoaded()) {
                    DataStore.reload()
                }
            }.onFailure {
                Log.runtime(TAG, "极速模式加载 DataStore 失败: ${it.message}")
            }
        }

        @JvmStatic
        fun isEnabled(): Boolean = runCatching {
            ensureDataStoreReady()
            DataStore.get(KEY_ENABLED, Boolean::class.java) ?: false
        }.onFailure {
            Log.runtime(TAG, "读取极速模式开关失败: ${it.message}")
        }.getOrDefault(false)

        @JvmStatic
        fun setEnabled(enabled: Boolean) {
            runCatching {
                ensureDataStoreReady()
                DataStore.put(KEY_ENABLED, enabled)
            }.onFailure {
                Log.debug(TAG, "保存极速模式开关失败: ${it.message}")
            }
        }

        /**
         * 子进程仅安装方法返回值拦截，不执行 SP 持久化写入。
         */
        @JvmStatic
        fun onSubProcessLoadPackage(classLoader: ClassLoader) {
            if (!subProcessHooked.compareAndSet(false, true)) return
            ensureDataStoreReady()
            if (!isEnabled()) return
            installMethodHooks(classLoader)
        }

        /**
         * 动态 bundle 就绪后补挂可能延迟加载的降级类 Hook。
         */
        @JvmStatic
        fun onBundlesReady(classLoader: ClassLoader) {
            if (!isEnabled()) return
            installMethodHooks(classLoader, logMissingClass = true)
            val appCtx = cachedAppContext
            if (appCtx != null && !mockApplied.get()) {
                applyOfficialMock(appCtx, classLoader)
            }
        }

        private fun installMethodHooks(classLoader: ClassLoader, logMissingClass: Boolean = false) {
            for (spec in CONSTANT_HOOKS) {
                hookConstantMethod(classLoader, spec, logMissingClass)
            }
            keepJiSuSwitchOn(classLoader, logMissingClass)
        }

        private fun hookConstantMethod(
            classLoader: ClassLoader,
            spec: ConstantHookSpec,
            logMissingClass: Boolean
        ) {
            val key = "${spec.className}#${spec.methodName}"
            if (hookedTargets.contains(key)) return
            runCatching {
                val clazz = Class.forName(spec.className, false, classLoader)
                var count = 0
                for (method in clazz.declaredMethods) {
                    if (method.name != spec.methodName) continue
                    if (method.parameterCount != 0) continue
                    if (method.returnType != spec.returnType) continue
                    val hitLogged = AtomicBoolean(false)
                    XposedBridge.hookMethod(method, object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            if (hitLogged.compareAndSet(false, true)) {
                                Log.runtime(TAG, "命中 ${spec.className}.${spec.methodName} -> ${spec.value}")
                            }
                            param.result = spec.value
                        }
                    })
                    count++
                }
                if (count > 0) {
                    hookedTargets.add(key)
                    Log.runtime(TAG, "已挂载 ${spec.className}.${spec.methodName} x$count")
                } else if (missingTargets.add(key)) {
                    Log.runtime(TAG, "未找到方法: ${spec.className}.${spec.methodName}")
                }
            }.onFailure {
                if (it !is ClassNotFoundException || (logMissingClass && missingTargets.add(key))) {
                    Log.runtime(TAG, "挂载 ${spec.className}.${spec.methodName} 失败: ${it.message}")
                }
            }
        }

        private fun keepJiSuSwitchOn(classLoader: ClassLoader, logMissingClass: Boolean = false) {
            val key = "$CLS_GRADE_CONTROLLER#updateJiSuPatternSwitch"
            if (hookedTargets.contains(key)) return
            runCatching {
                val clazz = Class.forName(CLS_GRADE_CONTROLLER, false, classLoader)
                var count = 0
                for (method in clazz.declaredMethods) {
                    if (method.name != "updateJiSuPatternSwitch") continue
                    if (method.parameterCount != 1 || method.parameterTypes[0] != java.lang.Boolean.TYPE) continue
                    val hitLogged = AtomicBoolean(false)
                    XposedBridge.hookMethod(method, object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            val orig = param.args[0]
                            if (hitLogged.compareAndSet(false, true)) {
                                Log.runtime(TAG, "拦截 updateJiSuPatternSwitch($orig) -> 强制 true")
                            }
                            param.args[0] = true
                        }
                    })
                    count++
                }
                if (count > 0) {
                    hookedTargets.add(key)
                    Log.runtime(TAG, "已挂载 TaskGradeController.updateJiSuPatternSwitch x$count")
                }
            }.onFailure {
                if (it !is ClassNotFoundException || (logMissingClass && missingTargets.add(key))) {
                    Log.runtime(TAG, "挂载 updateJiSuPatternSwitch 失败: ${it.message}")
                }
            }
        }

        private fun installOnCreateHookIfNeeded() {
            if (!onCreateHooked.compareAndSet(false, true)) return
            runCatching {
                XposedHelpers.findAndHookMethod(
                    Application::class.java,
                    "onCreate",
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            val app = param.thisObject as? Context ?: return
                            if (app.packageName != General.PACKAGE_NAME) return
                            val cl = app.classLoader ?: return
                            installMethodHooks(cl)
                            if (!mockApplied.get()) {
                                applyOfficialMock(app, cl)
                            }
                        }
                    }
                )
            }
        }

        private fun resolveDefaultPrefs(context: Context, classLoader: ClassLoader): SharedPreferences? {
            val quinoxPrefs = runCatching {
                val spUtilClass = Class.forName(CLS_SP_UTIL, false, classLoader)
                val spUtil = spUtilClass.getMethod("getInstance").invoke(null)
                spUtilClass.getMethod("getDefaultSharedPreference", Context::class.java)
                    .invoke(spUtil, context) as? SharedPreferences
            }.getOrNull()
            if (quinoxPrefs != null) return quinoxPrefs
            return runCatching {
                context.getSharedPreferences(context.packageName + "_preferences", Context.MODE_PRIVATE)
            }.getOrNull()
        }

        private fun applyOfficialMock(context: Context, classLoader: ClassLoader) {
            if (mockApplied.get()) return
            synchronized(this) {
                if (mockApplied.get()) return
                val appCtx = context.applicationContext ?: context
                val prefs = resolveDefaultPrefs(appCtx, classLoader) ?: return

                var pinnedJisu = false
                if (prefs.getString(KEY_JISU_PATTERN, null) != FLAG_ON) {
                    prefs.edit().putString(KEY_JISU_PATTERN, FLAG_ON).apply()
                    pinnedJisu = true
                }
                if (pinnedJisu) {
                    Log.runtime(TAG, "已写入极速模式标记 $KEY_JISU_PATTERN=T")
                }

                var mockDone = false
                if (prefs.getString(KEY_MOCK, null) == "1") {
                    mockDone = true
                } else {
                    runCatching {
                        val lowDeviceClass = Class.forName(CLS_LOW_DEVICE, false, classLoader)
                        val spMethod = lowDeviceClass.declaredMethods.firstOrNull {
                            it.name == "mockToLowPhone" &&
                                Modifier.isStatic(it.modifiers) &&
                                it.parameterCount == 1 &&
                                it.parameterTypes[0] == SharedPreferences::class.java
                        }
                        if (spMethod != null) {
                            spMethod.isAccessible = true
                            spMethod.invoke(null, prefs)
                            mockDone = true
                            Log.runtime(TAG, "已调用 $CLS_LOW_DEVICE.mockToLowPhone(SharedPreferences)")
                        } else {
                            val noArgMethod = lowDeviceClass.declaredMethods.firstOrNull {
                                it.name == "mockToLowPhone" &&
                                    Modifier.isStatic(it.modifiers) &&
                                    it.parameterCount == 0
                            }
                            if (noArgMethod != null) {
                                noArgMethod.isAccessible = true
                                noArgMethod.invoke(null)
                                mockDone = true
                                Log.runtime(TAG, "已调用 $CLS_LOW_DEVICE.mockToLowPhone()")
                            } else {
                                mockDone = true
                                Log.runtime(TAG, "未找到 TaskDegradeLowDeviceUtil.mockToLowPhone 匹配签名")
                            }
                        }
                    }.onFailure {
                        if (it !is ClassNotFoundException) {
                            Log.runtime(TAG, "调用 mockToLowPhone 失败: ${it.message}")
                        }
                    }
                }
                if (mockDone) {
                    mockApplied.set(true)
                }
            }
        }

        private fun restoreLowEndPrefsIfNeeded(context: Context, classLoader: ClassLoader) {
            runCatching {
                val prefs = resolveDefaultPrefs(context, classLoader) ?: return
                val hasJisu = prefs.getString(KEY_JISU_PATTERN, null) == FLAG_ON
                val hasMock = prefs.getString(KEY_MOCK, null) == "1"
                val hasLow = prefs.getString(KEY_LOW_DEVICE, null) == FLAG_ON
                if (!hasJisu && !hasMock && !hasLow) return
                prefs.edit()
                    .putString(KEY_JISU_PATTERN, FLAG_OFF)
                    .putString(KEY_LOW_DEVICE, FLAG_OFF)
                    .putInt(KEY_SCORE, 100)
                    .remove(KEY_MOCK)
                    .remove(KEY_UV_RATE)
                    .remove(KEY_PLAYER_SCORE)
                    .apply()
                Log.runtime(TAG, "极速模式已关闭，已还原低端机持久化标记")
            }
        }
    }
}
