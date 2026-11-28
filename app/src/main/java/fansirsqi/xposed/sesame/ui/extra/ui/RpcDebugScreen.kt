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
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import fansirsqi.xposed.sesame.ui.extra.RequestItem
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
    val editingItem by vm.editingItem.collectAsState()

    val scroll = rememberScrollState()
    var showDialog by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }
    var importResult by remember { mutableStateOf("") }

    // 请求列表收进左侧抽屉，主页面只保留发送、结果与日志
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    // 抽屉内发送后立即收起，响应的结果与日志直接展示在主页面
    val drawerCallbacks = remember(callbacks, scope) {
        object : Callbacks {
            override fun onSend(id: Int) {
                callbacks.onSend(id)
                scope.launch { drawerState.close() }
            }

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
                    RequestListScreen(vm, drawerCallbacks)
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
                TextButton(onClick = { scope.launch { drawerState.open() } }) {
                    Text("请求库")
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
                    ) { Text("测试") }
                    Button(
                        onClick = {
                            val newItem = RequestItem(title = title.ifBlank { "未命名" }, method = method, data = data)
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
                    TextButton(onClick = { showDialog = true }) { Text("查看全部") }
                }
                Spacer(Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 100.dp, max = 200.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = result.ifBlank { "等待结果…" },
                        style = if (zoomed) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.bodyMedium,
                        color = if (result.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                    )
                }
            }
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
                            Text(result.ifBlank { "暂无内容" }, style = MaterialTheme.typography.bodyMedium)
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
    @JvmStatic
    fun bindFullScreen(composeView: ComposeView, initial: List<RequestItem>, callbacks: Callbacks) {
        composeView.setContent {
            SesameTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    val vm: RpcDebugViewModel = viewModel()
                    // 只在首次为空时加载初始
                    if (vm.items.value.isEmpty()) vm.load(initial)
                    RpcDebugScreen(vm, callbacks)
                }
            }
        }
    }
}