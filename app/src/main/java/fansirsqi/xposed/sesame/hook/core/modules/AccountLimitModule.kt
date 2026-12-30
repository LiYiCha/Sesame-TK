package fansirsqi.xposed.sesame.hook.core.modules

import android.content.Context
import fansirsqi.xposed.sesame.hook.account.AccountLimitHook
import fansirsqi.xposed.sesame.hook.core.FeatureFlagBridge
import fansirsqi.xposed.sesame.hook.core.HookModule
import fansirsqi.xposed.sesame.util.Log

/**
 * 解除支付宝本地登录账号数量上限模块（按跨进程开关控制挂载）
 */
class AccountLimitModule : HookModule {
    private val tag = "AccountLimitModule"

    override fun onPreAppAttach(context: Context, classLoader: ClassLoader) {
        installIfEnabled(classLoader)
    }

    override fun onPostAppAttach(context: Context, classLoader: ClassLoader) {
        installIfEnabled(classLoader)
    }

    private fun installIfEnabled(classLoader: ClassLoader) {
        try {
            FeatureFlagBridge.warmUp {
                if (FeatureFlagBridge.isAccountListProtected()) {
                    AccountLimitHook.install(classLoader)
                }
            }
        } catch (t: Throwable) {
            Log.debug(tag, "AccountLimitHook 初始化失败: ${t.message}")
            Log.printStackTrace(tag, t)
        }
    }
}
