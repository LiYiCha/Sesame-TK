package fansirsqi.xposed.sesame.ui.extra.activity

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.Nullable
import androidx.appcompat.app.AppCompatActivity
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import fansirsqi.xposed.sesame.ui.logviewer.LogViewerComposeActivity
import fansirsqi.xposed.sesame.data.ViewAppInfo
import fansirsqi.xposed.sesame.ui.extra.Callbacks
import fansirsqi.xposed.sesame.entity.RequestItem
import fansirsqi.xposed.sesame.ui.extra.viewmodel.RpcDebugViewModel
import fansirsqi.xposed.sesame.ui.extra.ui.RpcDebugScreenBinder
import fansirsqi.xposed.sesame.util.Files
import fansirsqi.xposed.sesame.util.ToastUtil
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.extra.RequestStorage
import org.json.JSONArray
import org.json.JSONObject
import java.util.regex.Matcher
import java.util.regex.Pattern

/**
 * 全量 Compose 化的 Rpc 调试页面（模拟请求）。
 */
class RpcDebugActivity : AppCompatActivity() {
    companion object {
        private val NESTED_JSON_PATTERN: Pattern = Pattern.compile("\"([^\"]+)\"\\s*:\\s*\"(\\{.*?\\})\"")
        private const val ACTION_RPC_TEST = "com.eg.android.AlipayGphone.sesame.rpctest"
        private const val ACTION_RPC_RESPONSE = "com.eg.android.AlipayGphone.sesame.rpcresponse"
        const val EXTRA_FILL_TITLE = "extra_fill_title"
        const val EXTRA_FILL_METHOD = "extra_fill_method"
        const val EXTRA_FILL_DATA = "extra_fill_data"
    }

    private val requests = mutableListOf<RequestItem>()
    private lateinit var broadcastReceiver: BroadcastReceiver
    private lateinit var vm: RpcDebugViewModel
    private val timeoutHandler = Handler(Looper.getMainLooper())
    private val sendingTimeouts = java.util.concurrent.ConcurrentHashMap<Int, Runnable>()

    override fun onCreate(@Nullable savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ViewAppInfo.init(applicationContext)
        // Edge-to-Edge：内容延伸至状态栏/导航栏，由 Compose 端自行处理 insets
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val isSystemNight = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        WindowInsetsControllerCompat(window, window.decorView).isAppearanceLightStatusBars = !isSystemNight

        vm = ViewModelProvider(this).get(RpcDebugViewModel::class.java)

        // 初始化数据（从存储加载）
        requests.addAll(RequestStorage.loadRequests(this))
        if (vm.items.value.isEmpty()) {
            vm.load(requests)
        }

        // 使用纯 Compose setContent 渲染全屏界面
        val callbacks = object : Callbacks {
            override fun onSend(id: Int) {
                // 主页面（id == -1）不受限制；请求库（id != -1）按卡片各自的并发开关控制，互不阻塞
                if (id == -1) {
                    sendRequest(-1, vm.method.value, vm.data.value, trackSending = false)
                    return
                }
                val item = findById(id) ?: return
                if (!item.allowConcurrent && vm.isItemSending(id)) {
                    ToastUtil.makeText(this@RpcDebugActivity, "该请求正在发送中，请稍候…", Toast.LENGTH_SHORT).show()
                    return
                }
                sendRequest(id, item.method, item.data, trackSending = !item.allowConcurrent)
            }
            override fun onEdit(id: Int) { /* 使用 Compose 弹窗编辑 */ }
            override fun onDelete(id: Int) {
                vm.delete(id)
            }
            override fun onDuplicate(id: Int) { vm.duplicate(id) }
            override fun onToggle(id: Int) { viewLog(id) }
        }
        setContent {
            RpcDebugScreenBinder.FullScreenContent(initial = requests, callbacks = callbacks)
        }

        // 注册广播接收器，将结果写入 ViewModel
        registerRpcReceiver()
        applyFillIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyFillIntent(intent)
    }

