package fansirsqi.xposed.sesame.ui.theme.alipay

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import fansirsqi.xposed.sesame.ui.components.FastScrollbar
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fansirsqi.xposed.sesame.hook.theme.ThemeManager
import fansirsqi.xposed.sesame.util.FolderLauncher
import fansirsqi.xposed.sesame.util.ToastUtil

/**
 * 主题中心容器：全部操作收口至顶部菜单（按导入 / 同步导出 / 更多分组），不使用底栏
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlipayThemeScreen(viewModel: AlipayThemeViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsState()
    val detail by viewModel.detail.collectAsState()
    val context = LocalContext.current

    var openedPackId by rememberSaveable { mutableStateOf<String?>(null) }
    var showImportMenu by remember { mutableStateOf(false) }
    var showSyncMenu by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var pendingDeletePackId by rememberSaveable { mutableStateOf<String?>(null) }
    var autoExportEnabled by remember { mutableStateOf(ThemeManager.isAutoExportEnabled()) }

    val onToggleAutoExport: (Boolean) -> Unit = { next ->
        autoExportEnabled = next
        ThemeManager.setAutoExportEnabled(next)
        ToastUtil.showToast(
            context,
            if (next) "已开启自动导出新主题（切换主题后自动去重导出）" else "已关闭自动导出新主题"
        )
    }

    val zipPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let(viewModel::importFromZip)
    }
    val treePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(viewModel::importFromDirectory)
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            val notice = event as? AlipayThemeEvent.Notice ?: return@collect
            ToastUtil.showToast(context, notice.text)
        }
    }

    val inList = openedPackId == null
    val openedPack = state.availablePacks.firstOrNull { it.packId == openedPackId }

    BackHandler(enabled = !inList) { openedPackId = null }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column {
                TopAppBar(
                    title = { Text(if (inList) "主题中心" else "主题详情") },
                    navigationIcon = {
                        IconButton(onClick = { if (inList) onBack() else openedPackId = null }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "返回"
                            )
                        }
                    },
                    actions = {
                        if (inList) {
                            // 1. 导入菜单
                            Box {
                                IconButton(onClick = { showImportMenu = true }) {
                                    Icon(Icons.Default.Add, contentDescription = "导入")
                                }
                                DropdownMenu(
                                    expanded = showImportMenu,
                                    onDismissRequest = { showImportMenu = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("导入 ZIP") },
                                        onClick = {
                                            showImportMenu = false
                                            zipPicker.launch("application/zip")
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("导入目录") },
                                        onClick = {
                                            showImportMenu = false
                                            treePicker.launch(null)
                                        }
                                    )
                                }
                            }

                            // 2. 导出与同步菜单（含自动导出开关）
                            Box {
                                IconButton(onClick = { showSyncMenu = true }) {
                                    Icon(Icons.Default.Sync, contentDescription = "导出与同步")
                                }
                                DropdownMenu(
                                    expanded = showSyncMenu,
                                    onDismissRequest = { showSyncMenu = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text(AlipayThemeOperation.EXPORT.displayName) },
                                        onClick = {
                                            showSyncMenu = false
                                            viewModel.execute(AlipayThemeOperation.EXPORT)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("自动导出新主题") },
                                        trailingIcon = if (autoExportEnabled) {
                                            { Icon(Icons.Default.Check, contentDescription = "已开启") }
                                        } else null,
                                        onClick = {
                                            showSyncMenu = false
                                            onToggleAutoExport(!autoExportEnabled)
                                        }
                                    )
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = { Text(AlipayThemeOperation.UPDATE.displayName) },
                                        onClick = {
                                            showSyncMenu = false
                                            viewModel.execute(AlipayThemeOperation.UPDATE)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(AlipayThemeOperation.NOTIFY.displayName) },
                                        onClick = {
                                            showSyncMenu = false
                                            viewModel.execute(AlipayThemeOperation.NOTIFY)
                                        }
                                    )
                                }
                            }

                            // 3. 更多工具菜单
                            Box {
                                IconButton(onClick = { showMoreMenu = true }) {
                                    Icon(Icons.Default.MoreVert, contentDescription = "更多")
                                }
                                DropdownMenu(
                                    expanded = showMoreMenu,
                                    onDismissRequest = { showMoreMenu = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("刷新列表") },
                                        onClick = {
                                            showMoreMenu = false
                                            viewModel.refresh()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("打开主题目录") },
                                        onClick = {
                                            showMoreMenu = false
                                            FolderLauncher.open(context, viewModel.themesRoot())
                                        }
                                    )
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                AlipayThemeOperation.DELETE.displayName,
                                                color = MaterialTheme.colorScheme.error
                                            )
                                        },
                                        onClick = {
                                            showMoreMenu = false
                                            viewModel.execute(AlipayThemeOperation.DELETE)
                                        }
                                    )
                                }
                            }
                        } else {
                            // 详情页：应用与删除操作放在顶部栏，不再使用底栏
                            TextButton(
                                onClick = { openedPackId?.let(viewModel::applyPack) },
                                enabled = !detail.applying && detail.slots != null
                            ) {
                                if (detail.applying) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Text(if (openedPack?.isSelected == true) "重新应用" else "应用")
                                }
                            }
                            IconButton(onClick = { pendingDeletePackId = openedPackId }) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = "删除",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )
                if (state.isRefreshing) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                }
            }
        }
    ) { padding ->
        AnimatedContent(
            targetState = openedPackId,
            transitionSpec = {
                val forward = targetState != null
                val direction = if (forward) 1 else -1
                (slideInHorizontally(tween(220)) { width -> direction * width } + fadeIn(tween(220)))
                    .togetherWith(
                        slideOutHorizontally(tween(220)) { width -> -direction * width } + fadeOut(tween(220))
                    )
            },
            label = "alipayThemeRoute"
        ) { packId ->
            Box(modifier = Modifier.padding(padding)) {
                if (packId == null) {
                    AlipayThemeList(
                        state = state,
                        peekSlots = viewModel::peekSlots,
                        onOpen = { openedPackId = it }
                    )
                } else {
                    AlipayThemeDetailScreen(packId = packId, viewModel = viewModel)
                }
            }
        }
    }

    pendingDeletePackId?.let { packId ->
        val target = state.availablePacks.firstOrNull { it.packId == packId }
        AlertDialog(
            onDismissRequest = { pendingDeletePackId = null },
            title = { Text("删除主题") },
            text = { Text("「${target?.name ?: packId}」目录内文件将全部移除，不可撤销。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDeletePackId = null
                        openedPackId = null
                        viewModel.deletePack(packId)
                    }
                ) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeletePackId = null }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun AlipayThemeList(
    state: AlipayThemeState,
    peekSlots: (String) -> AlipayThemeSlots?,
    onOpen: (String) -> Unit
) {
    val packs = state.availablePacks

    if (state.isLoading && packs.isEmpty()) {
        LazyColumn(
            contentPadding = PaddingValues(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            items(count = 6, key = { "skeleton_$it" }) { AlipayPackRowSkeleton() }
        }
        return
    }

    if (packs.isEmpty()) {
        LazyColumn(contentPadding = PaddingValues(16.dp)) {
            item { AlipayEmptyState() }
        }
        return
    }

    // 使用中的排首位，其余保持扫描顺序
    val ordered = packs.sortedByDescending { it.isSelected }
    val listState = rememberLazyListState()

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 12.dp, end = 24.dp, top = 4.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            item(key = "section_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "全部主题",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "${ordered.size} 个",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            items(ordered, key = { it.packId }) { pack ->
                AlipayThemePackRow(
                    pack = pack,
                    slots = peekSlots(pack.packId),
                    onClick = { onOpen(pack.packId) }
                )
            }
        }
        FastScrollbar(
            lazyListState = listState,
            totalItems = ordered.size + 1,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(vertical = 8.dp)
        )
    }
}
