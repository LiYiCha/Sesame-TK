package fansirsqi.xposed.sesame.ui

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.Window
import android.view.WindowManager
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import fansirsqi.xposed.sesame.R
import fansirsqi.xposed.sesame.ui.components.FastScrollbar
import fansirsqi.xposed.sesame.ui.theme.app.HolidayTheme
import fansirsqi.xposed.sesame.util.ConfigFieldChangeType
import fansirsqi.xposed.sesame.util.ConfigImportDiffResult
import fansirsqi.xposed.sesame.util.ConfigModuleDiff
import fansirsqi.xposed.sesame.util.Files
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.StringUtil
import fansirsqi.xposed.sesame.util.ToastUtil
import java.io.File

/**
 * 设置页配置管理弹窗：可视化导入差异预览、删除二次确认。
 */
object ConfigMenuActions {

    @JvmStatic
    fun showImportDiffDialog(
        context: Context,
        diff: ConfigImportDiffResult,
        onConfirm: Runnable
    ) {
        try {
            val dialog = Dialog(context)
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
            val composeView = ComposeView(context).apply {
                (context as? LifecycleOwner)?.let { setViewTreeLifecycleOwner(it) }
                (context as? SavedStateRegistryOwner)?.let { setViewTreeSavedStateRegistryOwner(it) }
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                setContent {
                    HolidayTheme.themeVersion.intValue
                    val palette = HolidayTheme.resolvePalette(isSystemInDarkTheme())
                    MaterialTheme(colorScheme = palette.toColorScheme()) {
                        ImportDiffDialogContent(
                            diff = diff,
                            onDismiss = { dialog.dismiss() },
                            onConfirm = {
                                dialog.dismiss()
                                onConfirm.run()
                            }
                        )
                    }
                }
            }
            dialog.setContentView(composeView)
            dialog.setCanceledOnTouchOutside(true)
            dialog.window?.apply {
                setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                val metrics = context.resources.displayMetrics
                val maxWidth = (500 * metrics.density).toInt()
                val width = minOf((metrics.widthPixels * 0.92f).toInt(), maxWidth)
                setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT)
                setGravity(Gravity.CENTER)
                addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                setDimAmount(0.5f)
            }
            dialog.show()
        } catch (t: Throwable) {
            Log.printStackTrace(t)
            showNativeImportDiffDialog(context, diff, onConfirm)
        }
    }

    private fun showNativeImportDiffDialog(
        context: Context,
        diff: ConfigImportDiffResult,
        onConfirm: Runnable
    ) {
        val message = buildString {
            append("新增模块 ").append(diff.addedModuleCount).append(" 个")
            append(" · 新增字段 ").append(diff.addedFieldCount).append(" 项")
            append(" · 覆盖字段 ").append(diff.overwrittenFieldCount).append(" 项")
            append(" · 未变化 ").append(diff.unchangedFieldCount).append(" 项\n")
            if (!diff.hasChanges) {
                append("\n文件内容与当前配置一致。")
            } else {
                diff.modules.take(15).forEach { mod ->
                    append("\n[").append(if (mod.isNewModule) "新增模块" else "变更").append("] ")
                        .append(mod.modelName).append(" (").append(mod.fields.size).append(" 项)")
                }
                if (diff.modules.size > 15) {
                    append("\n… 以及其他 ").append(diff.modules.size - 15).append(" 个模块")
                }
            }
        }
        val dialog = AlertDialog.Builder(context)
            .setTitle("导入配置预览")
            .setMessage(message)
            .setPositiveButton(if (diff.hasChanges) "确认导入" else "仍要导入") { _, _ -> onConfirm.run() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        tintNativeButtons(dialog)
    }

    /**
     * 删除配置二次确认弹窗（1/2 说明范围与影响，2/2 最终不可逆确认）。
     */
    @JvmStatic
    fun showDeleteConfirmDialog(activity: Activity, userId: String?, userName: String?) {
        val displayName = if (StringUtil.isEmpty(userName)) "默认配置" else userName!!
        val step1 = AlertDialog.Builder(activity)
            .setTitle("删除配置 (1/2)")
            .setMessage("将删除「$displayName」的本地配置文件，模块开关与参数会恢复默认，不影响支付宝账号本身。")
            .setPositiveButton("继续删除") { _, _ ->
                val step2 = AlertDialog.Builder(activity)
                    .setTitle("最终确认 (2/2)")
                    .setMessage("此操作不可恢复，确定永久删除「$displayName」的配置吗？")
                    .setPositiveButton("确认永久删除") { _, _ ->
                        val target: File = if (userId.isNullOrEmpty()) {
                            Files.getDefaultConfigV2File()
                        } else {
                            Files.getUserConfigDir(userId)
                        }
                        if (Files.delFile(target)) {
                            ToastUtil.makeText(activity, "配置删除成功", Toast.LENGTH_SHORT).show()
                        } else {
                            ToastUtil.makeText(activity, "配置删除失败", Toast.LENGTH_SHORT).show()
                        }
                        activity.finish()
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
                tintNativeButtons(step2, destructivePositive = true)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        tintNativeButtons(step1)
    }

    private fun tintNativeButtons(dialog: AlertDialog, destructivePositive: Boolean = false) {
        val color = ContextCompat.getColor(dialog.context, R.color.active_text)
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(color)
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setTextColor(color)
        if (destructivePositive) {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(Color.parseColor("#D32F2F"))
        } else {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(color)
        }
    }
}

@Composable
private fun ImportDiffDialogContent(
    diff: ConfigImportDiffResult,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val listState = rememberLazyListState()
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 6.dp
    ) {
        Column(modifier = Modifier.padding(top = 20.dp, bottom = 12.dp)) {
            Text(
                text = "导入配置预览",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 20.dp)
            )
            Spacer(modifier = Modifier.height(10.dp))

            // 汇总指标行
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DiffStatChip(
                    label = "新增模块 ${diff.addedModuleCount}",
                    color = MaterialTheme.colorScheme.primary
                )
                DiffStatChip(
                    label = "新增 ${diff.addedFieldCount}",
                    color = MaterialTheme.colorScheme.primary
                )
                DiffStatChip(
                    label = "覆盖 ${diff.overwrittenFieldCount}",
                    color = MaterialTheme.colorScheme.error
                )
                DiffStatChip(
                    label = "未变 ${diff.unchangedFieldCount}",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            if (!diff.hasChanges) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "导入内容与当前配置完全一致，无新增或覆盖项。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                ) {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(start = 20.dp, end = 24.dp, top = 12.dp, bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(diff.modules, key = { it.modelCode }) { moduleDiff ->
                            ModuleDiffSection(moduleDiff)
                        }
                    }
                    FastScrollbar(
                        lazyListState = listState,
                        totalItems = diff.modules.size,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(vertical = 8.dp)
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) {
                    Text("取消")
                }
                Spacer(modifier = Modifier.width(8.dp))
                Button(onClick = onConfirm) {
                    Text(if (diff.hasChanges) "确认导入" else "仍要导入")
                }
            }
        }
    }
}

