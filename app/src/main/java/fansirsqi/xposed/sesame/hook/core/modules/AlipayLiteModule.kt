package fansirsqi.xposed.sesame.hook.core.modules

import android.content.Context
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedHelpers
import fansirsqi.xposed.sesame.data.General
import fansirsqi.xposed.sesame.hook.core.HookModule
import fansirsqi.xposed.sesame.util.DataStore
import fansirsqi.xposed.sesame.util.Files
import fansirsqi.xposed.sesame.util.GlobalThreadPools
import fansirsqi.xposed.sesame.util.Log
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 支付宝官方极速模式（低端机降级路径）：
 * 1. 将 jisu_pattern_state_key 固定为 "T"
 * 2. 按需反射调用 TaskDegradeLowDeviceUtil.mockToLowPhone()
 */
class AlipayLiteModule : HookModule {

    override fun onPostAppAttach(context: Context, classLoader: ClassLoader) {
        if (context.packageName != General.PACKAGE_NAME) return
        val appCtx = context.applicationContext ?: context
        // 若 DataStore 已在内存就绪，同步优先挂载 SP hook，减少冷启动早期读取漏拦
        if (DataStore.isLoaded() && DataStore.get(KEY_ENABLED, Boolean::class.java) == true) {
            if (applied.compareAndSet(false, true)) {
                Log.runtime(TAG, "极速模式开关已开启，正在同步挂载 ($KEY_JISU_PATTERN=T)")
                hookJisuSwitch(classLoader)
                GlobalThreadPools.execute {
                    writeJisuPrefs(appCtx)
                    invokeMockToLowPhone(classLoader)
                }
            }
            return
        }
        // DataStore 尚未就绪时移至后台线程加载并应用，避免阻塞宿主冷启动主线程
        GlobalThreadPools.execute {
            ensureDataStoreReady()
            if (!isEnabled()) {
                clearJisuPrefsIfNeeded(appCtx)
                Log.runtime(TAG, "极速模式未开启，跳过应用")
                return@execute
            }
            applyLiteMode(appCtx, classLoader)
        }
    }

    companion object {
        private const val TAG = "AlipayLiteModule"
        const val KEY_ENABLED = "AlipayLite_Enabled"
        private const val KEY_JISU_PATTERN = "jisu_pattern_state_key"

        private val applied = AtomicBoolean(false)

        private val LOW_DEVICE_UTIL_CANDIDATES = listOf(
            "com.alipay.mobile.quinox.utils.TaskDegradeLowDeviceUtil",
            "com.alipay.mobile.framework.util.TaskDegradeLowDeviceUtil",
            "com.alipay.mobile.common.logging.util.TaskDegradeLowDeviceUtil",
            "com.alipay.mobile.taskdegrade.TaskDegradeLowDeviceUtil",
            "com.alipay.mobile.launcher.TaskDegradeLowDeviceUtil"
        )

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

        private fun applyLiteMode(context: Context, classLoader: ClassLoader) {
            if (!applied.compareAndSet(false, true)) return
            Log.runtime(TAG, "极速模式开关已开启，正在应用 ($KEY_JISU_PATTERN=T)")
            hookJisuSwitch(classLoader)
            writeJisuPrefs(context)
            invokeMockToLowPhone(classLoader)
        }

        private fun hookJisuSwitch(classLoader: ClassLoader) {
            val spClass = runCatching {
                XposedHelpers.findClass("android.app.SharedPreferencesImpl", classLoader)
            }.getOrNull() ?: return
            runCatching {
                XposedHelpers.findAndHookMethod(
                    spClass,
                    "getString",
                    String::class.java,
                    String::class.java,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            if (KEY_JISU_PATTERN == param.args[0]) {
                                param.result = "T"
                            }
                        }
                    }
                )
                Log.runtime(TAG, "已挂载 $KEY_JISU_PATTERN hook")
            }.onFailure {
                Log.runtime(TAG, "挂载 $KEY_JISU_PATTERN hook 失败: ${it.message}")
            }
        }

        private fun writeJisuPrefs(context: Context) {
            runCatching {
                context.getSharedPreferences(context.packageName + "_preferences", Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_JISU_PATTERN, "T")
                    .commit()
            }
        }

        private fun clearJisuPrefsIfNeeded(context: Context) {
            runCatching {
                val prefs = context.getSharedPreferences(context.packageName + "_preferences", Context.MODE_PRIVATE)
                if (prefs.getString(KEY_JISU_PATTERN, null) == "T") {
                    prefs.edit().remove(KEY_JISU_PATTERN).commit()
                    Log.runtime(TAG, "极速模式已关闭，已清理持久化标记 ($KEY_JISU_PATTERN)")
                }
            }
        }

        private fun invokeMockToLowPhone(classLoader: ClassLoader) {
            for (name in LOW_DEVICE_UTIL_CANDIDATES) {
                val clazz = runCatching { XposedHelpers.findClass(name, classLoader) }.getOrNull() ?: continue
                runCatching {
                    val m = clazz.declaredMethods.firstOrNull {
                        it.name == "mockToLowPhone" &&
                            it.parameterTypes.isEmpty() &&
                            Modifier.isStatic(it.modifiers)
                    }
                    if (m != null) {
                        m.isAccessible = true
                        m.invoke(null)
                        Log.runtime(TAG, "已调用 $name.mockToLowPhone()")
                        return
                    }
                }.onFailure {
                    Log.runtime(TAG, "调用 $name.mockToLowPhone() 失败: ${it.message}")
                }
            }
            Log.runtime(TAG, "未在当前支付宝版本命中 TaskDegradeLowDeviceUtil.mockToLowPhone()，仅生效 $KEY_JISU_PATTERN=T")
        }
    }
}
