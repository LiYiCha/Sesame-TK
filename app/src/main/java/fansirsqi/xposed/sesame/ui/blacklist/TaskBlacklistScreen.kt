package fansirsqi.xposed.sesame.ui.blacklist

import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fansirsqi.xposed.sesame.ui.components.FastScrollbar
import fansirsqi.xposed.sesame.util.defaultBlacklist
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.TaskBlacklist
import fansirsqi.xposed.sesame.util.ToastUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 黑名单来源类型 */
enum class BlacklistType(val label: String) {
    PERMANENT("永久"),
    DAILY("当日"),
    BUILTIN("内置")
}

/** 单条黑名单记录 */
data class BlacklistEntry(
    val key: String,
    val type: BlacklistType,
    val reason: String,
    val canDelete: Boolean
)

private data class BlacklistSnapshot(
    val entries: List<BlacklistEntry>,
    val reasonCount: Int,
    val reasonLimit: Int
)

private fun loadBlacklistSnapshot(): BlacklistSnapshot {
    return try {
        // 一次性读取并清理原因字典，保证统计条数准确
        val reasonSnapshot = TaskBlacklist.getReasonSnapshot()
        val reasons = reasonSnapshot.reasons
        val permanent = TaskBlacklist.getPermanentList()
        val daily = TaskBlacklist.getDailyList()
        val result = mutableListOf<BlacklistEntry>()

        permanent.sortedBy { it.lowercase() }.forEach { key ->
            result.add(
                BlacklistEntry(
                    key = key,
                    type = BlacklistType.PERMANENT,
                    reason = reasons[key] ?: "自动/手动加入永久黑名单",
                    canDelete = true
                )
            )
        }
        daily.sortedBy { it.lowercase() }.forEach { key ->
            if (permanent.none { it.equals(key, ignoreCase = true) }) {
                result.add(
                    BlacklistEntry(
                        key = key,
                        type = BlacklistType.DAILY,
                        reason = reasons[key] ?: "当日频控超限（次日自动重置）",
                        canDelete = true
                    )
                )
            }
        }
        defaultBlacklist.sortedBy { it.lowercase() }.forEach { key ->
            if (result.none { it.key.equals(key, ignoreCase = true) }) {
                result.add(
                    BlacklistEntry(
                        key = key,
                        type = BlacklistType.BUILTIN,
                        reason = "官方风控 / 无法通过 RPC 完成的任务",
                        canDelete = false
                    )
                )
            }
        }
        BlacklistSnapshot(
            entries = result,
            reasonCount = reasonSnapshot.count,
            reasonLimit = reasonSnapshot.limit
        )
    } catch (e: Exception) {
        Log.error("TaskBlacklistScreen", "加载黑名单失败: ${e.message}")
        BlacklistSnapshot(emptyList(), 0, TaskBlacklist.getReasonLimit())
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskBlacklistScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var entries by remember { mutableStateOf<List<BlacklistEntry>>(emptyList()) }
    var reasonCount by remember { mutableStateOf(0) }
    var reasonLimit by remember { mutableStateOf(TaskBlacklist.getReasonLimit()) }
    var loading by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf<BlacklistType?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }
    var showLimitDialog by remember { mutableStateOf(false) }

    fun refresh() {
        scope.launch {
            val snapshot = withContext(Dispatchers.IO) { loadBlacklistSnapshot() }
            entries = snapshot.entries
            reasonCount = snapshot.reasonCount
            reasonLimit = snapshot.reasonLimit
            loading = false
        }
    }

    LaunchedEffect(Unit) { refresh() }

    fun removeEntry(entry: BlacklistEntry) {
        scope.launch {
            withContext(Dispatchers.IO) { TaskBlacklist.removeFromBlacklist(entry.key, entry.key) }
            ToastUtil.makeText(context, "已移出黑名单：${entry.key}", Toast.LENGTH_SHORT)
            refresh()
        }
    }

    val filtered = remember(entries, query, selectedType) {
        val keyword = query.trim()
        entries.filter { entry ->
            (selectedType == null || entry.type == selectedType) &&
                (keyword.isEmpty() ||
                    entry.key.contains(keyword, ignoreCase = true) ||
                    entry.reason.contains(keyword, ignoreCase = true) ||
                    entry.type.label.contains(keyword))
        }
    }

    val permanentCount = entries.count { it.type == BlacklistType.PERMANENT }
    val dailyCount = entries.count { it.type == BlacklistType.DAILY }
    val builtinCount = entries.count { it.type == BlacklistType.BUILTIN }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("规则与黑名单", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = { showAddDialog = true }) {
                        Icon(Icons.Filled.Add, contentDescription = "手动添加")
                    }
                    IconButton(onClick = { showClearDialog = true }) {
                        Icon(Icons.Outlined.DeleteSweep, contentDescription = "清空用户黑名单")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            SummaryCard(
                total = entries.size,
                permanent = permanentCount,
                daily = dailyCount,
                builtin = builtinCount,
                reasonCount = reasonCount,
                reasonLimit = reasonLimit,
                onEditLimit = { showLimitDialog = true }
            )

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                placeholder = { Text("搜索任务名称、ID 或原因") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Filled.Close, contentDescription = "清空搜索")
                        }
                    }
                },
                singleLine = true
            )

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedType == null,
                    onClick = { selectedType = null },
                    label = { Text("全部 ${entries.size}") }
                )
                BlacklistType.entries.forEach { type ->
                    FilterChip(
                        selected = selectedType == type,
                        onClick = { selectedType = if (selectedType == type) null else type },
                        label = { Text("${type.label} ${entries.count { it.type == type }}") }
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            when {
                loading -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }

                filtered.isEmpty() -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = if (query.isBlank() && selectedType == null) "暂无黑名单记录" else "没有匹配的记录",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "自动拦截的任务会在这里显示",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                else -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 24.dp, top = 8.dp, bottom = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(filtered, key = { it.key }) { entry ->
                            BlacklistRow(entry = entry, onRemove = { removeEntry(entry) })
                        }
                    }
                    FastScrollbar(
                        lazyListState = listState,
                        totalItems = filtered.size,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(vertical = 8.dp)
                    )
                }
            }

            Text(
                text = "内置规则来自官方风控或无法通过 RPC 完成的任务，不可移除；当日规则次日自动重置。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            )
        }
    }

    if (showAddDialog) {
        AddBlacklistDialog(
            onDismiss = { showAddDialog = false },
            onConfirm = { text ->
                showAddDialog = false
                scope.launch {
                    withContext(Dispatchers.IO) { TaskBlacklist.addToBlacklist(text, text) }
                    ToastUtil.makeText(context, "已加入黑名单：$text", Toast.LENGTH_SHORT)
                    refresh()
                }
            }
        )
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("清空用户黑名单") },
            text = {
                Text("将清空全部永久与当日黑名单，内置规则不受影响。被拦截的任务会在下次运行时重新尝试。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearDialog = false
                        scope.launch {
                            withContext(Dispatchers.IO) { TaskBlacklist.clearBlacklist() }
                            ToastUtil.makeText(context, "已清空用户任务黑名单", Toast.LENGTH_SHORT)
                            refresh()
                        }
                    }
                ) {
                    Text("确认清空", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) { Text("取消") }
            }
        )
    }

    if (showLimitDialog) {
        ReasonLimitDialog(
            current = reasonLimit,
            onDismiss = { showLimitDialog = false },
            onConfirm = { limit ->
                showLimitDialog = false
                scope.launch {
                    withContext(Dispatchers.IO) { TaskBlacklist.setReasonLimit(limit) }
                    ToastUtil.makeText(context, "已保存：最多保留 $limit 条原因", Toast.LENGTH_SHORT)
                    refresh()
                }
            }
        )
    }
}

