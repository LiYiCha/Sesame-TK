package fansirsqi.xposed.sesame.ui.extension

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import fansirsqi.xposed.sesame.ui.components.FastScrollbar
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import fansirsqi.xposed.sesame.hook.ipc.HostIpcContract
import fansirsqi.xposed.sesame.util.AlipayAccountBackup
import fansirsqi.xposed.sesame.util.GlobalThreadPools
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.ToastUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * 账号数据备份/恢复独立页：
 * 全部操作放在顶部栏与列表卡片内，不使用底部操作栏。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlipayBackupScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val appContext = context.applicationContext ?: context
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    var backups by remember { mutableStateOf<List<AlipayAccountBackup.BackupInfo>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var cancelling by remember { mutableStateOf(false) }
    var cancelRequestedAtMs by remember { mutableLongStateOf(0L) }
    var hostWaitingOp by remember { mutableStateOf<String?>(null) }
    var hostWaitingNonce by remember { mutableStateOf<String?>(null) }
    var hostStartMs by remember { mutableLongStateOf(0L) }
    var elapsedSeconds by remember { mutableIntStateOf(0) }
    var statusTitle by remember { mutableStateOf("") }
    var statusDetail by remember { mutableStateOf("") }
    var progressFraction by remember { mutableStateOf<Float?>(null) }
    var statusIsError by remember { mutableStateOf(false) }
    var showStatusCard by remember { mutableStateOf(false) }
    var showHelp by remember { mutableStateOf(false) }
    var pendingRestore by remember { mutableStateOf<AlipayAccountBackup.BackupInfo?>(null) }
    var pendingDelete by remember { mutableStateOf<AlipayAccountBackup.BackupInfo?>(null) }

    fun refreshList() {
        loading = true
        GlobalThreadPools.execute {
            val list = AlipayAccountBackup.listBackups()
            mainHandler.post {
                backups = list
                loading = false
            }
        }
    }

    fun finishHostOperation(success: Boolean, operation: String, message: String, cancelled: Boolean = false) {
        hostWaitingOp = null
        hostWaitingNonce = null
        busy = false
        cancelling = false
        cancelRequestedAtMs = 0L
        progressFraction = if (success) 1f else null
        statusIsError = !success && !cancelled
        statusTitle = when {
            cancelled && operation == "RESTORE" -> "已中断取消恢复"
            cancelled -> "已中断取消备份"
            success && operation == "BACKUP" -> "免 Root 备份完成"
            success && operation == "RESTORE" -> "免 Root 恢复完成"
            operation == "RESTORE" -> "免 Root 恢复失败"
            else -> "免 Root 备份失败"
        }
        statusDetail = message
        showStatusCard = true
        ToastUtil.showToast(context, message.lineSequence().firstOrNull().orEmpty().ifEmpty { statusTitle })
        refreshList()
    }

    fun sendHostBackupBroadcast(operation: String, zipPath: String? = null) {
        hostStartMs = System.currentTimeMillis()
        elapsedSeconds = 0
        progressFraction = null
        cancelling = false
        cancelRequestedAtMs = 0L
        statusIsError = false
        statusTitle = if (operation == "BACKUP") "正在免 Root 备份账号数据..." else "正在免 Root 恢复账号数据..."
        statusDetail = "已发送指令到支付宝，大文件打包/解压耗时较长，可随时点击中断取消"
        showStatusCard = true
        val nonce = HostIpcContract.newNonce()
        hostWaitingOp = operation
        hostWaitingNonce = nonce

        GlobalThreadPools.execute {
            AlipayAccountBackup.resetCancelState()
            AlipayAccountBackup.clearStatus()
            mainHandler.post {
                if (hostWaitingOp != operation || hostWaitingNonce != nonce) return@post
                val intent = HostIpcContract.newHostIntent(
                    HostIpcContract.ACTION_ACCOUNT_BACKUP,
                    operation,
                    nonce
                ).apply {
                    if (zipPath != null) putExtra("zipPath", zipPath)
                }
                appContext.sendBroadcast(intent)
                Log.runtime("AlipayAccountBackup", "已发送免 Root 宿主广播: operation=$operation")
            }
        }
    }

    fun cancelActiveOperation() {
        if (!busy || cancelling) return
        cancelling = true
        cancelRequestedAtMs = System.currentTimeMillis()
        statusTitle = "正在中断取消..."
        statusDetail = "正在停止当前操作并清理临时文件..."
        val isHost = hostWaitingOp != null
        val cancelNonce = hostWaitingNonce
        GlobalThreadPools.execute {
            AlipayAccountBackup.requestCancel()
            if (isHost) {
                mainHandler.post {
                    val cancelIntent = HostIpcContract.newHostIntent(
                        HostIpcContract.ACTION_ACCOUNT_BACKUP,
                        "CANCEL",
                        cancelNonce
                    )
                    appContext.sendBroadcast(cancelIntent)
                }
            }
        }
    }

    fun runBackup() {
        if (busy) return
        busy = true
        cancelling = false
        cancelRequestedAtMs = 0L
        elapsedSeconds = 0
        statusIsError = false
        progressFraction = null
        statusTitle = "正在备份账号数据..."
        statusDetail = "正在检测权限并准备打包核心数据..."
        showStatusCard = true
        GlobalThreadPools.execute {
            val res = AlipayAccountBackup.backupWithRoot(appContext)
            mainHandler.post {
                if (cancelling || res.cancelled) {
                    busy = false
                    cancelling = false
                    cancelRequestedAtMs = 0L
                    statusIsError = false
                    statusTitle = "已中断取消备份"
                    statusDetail = if (res.cancelled) res.message else "已中断取消备份"
                    ToastUtil.showToast(context, "已中断取消备份")
                } else if (res.success) {
                    busy = false
                    cancelling = false
                    progressFraction = 1f
                    statusTitle = "备份完成"
                    statusDetail = res.message
                    ToastUtil.showToast(context, "备份完成：${res.file?.name.orEmpty()}")
                    refreshList()
                } else if (res.message.contains("未检测到 Root")) {
                    sendHostBackupBroadcast("BACKUP")
                } else {
                    busy = false
                    cancelling = false
                    statusIsError = true
                    statusTitle = "备份失败"
                    statusDetail = res.message
                    ToastUtil.showToast(context, res.message)
                }
            }
        }
    }

    fun runRestore(info: AlipayAccountBackup.BackupInfo) {
        if (busy) return
        busy = true
        cancelling = false
        cancelRequestedAtMs = 0L
        elapsedSeconds = 0
        statusIsError = false
        progressFraction = null
        statusTitle = "正在恢复 ${info.file.name}..."
        statusDetail = "正在检测权限并准备恢复备份数据..."
        showStatusCard = true
        GlobalThreadPools.execute {
            val res = AlipayAccountBackup.restoreWithRoot(appContext, info.file)
            mainHandler.post {
                if (cancelling || res.cancelled) {
                    busy = false
                    cancelling = false
                    cancelRequestedAtMs = 0L
                    statusIsError = false
                    statusTitle = "已中断取消恢复"
                    statusDetail = if (res.cancelled) res.message else "已中断取消恢复"
                    ToastUtil.showToast(context, "已中断取消恢复")
                } else if (res.success) {
                    busy = false
                    cancelling = false
                    progressFraction = 1f
                    statusTitle = "恢复完成"
                    statusDetail = res.message
                    ToastUtil.showToast(context, "恢复完成，请打开支付宝验证")
                } else if (res.message.contains("未检测到 Root")) {
                    sendHostBackupBroadcast("RESTORE", info.file.absolutePath)
                } else {
                    busy = false
                    cancelling = false
                    statusIsError = true
                    statusTitle = "恢复失败"
                    statusDetail = res.message
                    ToastUtil.showToast(context, res.message)
                }
            }
        }
    }

    DisposableEffect(appContext) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                if (intent == null || hostWaitingOp == null) return
                val op = intent.getStringExtra(HostIpcContract.EXTRA_OPERATION) ?: return
                if (op != hostWaitingOp) return
                if (!HostIpcContract.matchesNonce(hostWaitingNonce, intent)) return
                val ok = intent.getBooleanExtra("success", false)
                val cancelled = intent.getBooleanExtra("cancelled", false)
                val msg = intent.getStringExtra("message").orEmpty()
                finishHostOperation(ok, op, msg, cancelled)
            }
        }
        val filter = IntentFilter(HostIpcContract.ACTION_ACCOUNT_BACKUP_RESULT)
        ContextCompat.registerReceiver(appContext, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        onDispose {
            runCatching { appContext.unregisterReceiver(receiver) }
        }
    }

    LaunchedEffect(hostWaitingOp, hostStartMs) {
        val activeOp = hostWaitingOp ?: return@LaunchedEffect
        while (hostWaitingOp == activeOp) {
            val now = System.currentTimeMillis()
            elapsedSeconds = ((now - hostStartMs) / 1000L).toInt().coerceAtLeast(0)
            val st = withContext(Dispatchers.IO) { AlipayAccountBackup.readStatus() }
            if (st != null && st.operation == activeOp && st.updatedAtMs >= hostStartMs - 1500L) {
                when (st.state) {
                    "RUNNING" -> {
                        if (!cancelling) {
                            progressFraction = st.progress
                            val pctText = st.progress?.let { " · ${(it * 100).toInt()}%" }.orEmpty()
                            statusTitle = if (activeOp == "BACKUP") "正在免 Root 备份$pctText" else "正在免 Root 恢复$pctText"
                            statusDetail = st.message.ifEmpty { "正在处理核心数据，请耐心等待..." }
                        }
                    }
                    "SUCCESS" -> {
                        finishHostOperation(true, activeOp, st.message)
                        break
                    }
                    "CANCELLED" -> {
                        finishHostOperation(false, activeOp, st.message, cancelled = true)
                        break
                    }
                    "FAILED" -> {
                        finishHostOperation(false, activeOp, st.message)
                        break
                    }
                }
            }
            if (cancelling && cancelRequestedAtMs > 0L && now - cancelRequestedAtMs >= 2000L) {
                val msg = if (activeOp == "RESTORE") "已中断取消免Root恢复" else "已中断取消免Root备份"
                finishHostOperation(false, activeOp, msg, cancelled = true)
                break
            } else if (elapsedSeconds >= 90) {
                finishHostOperation(
                    false,
                    activeOp,
                    "等待支付宝响应超时（90秒）：请确认支付宝已在后台打开、模块已激活并重启过支付宝"
                )
                break
            } else if (!cancelling && elapsedSeconds >= 3 && progressFraction == null && (st == null || st.state != "RUNNING")) {
                statusDetail = "正在等待支付宝响应（已等待 ${elapsedSeconds}s）... 请确保支付宝已在后台运行"
            }
            delay(200L)
        }
    }

    LaunchedEffect(Unit) { refreshList() }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column {
                TopAppBar(
                    title = { Text("账号数据备份") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                        }
                    },
                    actions = {
                        IconButton(onClick = { showHelp = true }) {
                            Icon(Icons.AutoMirrored.Filled.HelpOutline, contentDescription = "说明")
                        }
                        IconButton(onClick = { if (!busy) refreshList() }) {
                            Icon(Icons.Default.Refresh, contentDescription = "刷新")
                        }
                        TextButton(
                            onClick = { runBackup() },
                            enabled = !busy
                        ) {
                            if (busy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Text("新建备份", modifier = Modifier.padding(start = 2.dp))
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )
                if (loading || busy) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }
    ) { padding ->
        val listState = rememberLazyListState()
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 24.dp, top = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
            item(key = "header_info") {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "备份目录：Download/sesame-TK/alipay_backup",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "共 ${backups.size} 份备份（免 Root 模式需由支付宝进程打包，耗时较久请耐心等待）",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item(key = "status_banner") {
                AnimatedVisibility(
                    visible = showStatusCard,
                    enter = fadeIn(tween(220)) + expandVertically(tween(220)),
                    exit = fadeOut(tween(180)) + shrinkVertically(tween(180))
                ) {
                    BackupStatusCard(
                        busy = busy,
                        cancelling = cancelling,
                        isError = statusIsError,
                        title = statusTitle,
                        detail = statusDetail,
                        progressFraction = progressFraction,
                        elapsedSeconds = elapsedSeconds,
                        canCancel = busy,
                        onCancel = { cancelActiveOperation() },
                        onDismiss = { showStatusCard = false }
                    )
                }
            }

            if (!loading && backups.isEmpty()) {
                item(key = "empty") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "暂无备份记录",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "点击右上角「新建备份」即可生成",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            items(backups, key = { it.file.absolutePath }) { info ->
                BackupDetailCard(
                    info = info,
                    busy = busy,
                    onRestore = { pendingRestore = info },
                    onDelete = { pendingDelete = info }
                )
            }
        }
            FastScrollbar(
                lazyListState = listState,
                totalItems = backups.size + 1,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(vertical = 8.dp)
            )
        }
    }

    if (showHelp) {
        AlertDialog(
            onDismissRequest = { showHelp = false },
            title = { Text("使用说明") },
            text = {
                Text(
                    "1. 在当前支付宝登录正常时，点击右上角「新建备份」；\n" +
                        "2. 重装或切换版本后，先不要登录，打开本页对备份点击「恢复」；\n" +
                        "3. 恢复完成后再打开支付宝验证登录状态。\n\n" +
                        "备份包包含登录凭据相关文件，仅限本机自用，切勿外传。"
                )
            },
            confirmButton = {
                TextButton(onClick = { showHelp = false }) { Text("知道了") }
            }
        )
    }

    pendingRestore?.let { info ->
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            title = { Text("确认恢复此备份？") },
            text = {
                Text(
                    "文件：${info.file.name}\n" +
                        "时间：${info.backupTimeText}\n" +
                        "版本：${info.alipayVersion}\n" +
                        "数量：${info.fileCount} 个文件（${AlipayAccountBackup.formatBytes(info.totalBytes)}）"
                )
            },
            confirmButton = {
                Button(onClick = {
                    val target = info
                    pendingRestore = null
                    runRestore(target)
                }) { Text("立即恢复") }
            },
            dismissButton = {
                TextButton(onClick = { pendingRestore = null }) { Text("取消") }
            }
        )
    }

    pendingDelete?.let { info ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除备份") },
            text = { Text("确定删除 ${info.file.name}？此操作不可撤销。") },
            confirmButton = {
                TextButton(onClick = {
                    val target = info
                    pendingDelete = null
                    GlobalThreadPools.execute {
                        AlipayAccountBackup.deleteBackup(target.file)
                        mainHandler.post { refreshList() }
                    }
                }) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun BackupStatusCard(
    busy: Boolean,
    cancelling: Boolean,
    isError: Boolean,
    title: String,
    detail: String,
    progressFraction: Float?,
    elapsedSeconds: Int,
    canCancel: Boolean,
    onCancel: () -> Unit,
    onDismiss: () -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "backupPulse")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.55f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseAlpha"
    )
    val animatedProgress by animateFloatAsState(
        targetValue = progressFraction ?: 0f,
        animationSpec = tween(durationMillis = 300),
        label = "backupProgress"
    )
    val containerColor = when {
        busy -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
        isError -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.8f)
        else -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.75f)
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when {
                    busy -> CircularProgressIndicator(
                        modifier = Modifier
                            .size(20.dp)
                            .alpha(pulseAlpha),
                        strokeWidth = 2.4.dp
                    )
                    isError -> Icon(
                        imageVector = Icons.Default.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(20.dp)
                    )
                    else -> Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (busy && elapsedSeconds > 0) {
                        Text(
                            text = "已耗时 ${elapsedSeconds}s",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (busy && canCancel) {
                    TextButton(
                        onClick = onCancel,
                        enabled = !cancelling
                    ) {
                        Text(
                            text = if (cancelling) "正在中断..." else "中断取消",
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                } else if (!busy) {
                    IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "关闭提示",
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
            if (detail.isNotEmpty()) {
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (busy) {
                if (progressFraction != null) {
                    LinearProgressIndicator(
                        progress = { animatedProgress },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun BackupDetailCard(
    info: AlipayAccountBackup.BackupInfo,
    busy: Boolean,
    onRestore: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = info.backupTimeText,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = AlipayAccountBackup.formatBytes(info.totalBytes),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Text(
                text = info.file.name,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "支付宝版本：${info.alipayVersion} · 文件数：${info.fileCount}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (info.includedPaths.isNotEmpty()) {
                Text(
                    text = "包含：${info.includedPaths.joinToString("、")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onRestore,
                    enabled = !busy,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text("恢复", modifier = Modifier.padding(start = 4.dp))
                }
                TextButton(
                    onClick = onDelete,
                    enabled = !busy
                ) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.error
                    )
                    Text(
                        "删除",
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(start = 2.dp)
                    )
                }
            }
        }
    }
}