    private fun applyFillIntent(intent: Intent?) {
        val fillMethod = intent?.getStringExtra(EXTRA_FILL_METHOD)?.trim() ?: return
        if (fillMethod.isEmpty()) return
        val fillTitle = intent.getStringExtra(EXTRA_FILL_TITLE).orEmpty().ifBlank { "抓包导入" }
        val fillData = intent.getStringExtra(EXTRA_FILL_DATA).orEmpty()
        val item = RequestItem(title = fillTitle, method = fillMethod, data = fillData)
        vm.fillFromItem(item)
        val added = vm.addIfAbsent(item)
        ToastUtil.makeText(
            this,
            if (added) "已添加并填入：$fillMethod" else "已填入（请求库已存在）",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun findById(id: Int): RequestItem? {
        return vm.items.value.firstOrNull { it.id == id }
    }

    private fun registerRpcReceiver() {
        val intentFilter = IntentFilter(ACTION_RPC_RESPONSE)
        // 注册广播接收器（赋值给成员变量，确保可以在 onDestroy 中注销）
        broadcastReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val action = intent.action
                Log.runtime("receive broadcast:$action intent:$intent")
                when (action) {
                    ACTION_RPC_RESPONSE -> {
                        val result = intent.getStringExtra("result")
                        val requestId = intent.getIntExtra("requestId", -1)
                        if (requestId != -1) {
                            sendingTimeouts.remove(requestId)?.let { timeoutHandler.removeCallbacks(it) }
                            vm.clearSending(requestId)
                        }
                        vm.updateResult(result ?: "收到广播但无数据")
                    }
                }
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(broadcastReceiver, intentFilter, RECEIVER_EXPORTED)
        } else {
            registerReceiver(broadcastReceiver, intentFilter)
        }
    }

    private fun sendRequest(requestId: Int, method: String, data: String, trackSending: Boolean = false) {
        try {
            val trimmed = data.trim()
            if (trimmed.isNotEmpty()) {
                val repaired = repairJson(trimmed)
                val isValid = try {
                    if (repaired.startsWith("[")) {
                        JSONArray(repaired)
                        true
                    } else if (repaired.startsWith("{")) {
                        JSONObject(repaired)
                        true
                    } else {
                        false
                    }
                } catch (e: Exception) {
                    false
                }
                if (!isValid) {
                    ToastUtil.makeText(this, "数据非合法 JSON 格式 (必须以 [ 或 { 开头且语法正确)！", Toast.LENGTH_LONG).show()
                    return
                }
            }

            if (trackSending && requestId != -1) {
                vm.markSending(requestId)
                sendingTimeouts.remove(requestId)?.let { timeoutHandler.removeCallbacks(it) }
                val r = Runnable {
                    sendingTimeouts.remove(requestId)
                    if (::vm.isInitialized) vm.clearSending(requestId)
                }
                sendingTimeouts[requestId] = r
                timeoutHandler.postDelayed(r, 15_000L)
            }
            val intent = Intent(ACTION_RPC_TEST)
            intent.putExtra("method", method)
            intent.putExtra("data", data)
            intent.putExtra("type", "Rpc")
            intent.putExtra("requestId", requestId)
            sendBroadcast(intent)
            ToastUtil.makeText(this, "发送--请求发送成功", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            if (requestId != -1) {
                sendingTimeouts.remove(requestId)?.let { timeoutHandler.removeCallbacks(it) }
                vm.clearSending(requestId)
            }
            vm.updateResult("发送请求错误")
            Log.other("发送请求错误:" + e)
        }
    }

    private fun repairJson(s: String): String {
        try {
            val matcher = NESTED_JSON_PATTERN.matcher(s)
            val sb = StringBuffer()
            while (matcher.find()) {
                val key = matcher.group(1) ?: continue
                val inner = matcher.group(2) ?: continue
                val innerUnescaped = inner.replace("\\\"", "\"")
                val innerEscaped = innerUnescaped.replace("\"", "\\\"")
                matcher.appendReplacement(sb, Matcher.quoteReplacement("\"$key\":\"$innerEscaped\""))
            }
            matcher.appendTail(sb)
            return sb.toString()
        } catch (e: Exception) {
            return s
        }
    }

    private fun viewLog(id: Int = 1) {
        val intent = Intent(this, LogViewerComposeActivity::class.java)
        intent.putExtra("canClear", true)

        val uri = when (id) {
            1 -> ("file://" + Files.getCaptureLogFile().absolutePath).toUri() // 抓包日志
            2 -> ("file://" + Files.getDebugLogFile().absolutePath).toUri()   // Debug 日志
            else -> ("file://" + Files.getCaptureLogFile().absolutePath).toUri()
        }

        intent.data = uri
        intent.putExtra("showTest", false)
        startActivity(intent)
    }

    override fun onPause() {
        super.onPause()
        // 异步落盘，避免主线程 I/O 引起 ANR
        val snapshot = vm.items.value
        val appCtx = applicationContext
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching { RequestStorage.saveRequests(appCtx, snapshot) }
                .onFailure { Log.printStackTrace(it) }
        }
    }

    override fun onDestroy() {
        timeoutHandler.removeCallbacksAndMessages(null)
        sendingTimeouts.clear()
        super.onDestroy()
        if (::broadcastReceiver.isInitialized) {
            try { unregisterReceiver(broadcastReceiver) } catch (ignored: IllegalArgumentException) { }
        }
    }
}
