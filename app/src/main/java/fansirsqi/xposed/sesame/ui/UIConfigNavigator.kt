package fansirsqi.xposed.sesame.ui

import fansirsqi.xposed.sesame.data.UIConfig

/**
 * 将 UIConfig 中的界面选项解析为具体 Activity 类，避免 data 层反向依赖 ui 层。
 */
object UIConfigNavigator {
    @JvmStatic
    @JvmOverloads
    fun getTargetActivityClass(config: UIConfig = UIConfig.INSTANCE): Class<*> =
        if (config.isWebUiOption) WebSettingsActivity::class.java else SettingActivity::class.java
}
