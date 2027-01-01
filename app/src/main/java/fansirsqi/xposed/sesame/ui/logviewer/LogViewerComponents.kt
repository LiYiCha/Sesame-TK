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

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LogLineRow(
    index: Int,
    line: String,
    isSelected: Boolean,
    originalIndex: Int,
    effectiveFontSize: Int,
    isSelectionMode: Boolean,
    searchHighlightState: SearchHighlightState,
    isRpcActive: Boolean = false,
    onLineClick: () -> Unit,
    onLineLongClick: () -> Unit,
    onCheckedChange: (Boolean) -> Unit
) {
    // 超长行截断保护：超过阈值时折叠显示，避免 Compose Text 布局计算卡死主线程
    val MAX_DISPLAY_LENGTH = 2000
    val isLongLine = line.length > MAX_DISPLAY_LENGTH
    var isExpanded by remember(line) { mutableStateOf(false) }
    val displayLine = if (isLongLine && !isExpanded) {
        line.substring(0, MAX_DISPLAY_LENGTH)
    } else {
        line
    }
    // levelColor 只检查行首 200 字符，避免在超长行上做全文 contains
    val colorCheckStr = if (line.length > 200) line.substring(0, 200) else line
    // 根据主题深浅选择对比度合适的颜色
    val isDarkTheme = isSystemInDarkTheme()

    val lineAnnotatedString = remember(displayLine, searchHighlightState) {
        buildAnnotatedString {
            val keyword = searchHighlightState.keyword
            val results = searchHighlightState.results
            val currentIndex = searchHighlightState.currentIndex
            val currentResult = if (currentIndex in results.indices) results[currentIndex] else null

            val lineResults = if (results.isNotEmpty() && keyword.isNotEmpty()) {
                results.filter { it.lineIndex == originalIndex && it.charIndex < displayLine.length }
            } else {
                emptyList()
            }

            val levelColor = when {
                // 错误日志：printStackTrace 输出 "error:" / "Throwable error:" / "Exception error:" 前缀
                colorCheckStr.contains("error:", ignoreCase = true) || 
                colorCheckStr.contains("Throwable error:", ignoreCase = true) || 
                colorCheckStr.contains("Exception error:", ignoreCase = true) -> 
                    if (isDarkTheme) Color(0xFFEF9A9A) else Color(0xFFC62828)
                // RPC 抓包标记行
                colorCheckStr.startsWith("[BOTTOM]", ignoreCase = true) || 
                colorCheckStr.startsWith("[H5]", ignoreCase = true) -> 
                    if (isDarkTheme) Color(0xFF64B5F6) else Color(0xFF1565C0)
                // RPC 结构行
                colorCheckStr.startsWith("Method:", ignoreCase = true) -> 
                    if (isDarkTheme) Color(0xFFA5D6A7) else Color(0xFF2E7D32)
                colorCheckStr.startsWith("Data:", ignoreCase = true) -> 
                    if (isDarkTheme) Color(0xFFCE93D8) else Color(0xFF6A1B9A)
                colorCheckStr.startsWith("Params:", ignoreCase = true) -> 
                    if (isDarkTheme) Color(0xFFFFCC80) else Color(0xFFE65100)
                colorCheckStr.startsWith("TimeStamp:", ignoreCase = true) || 
                colorCheckStr.startsWith("<===") -> 
                    if (isDarkTheme) Color(0xFFB0BEC5) else Color(0xFF546E7A)
                else -> Color.Unspecified
            }

            if (lineResults.isNotEmpty()) {
                var lastCharIndex = 0
                lineResults.sortedBy { it.charIndex }.forEach { result ->
                    val preText = displayLine.substring(lastCharIndex, result.charIndex)
                    if (preText.isNotEmpty()) {
                        if (levelColor != Color.Unspecified) {
                            withStyle(style = SpanStyle(color = levelColor)) {
                                append(preText)
                            }
                        } else {
                            append(preText)
                        }
                    }

                    val isCurrent = currentResult?.let {
                        it.lineIndex == result.lineIndex &&
                                it.charIndex == result.charIndex &&
                                it.length == result.length
                    } == true
                    withStyle(
                        style = SpanStyle(
                            background = if (isCurrent) Color.Yellow else Color(0x4DFFFF00),
                            color = if (isCurrent) Color.Red else Color.Unspecified,
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal
                        )
                    ) {
                        append(displayLine.substring(result.charIndex, result.charIndex + result.length))
                    }
                    lastCharIndex = result.charIndex + result.length
                }

                if (lastCharIndex < displayLine.length) {
                    val postText = displayLine.substring(lastCharIndex)
                    if (levelColor != Color.Unspecified) {
                        withStyle(style = SpanStyle(color = levelColor)) {
                            append(postText)
                        }
                    } else {
                        append(postText)
                    }
                }
            } else {
                if (levelColor != Color.Unspecified) {
                    withStyle(style = SpanStyle(color = levelColor)) {
                        append(displayLine)
                    }
                } else {
                    append(displayLine)
                }
            }

        }
    }

    val rowBgColor = when {
        isSelected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
        isRpcActive -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f)
        else -> Color.Transparent
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBgColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = onLineClick,
                    onLongClick = onLineLongClick
                )
                .padding(vertical = 2.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isSelectionMode) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = onCheckedChange,
                    modifier = Modifier
                        .padding(end = 2.dp)
                        .size(width = 20.dp, height = 0.dp) // 极简占位：强制压缩宽高以缩小边距
                        .wrapContentSize(unbounded = true) // 允许超出边界绘制而不撑高、撑宽父 Row
                        .scale(0.8f)
                )
            }

            Text(
                text = lineAnnotatedString,
                fontFamily = FontFamily.Monospace,
                fontSize = effectiveFontSize.sp,
                lineHeight = (effectiveFontSize + 4).sp,
                color = MaterialTheme.colorScheme.onBackground,
                softWrap = true
            )
        }

        if (isLongLine) {
            Text(
                text = if (isExpanded) "▲ 收起超长内容" else "▼ [已截断 ${line.length - MAX_DISPLAY_LENGTH} 字符，点击仅在此处展开]",
                style = MaterialTheme.typography.labelSmall,
                fontStyle = FontStyle.Italic,
                color = Color(0xFFFFB74D),
                modifier = Modifier
                    .clickable { isExpanded = !isExpanded }
                    .padding(start = 8.dp, top = 2.dp, bottom = 4.dp)
            )
        }
    }
}

