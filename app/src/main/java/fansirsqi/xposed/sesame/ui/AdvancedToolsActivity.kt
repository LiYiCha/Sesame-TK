package fansirsqi.xposed.sesame.ui

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import fansirsqi.xposed.sesame.R
import fansirsqi.xposed.sesame.ui.blacklist.TaskBlacklistActivity
import fansirsqi.xposed.sesame.ui.theme.app.SesameTheme
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.ToastUtil

/**
 * 高级工具页面（原 ExtendActivity，与 Compose 版「扩展功能」ExtensionListActivity 区分）。
 */
class AdvancedToolsActivity : ComponentActivity() {

    private companion object {
        const val CLICK_INTERVAL_MS = 30_000L
        const val ACTION_RPC_TEST = "com.eg.android.AlipayGphone.sesame.rpctest"
        const val ACTION_RERUN = "com.eg.android.AlipayGphone.sesame.rerun"
        const val ACTION_RELOGIN = "com.eg.android.AlipayGphone.sesame.reLogin"
        const val ACTION_RESTART = "com.eg.android.AlipayGphone.sesame.restart"
    }

    private var lastActionElapsedMs by mutableLongStateOf(0L)
    private lateinit var debugTips: String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        debugTips = getString(R.string.debug_tips)

        setContent {
            SesameTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    AdvancedToolsScreen(
                        title = getString(R.string.advanced_tools),
                        lastActionElapsedMs = lastActionElapsedMs,
                        cooldownDurationMs = CLICK_INTERVAL_MS,
                        onBack = { finish() },
                        onQueryTree = { type ->
                            sendItemsBroadcast(type)
                            ToastUtil.makeText(this, debugTips, Toast.LENGTH_SHORT).show()
                        },
                        onRunAction = { action -> handleControlAction(action) },
                        onOpenBlacklist = {
                            startActivity(Intent(this, TaskBlacklistActivity::class.java))
                        }
                    )
                }
            }
        }
    }

    private fun sendItemsBroadcast(type: String) {
        val intent = Intent(ACTION_RPC_TEST).apply {
            putExtra("method", "")
            putExtra("data", "")
            putExtra("type", type)
            putExtra("startTime", SystemClock.elapsedRealtime())
        }
        sendBroadcast(intent)
        Log.debug("高级工具主动调用广播查询：$type")
    }

    private fun handleControlAction(action: RunControlAction) {
        val now = SystemClock.elapsedRealtime()
        if (lastActionElapsedMs > 0L && now - lastActionElapsedMs < CLICK_INTERVAL_MS) {
            val remainingSec = ((CLICK_INTERVAL_MS - (now - lastActionElapsedMs)) + 999L) / 1000L
            ToastUtil.makeText(this, "操作过于频繁，请${remainingSec}秒后再试", Toast.LENGTH_SHORT).show()
            return
        }
        lastActionElapsedMs = now

        val intent = when (action) {
            RunControlAction.RERUN -> Intent(ACTION_RERUN).putExtra("actionType", "rerun")
            RunControlAction.CONTINUE -> Intent(ACTION_RERUN).putExtra("actionType", "continue")
            RunControlAction.PAUSE -> Intent(ACTION_RERUN).putExtra("actionType", "pause")
            RunControlAction.STOP -> Intent(ACTION_RERUN).putExtra("actionType", "stop")
            RunControlAction.RELOGIN -> Intent(ACTION_RELOGIN)
            RunControlAction.RESTART_MODULE -> Intent(ACTION_RESTART)
        }
        sendBroadcast(intent)
        ToastUtil.makeText(this, action.toastMessage, Toast.LENGTH_SHORT).show()
    }
}
