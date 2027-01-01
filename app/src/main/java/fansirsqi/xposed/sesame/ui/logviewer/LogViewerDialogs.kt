package fansirsqi.xposed.sesame.ui.logviewer

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import fansirsqi.xposed.sesame.util.ToastUtil

/**
 * RPC 抓包结构与解析助手
 */
data class RpcBlock(
    val method: String?,
    val params: String?,
    val data: String?,
    val rawText: String
)

fun findRpcBlockAround(lines: List<String>, clickedIndex: Int): RpcBlock? {
    var start = -1
    // 向上扫描最多 500 行寻找请求起点
    for (i in clickedIndex downTo (clickedIndex - 500).coerceAtLeast(0)) {
        if (lines[i].contains("========================>")) {
            start = i
            break
        }
        if (i < clickedIndex && lines[i].contains("<========================")) {
            break
        }
    }
    if (start == -1) return null

    var end = -1
    // 向下扫描最多 1000 行寻找请求终点
    for (i in clickedIndex until (clickedIndex + 1000).coerceAtMost(lines.size)) {
        if (lines[i].contains("<========================")) {
            end = i
            break
        }
        if (i > clickedIndex && lines[i].contains("========================>")) {
            break
        }
    }
    if (end == -1) return null

    val blockLines = lines.subList(start, end + 1)
    val rawText = blockLines.joinToString("\n")

    var method: String? = null
    val paramsBuilder = StringBuilder()
    val dataBuilder = StringBuilder()
    var currentSection: String? = null

    blockLines.forEach { line ->
        val trimmed = line.trim()
        when {
            trimmed.startsWith("Method:") -> {
                currentSection = null
                method = trimmed.substring("Method:".length).trim()
            }
            trimmed.startsWith("Params:") -> {
                currentSection = "PARAMS"
                paramsBuilder.append(trimmed.substring("Params:".length).trim())
            }
            trimmed.startsWith("Data:") -> {
                currentSection = "DATA"
                dataBuilder.append(trimmed.substring("Data:".length).trim())
            }
            trimmed.startsWith("<========================") || trimmed.startsWith("========================>") -> {
                currentSection = null
            }
            else -> {
                if (currentSection == "PARAMS") {
                    if (paramsBuilder.isNotEmpty()) paramsBuilder.append("\n")
                    paramsBuilder.append(line)
                } else if (currentSection == "DATA") {
                    if (dataBuilder.isNotEmpty()) dataBuilder.append("\n")
                    dataBuilder.append(line)
                }
            }
        }
    }

    val params = if (paramsBuilder.isNotEmpty()) paramsBuilder.toString() else null
    val data = if (dataBuilder.isNotEmpty()) dataBuilder.toString() else null

    return RpcBlock(method, params, data, rawText)
}