internal fun launchRpcDebugWithFill(
    context: android.content.Context,
    title: String,
    method: String,
    data: String
) {
    runCatching {
        val intent = android.content.Intent(context, fansirsqi.xposed.sesame.ui.extra.activity.RpcDebugActivity::class.java).apply {
            flags = android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(fansirsqi.xposed.sesame.ui.extra.activity.RpcDebugActivity.EXTRA_FILL_TITLE, title)
            putExtra(fansirsqi.xposed.sesame.ui.extra.activity.RpcDebugActivity.EXTRA_FILL_METHOD, method)
            putExtra(fansirsqi.xposed.sesame.ui.extra.activity.RpcDebugActivity.EXTRA_FILL_DATA, data)
        }
        context.startActivity(intent)
    }.onFailure {
        fansirsqi.xposed.sesame.util.ToastUtil.showToast(context, "打开模拟请求失败: ${it.message}")
    }
}

internal fun parseCaptureLineForDebug(line: String): Triple<String, String, String>? {
    if (!line.contains("\"schema\":\"rpc-capture\"") || !line.contains("\"phase\":\"REQUEST\"")) {
        return null
    }
    val jsonStart = line.indexOf('{')
    if (jsonStart < 0) return null
    return try {
        val jo = org.json.JSONObject(line.substring(jsonStart))
        if (jo.optString("schema") != "rpc-capture" || jo.optString("phase") != "REQUEST") return null
        val method = jo.optString("method").trim()
        if (method.isEmpty()) return null
        val payload = jo.opt("payload")
        val dataStr = when (payload) {
            null, org.json.JSONObject.NULL -> ""
            is org.json.JSONArray, is org.json.JSONObject -> payload.toString()
            else -> payload.toString()
        }
        val shortName = method.substringAfterLast('.').ifBlank { method }
        Triple("抓包:$shortName", method, dataStr)
    } catch (_: Exception) {
        null
    }
}

