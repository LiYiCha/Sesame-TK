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
 * 搜索栏
 */
@Composable
fun SearchPanel(
    viewModel: LogViewerViewModel,
    uiState: LogViewerViewModel.UiState,
    onDismiss: () -> Unit
) {
    SearchPanelContent(
        searchKeyword = uiState.searchKeyword,
        isRegexSearch = uiState.isRegexSearch,
        isCaseSensitive = uiState.isCaseSensitive,
        currentSearchIndex = uiState.currentSearchIndex,
        totalSearchResults = uiState.searchResults.size,
        onSearchChange = { keyword ->
            viewModel.setSearchKeyword(keyword)
            if (keyword.isNotEmpty()) {
                viewModel.performSearch()
            } else {
                viewModel.clearSearch()
            }
        },
        onToggleRegex = {
            viewModel.toggleRegexSearch()
            if (uiState.searchKeyword.isNotEmpty()) viewModel.performSearch()
        },
        onToggleCase = {
            viewModel.toggleCaseSensitive()
            if (uiState.searchKeyword.isNotEmpty()) viewModel.performSearch()
        },
        onSearchPrev = { viewModel.searchPrev() },
        onSearchNext = { viewModel.searchNext() },
        onClearSearch = { viewModel.clearSearch() },
        onDismiss = onDismiss
    )
}

/**
 * 搜索栏无状态 2 行内容组件
 */
@Composable
fun SearchPanelContent(
    searchKeyword: String,
    isRegexSearch: Boolean,
    isCaseSensitive: Boolean,
    currentSearchIndex: Int,
    totalSearchResults: Int,
    onSearchChange: (String) -> Unit,
    onToggleRegex: () -> Unit,
    onToggleCase: () -> Unit,
    onSearchPrev: () -> Unit,
    onSearchNext: () -> Unit,
    onClearSearch: () -> Unit,
    onDismiss: () -> Unit
) {
    var searchText by remember(searchKeyword) { mutableStateOf(searchKeyword) }
    val primaryColor = MaterialTheme.colorScheme.primary
    val containerColor = MaterialTheme.colorScheme.surfaceColorAtElevation(3.dp)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 3.dp),
        color = containerColor,
        tonalElevation = 3.dp,
        shadowElevation = 2.dp,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            // 第一行：输入框 + 清除 + 关闭
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Rounded.Search,
                    contentDescription = null,
                    tint = primaryColor,
                    modifier = Modifier.size(18.dp)
                )

                Spacer(Modifier.width(8.dp))

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 4.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (searchText.isEmpty()) {
                        Text(
                            "输入搜索关键字 (实时查找)...",
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                        )
                    }
                    BasicTextField(
                        value = searchText,
                        onValueChange = {
                            searchText = it
                            onSearchChange(it)
                        },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        cursorBrush = SolidColor(primaryColor),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (searchText.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            searchText = ""
                            onClearSearch()
                        },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "清除输入",
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(Modifier.height(6.dp))

            // 第二行：控制胶囊 + 匹配导航
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 左侧开关：正则 & 大小写
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(
                        modifier = Modifier.clickable { onToggleRegex() },
                        shape = RoundedCornerShape(6.dp),
                        color = if (isRegexSearch) primaryColor.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                        border = BorderStroke(
                            0.5.dp,
                            if (isRegexSearch) primaryColor.copy(alpha = 0.6f) else Color.Transparent
                        )
                    ) {
                        Text(
                            ".* 正则",
                            fontSize = 11.5.sp,
                            fontWeight = if (isRegexSearch) FontWeight.Bold else FontWeight.Normal,
                            color = if (isRegexSearch) primaryColor else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }

                    Surface(
                        modifier = Modifier.clickable { onToggleCase() },
                        shape = RoundedCornerShape(6.dp),
                        color = if (isCaseSensitive) primaryColor.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                        border = BorderStroke(
                            0.5.dp,
                            if (isCaseSensitive) primaryColor.copy(alpha = 0.6f) else Color.Transparent
                        )
                    ) {
                        Text(
                            "Aa 区分大小写",
                            fontSize = 11.5.sp,
                            fontWeight = if (isCaseSensitive) FontWeight.Bold else FontWeight.Normal,
                            color = if (isCaseSensitive) primaryColor else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }

                // 右侧：匹配结果计数与上一条/下一条
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (totalSearchResults > 0) {
                        Surface(
                            color = primaryColor.copy(alpha = 0.12f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                "${currentSearchIndex + 1}/$totalSearchResults",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = primaryColor,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.5.dp)
                            )
                        }
                    } else if (searchText.isNotEmpty()) {
                        Text("无匹配", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f))
                    }

                    Spacer(Modifier.width(4.dp))

                    IconButton(
                        onClick = onSearchPrev,
                        enabled = totalSearchResults > 0,
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            Icons.Rounded.KeyboardArrowUp,
                            contentDescription = "上一个",
                            modifier = Modifier.size(18.dp),
                            tint = if (totalSearchResults > 0) primaryColor else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
                        )
                    }

                    IconButton(
                        onClick = onSearchNext,
                        enabled = totalSearchResults > 0,
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "下一个",
                            modifier = Modifier.size(18.dp),
                            tint = if (totalSearchResults > 0) primaryColor else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
                        )
                    }
                }
            }
        }
    }
}

