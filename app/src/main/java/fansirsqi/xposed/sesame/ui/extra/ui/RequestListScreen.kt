package fansirsqi.xposed.sesame.ui.extra.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fansirsqi.xposed.sesame.R
import fansirsqi.xposed.sesame.ui.extra.Callbacks
import fansirsqi.xposed.sesame.ui.extra.RequestItem
import fansirsqi.xposed.sesame.ui.extra.viewmodel.RpcDebugViewModel
import fansirsqi.xposed.sesame.util.ToastUtil

/**
 * 请求列表（抽屉内展示）
 * - 每张卡片独立控制串行/并发与发送锁定，互不阻塞
 * - 双击卡片打开编辑弹窗，卡片底部一键切换串行/并发与展开/收起
 * - 支持顶部「批量」模式，进行多选并发/串行/删除
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RequestListScreen(
    vm: RpcDebugViewModel,
    callbacks: Callbacks,
    onFillToConfig: ((RequestItem) -> Unit)? = null,
    onScheduleItem: ((RequestItem) -> Unit)? = null
) {
    val items by vm.items.collectAsState()
    val sendingIds by vm.sendingIds.collectAsState()
    val context = LocalContext.current

    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }

    fun toggleSelect(id: Int) {
        selectedIds = if (selectedIds.contains(id)) selectedIds - id else selectedIds + id
    }

    if (items.isEmpty()) {
        Text(
            "暂无保存的请求",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp)
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "请求列表",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            TextButton(
                onClick = {
                    selectionMode = !selectionMode
                    if (!selectionMode) selectedIds = emptySet()
                },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text(if (selectionMode) "完成" else "批量")
            }
        }

        if (selectionMode) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val allSelected = selectedIds.size == items.size && items.isNotEmpty()
                    TextButton(
                        onClick = {
                            selectedIds = if (allSelected) emptySet() else items.map { it.id }.toSet()
                        },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                    ) { Text(if (allSelected) "全不选" else "全选", fontSize = 12.sp) }
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        TextButton(
                            onClick = { vm.setItemsConcurrent(selectedIds, true) },
                            enabled = selectedIds.isNotEmpty(),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                        ) { Text("并发", fontSize = 12.sp) }
                        TextButton(
                            onClick = { vm.setItemsConcurrent(selectedIds, false) },
                            enabled = selectedIds.isNotEmpty(),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                        ) { Text("串行", fontSize = 12.sp) }
                        TextButton(
                            onClick = { showBatchDeleteConfirm = true },
                            enabled = selectedIds.isNotEmpty(),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                        ) { Text("删除(${selectedIds.size})", fontSize = 12.sp, color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        }

        items.forEach { item ->
            val itemSending = sendingIds.contains(item.id)
            val isSelected = selectedIds.contains(item.id)
            ElevatedCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        onClick = {
                            if (selectionMode) toggleSelect(item.id)
                        },
                        onDoubleClick = {
                            if (!selectionMode) {
                                callbacks.onEdit(item.id)
                                vm.showEditDialog(item)
                            }
                        }
                    ),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = if (selectionMode) 4.dp else 16.dp, end = 4.dp, top = 12.dp, bottom = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (selectionMode) {
                            Checkbox(
                                checked = isSelected,
                                onCheckedChange = { toggleSelect(item.id) }
                            )
                        }
                        // 标题 + Method
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(4.dp))
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(6.dp),
                                modifier = Modifier.combinedClickable(
                                    onClick = {},
                                    onLongClick = {
                                        if (!selectionMode) {
                                            if (onFillToConfig != null) {
                                                onFillToConfig(item)
                                            } else {
                                                vm.fillFromItem(item)
                                            }
                                            ToastUtil.showToast(context, "已填入")
                                        }
                                    }
                                )
                            ) {
                                Text(
                                    text = item.method,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        // 操作按钮组：发送 + 菜单
                        if (!selectionMode) {
                            var menuExpanded by remember(item.id) { mutableStateOf(false) }
                            Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { callbacks.onSend(item.id) },
                                    enabled = item.allowConcurrent || !itemSending,
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    if (!item.allowConcurrent && itemSending) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    } else {
                                        Icon(
                                            painterResource(R.drawable.ic_post),
                                            "发送",
                                            modifier = Modifier.size(18.dp),
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                                Box {
                                    IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(32.dp)) {
                                        Icon(
                                            imageVector = Icons.Default.MoreVert,
                                            contentDescription = "菜单",
                                            modifier = Modifier.size(18.dp),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = menuExpanded,
                                        onDismissRequest = { menuExpanded = false }
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("填入") },
                                            onClick = {
                                                menuExpanded = false
                                                if (onFillToConfig != null) {
                                                    onFillToConfig(item)
                                                } else {
                                                    vm.fillFromItem(item)
                                                }
                                                ToastUtil.showToast(context, "已填入")
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("编辑") },
                                            onClick = {
                                                menuExpanded = false
                                                callbacks.onEdit(item.id)
                                                vm.showEditDialog(item)
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("复制") },
                                            onClick = {
                                                menuExpanded = false
                                                callbacks.onDuplicate(item.id)
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("定时") },
                                            onClick = {
                                                menuExpanded = false
                                                onScheduleItem?.invoke(item)
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("删除", color = MaterialTheme.colorScheme.error) },
                                            onClick = {
                                                menuExpanded = false
                                                callbacks.onDelete(item.id)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 描述
                    if (item.description.isNotBlank()) {
                        Text(
                            text = item.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    }

                    // 状态条：单卡串行/并发切换 + 提示 + 1键展开/收起
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 12.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Surface(
                                color = if (item.allowConcurrent) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                },
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.clickable { vm.toggleItemConcurrent(item.id) }
                            ) {
                                Text(
                                    text = if (item.allowConcurrent) "并发" else "串行",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (item.allowConcurrent) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                                )
                            }
                            if (!item.allowConcurrent) {
                                Text(
                                    text = "等待响应，点击切换并发",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Text(
                            text = if (item.expanded) "收起 ▲" else "展开 ▼",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clickable { vm.toggleExpand(item.id) }
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                        )
                    }

                    // 展开的 Data
                    AnimatedVisibility(
                        visible = item.expanded,
                        enter = expandVertically(),
                        exit = shrinkVertically()
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            shape = RoundedCornerShape(bottomStart = 12.dp, bottomEnd = 12.dp)
                        ) {
                            Text(
                                text = item.data,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(16.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    if (showBatchDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showBatchDeleteConfirm = false },
            title = { Text("确认删除", fontWeight = FontWeight.Bold) },
            text = { Text("确定删除选中的 ${selectedIds.size} 条请求？") },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.deleteItems(selectedIds)
                        selectedIds = emptySet()
                        selectionMode = false
                        showBatchDeleteConfirm = false
                    }
                ) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showBatchDeleteConfirm = false }) { Text("取消") }
            }
        )
    }
}