@Composable
fun LineDetailDialog(
    viewModel: LogViewerViewModel,
    line: String,
    block: RpcBlock?,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    if (block != null) "RPC 抓包详情" else "日志行详情",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            SelectionContainer {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("长按下方文本可自由选取内容", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (block != null) {
                        if (!block.method.isNullOrEmpty()) {
                            DetailSection("Method", block.method)
                        }
                        if (!block.params.isNullOrEmpty()) {
                            DetailSection("Params", block.params)
                        }
                        if (!block.data.isNullOrEmpty()) {
                            DetailSection("Data (Response)", block.data)
                        }
                    } else {
                        Text(line, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        },
        confirmButton = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val captureEntry = remember(line) { parseCaptureLineForDebug(line) }
                if (block != null) {
                    // 第一行：复制全文与一键填入模拟请求
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                copyToClipboard(context, block.rawText)
                                onDismiss()
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text("复制全文", maxLines = 1, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        }
                        if (!block.method.isNullOrEmpty()) {
                            OutlinedButton(
                                onClick = {
                                    val shortName = block.method.substringAfterLast('.').ifBlank { block.method }
                                    launchRpcDebugWithFill(
                                        context,
                                        "抓包:$shortName",
                                        block.method,
                                        block.params.orEmpty()
                                    )
                                    onDismiss()
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Text("添加请求", maxLines = 1, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                    // 第二行：搜索操作
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (!block.method.isNullOrEmpty()) {
                            TextButton(
                                onClick = {
                                    viewModel.setSearchKeyword(block.method)
                                    viewModel.performSearch()
                                    onDismiss()
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) { Text("搜索 Method", maxLines = 1, style = MaterialTheme.typography.labelMedium) }
                        }
                        if (!block.params.isNullOrEmpty()) {
                            TextButton(
                                onClick = {
                                    val searchKey = if (block.params.length > 50) block.params.take(50) else block.params
                                    viewModel.setSearchKeyword(searchKey)
                                    viewModel.performSearch()
                                    onDismiss()
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) { Text("搜索 Params", maxLines = 1, style = MaterialTheme.typography.labelMedium) }
                        }
                    }
                } else {
                    if (captureEntry != null) {
                        OutlinedButton(
                            onClick = {
                                launchRpcDebugWithFill(context, captureEntry.first, captureEntry.second, captureEntry.third)
                                onDismiss()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) { Text("添加请求", maxLines = 1, style = MaterialTheme.typography.labelMedium) }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(
                            onClick = { copyToClipboard(context, line); onDismiss() },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) { Text("复制整行", maxLines = 1, style = MaterialTheme.typography.labelMedium) }
                        OutlinedButton(
                            onClick = {
                                val searchKey = if (line.length > 50) line.take(50) else line
                                viewModel.setSearchKeyword(searchKey)
                                viewModel.performSearch()
                                onDismiss()
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) { Text("搜索整行", maxLines = 1, style = MaterialTheme.typography.labelMedium) }
                    }
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) { Text("关闭", maxLines = 1, style = MaterialTheme.typography.labelMedium) }
            }
        }
    )
}

@Composable
private fun DetailSection(label: String, content: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(4.dp))
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
            shape = RoundedCornerShape(8.dp)
        ) {
            Text(
                text = content,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.padding(12.dp)
            )
        }
    }
}

private fun copyToClipboard(context: Context, text: String) {
    try {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("copied_text", text))
        ToastUtil.showToast(context, "已复制到剪贴板")
    } catch (e: Exception) {
        // ignore
    }
}

/**
 * 上下一个请求与响应导航浮动组件（点击追踪 + 高亮，无滚动冲突）
 */
@Composable
fun RequestNavigator(
    viewModel: LogViewerViewModel,
    uiState: LogViewerViewModel.UiState,
    lazyListState: LazyListState,
    modifier: Modifier = Modifier
) {
    val boundaryIndices = remember(uiState.displayedLines) {
        viewModel.findBoundaryIndices()
    }

    if (boundaryIndices.isEmpty()) return

    // 纯点击追踪，不与滚动位置联动，避免动画过程中竞争跳回
    var trackedIndex by remember { mutableIntStateOf(0) }
    val coroutineScope = rememberCoroutineScope()

    // 跳转到指定 RPC 条目并高亮（状态同步立即生效，滚动在协程中异步执行）
    fun jumpTo(index: Int) {
        if (index !in boundaryIndices.indices) return
        trackedIndex = index
        val lineIdx = boundaryIndices[index]
        // 状态更新是同步的，下一帧立即应用高亮
        viewModel.updateRpcActiveLine(lineIdx)
        // 滚动检查放到协程里，避免 layoutInfo 调用阻塞状态提交
        coroutineScope.launch {
            val visibleInfo = lazyListState.layoutInfo.visibleItemsInfo
            if (visibleInfo.none { it.index == lineIdx }) {
                lazyListState.scrollToItem(lineIdx)
            }
        }
    }

    // 自动追踪滑动：根据当前页面视野的最顶端日志，寻找距离它最近的 RPC 锚点
    LaunchedEffect(lazyListState.firstVisibleItemIndex, boundaryIndices) {
        if (boundaryIndices.isNotEmpty()) {
            val currentTopIndex = lazyListState.firstVisibleItemIndex
            var bestIndex = 0
            for (i in boundaryIndices.indices) {
                if (boundaryIndices[i] <= currentTopIndex) {
                    bestIndex = i
                } else {
                    break
                }
            }
            if (trackedIndex != bestIndex) {
                trackedIndex = bestIndex
            }
        }
    }

    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    var showOutlineDialog by remember { mutableStateOf(false) }

    Card(
        modifier = modifier
            .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, _, _ ->
                    offsetX += pan.x
                    offsetY += pan.y
                }
            }
            .padding(8.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
        shape = RoundedCornerShape(20.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
        ) {
            IconButton(
                onClick = {
                    val target = if (trackedIndex - 1 < 0) boundaryIndices.size - 1 else trackedIndex - 1
                    jumpTo(target)
                },
                modifier = Modifier.size(36.dp)
            ) {
                Icon(Icons.Default.KeyboardArrowUp, "上一个请求", modifier = Modifier.size(22.dp))
            }

            Text(
                text = "${trackedIndex + 1}/${boundaryIndices.size}",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clickable { showOutlineDialog = true }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                color = MaterialTheme.colorScheme.primary
            )

            IconButton(
                onClick = {
                    val target = if (trackedIndex + 1 >= boundaryIndices.size) 0 else trackedIndex + 1
                    jumpTo(target)
                },
                modifier = Modifier.size(36.dp)
            ) {
                Icon(Icons.Default.KeyboardArrowDown, "下一个请求", modifier = Modifier.size(22.dp))
            }
        }
    }

    if (showOutlineDialog) {
        RequestOutlineDialog(
            boundaryIndices = boundaryIndices,
            displayedLines = uiState.displayedLines,
            lazyListState = lazyListState,
            currentIndex = trackedIndex,
            onDismiss = { showOutlineDialog = false },
            onJumpTo = { index -> jumpTo(index) }
        )
    }
}

@Composable
fun RequestOutlineDialog(
    boundaryIndices: List<Int>,
    displayedLines: List<String>,
    lazyListState: LazyListState,
    currentIndex: Int,
    onDismiss: () -> Unit,
    onJumpTo: ((Int) -> Unit)? = null
) {
    rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("RPC 请求大纲", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        },
        text = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 400.dp)
            ) {
                val dialogLazyListState = rememberLazyListState(
                    initialFirstVisibleItemIndex = (currentIndex - 2).coerceAtLeast(0)
                )
                LazyColumn(
                    state = dialogLazyListState,
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    itemsIndexed(boundaryIndices) { index, lineIndex ->
                        val line = displayedLines.getOrNull(lineIndex) ?: ""
                        var methodName = line
                        for (offset in 0..5) {
                            val targetIdx = lineIndex + offset
                            if (targetIdx < displayedLines.size) {
                                val l = displayedLines[targetIdx].trim()
                                if (l.startsWith("Method:")) {
                                    methodName = l.substring("Method:".length).trim()
                                    break
                                }
                            }
                        }

                        val isCurrent = index == currentIndex
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onJumpTo?.invoke(index)
                                    onDismiss()
                                },
                            colors = CardDefaults.cardColors(
                                containerColor = if (isCurrent)
                                    MaterialTheme.colorScheme.primaryContainer
                                else
                                    MaterialTheme.colorScheme.surface
                            ),
                            border = if (isCurrent)
                                BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                            else
                                BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = "${index + 1}",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isCurrent) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    text = methodName,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 2,
                                    color = if (isCurrent) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}

/**
 * 多选模式悬浮底栏（重设计）
 */
@Composable
fun SelectionActionBar(
    viewModel: LogViewerViewModel,
    uiState: LogViewerViewModel.UiState,
    modifier: Modifier = Modifier
) {
    if (!uiState.isSelectionMode) return
    val context = LocalContext.current

    Surface(
        modifier = modifier
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 4.dp,
        shadowElevation = 6.dp,
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 左侧：已选计数
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = uiState.selectedIndices.size == uiState.displayedLines.size && uiState.displayedLines.isNotEmpty(),
                    onCheckedChange = {
                        if (uiState.selectedIndices.size == uiState.displayedLines.size) viewModel.clearSelection()
                        else viewModel.selectAll()
                    },
                    modifier = Modifier.size(24.dp)
                )
                Text(
                    text = "${uiState.selectedIndices.size}",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }

            // 右侧：操作按钮
            Row(
                horizontalArrangement = Arrangement.spacedBy(1.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = { viewModel.selectAll() },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
                ) { Text("全选", fontSize = 12.sp, maxLines = 1) }
                TextButton(
                    onClick = { viewModel.invertSelection() },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
                ) { Text("反选", fontSize = 12.sp, maxLines = 1) }
                TextButton(
                    onClick = { viewModel.clearSelection() },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
                ) { Text("取消", fontSize = 12.sp, maxLines = 1) }
                FilledTonalButton(
                    onClick = { viewModel.copySelectedLines(context) },
                    enabled = uiState.selectedIndices.isNotEmpty(),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Icon(Icons.Default.ContentCopy, null, modifier = Modifier.size(12.dp))
                    Text("复制", fontSize = 12.sp, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}
