package fansirsqi.xposed.sesame.ui.extra.ui

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.Surface
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.rememberDrawerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import fansirsqi.xposed.sesame.ui.extra.Callbacks
import fansirsqi.xposed.sesame.entity.RequestItem
import fansirsqi.xposed.sesame.ui.extra.viewmodel.RpcDebugViewModel
import fansirsqi.xposed.sesame.ui.theme.app.SesameTheme
import fansirsqi.xposed.sesame.util.ToastUtil
import kotlinx.coroutines.launch

/**
 * RPC 调试工具（重设计 — 卡片式分区布局）
 *
 * @param vm ViewModel
 * @param callbacks 回调
 */
@Composable
private fun RpcDebugScreen(vm: RpcDebugViewModel, callbacks: Callbacks) {
    val title by vm.title.collectAsState()
    val method by vm.method.collectAsState()
    val data by vm.data.collectAsState()
    val result by vm.result.collectAsState()
    val zoomed by vm.zoomed.collectAsState()
    val defaultConcurrent by vm.defaultConcurrent.collectAsState()
    val previousResult by vm.previousResult.collectAsState()
    val prettyJson by vm.prettyJson.collectAsState()
    val formattedResult by vm.formattedResult.collectAsState()
    val diffLines by vm.diffLines.collectAsState()
    val scheduleTasks by vm.scheduleTasks.collectAsState()
    val editingItem by vm.editingItem.collectAsState()

    val scroll = rememberScrollState()
    var showDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showScheduleDashboard by remember { mutableStateOf(false) }
    var editingScheduleTask by remember { mutableStateOf<fansirsqi.xposed.sesame.hook.rpc.debug.RpcScheduleManager.RpcScheduleTask?>(null) }
    var scheduleTargetItem by remember { mutableStateOf<RequestItem?>(null) }
    var showDiffDialog by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }
    var importResult by remember { mutableStateOf("") }

    // 请求列表收进左侧抽屉，主页面只保留发送、结果与日志
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    androidx.compose.runtime.LaunchedEffect(Unit) {
        vm.refreshSchedules()
    }

    // 抽屉内发送时不自动关闭抽屉，避免连续测试多个请求时反复打开
    val drawerCallbacks = remember(callbacks) {
        object : Callbacks {
            override fun onSend(id: Int) = callbacks.onSend(id)
            override fun onEdit(id: Int) = callbacks.onEdit(id)
            override fun onDelete(id: Int) = callbacks.onDelete(id)
            override fun onDuplicate(id: Int) = callbacks.onDuplicate(id)
            override fun onToggle(id: Int) = callbacks.onToggle(id)
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet {
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 12.dp)
                ) {
                    RequestListScreen(
                        vm = vm,
                        callbacks = drawerCallbacks,
                        onFillToConfig = { item ->
                            vm.fillFromItem(item)
                            scope.launch { drawerState.close() }
                        },
                        onScheduleItem = { item ->
                            vm.refreshSchedules()
                            scheduleTargetItem = item
                        }
                    )
                }
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                // Edge-to-Edge：Activity 已 setDecorFitsSystemWindows(false)，这里自行避让系统栏与键盘
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(12.dp)
                .verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // ========== 页面标题 ==========
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "RPC 调试工具",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    val activeCount = scheduleTasks.count { it.enabled && it.triggerTimeMillis > System.currentTimeMillis() }
                    TextButton(onClick = {
                        vm.refreshSchedules()
                        showScheduleDashboard = true
                    }) {
                        Text(if (activeCount > 0) "定时 ($activeCount)" else "定时")
                    }
                    TextButton(onClick = { showSettingsDialog = true }) {
                        Text("设置")
                    }
                    TextButton(onClick = { scope.launch { drawerState.open() } }) {
                        Text("请求库")
                    }
                }
            }

        // ========== 请求配置卡片 ==========
        ElevatedCard(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("请求配置", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

                OutlinedTextField(
                    value = title,
                    onValueChange = { vm.updateTitle(it) },
                    label = { Text("Title") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp)
                )
                OutlinedTextField(
                    value = method,
                    onValueChange = { vm.updateMethod(it) },
                    label = { Text("Method") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Data (JSON)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
                    TextButton(
                        onClick = { vm.triggerManualUnescape() },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) { Text("去除转义", fontSize = 12.sp) }
                }
                OutlinedTextField(
                    value = data,
                    onValueChange = { vm.updateData(it) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
                    shape = RoundedCornerShape(10.dp)
                )

                // 操作按钮区分主次
                Spacer(Modifier.height(4.dp))
                // 主要操作（第一行）
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { callbacks.onSend(-1) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("测试")
                    }
                    Button(
                        onClick = {
                            val newItem = RequestItem(
                                title = title.ifBlank { "未命名" },
                                method = method,
                                data = data
                            ).apply { allowConcurrent = defaultConcurrent }
                            vm.add(newItem)
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) { Text("保存") }
                }
                // 次要操作（第二行）
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = { showImportDialog = true },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) { Text("导入") }
                }
                // 开关类操作（第三行）
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { callbacks.onToggle(1) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) { Text("抓包日志") }
                    OutlinedButton(
                        onClick = { callbacks.onToggle(2) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) { Text("请求日志") }
                }
            }
        }

        // ========== 执行结果卡片 ==========
        val contextForResult = LocalContext.current
        val displayResult = if (prettyJson) formattedResult else result
        ElevatedCard(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("执行结果", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        TextButton(
                            onClick = { vm.togglePrettyJson() },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                        ) { Text(if (prettyJson) "原文" else "格式化", fontSize = 12.sp) }
                        TextButton(
                            onClick = {
                                if (displayResult.isNotBlank()) {
                                    val cm = contextForResult.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("rpc_result", displayResult))
                                    ToastUtil.showToast(contextForResult, "已复制结果")
                                }
                            },
                            enabled = displayResult.isNotBlank(),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                        ) { Text("复制", fontSize = 12.sp) }
                        TextButton(
                            onClick = {
                                vm.computeDiffAsync()
                                showDiffDialog = true
                            },
                            enabled = previousResult.isNotBlank() && result.isNotBlank(),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                        ) { Text("对比", fontSize = 12.sp) }
                        TextButton(
                            onClick = { showDialog = true },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                        ) { Text("全部", fontSize = 12.sp) }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 100.dp, max = 200.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = displayResult.ifBlank { "等待结果…" },
                        style = if (zoomed) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.bodyMedium,
                        color = if (displayResult.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
        if (showSettingsDialog) {
            AlertDialog(
                onDismissRequest = { showSettingsDialog = false },
                title = { Text("请求设置", fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("新请求默认并发", style = MaterialTheme.typography.bodyLarge)
                            Switch(
                                checked = defaultConcurrent,
                                onCheckedChange = { vm.setDefaultConcurrent(it) }
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { vm.setAllConcurrent(true) },
                                modifier = Modifier.weight(1f)
                            ) { Text("全部并发") }
                            OutlinedButton(
                                onClick = { vm.setAllConcurrent(false) },
                                modifier = Modifier.weight(1f)
                            ) { Text("全部串行") }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showSettingsDialog = false }) { Text("关闭") }
                }
            )
        }
        if (showScheduleDashboard) {
            RpcScheduleDashboardDialog(
                tasks = scheduleTasks,
                canCreateCurrent = method.isNotBlank(),
                onCreateCurrent = {
                    editingScheduleTask = null
                    scheduleTargetItem = RequestItem(title = title.ifBlank { method }, method = method, data = data)
                },
                onEditTask = { task ->
                    editingScheduleTask = task
                    scheduleTargetItem = RequestItem(title = task.title, method = task.method, data = task.data)
                },
                onToggleEnabled = { taskId, enabled ->
                    vm.toggleScheduleEnabled(contextForResult, taskId, enabled)
                },
                onDeleteTask = { taskId ->
                    vm.deleteSchedule(contextForResult, taskId)
                },
                onClearInactive = {
                    vm.clearInactiveSchedules(contextForResult)
                },
                onDismiss = { showScheduleDashboard = false }
            )
        }
        val targetForSchedule = scheduleTargetItem
        if (targetForSchedule != null) {
            RpcScheduleDialog(
                context = contextForResult,
                currentTitle = targetForSchedule.title,
                currentMethod = targetForSchedule.method,
                currentData = targetForSchedule.data,
                editingTask = editingScheduleTask,
                tasks = scheduleTasks,
                onAddSchedule = { triggerMs, repeat, interval, keyword ->
                    vm.addSchedule(
                        contextForResult,
                        targetForSchedule.title,
                        targetForSchedule.method,
                        targetForSchedule.data,
                        triggerMs,
                        repeat,
                        interval,
                        keyword
                    )
                },
                onUpdateSchedule = { taskId, triggerMs, repeat, interval, keyword ->
                    vm.updateSchedule(contextForResult, taskId, triggerMs, repeat, interval, keyword)
                },
                onDeleteSchedule = { taskId ->
                    vm.deleteSchedule(contextForResult, taskId)
                },
                onDismiss = {
                    scheduleTargetItem = null
                    editingScheduleTask = null
                }
            )
        }
        if (showDiffDialog) {
            RpcDiffDialog(
                diffLines = diffLines,
                onDismiss = { showDiffDialog = false }
            )
        }
        if (showDialog) {
            AlertDialog(
                onDismissRequest = { showDialog = false },
                modifier = Modifier.fillMaxWidth().fillMaxHeight(0.9f),
                confirmButton = { TextButton(onClick = { showDialog = false }) { Text("关闭") } },
                title = { Text("查看全部", fontWeight = FontWeight.Bold) },
                text = {
                    Column(
                        modifier = Modifier.fillMaxWidth().fillMaxHeight().verticalScroll(rememberScrollState())
                    ) {
                        SelectionContainer {
                            Text(displayResult.ifBlank { "暂无内容" }, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            )
        }

        // ========== 编辑对话框 ==========
        if (editingItem != null) {
            val context = LocalContext.current
            var editTitle by remember(editingItem) { mutableStateOf(editingItem?.title ?: "") }
            var editDescription by remember(editingItem) { mutableStateOf(editingItem?.description ?: "") }
            var editMethod by remember(editingItem) { mutableStateOf(editingItem?.method ?: "") }
            var editData by remember(editingItem) { mutableStateOf(editingItem?.data ?: "") }
            AlertDialog(
                onDismissRequest = { vm.dismissEditDialog() },
                confirmButton = {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // 复制请求按钮（导出为可导入格式）
                        Button(
                            onClick = {
                                val exportJson = buildString {
                                    append("{")
                                    append("\"title\":\"${editTitle.replace("\"", "\\\"")}\",")
                                    append("\"description\":\"${editDescription.replace("\"", "\\\"")}\",")
                                    append("\"method\":\"${editMethod.replace("\"", "\\\"")}\",")
                                    append("\"data\":\"${editData.replace("\"", "\\\"")}\"")
                                    append("}")
                                }
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("rpc_request", exportJson))
                                ToastUtil.showToast(
                                    context, "已复制请求到剪贴板"
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("复制请求（可导入格式）")
                        }
                        // 保存 + 取消
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TextButton(
                                onClick = { vm.updateEditingItem(editTitle, editDescription, editMethod, editData) },
                                modifier = Modifier.weight(1f)
                            ) { Text("保存") }
                            TextButton(
                                onClick = { vm.dismissEditDialog() },
                                modifier = Modifier.weight(1f)
                            ) { Text("取消") }
                        }
                    }
                },
                title = { Text("编辑请求", fontWeight = FontWeight.Bold) },
                text = {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(value = editTitle, onValueChange = { editTitle = it }, label = { Text("Title") }, shape = RoundedCornerShape(10.dp))
                        OutlinedTextField(value = editDescription, onValueChange = { editDescription = it }, label = { Text("Description") }, shape = RoundedCornerShape(10.dp))
                        OutlinedTextField(value = editMethod, onValueChange = { editMethod = it }, label = { Text("Method") }, shape = RoundedCornerShape(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Data (JSON)", style = MaterialTheme.typography.labelLarge)
                            TextButton(
                                onClick = { editData = vm.unescapeString(editData) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                            ) { Text("去除转义", fontSize = 12.sp) }
                        }
                        OutlinedTextField(
                            value = editData,
                            onValueChange = { editData = it },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp),
                            shape = RoundedCornerShape(10.dp)
                        )
                    }
                }
            )
        }

        // ========== 导入对话框 ==========
        if (showImportDialog) {
            AlertDialog(
                onDismissRequest = {
                    showImportDialog = false
                    importText = ""
                    importResult = ""
                },
                confirmButton = {
                    TextButton(onClick = {
                        val (success, fail) = vm.importFromJson(importText)
                        importResult = "导入成功: $success 个，失败: $fail 个"
                        if (fail == 0) { showImportDialog = false; importText = ""; importResult = "" }
                    }) { Text("导入") }
                },
                dismissButton = {
                    TextButton(onClick = { showImportDialog = false; importText = ""; importResult = "" }) { Text("取消") }
                },
                title = { Text("批量导入请求", fontWeight = FontWeight.Bold) },
                text = {
                    Column(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 200.dp, max = 400.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "支持两种格式：\n1. 新格式：{\"Name\":\"标题\",\"Description\":\"描述\",\"methodName\":\"方法\",\"requestData\":[{}]}\n2. 现有格式：{\"title\":\"标题\",\"method\":\"方法\",\"data\":\"数据\"}\n\n可以粘贴多个 JSON 对象（连续粘贴或用数组包裹）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = importText,
                            onValueChange = { importText = it },
                            label = { Text("JSON 内容") },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 150.dp),
                            maxLines = 10,
                            shape = RoundedCornerShape(10.dp)
                        )
                        if (importResult.isNotEmpty()) {
                            Text(
                                text = importResult,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (importResult.contains("失败: 0")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            )
        }
    }
    }
}

object RpcDebugScreenBinder {
    @SuppressLint("StateFlowValueCalledInComposition")
    @Composable
    fun FullScreenContent(initial: List<RequestItem>, callbacks: Callbacks) {
        SesameTheme {
            Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                val vm: RpcDebugViewModel = viewModel()
                // 只在首次为空时加载初始
                if (vm.items.value.isEmpty()) vm.load(initial)
                RpcDebugScreen(vm, callbacks)
            }
        }
    }

    @JvmStatic
    fun bindFullScreen(composeView: ComposeView, initial: List<RequestItem>, callbacks: Callbacks) {
        composeView.setContent {
            FullScreenContent(initial = initial, callbacks = callbacks)
        }
    }
}