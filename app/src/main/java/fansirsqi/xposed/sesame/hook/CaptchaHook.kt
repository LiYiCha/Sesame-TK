package fansirsqi.xposed.sesame.hook

import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedHelpers
import fansirsqi.xposed.sesame.model.BaseModel
import fansirsqi.xposed.sesame.util.Log

/**
 * 支付宝滑块验证码Hook工具类（UI层拦截）
 *
 * 核心策略：
 * Hook CaptchaDialog.show() - 阻止验证码对话框显示（UI层拦截）
 *
 * 独立开关：
 * - enableCaptchaUIHook：UI层拦截开关（阻止对话框显示）
 *
 * 使用方式：
 * CaptchaHook.setupHook(classLoader)
 * CaptchaHook.updateHooks(enableUI)  // 动态更新开关状态
 *
 * @author ghostxx
 * @since 2025-10-23
 */
object CaptchaHook {
    private const val TAG = "CaptchaHook"


    /**
     * 验证码对话框类名
     */
    private const val CLASS_CAPTCHA_DIALOG = "com.alipay.rdssecuritysdk.v3.captcha.view.CaptchaDialog"

    /**
     * UI层Hook卸载器（用于动态控制）
     */
    private var uiHookUnhook: XC_MethodHook.Unhook? = null

    /**
     * 是否已完成首次初始化
     */
    private var hasSetup = false

    /**
     * 保存ClassLoader供后续使用
     */
    private var savedClassLoader: ClassLoader? = null

    /**
     * 初始化Hook系统
     *
     * @param classLoader 目标应用的ClassLoader
     */
    fun setupHook(classLoader: ClassLoader) {
        savedClassLoader = classLoader
        if (hasSetup) return
        hasSetup = true
        // Log.debug(TAG, "验证码Hook系统初始化完成")
        // Log.debug(TAG, "⚠️ Hook配置将在配置文件加载后同步")

        // 注意：此时配置文件还未加载，不能立即应用Hook
        // 实际的Hook应用会在BaseModel.boot()中进行
    }

    /**
     * 动态更新Hook开关状态
     *
     * @param enableUI 是否启用UI层拦截
     */
    fun updateHooks(enableUI: Boolean) {
        val classLoader = savedClassLoader
        if (classLoader == null) {
            Log.error(TAG, "❌ ClassLoader未初始化，请先调用setupHook()")
            return
        }

        //Log.debug(TAG, "📝 更新验证码Hook状态:")
        //Log.debug(TAG, "  UI层拦截: ${if (enableUI) "✅ 开启" else "⛔ 关闭"}")

        // 先卸载所有现有Hook
        unhookAll()

        // 根据开关状态重新Hook
        if (enableUI) {
            //Log.debug(TAG, "  🔧 设置UI层拦截...")
            uiHookUnhook = hookCaptchaDialogShow(classLoader)
        } else {
            //Log.debug(TAG, "  ⚠️ 验证码拦截已关闭")
        }

        //Log.debug(TAG, "验证码Hook更新完成 ✅")
    }

    /**
     * 卸载所有Hook
     */
    private fun unhookAll() {
        uiHookUnhook?.unhook()
        uiHookUnhook = null
    }

    /**
     * 第一层拦截：阻止验证码对话框显示
     *
     * Hook点: CaptchaDialog.show()
     * 作用: 阻止对话框显示，用户看不到验证码
     *
     * @param classLoader 类加载器
     * @return Hook卸载器，失败时返回null
     */
    private fun hookCaptchaDialogShow(classLoader: ClassLoader): XC_MethodHook.Unhook? {
        return try {
            val captchaDialogClass = XposedHelpers.findClass(CLASS_CAPTCHA_DIALOG, classLoader)

            val unhook = XposedHelpers.findAndHookMethod(
                captchaDialogClass,
                "show",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (fansirsqi.xposed.sesame.hook.core.FeatureFlagBridge.isSlideCaptchaEnabled()) {
                            Log.debug(TAG, "已开启自动拼图验证，跳过隐藏验证码对话框")
                            return
                        }
                        // 阻止验证码对话框显示
                        param.result = null
                        Log.debug(TAG, "✅ [UI层拦截] 已阻止验证码对话框显示")
                        Log.debug(TAG, "  对话框: ${param.thisObject.javaClass.simpleName}")
                    }
                }
            )

            Log.debug(TAG, "✅ Hook CaptchaDialog.show() 成功")
            unhook
        } catch (e: Throwable) {
            Log.error(TAG, "❌ Hook CaptchaDialog.show() 失败")
            Log.printStackTrace(TAG, e)
            null
        }
    }
}