package fansirsqi.xposed.sesame.ui.extra.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fansirsqi.xposed.sesame.hook.rpc.debug.RpcScheduleManager
import fansirsqi.xposed.sesame.hook.scheduler.TaskScheduler
import fansirsqi.xposed.sesame.ui.extra.viewmodel.RpcDebugViewModel
import fansirsqi.xposed.sesame.util.TimeUtil
import fansirsqi.xposed.sesame.util.ToastUtil
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun RpcScheduleDashboardDialog(
    tasks: List<RpcScheduleManager.RpcScheduleTask>,
    canCreateCurrent: Boolean,
    onCreateCurrent: () -> Unit,
    onEditTask: (RpcScheduleManager.RpcScheduleTask) -> Unit,
    onToggleEnabled: (taskId: String, enabled: Boolean) -> Unit,
    onDeleteTask: (taskId: String) -> Unit,
    onClearInactive: () -> Unit,
    onDismiss: () -> Unit
) {
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            nowMillis = System.currentTimeMillis()
            delay(1_000L)
        }
    }

    val isStopped = remember(nowMillis) { TaskScheduler.isStopped() }
    val hasInactive = remember(tasks, nowMillis) {
        tasks.any { !it.enabled || it.triggerTimeMillis <= nowMillis }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.fillMaxWidth().fillMaxHeight(0.85f),
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("定时", fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (hasInactive) {
                        TextButton(
                            onClick = onClearInactive,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) { Text("清理", fontSize = 13.sp) }
                    }
                    if (canCreateCurrent) {
                        TextButton(
                            onClick = onCreateCurrent,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) { Text("新建", fontSize = 13.sp) }
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isStopped) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "全局任务已停止，定时暂不触发",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                if (tasks.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "暂无定时任务",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    tasks.forEach { task ->
                        val isWaiting = task.enabled && task.triggerTimeMillis > nowMillis
                        val isExpired = task.enabled && task.triggerTimeMillis <= nowMillis
                        val statusLabel = when {
                            isWaiting -> "等待中"
                            isExpired || task.lastStatus.contains("过期") -> "已过期"
                            task.lastStatus.isNotBlank() -> "已完成"
                            else -> "已暂停"
                        }
                        val statusColor = when (statusLabel) {
                            "等待中" -> MaterialTheme.colorScheme.primaryContainer
                            "已完成" -> MaterialTheme.colorScheme.tertiaryContainer
                            "已过期" -> MaterialTheme.colorScheme.errorContainer
                            else -> MaterialTheme.colorScheme.surfaceVariant
                        }
                        val statusTextColor = when (statusLabel) {
                            "等待中" -> MaterialTheme.colorScheme.onPrimaryContainer
                            "已完成" -> MaterialTheme.colorScheme.onTertiaryContainer
                            "已过期" -> MaterialTheme.colorScheme.onErrorContainer
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }

                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = task.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Surface(
                                        color = statusColor,
                                        shape = RoundedCornerShape(50)
                                    ) {
                                        Text(
                                            text = statusLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = statusTextColor,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = task.method,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val remainText = if (isWaiting) {
                                    " · ${formatCountdown(task.triggerTimeMillis - nowMillis)}"
                                } else {
                                    ""
                                }
                                Text(
                                    text = "${TimeUtil.getCommonDate(task.triggerTimeMillis)}$remainText",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isWaiting) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                val kwPart = if (task.stopKeyword.isNotBlank()) " · 停发:${task.stopKeyword}" else ""
                                Text(
                                    text = "${task.repeatCount}次 / ${task.intervalMs}ms$kwPart",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (task.lastStatus.isNotBlank()) {
                                    Text(
                                        text = task.lastStatus,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Switch(
                                        checked = task.enabled,
                                        onCheckedChange = { onToggleEnabled(task.id, it) }
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        TextButton(
                                            onClick = { onEditTask(task) },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                        ) { Text("编辑", fontSize = 13.sp) }
                                        TextButton(
                                            onClick = { onDeleteTask(task.id) },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                        ) { Text("删除", fontSize = 13.sp, color = MaterialTheme.colorScheme.error) }
                                    }
                                }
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

private fun formatCountdown(remainMs: Long): String {
    val totalSec = (remainMs / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return String.format(Locale.getDefault(), "%02d:%02d:%02d 后", h, m, s)
}

@Composable
fun RpcScheduleDialog(
    context: Context,
    currentTitle: String,
    currentMethod: String,
    currentData: String,
    editingTask: RpcScheduleManager.RpcScheduleTask? = null,
    tasks: List<RpcScheduleManager.RpcScheduleTask>,
    onAddSchedule: (triggerTimeMillis: Long, repeatCount: Int, intervalMs: Long, stopKeyword: String) -> Unit,
    onUpdateSchedule: ((taskId: String, triggerTimeMillis: Long, repeatCount: Int, intervalMs: Long, stopKeyword: String) -> Unit)? = null,
    onDeleteSchedule: (taskId: String) -> Unit,
    onDismiss: () -> Unit
) {
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault()) }
    var targetMillis by remember(editingTask) {
        mutableStateOf(
            editingTask?.triggerTimeMillis?.takeIf { it > System.currentTimeMillis() }
                ?: (System.currentTimeMillis() + 60_000L)
        )
    }
    var timeInput by remember(editingTask) { mutableStateOf(timeFmt.format(Date(targetMillis))) }
    var repeatInput by remember(editingTask) { mutableStateOf((editingTask?.repeatCount ?: 1).toString()) }
    var intervalInput by remember(editingTask) { mutableStateOf((editingTask?.intervalMs ?: 100L).toString()) }
    var stopKeywordInput by remember(editingTask) { mutableStateOf(editingTask?.stopKeyword ?: "") }

    fun applyQuickTime(millis: Long) {
        targetMillis = millis
        timeInput = timeFmt.format(Date(millis))
    }

    fun parseTodayOrTomorrowMillis(text: String): Long? {
        val parts = text.trim().split(":", ".")
        if (parts.size < 2) return null
        val hour = parts[0].toIntOrNull()?.takeIf { it in 0..23 } ?: return null
        val minute = parts[1].toIntOrNull()?.takeIf { it in 0..59 } ?: return null
        val second = parts.getOrNull(2)?.toIntOrNull()?.takeIf { it in 0..59 } ?: 0
        val ms = parts.getOrNull(3)?.padEnd(3, '0')?.take(3)?.toIntOrNull()?.takeIf { it in 0..999 } ?: 0
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, second)
            set(Calendar.MILLISECOND, ms)
        }
        if (cal.timeInMillis <= System.currentTimeMillis()) {
            cal.add(Calendar.DAY_OF_MONTH, 1)
        }
        return cal.timeInMillis
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (editingTask != null) "编辑定时" else "定时", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "请求：${currentTitle.ifBlank { currentMethod }.ifBlank { "未填写 Method" }}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // 快捷时间选项
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedButton(
                        onClick = { applyQuickTime(System.currentTimeMillis() + 15_000L) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.weight(1f)
                    ) { Text("+15秒", fontSize = 11.sp) }
                    OutlinedButton(
                        onClick = { applyQuickTime(System.currentTimeMillis() + 60_000L) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.weight(1f)
                    ) { Text("+1分", fontSize = 11.sp) }
                    OutlinedButton(
                        onClick = {
                            val cal = Calendar.getInstance().apply {
                                add(Calendar.HOUR_OF_DAY, 1)
                                set(Calendar.MINUTE, 0)
                                set(Calendar.SECOND, 0)
                                set(Calendar.MILLISECOND, 0)
                            }
                            applyQuickTime(cal.timeInMillis)
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.weight(1f)
                    ) { Text("下整点", fontSize = 11.sp) }
                }

                OutlinedTextField(
                    value = timeInput,
                    onValueChange = { timeInput = it },
                    label = { Text("时间 (HH:mm:ss.SSS)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = repeatInput,
                        onValueChange = { repeatInput = it.filter { ch -> ch.isDigit() } },
                        label = { Text("连发次数") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    )
                    OutlinedTextField(
                        value = intervalInput,
                        onValueChange = { intervalInput = it.filter { ch -> ch.isDigit() } },
                        label = { Text("间隔(ms)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    )
                }

                OutlinedTextField(
                    value = stopKeywordInput,
                    onValueChange = { stopKeywordInput = it },
                    label = { Text("停发关键词") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp)
                )

                Button(
                    onClick = {
                        if (currentMethod.isBlank()) {
                            ToastUtil.showToast(context, "请先填写 Method")
                            return@Button
                        }
                        val parsedTime = parseTodayOrTomorrowMillis(timeInput)
                        if (parsedTime == null) {
                            ToastUtil.showToast(context, "时间格式无效，请使用 HH:mm:ss.SSS")
                            return@Button
                        }
                        val repeat = (repeatInput.toIntOrNull() ?: 1).coerceIn(1, 100)
                        val interval = (intervalInput.toLongOrNull() ?: 100L).coerceIn(0L, 10_000L)
                        if (editingTask != null && onUpdateSchedule != null) {
                            onUpdateSchedule(editingTask.id, parsedTime, repeat, interval, stopKeywordInput)
                            ToastUtil.showToast(context, "已更新：${TimeUtil.getCommonDate(parsedTime)}")
                            onDismiss()
                        } else {
                            onAddSchedule(parsedTime, repeat, interval, stopKeywordInput)
                            ToastUtil.showToast(context, "已排期：${TimeUtil.getCommonDate(parsedTime)}")
                            onDismiss()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(if (editingTask != null) "保存" else "添加")
                }

                if (editingTask == null && tasks.isNotEmpty()) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    Text("已排期 (${tasks.size})", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    tasks.forEach { task ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(task.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        "${TimeUtil.getCommonDate(task.triggerTimeMillis)} · ${task.repeatCount}次/${task.intervalMs}ms",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                TextButton(onClick = { onDeleteSchedule(task.id) }) {
                                    Text("删除", color = MaterialTheme.colorScheme.error)
                                }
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

@Composable
fun RpcDiffDialog(
    diffLines: List<RpcDebugViewModel.DiffLine>,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.fillMaxWidth().fillMaxHeight(0.88f),
        title = { Text("响应对比", fontWeight = FontWeight.Bold) },
        text = {
            if (diffLines.isEmpty()) {
                Text("暂无差异或内容为空")
            } else {
                SelectionContainer {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                    ) {
                        diffLines.forEach { line ->
                            val bg = when (line.type) {
                                RpcDebugViewModel.DiffType.ADDED -> Color(0x264CAF50)
                                RpcDebugViewModel.DiffType.REMOVED -> Color(0x26F44336)
                                RpcDebugViewModel.DiffType.SAME -> Color.Transparent
                            }
                            Text(
                                text = "${line.prefix}${line.text}",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(bg)
                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                            )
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