/**
 * 日志内容显示（支持双指缩放、快速滚动条、搜索结果自动滚动和多选复制）
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LogContent(
    viewModel: LogViewerViewModel,
    uiState: LogViewerViewModel.UiState,
    lazyListState: LazyListState
) {
    val coroutineScope = rememberCoroutineScope()
    LocalDensity.current

    // 双指缩放状态
    var zoomScale by remember { mutableFloatStateOf(1f) }
    val effectiveFontSize = (uiState.fontSize * zoomScale).roundToInt().coerceIn(6, 36)

    // 行详情弹窗状态
    var activeDetailLine by remember { mutableStateOf<String?>(null) }
    var activeDetailBlock by remember { mutableStateOf<RpcBlock?>(null) }

    // 自动滚动到底部
    LaunchedEffect(uiState.displayedLines.size, uiState.autoScroll, uiState.searchKeyword) {
        if (uiState.autoScroll && uiState.displayedLines.isNotEmpty() && uiState.searchKeyword.isEmpty()) {
            try {
                lazyListState.scrollToItem(uiState.displayedLines.size - 1)
            } catch (e: Exception) {
                // 忽略异常
            }
        }
    }

    // 自动滚动到当前搜索结果
    LaunchedEffect(uiState.currentSearchIndex, uiState.searchResults, uiState.displayedLineIndices) {
        if (uiState.currentSearchIndex >= 0 && uiState.searchResults.isNotEmpty()) {
            val currentResult = uiState.searchResults[uiState.currentSearchIndex]
            val targetLineIndex = currentResult.lineIndex

            // 找到该行在显示列表中的索引
            val displayIndex = uiState.displayedLineIndices.indexOf(targetLineIndex)

            if (displayIndex >= 0) {
                coroutineScope.launch {
                    try {
                        lazyListState.animateScrollToItem(displayIndex)
                    } catch (e: Exception) {
                        // 忽略滚动异常
                    }
                }
            }
        }
    }

    // 缩放结束后持久化字体大小
    LaunchedEffect(zoomScale) {
        if (zoomScale != 1f) {
            delay(500L)
            val newSize = (uiState.fontSize * zoomScale).roundToInt().coerceIn(6, 36)
            if (newSize != uiState.fontSize) {
                viewModel.setFontSize(newSize)
            }
            zoomScale = 1f
        }
    }

    Box(
        modifier = Modifier.fillMaxSize()
    ) {
        LazyColumn(
            state = lazyListState,
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        var prevDistance = 0f
                        do {
                            val event = awaitPointerEvent()
                            if (event.changes.size >= 2) {
                                val p1 = event.changes[0]
                                val p2 = event.changes[1]
                                val curDist = (p1.position - p2.position).getDistance()
                                if (prevDistance > 0f && curDist > 0f) {
                                    val change = curDist / prevDistance
                                    zoomScale = (zoomScale * change).coerceIn(0.5f, 4f)
                                    event.changes.forEach {
                                        if (it.positionChanged()) it.consume()
                                    }
                                }
                                prevDistance = curDist
                            } else {
                                prevDistance = 0f
                            }
                        } while (event.changes.any { it.pressed })
                    }
                }
                .padding(
                    start = 8.dp, 
                    end = 24.dp, 
                    top = 8.dp, 
                    bottom = if (uiState.isSelectionMode) 100.dp else 8.dp
                )
        ) {
            itemsIndexed(
                items = uiState.displayedLines,
                key = { index, _ -> uiState.displayedLineIndices.getOrNull(index) ?: index }
            ) { index, line ->
                val isSelected = index in uiState.selectedIndices
                val originalIndex = uiState.displayedLineIndices.getOrNull(index) ?: index

                val highlightState = remember(uiState.searchKeyword, uiState.searchResults, uiState.currentSearchIndex) {
                    SearchHighlightState(
                        keyword = uiState.searchKeyword,
                        results = uiState.searchResults,
                        currentIndex = uiState.currentSearchIndex
                    )
                }

                // 稳定回调 lambda 从而避免重组（不再将 displayedLines 作为 key，避免全量重组）
                val onLineClick = remember(index, uiState.isSelectionMode) {
                    {
                        if (uiState.isSelectionMode) {
                            viewModel.toggleLineSelection(index)
                        } else {
                            // 延迟到点击时读取最新的 displayedLines，避免闭包捕获导致重组
                            val currentLines = viewModel.uiState.value.displayedLines
                            activeDetailLine = currentLines.getOrNull(index) ?: line
                            activeDetailBlock = viewModel.findRpcBlockForDisplayedLine(index) ?: findRpcBlockAround(currentLines, index)
                        }
                    }
                }

                val onLineLongClick = remember(index, uiState.isSelectionMode, uiState.lastSelectedIndex) {
                    {
                        if (!uiState.isSelectionMode) {
                            viewModel.toggleSelectionMode(true)
                            viewModel.toggleLineSelection(index)
                        } else {
                            val last = uiState.lastSelectedIndex
                            if (last != null) {
                                viewModel.selectRange(last, index)
                            } else {
                                viewModel.toggleLineSelection(index)
                            }
                        }
                    }
                }

                val onCheckedChange = remember(index) {
                    { _: Boolean ->
                        viewModel.toggleLineSelection(index)
                    }
                }

                LogLineRow(
                    index = index,
                    line = line,
                    isSelected = isSelected,
                    originalIndex = originalIndex,
                    effectiveFontSize = effectiveFontSize,
                    isSelectionMode = uiState.isSelectionMode,
                    searchHighlightState = highlightState,
                    isRpcActive = uiState.rpcActiveLineIndex == index,
                    onLineClick = onLineClick,
                    onLineLongClick = onLineLongClick,
                    onCheckedChange = onCheckedChange
                )
            }
        }

        // 快速滚动条
        FastScrollbar(
            lazyListState = lazyListState,
            totalItems = uiState.displayedLines.size,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .padding(vertical = 8.dp, horizontal = 2.dp)
        )
    }

    // 详情对话框
    val detailLine = activeDetailLine
    if (detailLine != null) {
        LineDetailDialog(
            viewModel = viewModel,
            line = detailLine,
            block = activeDetailBlock,
            onDismiss = {
                activeDetailLine = null
                activeDetailBlock = null
            }
        )
    }
}

/**
 * 快速滚动条组件（基于 LazyListState + Custom PointerInput Tracker）
 */
