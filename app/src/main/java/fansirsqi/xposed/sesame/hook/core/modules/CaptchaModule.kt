package fansirsqi.xposed.sesame.hook.core.modules

import android.content.Context
import de.robv.android.xposed.callbacks.XC_LoadPackage
import fansirsqi.xposed.sesame.hook.CaptchaHook
import fansirsqi.xposed.sesame.hook.captcha.PuzzleCaptchaHook
import fansirsqi.xposed.sesame.hook.core.FeatureFlagBridge
import fansirsqi.xposed.sesame.hook.core.HookModule
import fansirsqi.xposed.sesame.util.Log

/**
 * 验证码 Hook 模块：协调 UI 层弹窗拦截与高版本拼图自动验证
 */
class CaptchaModule : HookModule {
    private val tag = "CaptchaModule"

    override fun onHandleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        try {
            // 此阶段 Application 尚未 attach，仅做无 IO 的 ClassLoader 保存，避免提前触发 Files 初始化
            CaptchaHook.setupHook(lpparam.classLoader)
        } catch (_: Throwable) {}
    }

    override fun onPreAppAttach(context: Context, classLoader: ClassLoader) {
        try {
            CaptchaHook.setupHook(classLoader)
            FeatureFlagBridge.warmUp {
                if (FeatureFlagBridge.isSlideCaptchaEnabled()) {
                    PuzzleCaptchaHook.install(classLoader)
                }
            }
        } catch (t: Throwable) {
            Log.debug(tag, "验证码Hook初始化失败: ${t.message}")
            Log.printStackTrace(tag, t)
        }
    }

    override fun onPostAppAttach(context: Context, classLoader: ClassLoader) {
        try {
            if (FeatureFlagBridge.isSlideCaptchaEnabled()) {
                PuzzleCaptchaHook.install(classLoader)
            }
        } catch (t: Throwable) {
            Log.debug(tag, "拼图验证Hook延迟挂载失败: ${t.message}")
        }
    }

    companion object {
        @JvmStatic
        fun onSubProcessLoadPackage(classLoader: ClassLoader) {
            try {
                // 子进程无主进程 AppContext，异步读取开关后仅在开启时挂载
                FeatureFlagBridge.warmUp {
                    if (FeatureFlagBridge.isSlideCaptchaEnabled()) {
                        PuzzleCaptchaHook.install(classLoader)
                    }
                }
            } catch (t: Throwable) {
                Log.debug("CaptchaModule", "子进程拼图Hook挂载失败: ${t.message}")
            }
        }
    }
}
