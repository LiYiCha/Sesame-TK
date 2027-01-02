package fansirsqi.xposed.sesame.ui

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Forest
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.PauseCircleOutline
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

internal enum class RunControlAction(
    val label: String,
    val subtitle: String,
    val toastMessage: String,
    val icon: ImageVector,
    val destructive: Boolean = false,
    val confirmMessage: String? = null
) {
    RERUN(
        label = "重新运行",
        subtitle = "立即触发一轮主任务调度",
        toastMessage = "已发送重新执行任务请求",
        icon = Icons.Rounded.Refresh
    ),
    CONTINUE(
        label = "继续运行",
        subtitle = "从暂停处原地继续，未运行则启动新一轮",
        toastMessage = "已发送继续执行任务请求",
        icon = Icons.Rounded.PlayCircleOutline
    ),
    PAUSE(
        label = "暂停运行",
        subtitle = "原地挂起在途任务，不中断不报错",
        toastMessage = "已发送暂停任务请求",
        icon = Icons.Rounded.PauseCircleOutline
    ),
    STOP(
        label = "停止并清除",
        subtitle = "中断当前任务并清空队列",
        toastMessage = "已发送停止并清除任务请求",
        icon = Icons.Rounded.StopCircle,
        destructive = true,
        confirmMessage = "将向宿主发送停止信号并清除待执行任务队列，确定继续？"
    ),
    RELOGIN(
        label = "重新登录",
        subtitle = "通知宿主重新刷新登录态",
        toastMessage = "已发送重新登录请求",
        icon = Icons.AutoMirrored.Rounded.Logout,
        destructive = true,
        confirmMessage = "将通知宿主执行重新登录流程，确定继续？"
    ),
    RESTART_MODULE(
        label = "模块重新加载",
        subtitle = "重载模块运行态与任务配置",
        toastMessage = "已发送模块重新加载请求",
        icon = Icons.Rounded.RestartAlt,
        destructive = true,
        confirmMessage = "将通知宿主重新加载模块，当前运行中的任务可能被中断，确定继续？"
    )
}

internal object AdvancedToolsSections {
    const val TREE_QUERIES = "tree_queries"
    const val RUN_CONTROL = "run_control"
    const val RULES_BLACKLIST = "rules_blacklist"
}

private data class TreeQueryItem(
    val type: String,
    val label: String,
    val subtitle: String,
    val icon: ImageVector
)