@Composable
fun FastScrollbar(
    lazyListState: LazyListState,
    totalItems: Int,
    modifier: Modifier = Modifier
) {
    if (totalItems <= 0) return
    var trackHeightPx by remember { mutableIntStateOf(0) }

    val firstVisibleIndex = lazyListState.firstVisibleItemIndex
    val layoutInfo = lazyListState.layoutInfo
    val visibleItemsInfo = layoutInfo.visibleItemsInfo
    val visibleItemsCount = visibleItemsInfo.size

    if (visibleItemsCount >= totalItems) return

    // 采用像素级滚动偏移 + 末尾精确判定，解决「页面到底但滑块未到底」的问题
    val scrollFraction = run {
        if (visibleItemsInfo.isEmpty() || totalItems <= 1) return@run 0f

        val lastItem = visibleItemsInfo.last()
        val viewportEnd = layoutInfo.viewportEndOffset

        // 精确判断是否已到底：最后一个可见 item 是列表末尾且底边在视口内
        if (lastItem.index == totalItems - 1 && lastItem.offset + lastItem.size <= viewportEnd) {
            return@run 1f
        }

        val firstItem = visibleItemsInfo.first()
        val itemFraction = if (firstItem.size > 0) {
            (-firstItem.offset).toFloat() / firstItem.size.toFloat()
        } else 0f

        val maxScrollIndex = (totalItems - visibleItemsCount).coerceAtLeast(1)
        val exactIndex = firstVisibleIndex.toFloat() + itemFraction.coerceIn(0f, 1f)
        (exactIndex / maxScrollIndex).coerceIn(0f, 1f)
    }

    var isDragging by remember { mutableStateOf(false) }
    var showScrollbar by remember { mutableStateOf(true) }

    LaunchedEffect(lazyListState.isScrollInProgress, isDragging) {
        if (lazyListState.isScrollInProgress || isDragging) {
            showScrollbar = true
        } else {
            delay(2000L)
            showScrollbar = false
        }
    }

    val alpha by animateFloatAsState(
        targetValue = if (showScrollbar || isDragging) 0.85f else 0f,
        animationSpec = tween(durationMillis = if (showScrollbar || isDragging) 150 else 600),
        label = "scrollbar_alpha"
    )

    val minThumbHeightPx = 40f
    // 放弃使用剧烈波动的 visibleItemsCount，改用相对固定的视野容量（如20行）计算出稳定的滑块大小
    val thumbHeightPx = (trackHeightPx * (20f / totalItems.coerceAtLeast(20))).coerceIn(minThumbHeightPx, maxOf(minThumbHeightPx, trackHeightPx / 2f))
    val maxThumbOffset = (trackHeightPx - thumbHeightPx).coerceAtLeast(0f)

    var localDragOffset by remember { mutableFloatStateOf(0f) }

    val thumbOffset = if (isDragging) {
        localDragOffset.coerceIn(0f, maxThumbOffset)
    } else {
        scrollFraction * maxThumbOffset
    }

    LaunchedEffect(scrollFraction, maxThumbOffset, isDragging) {
        if (!isDragging) {
            localDragOffset = scrollFraction * maxThumbOffset
        }
    }

    val currentTotalItems by rememberUpdatedState(totalItems)
    val currentMaxThumbOffset by rememberUpdatedState(maxThumbOffset)
    val currentThumbHeightPx by rememberUpdatedState(thumbHeightPx)

    // 拖拽目标索引：pointer 事件只更新此值，由单独的 LaunchedEffect 驱动滚动，避免频繁 cancel/launch
    var dragTargetIndex by remember { mutableIntStateOf(-1) }

    // 单个长期协程监听 dragTargetIndex 变化并驱动滚动，不再每帧 cancel/launch
    LaunchedEffect(isDragging) {
        if (!isDragging) return@LaunchedEffect
        var lastScrolledIndex = -1
        while (isDragging) {
            val target = dragTargetIndex
            if (target >= 0 && target != lastScrolledIndex) {
                lastScrolledIndex = target
                lazyListState.scrollToItem(target)
            }
            delay(16L) // ~60fps 帧同步
        }
    }

    Box(
        modifier = modifier
            .width(24.dp)
            .fillMaxHeight()
            .onSizeChanged { trackHeightPx = it.height }
            .alpha(alpha)
            .pointerInput(Unit) {
                awaitEachGesture {
                    try {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        isDragging = true
                        showScrollbar = true

                        val initialY = down.position.y
                        val halfThumb = currentThumbHeightPx / 2
                        var currentY = (initialY - halfThumb).coerceIn(0f, currentMaxThumbOffset)
                        localDragOffset = currentY

                        val fraction = if (currentMaxThumbOffset > 0) currentY / currentMaxThumbOffset else 0f
                        dragTargetIndex = (fraction * (currentTotalItems - 1)).roundToInt().coerceIn(0, currentTotalItems - 1)
                        down.consume()

                        var dragEvent = down
                        while (true) {
                            val event = awaitPointerEvent()
                            val anyPressed = event.changes.any { it.pressed }
                            if (!anyPressed) break

                            val pointerChange = event.changes.firstOrNull { it.id == dragEvent.id } ?: event.changes.first()
                            if (pointerChange.pressed) {
                                if (pointerChange.positionChanged()) {
                                    pointerChange.consume()
                                    val diffY = pointerChange.position.y - dragEvent.position.y
                                    currentY = (currentY + diffY).coerceIn(0f, currentMaxThumbOffset)
                                    localDragOffset = currentY

                                    val currentFraction = if (currentMaxThumbOffset > 0) currentY / currentMaxThumbOffset else 0f
                                    dragTargetIndex = (currentFraction * (currentTotalItems - 1)).roundToInt().coerceIn(0, currentTotalItems - 1)
                                }
                                dragEvent = pointerChange
                            } else {
                                break
                            }
                        }
                    } finally {
                        isDragging = false
                        dragTargetIndex = -1
                    }
                }
            }
    ) {
        // 轨道背景
        Box(
            modifier = Modifier
                .width(3.dp)
                .fillMaxHeight()
                .align(Alignment.Center)
                .background(
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(1.5.dp)
                )
        )

        // 滑块
        val density = LocalDensity.current

        Box(
            modifier = Modifier
                .width(if (isDragging) 8.dp else 4.dp)
                .height(with(density) { thumbHeightPx.toDp() })
                .offset(y = with(density) { thumbOffset.toDp() })
                .align(Alignment.TopCenter)
                .background(
                    color = MaterialTheme.colorScheme.primary.copy(
                        alpha = if (isDragging) 0.95f else 0.6f
                    ),
                    shape = RoundedCornerShape(4.dp)
                )
        )
    }
}