@Composable
private fun DiffStatChip(
    label: String,
    color: androidx.compose.ui.graphics.Color
) {
    Surface(
        color = color.copy(alpha = 0.12f),
        shape = RoundedCornerShape(8.dp)
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = color,
            maxLines = 1,
            style = TextStyle(fontFeatureSettings = "tnum"),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun ModuleDiffSection(moduleDiff: ConfigModuleDiff) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = moduleDiff.modelName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (moduleDiff.isNewModule) "新增模块 · ${moduleDiff.fields.size}项" else "${moduleDiff.fields.size}项变更",
                    style = MaterialTheme.typography.labelSmall.merge(TextStyle(fontFeatureSettings = "tnum")),
                    color = if (moduleDiff.isNewModule) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            val displayLimit = 12
            moduleDiff.fields.take(displayLimit).forEach { field ->
                val isAdd = field.changeType == ConfigFieldChangeType.ADDED
                val badgeColor = if (isAdd) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top
                ) {
                    Surface(
                        color = badgeColor.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            text = if (isAdd) "新增" else "覆盖",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = badgeColor,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = field.fieldName,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (isAdd) field.newSummary else "${field.oldSummary} → ${field.newSummary}",
                            style = MaterialTheme.typography.labelSmall.merge(TextStyle(fontFeatureSettings = "tnum")),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            if (moduleDiff.fields.size > displayLimit) {
                Text(
                    text = "… 还有 ${moduleDiff.fields.size - displayLimit} 项变更",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