private val TREE_QUERY_ITEMS = listOf(
    TreeQueryItem("getTreeItems", "查询未解锁项目", "输出可保护项目列表到调试日志", Icons.Rounded.Forest),
    TreeQueryItem("getNewTreeItems", "查询树苗上新", "检查近期新上架树苗项目", Icons.Rounded.NewReleases),
    TreeQueryItem("queryAreaTrees", "查询未解锁地区", "查看尚未解锁的种植地区", Icons.Rounded.Map),
    TreeQueryItem("getUnlockTreeItems", "查询树苗余量", "查看各项目剩余可种植数量", Icons.Rounded.Inventory2)
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AdvancedToolsScreen(
    title: String,
    lastActionElapsedMs: Long,
    cooldownDurationMs: Long,
    expandedStates: Map<String, Boolean>,
    onToggleSection: (String) -> Unit,
    onBack: () -> Unit,
    onQueryTree: (String) -> Unit,
    onRunAction: (RunControlAction) -> Unit,
    onOpenBlacklist: () -> Unit
) {
    var pendingConfirm by remember { mutableStateOf<RunControlAction?>(null) }
    var cooldownSec by remember { mutableIntStateOf(0) }

    LaunchedEffect(lastActionElapsedMs, cooldownDurationMs) {
        if (lastActionElapsedMs <= 0L) {
            cooldownSec = 0
            return@LaunchedEffect
        }
        while (true) {
            val remain = cooldownDurationMs - (SystemClock.elapsedRealtime() - lastActionElapsedMs)
            if (remain <= 0L) {
                cooldownSec = 0
                break
            }
            cooldownSec = ((remain + 999L) / 1000L).toInt()
            delay(250L)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.SemiBold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "返回"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = AdvancedToolsSections.TREE_QUERIES) {
                val expanded = expandedStates[AdvancedToolsSections.TREE_QUERIES] ?: true
                SectionGroup(
                    title = "树项目查询",
                    expanded = expanded,
                    onToggle = { onToggleSection(AdvancedToolsSections.TREE_QUERIES) },
                    trailingBadge = if (!expanded) "${TREE_QUERY_ITEMS.size} 项" else null
                ) {
                    TREE_QUERY_ITEMS.forEachIndexed { index, item ->
                        ToolRow(
                            icon = item.icon,
                            title = item.label,
                            subtitle = item.subtitle,
                            onClick = { onQueryTree(item.type) }
                        )
                        if (index < TREE_QUERY_ITEMS.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 56.dp, end = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                            )
                        }
                    }
                }
            }

            item(key = AdvancedToolsSections.RUN_CONTROL) {
                val expanded = expandedStates[AdvancedToolsSections.RUN_CONTROL] ?: true
                val badge = when {
                    cooldownSec > 0 -> "冷却 ${cooldownSec}s"
                    !expanded -> "${RunControlAction.entries.size} 项"
                    else -> null
                }
                SectionGroup(
                    title = "运行控制",
                    expanded = expanded,
                    onToggle = { onToggleSection(AdvancedToolsSections.RUN_CONTROL) },
                    trailingBadge = badge
                ) {
                    RunControlAction.entries.forEachIndexed { index, action ->
                        val tint = if (action.destructive) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                        ToolRow(
                            icon = action.icon,
                            iconTint = tint,
                            title = action.label,
                            titleColor = if (action.destructive) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            subtitle = action.subtitle,
                            enabled = cooldownSec == 0,
                            onClick = {
                                if (action.confirmMessage != null) {
                                    pendingConfirm = action
                                } else {
                                    onRunAction(action)
                                }
                            }
                        )
                        if (index < RunControlAction.entries.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 56.dp, end = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                            )
                        }
                    }
                }
            }

            item(key = AdvancedToolsSections.RULES_BLACKLIST) {
                val expanded = expandedStates[AdvancedToolsSections.RULES_BLACKLIST] ?: true
                SectionGroup(
                    title = "规则与黑名单",
                    expanded = expanded,
                    onToggle = { onToggleSection(AdvancedToolsSections.RULES_BLACKLIST) },
                    trailingBadge = if (!expanded) "1 项" else null
                ) {
                    ToolRow(
                        icon = Icons.Rounded.Block,
                        title = "规则与黑名单管理",
                        subtitle = "查看与管理永久及当日任务黑名单",
                        onClick = onOpenBlacklist
                    )
                }
            }
        }
    }

    pendingConfirm?.let { action ->
        AlertDialog(
            onDismissRequest = { pendingConfirm = null },
            title = { Text(text = action.label, fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    text = action.confirmMessage.orEmpty(),
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingConfirm = null
                        onRunAction(action)
                    },
                    colors = if (action.destructive) {
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        )
                    } else {
                        ButtonDefaults.buttonColors()
                    }
                ) {
                    Text("确认执行")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingConfirm = null }) {
                    Text("取消")
                }
            }
        )
    }
}

@Composable
private fun SectionGroup(
    title: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    trailingBadge: String? = null,
    content: @Composable () -> Unit
) {
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 0f else -90f,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium),
        label = "section_chevron"
    )
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onToggle)
                .padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (trailingBadge != null) {
                    Text(
                        text = trailingBadge,
                        style = MaterialTheme.typography.labelMedium.merge(
                            TextStyle(fontFeatureSettings = "tnum")
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "收起$title" else "展开$title",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .size(20.dp)
                        .graphicsLayer { rotationZ = chevronRotation }
                )
            }
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(
                animationSpec = spring(dampingRatio = 0.85f, stiffness = 420f)
            ) + fadeIn(animationSpec = tween(180)),
            exit = shrinkVertically(
                animationSpec = spring(dampingRatio = 0.85f, stiffness = 420f)
            ) + fadeOut(animationSpec = tween(140))
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    content()
                }
            }
        }
    }
}

@Composable
private fun ToolRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val contentAlpha = if (enabled) 1f else 0.45f
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint.copy(alpha = contentAlpha),
            modifier = Modifier.size(24.dp)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = titleColor.copy(alpha = contentAlpha),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = contentAlpha),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f * contentAlpha),
            modifier = Modifier.size(20.dp)
        )
    }
}
