package fansirsqi.xposed.sesame.ui.blacklist

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import fansirsqi.xposed.sesame.ui.theme.app.SesameTheme

/**
 * 规则与黑名单管理页面
 *
 * 数据来源：TaskBlacklist（永久 / 当日）与 defaultBlacklist（内置）。
 * 使用全局 SesameTheme，浅色、深色与节日主题下均自动适配。
 */
class TaskBlacklistActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SesameTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    TaskBlacklistScreen(onBack = { finish() })
                }
            }
        }
    }
}
