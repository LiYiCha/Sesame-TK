package fansirsqi.xposed.sesame.ui.network

import android.annotation.SuppressLint
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.core.net.toUri
import fansirsqi.xposed.sesame.hook.network.capture.RpcTrafficCapture
import fansirsqi.xposed.sesame.ui.extra.activity.RpcDebugActivity
import fansirsqi.xposed.sesame.ui.logviewer.LogViewerComposeActivity
import fansirsqi.xposed.sesame.util.CaptureFilter
import fansirsqi.xposed.sesame.util.Files
import fansirsqi.xposed.sesame.util.ToastUtil

@SuppressLint("MutableCollectionMutableState")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CaptureSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val disabledSources = remember { mutableStateOf(RpcTrafficCapture.getDisabledSources().toMutableSet()) }
    val rules = remember { mutableStateOf(CaptureFilter.getRules()) }
    val showBlacklistDialog = remember { mutableStateOf(false) }
    // 页面内仅暂存选择，退出页面时一次性提交，避免反复切换触发 hook 反复装卸
    val storedMode = remember { mutableStateOf(RpcTrafficCapture.getCaptureMode()) }
    var draftMode by remember { mutableStateOf(storedMode.value) }
    val storedDecrypt = remember { mutableStateOf(RpcTrafficCapture.isContentEncryptEnabled()) }
    var decryptDraft by remember { mutableStateOf(storedDecrypt.value) }
    val modePending = draftMode != storedMode.value
    val decryptPending = decryptDraft != storedDecrypt.value
    val pending = modePending || decryptPending
    // 应用暂存的抓包模式/解密开关（立即生效，不退出页面）
    val commitPending = {
        if (modePending) {
            RpcTrafficCapture.setCaptureMode(draftMode)
            storedMode.value = draftMode
        }
        if (decryptPending) {
            RpcTrafficCapture.setContentEncryptEnabled(decryptDraft)
            storedDecrypt.value = decryptDraft
        }
    }

    // 系统返回与顶部返回共用提交路径
    BackHandler { commitPending(); onBack() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("抓包设置", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                navigationIcon = {
                    IconButton(onClick = { commitPending(); onBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    TextButton(
                        onClick = {
                            commitPending()
                            ToastUtil.showToast(context, "已保存")
                        },
                        enabled = pending
                    ) { Text("保存") }
                }
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                        Text(
                            text = "当前状态",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        val appliedMode = RpcTrafficCapture.getAppliedMode()
                        val running = appliedMode != RpcTrafficCapture.CaptureMode.OFF
                        Text(
                            text = if (running) {
                                "运行中 · ${when (appliedMode) {
                                    RpcTrafficCapture.CaptureMode.RPC_DEBUG -> "RPC 调试"
                                    RpcTrafficCapture.CaptureMode.HTTPS_DEBUG -> "HTTPS 调试"
                                    RpcTrafficCapture.CaptureMode.OFF -> ""
                                }}"
                            } else {
                                "未运行"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (running) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (pending || appliedMode != storedMode.value) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = if (pending) "有未保存的修改" else "应用中",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            item {
                Text(
                    text = "抓包模式",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            listOf(
                Triple(RpcTrafficCapture.CaptureMode.OFF, "关闭", "卸载全部抓包 hook，零回调零开销"),
                Triple(RpcTrafficCapture.CaptureMode.RPC_DEBUG, "RPC 调试", "文本日志：H5 与底层 RPC 的请求/响应"),
                Triple(RpcTrafficCapture.CaptureMode.HTTPS_DEBUG, "HTTPS 调试", "结构化抓包引擎，覆盖 RPC / H5 / HTTP 全通道")
            ).forEach { (mode, title, desc) ->
                item {
                    val selected = draftMode == mode
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { draftMode = mode },
                        colors = CardDefaults.cardColors(
                            containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer
                            else MaterialTheme.colorScheme.surface
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = { draftMode = mode }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = desc,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
            // 抓包范围与加解密是引擎（HTTPS 调试）专属，仅该模式下显示
            if (draftMode == RpcTrafficCapture.CaptureMode.HTTPS_DEBUG) {
                item {
                    Text(
                        text = "抓包范围",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                items(RpcTrafficCapture.TrafficSource.entries.toList()) { source ->
                    val enabled = source.name !in disabledSources.value
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(text = source.title, style = MaterialTheme.typography.bodyMedium)
                            Switch(
                                checked = enabled,
                                onCheckedChange = { checked ->
                                    RpcTrafficCapture.setSourceEnabled(source.name, checked)
                                    val updated = disabledSources.value.toMutableSet()
                                    if (checked) updated.remove(source.name) else updated.add(source.name)
                                    disabledSources.value = updated
                                }
                            )
                        }
                    }
                }
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "解密加密请求",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "解出业务 RPC 明文，事件标记 enc",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = decryptDraft,
                                onCheckedChange = { decryptDraft = it }
                            )
                        }
                    }
                }
            }
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showBlacklistDialog.value = true },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "黑名单过滤",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            val allRules = rules.value
                            val enabledCount = allRules.count { it.enabled }
                            val presetCount = allRules.count { it.source == CaptureFilter.Source.PRESET }
                            val userCount = allRules.count { it.source == CaptureFilter.Source.USER }
                            Text(
                                text = "共 ${allRules.size} 条（启用 $enabledCount 条｜预设 $presetCount｜自定义 $userCount）",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = "管理",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            item {
                Button(
                    onClick = {
                        val intent = Intent(context, LogViewerComposeActivity::class.java).apply {
                            data = ("file://" + Files.getCaptureLogFile().absolutePath).toUri()
                            putExtra("canClear", true)
                            putExtra("nextLine", false)
                            putExtra("showTest", false)
                        }
                        context.startActivity(intent)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("查看抓包日志")
                }
            }
            item {
                OutlinedButton(
                    onClick = {
                        context.startActivity(Intent(context, RpcDebugActivity::class.java))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("模拟请求")
                }
            }
            item {
                Text(
                    text = "抓包日志可查看；黑名单同时作用于两种模式。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    if (showBlacklistDialog.value) {
        CaptureBlacklistManagerDialog(
            rules = rules.value,
            onRulesChanged = { rules.value = CaptureFilter.getRules() },
            onDismiss = { showBlacklistDialog.value = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CaptureBlacklistManagerDialog(
    rules: List<CaptureFilter.CaptureFilterRule>,
    onRulesChanged: () -> Unit,
    onDismiss: () -> Unit
) {
    var selectedCategory by remember { mutableStateOf<CaptureFilter.Category?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var editingRule by remember { mutableStateOf<CaptureFilter.CaptureFilterRule?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    val dateFmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }

    val filteredRules = remember(rules, selectedCategory, searchQuery) {
        val q = searchQuery.trim().lowercase()
        rules.filter { rule ->
            (selectedCategory == null || rule.category == selectedCategory) &&
                (q.isEmpty() ||
                    rule.keyword.lowercase().contains(q) ||
                    rule.title.lowercase().contains(q) ||
                    rule.purpose.lowercase().contains(q))
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("黑名单规则管理", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                TextButton(onClick = { showAddDialog = true }) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(2.dp))
                    Text("新增")
                }
            }
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("搜索关键词 / 名称 / 作用") }
                )
                Spacer(modifier = Modifier.height(6.dp))
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    item {
                        FilterChip(
                            selected = selectedCategory == null,
                            onClick = { selectedCategory = null },
                            label = { Text("全部(${rules.size})") }
                        )
                    }
                    items(CaptureFilter.Category.entries.toList()) { category ->
                        val count = rules.count { it.category == category }
                        FilterChip(
                            selected = selectedCategory == category,
                            onClick = { selectedCategory = if (selectedCategory == category) null else category },
                            label = { Text("${category.title}($count)") }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                if (filteredRules.isEmpty()) {
                    Text(
                        text = if (rules.isEmpty()) "无规则（全部记录不过滤）" else "当前筛选下无匹配规则",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(filteredRules, key = { it.keyword.lowercase() }) { rule ->
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (rule.enabled) {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.22f)
                                    }
                                )
                            ) {
                                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = rule.keyword,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Switch(
                                            checked = rule.enabled,
                                            onCheckedChange = { checked ->
                                                if (CaptureFilter.setRuleEnabled(rule.keyword, checked)) {
                                                    onRulesChanged()
                                                }
                                            }
                                        )
                                    }
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(4.dp),
                                            color = if (rule.source == CaptureFilter.Source.PRESET) {
                                                MaterialTheme.colorScheme.primaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.tertiaryContainer
                                            }
                                        ) {
                                            Text(
                                                text = rule.source.title,
                                                style = MaterialTheme.typography.labelSmall,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                            )
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(4.dp),
                                            color = MaterialTheme.colorScheme.secondaryContainer
                                        ) {
                                            Text(
                                                text = rule.category.title,
                                                style = MaterialTheme.typography.labelSmall,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                            )
                                        }
                                        Text(
                                            text = if (rule.addedAtMs > 0L) dateFmt.format(Date(rule.addedAtMs)) else "默认预设",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (rule.title.isNotEmpty() || rule.purpose.isNotEmpty()) {
                                        Spacer(modifier = Modifier.height(3.dp))
                                        val desc = listOf(rule.title, rule.purpose).filter { it.isNotEmpty() }.joinToString("：")
                                        Text(
                                            text = desc,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End
                                    ) {
                                        IconButton(
                                            onClick = { editingRule = rule },
                                            modifier = Modifier.size(30.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.Edit,
                                                contentDescription = "编辑 ${rule.keyword}",
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                if (CaptureFilter.remove(rule.keyword)) {
                                                    onRulesChanged()
                                                }
                                            },
                                            modifier = Modifier.size(30.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.Close,
                                                contentDescription = "删除 ${rule.keyword}",
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = {
                if (CaptureFilter.resetToDefault()) {
                    onRulesChanged()
                    ToastUtil.makeText("已恢复默认预设", android.widget.Toast.LENGTH_SHORT)
                }
            }) { Text("恢复默认") }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )

    if (showAddDialog) {
        CaptureFilterRuleEditDialog(
            initialRule = null,
            onConfirm = { keyword, category, title, purpose, enabled ->
                if (CaptureFilter.addRule(keyword, category, title, purpose, CaptureFilter.Source.USER, enabled)) {
                    onRulesChanged()
                    showAddDialog = false
                } else {
                    ToastUtil.makeText("关键词不能为空", android.widget.Toast.LENGTH_SHORT)
                }
            },
            onDismiss = { showAddDialog = false }
        )
    }

    editingRule?.let { target ->
        CaptureFilterRuleEditDialog(
            initialRule = target,
            onConfirm = { keyword, category, title, purpose, enabled ->
                if (CaptureFilter.updateRule(target.keyword, keyword, category, title, purpose, enabled)) {
                    onRulesChanged()
                    editingRule = null
                } else {
                    ToastUtil.makeText("更新失败（关键词为空或重复）", android.widget.Toast.LENGTH_SHORT)
                }
            },
            onDismiss = { editingRule = null }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CaptureFilterRuleEditDialog(
    initialRule: CaptureFilter.CaptureFilterRule?,
    onConfirm: (keyword: String, category: CaptureFilter.Category, title: String, purpose: String, enabled: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var keyword by remember { mutableStateOf(initialRule?.keyword.orEmpty()) }
    var category by remember { mutableStateOf(initialRule?.category ?: CaptureFilter.Category.CUSTOM) }
    var title by remember { mutableStateOf(initialRule?.title.orEmpty()) }
    var purpose by remember { mutableStateOf(initialRule?.purpose.orEmpty()) }
    var enabled by remember { mutableStateOf(initialRule?.enabled ?: true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initialRule == null) "新增黑名单规则" else "编辑黑名单规则") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = keyword,
                    onValueChange = { keyword = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("匹配关键词（忽略大小写）") }
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("请求名称（可选）") }
                )
                OutlinedTextField(
                    value = purpose,
                    onValueChange = { purpose = it },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("作用/过滤原因（可选）") }
                )
                Text("规则分类", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(CaptureFilter.Category.entries.toList()) { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(cat.title) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("启用该规则", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(keyword, category, title, purpose, enabled) }) {
                Text("保存")
            }
        }
    )
}