/**
 * 筛选面板
 */
@Composable
fun FilterPanel(
    viewModel: LogViewerViewModel,
    uiState: LogViewerViewModel.UiState,
    onDismiss: () -> Unit
) {
    FilterPanelContent(
        filterKeyword = uiState.filterKeyword,
        isCaptureLog = uiState.isCaptureLog,
        showH5 = uiState.showH5,
        showBottom = uiState.showBottom,
        onFilterChange = { viewModel.setFilterKeyword(it) },
        onToggleH5 = { viewModel.toggleShowH5() },
        onToggleBottom = { viewModel.toggleShowBottom() },
        onClearFilter = { viewModel.clearFilter() },
        onDismiss = onDismiss
    )
}

/**
 * 筛选栏无状态 2 行内容组件
 */
@Composable
fun FilterPanelContent(
    filterKeyword: String,
    isCaptureLog: Boolean,
    showH5: Boolean,
    showBottom: Boolean,
    onFilterChange: (String) -> Unit,
    onToggleH5: () -> Unit,
    onToggleBottom: () -> Unit,
    onClearFilter: () -> Unit,
    onDismiss: () -> Unit
) {
    var filterText by remember(filterKeyword) { mutableStateOf(filterKeyword) }
    val filterColor = MaterialTheme.colorScheme.primary
    val containerColor = MaterialTheme.colorScheme.surfaceColorAtElevation(3.dp)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 3.dp),
        color = containerColor,
        tonalElevation = 3.dp,
        shadowElevation = 2.dp,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            // 第一行：关键字过滤输入框 + 清空 + 关闭
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Rounded.FilterList,
                    contentDescription = null,
                    tint = filterColor,
                    modifier = Modifier.size(18.dp)
                )

                Spacer(Modifier.width(8.dp))

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 4.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (filterText.isEmpty()) {
                        Text(
                            "按关键字实时过滤日志行...",
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                        )
                    }
                    BasicTextField(
                        value = filterText,
                        onValueChange = {
                            filterText = it
                            onFilterChange(it)
                        },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        cursorBrush = SolidColor(filterColor),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (filterText.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            filterText = ""
                            onClearFilter()
                        },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "清除关键字",
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(Modifier.height(6.dp))

            // 第二行：抓包分类切换胶囊 & 状态
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isCaptureLog) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Surface(
                            modifier = Modifier.clickable { onToggleH5() },
                            shape = RoundedCornerShape(6.dp),
                            color = if (showH5) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                            border = BorderStroke(0.5.dp, if (showH5) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f) else Color.Transparent)
                        ) {
                            Text(
                                "🌐 H5 容器",
                                fontSize = 11.5.sp,
                                fontWeight = if (showH5) FontWeight.Bold else FontWeight.Normal,
                                color = if (showH5) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }

                        Surface(
                            modifier = Modifier.clickable { onToggleBottom() },
                            shape = RoundedCornerShape(6.dp),
                            color = if (showBottom) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                            border = BorderStroke(0.5.dp, if (showBottom) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f) else Color.Transparent)
                        ) {
                            Text(
                                "⚡ 底层 RPC",
                                fontSize = 11.5.sp,
                                fontWeight = if (showBottom) FontWeight.Bold else FontWeight.Normal,
                                color = if (showBottom) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                } else {
                    Text(
                        if (filterText.isEmpty()) "支持输入任意文本实时过滤" else "已应用过滤",
                        fontSize = 11.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                    )
                }

                if (filterText.isNotEmpty()) {
                    Text(
                        "重置过滤",
                        fontSize = 11.5.sp,
                        color = filterColor,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clickable {
                                filterText = ""
                                onClearFilter()
                            }
                            .padding(4.dp)
                    )
                }
            }
        }
    }
}

/**
 * 状态栏
 */
@Composable
fun StatusBar(
    uiState: LogViewerViewModel.UiState,
    viewModel: LogViewerViewModel,
    onScrollToTop: () -> Unit = {},
    onScrollToBottom: () -> Unit = {}
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        shape = RoundedCornerShape(10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = uiState.statusMessage,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.weight(1f)
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onScrollToTop, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.VerticalAlignTop, "直达顶部", modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                }
                IconButton(onClick = onScrollToBottom, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.VerticalAlignBottom, "直达底部", modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                }

                Spacer(Modifier.width(6.dp))

                Text("自动滚动", style = MaterialTheme.typography.labelSmall)
                Switch(
                    checked = uiState.autoScroll,
                    onCheckedChange = { viewModel.toggleAutoScroll() },
                    modifier = Modifier.height(20.dp).scale(0.75f)
                )
            }
        }
    }
}


/**
 * 搜索高亮状态数据类
 */
@Stable
data class SearchHighlightState(
    val keyword: String,
    val results: List<LogViewerViewModel.SearchResult>,
    val currentIndex: Int
)

/**
 * 单行日志行组件 (提取为独立 Composable 以支持 Compose 跳过机制，防止重复重组)
 */