@Composable
private fun SummaryCard(
    total: Int,
    permanent: Int,
    daily: Int,
    builtin: Int,
    reasonCount: Int,
    reasonLimit: Int,
    onEditLimit: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "共 $total 条规则",
                        style = MaterialTheme.typography.titleMedium.merge(
                            TextStyle(fontFeatureSettings = "tnum")
                        ),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "永久 $permanent · 当日 $daily · 内置 $builtin",
                        style = MaterialTheme.typography.bodySmall.merge(
                            TextStyle(fontFeatureSettings = "tnum")
                        ),
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f)
                    )
                }
                TextButton(onClick = onEditLimit) {
                    Text(
                        text = "上限设置",
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "原因记录 $reasonCount 条 · 最多保留 $reasonLimit 条",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f)
            )
        }
    }
}

@Composable
private fun ReasonLimitDialog(
    current: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    var input by remember { mutableStateOf(current.toString()) }
    val parsed = input.trim().toIntOrNull()
    val valid = parsed != null &&
        parsed in TaskBlacklist.MIN_REASON_LIMIT..TaskBlacklist.MAX_REASON_LIMIT
    val maxDigits = TaskBlacklist.MAX_REASON_LIMIT.toString().length

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("原因记录上限") },
        text = {
            Column {
                Text(
                    text = "超出上限时按时间丢弃最旧记录，同时会清理已不在黑名单中的孤儿原因。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = input,
                    onValueChange = { value ->
                        if (value.length <= maxDigits && value.all { it.isDigit() }) input = value
                    },
                    singleLine = true,
                    label = { Text("最多保留条数") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = input.isNotEmpty() && !valid,
                    supportingText = {
                        Text("范围 ${TaskBlacklist.MIN_REASON_LIMIT}–${TaskBlacklist.MAX_REASON_LIMIT}")
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = { parsed?.let(onConfirm) }
            ) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun BlacklistRow(entry: BlacklistEntry, onRemove: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TypeBadge(entry.type)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = entry.key,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "原因：${entry.reason}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (entry.canDelete) {
                IconButton(onClick = onRemove) {
                    Icon(
                        imageVector = Icons.Outlined.Delete,
                        contentDescription = "移除 ${entry.key}",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            } else {
                Icon(
                    imageVector = Icons.Outlined.Lock,
                    contentDescription = "内置规则不可移除",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(18.dp)
                        .padding(end = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun TypeBadge(type: BlacklistType) {
    val color = when (type) {
        BlacklistType.PERMANENT -> MaterialTheme.colorScheme.error
        BlacklistType.DAILY -> MaterialTheme.colorScheme.secondary
        BlacklistType.BUILTIN -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        color = color.copy(alpha = 0.14f),
        shape = RoundedCornerShape(6.dp)
    ) {
        Text(
            text = type.label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = color,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun AddBlacklistDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var input by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("手动添加黑名单") },
        text = {
            Column {
                Text(
                    text = "输入任务名称或任务 ID（至少 2 个字符），命中后该任务将被跳过。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    singleLine = true,
                    label = { Text("任务名称或 ID") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = input.trim().length >= 2,
                onClick = { onConfirm(input.trim()) }
            ) { Text("添加") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
