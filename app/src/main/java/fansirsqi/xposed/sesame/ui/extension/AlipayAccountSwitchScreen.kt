package fansirsqi.xposed.sesame.ui.extension

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import fansirsqi.xposed.sesame.ui.components.FastScrollbar
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import fansirsqi.xposed.sesame.hook.ipc.HostIpcContract
import fansirsqi.xposed.sesame.util.ToastUtil
import kotlinx.coroutines.delay
import org.json.JSONArray

private data class SwitchAccountItem(
    val uid: String,
    val loginId: String,
    val label: String,
    val maskedUid: String,
    val isCurrent: Boolean
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlipayAccountSwitchScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val appContext = context.applicationContext

    var accounts by remember { mutableStateOf<List<SwitchAccountItem>>(emptyList()) }
    var waitingOp by remember { mutableStateOf<String?>(null) }
    var waitingNonce by remember { mutableStateOf<String?>(null) }
    var waitingStartMs by remember { mutableLongStateOf(0L) }
    var statusMessage by remember { mutableStateOf("点击右上角刷新可读取支付宝已保存账号") }
    var statusIsError by remember { mutableStateOf(false) }
    var confirmTarget by remember { mutableStateOf<SwitchAccountItem?>(null) }

    fun sendHostCommand(operation: String, target: SwitchAccountItem? = null) {
        val nonce = HostIpcContract.newNonce()
        waitingOp = operation
        waitingNonce = nonce
        waitingStartMs = System.currentTimeMillis()
        statusIsError = false
        statusMessage = if (operation == "LIST") "正在读取支付宝已登录账号..." else "正在请求切换账号..."
        val intent = HostIpcContract.newHostIntent(
            HostIpcContract.ACTION_ACCOUNT_SWITCH,
            operation,
            nonce
        ).apply {
            if (target != null) {
                putExtra("uid", target.uid)
                putExtra("loginId", target.loginId)
            }
        }
        try {
            appContext.sendBroadcast(intent)
        } catch (t: Throwable) {
            waitingOp = null
            waitingNonce = null
            statusIsError = true
            statusMessage = "发送请求失败: ${t.message}"
        }
    }

    DisposableEffect(appContext) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent == null || waitingOp == null) return
                val op = intent.getStringExtra(HostIpcContract.EXTRA_OPERATION) ?: return
                if (op != waitingOp) return
                if (!HostIpcContract.matchesNonce(waitingNonce, intent)) return
                val ok = intent.getBooleanExtra("success", false)
                val msg = intent.getStringExtra("message").orEmpty()
                val currentUid = intent.getStringExtra("currentUid").orEmpty()

                if (op == "LIST") {
                    val rawJson = intent.getStringExtra("accountsJson").orEmpty()
                    val parsed = mutableListOf<SwitchAccountItem>()
                    runCatching {
                        val arr = JSONArray(rawJson)
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            val uid = obj.optString("uid")
                            if (uid.isEmpty()) continue
                            parsed.add(
                                SwitchAccountItem(
                                    uid = uid,
                                    loginId = obj.optString("loginId"),
                                    label = obj.optString("label").ifEmpty { obj.optString("maskedUid") },
                                    maskedUid = obj.optString("maskedUid"),
                                    isCurrent = obj.optBoolean("isCurrent") || (currentUid.isNotEmpty() && uid == currentUid)
                                )
                            )
                        }
                    }
                    accounts = parsed.sortedByDescending { it.isCurrent }
                    statusIsError = !ok
                    statusMessage = msg.ifEmpty { "已读取 ${parsed.size} 个账号" }
                    waitingOp = null
                    waitingNonce = null
                } else if (op == "SWITCH") {
                    waitingOp = null
                    waitingNonce = null
                    statusIsError = !ok
                    statusMessage = msg.ifEmpty { if (ok) "切换成功" else "切换失败" }
                    ToastUtil.showToast(appContext, statusMessage)
                    if (currentUid.isNotEmpty()) {
                        accounts = accounts.map { it.copy(isCurrent = it.uid == currentUid) }
                            .sortedByDescending { it.isCurrent }
                    }
                }
            }
        }
        val filter = IntentFilter(HostIpcContract.ACTION_ACCOUNT_SWITCH_RESULT)
        ContextCompat.registerReceiver(appContext, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        onDispose {
            runCatching { appContext.unregisterReceiver(receiver) }
        }
    }

    LaunchedEffect(waitingOp, waitingStartMs) {
        val active = waitingOp ?: return@LaunchedEffect
        val timeoutMs = if (active == "SWITCH") 35_000L else 12_000L
        while (waitingOp == active) {
            if (System.currentTimeMillis() - waitingStartMs >= timeoutMs) {
                waitingOp = null
                waitingNonce = null
                statusIsError = true
                statusMessage = "等待支付宝响应超时：请确认支付宝已在后台运行、模块已激活并重启过支付宝"
                break
            }
            delay(300L)
        }
    }

    LaunchedEffect(Unit) {
        sendHostCommand("LIST")
    }

    val busy = waitingOp != null

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("手动切换账号") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(
                        enabled = !busy,
                        onClick = { sendHostCommand("LIST") }
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "刷新账号列表")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (statusIsError) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                    }
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                    }
                    Text(
                        text = statusMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (statusIsError) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (accounts.isEmpty() && !busy) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "暂无可切换账号",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "请先在后台打开支付宝，然后点击右上角刷新",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                val listState = rememberLazyListState()
                Box(modifier = Modifier.weight(1f)) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(end = 24.dp, bottom = 20.dp)
                    ) {
                        items(accounts, key = { it.uid }) { item ->
                            AccountSwitchCard(
                                item = item,
                                busy = busy,
                                onSwitchClick = { confirmTarget = item }
                            )
                        }
                    }
                    FastScrollbar(
                        lazyListState = listState,
                        totalItems = accounts.size,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(vertical = 4.dp)
                    )
                }
            }
        }
    }

    val target = confirmTarget
    if (target != null) {
        AlertDialog(
            onDismissRequest = { confirmTarget = null },
            title = { Text("确认切换账号") },
            text = {
                Text("将通过支付宝登录服务手动切换到：\n${target.label}\nUID：${target.maskedUid}\n\n如登录凭证已失效（1014），需在支付宝内手动登录一次。")
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmTarget = null
                        sendHostCommand("SWITCH", target)
                    }
                ) {
                    Text("确认切换")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmTarget = null }) {
                    Text("取消")
                }
            }
        )
    }
}

@Composable
private fun AccountSwitchCard(
    item: SwitchAccountItem,
    busy: Boolean,
    onSwitchClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (item.isCurrent) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.Person,
                contentDescription = null,
                tint = if (item.isCurrent) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(28.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = item.label,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (item.isCurrent) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.primary,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = "当前",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "UID：${item.maskedUid}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (!item.isCurrent) {
                Spacer(modifier = Modifier.width(10.dp))
                Button(
                    enabled = !busy && item.loginId.isNotEmpty(),
                    onClick = onSwitchClick,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.SwapHoriz,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("切换")
                }
            }
        }
    }
}
