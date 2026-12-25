package fansirsqi.xposed.sesame.ui.extension

import android.content.Intent
import android.os.Handler
import android.os.Looper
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fansirsqi.xposed.sesame.util.AlipayAccountBackup
import fansirsqi.xposed.sesame.util.GlobalThreadPools
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.ToastUtil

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

    fun sendHostBackupBroadcast(operation: String, zipPath: String? = null) {
        val intent = Intent("com.eg.android.AlipayGphone.sesame.accountBackup").apply {
            putExtra("operation", operation)
            if (zipPath != null) putExtra("zipPath", zipPath)
        }
        appContext.sendBroadcast(intent)
        Log.runtime("AlipayAccountBackup", "已发送免 Root 宿主广播: operation=$operation")
    }

    fun runBackup() {
        if (busy) return
        busy = true
        ToastUtil.showToast(context, "正在备份账号数据...")
        GlobalThreadPools.execute {
            val res = AlipayAccountBackup.backupWithRoot(appContext)
            mainHandler.post {
                busy = false
                if (res.success) {
                    ToastUtil.showToast(context, "备份完成：${res.file?.name.orEmpty()}")
                    refreshList()
                } else if (res.message.contains("未检测到 Root")) {
                    sendHostBackupBroadcast("BACKUP")
                    ToastUtil.showToast(context, "已发送备份指令到支付宝")
                } else {
                    ToastUtil.showToast(context, res.message)
                }
            }
        }
    }

    fun runRestore(info: AlipayAccountBackup.BackupInfo) {
        if (busy) return
        busy = true
        ToastUtil.showToast(context, "正在恢复 ${info.file.name}...")
        GlobalThreadPools.execute {
            val res = AlipayAccountBackup.restoreWithRoot(appContext, info.file)
            mainHandler.post {
                busy = false
                if (res.success) {
                    ToastUtil.showToast(context, "恢复完成，请打开支付宝验证")
                } else if (res.message.contains("未检测到 Root")) {
                    sendHostBackupBroadcast("RESTORE", info.file.absolutePath)
                    ToastUtil.showToast(context, "已发送恢复指令到支付宝")
                } else {
                    ToastUtil.showToast(context, res.message)
                }
            }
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
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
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
                            text = "共 ${backups.size} 份备份",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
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
