package fansirsqi.xposed.sesame.ui

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.Window
import android.view.WindowManager
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import fansirsqi.xposed.sesame.R
import fansirsqi.xposed.sesame.data.Config
import fansirsqi.xposed.sesame.model.Model
import fansirsqi.xposed.sesame.model.ModelGroup
import fansirsqi.xposed.sesame.task.ModelTask
import fansirsqi.xposed.sesame.ui.components.FastScrollbar
import fansirsqi.xposed.sesame.ui.theme.app.HolidayTheme
import fansirsqi.xposed.sesame.util.Log

/**
 * 「单次运行」入口：选择一个已启用的任务模块，立即运行一次。
 *
 * 弹窗使用 Compose + 应用主题渲染，浅色、深色与节日主题下均保持一致的观感。
 * 运行本身复用 hook 侧的 runChangedModules 广播，不改变模块启用状态。
 */
object RunModuleMenu {

    /**
     * @param saveAction 存在未保存修改时，用于“保存并运行”的保存动作（由设置页提供）
     */
    @JvmStatic
    fun show(context: Context, userId: String?, saveAction: Runnable?) {
        if (userId.isNullOrEmpty()) {
            toast(context, "当前用户未初始化")
            return
        }
        if (Config.isModify(userId) != true || saveAction == null) {
            showPicker(context, userId)
            return
        }
        try {
            showDialog(context) { dismiss ->
                UnsavedConfirmDialog(
                    onSaveAndRun = {
                        dismiss()
                        saveAction.run()
                        if (Config.isModify(userId) == true) {
                            toast(context, "保存失败，未运行")
                        } else {
                            showPicker(context, userId)
                        }
                    },
                    onRunDirect = {
                        dismiss()
                        toast(context, "将按已保存的配置运行")
                        showPicker(context, userId)
                    },
                    onDismiss = dismiss
                )
            }
        } catch (t: Throwable) {
            Log.printStackTrace(t)
            showNativeConfirm(context, userId, saveAction)
        }
    }

    private fun showPicker(context: Context, userId: String) {
        val models = getEnabledTaskModels()
        if (models.isEmpty()) {
            toast(context, "暂无已启用的任务模块")
            return
        }
        try {
            showDialog(context) { dismiss ->
                ModulePickerDialog(
                    models = models,
                    onSelect = { model ->
                        dismiss()
                        dispatch(context, userId, model)
                    },
                    onRunAll = {
                        dismiss()
                        dispatchAll(context, userId, models)
                    },
                    onDismiss = dismiss
                )
            }
        } catch (t: Throwable) {
            // Compose Dialog 在部分机型/窗口环境下可能拿不到 ViewTree owner，回退原生弹窗
            Log.printStackTrace(t)
            showNativePicker(context, userId, models)
        }
    }

    @JvmStatic
    fun getEnabledTaskModels(): List<Model> {
        val models = ArrayList<Model>()
        for (model in Model.modelArray) {
            if (model is ModelTask && model.isEnable == true) {
                models.add(model)
            }
        }
        models.sortWith(compareBy({ it.group?.ordinal ?: Int.MAX_VALUE }, { it.name ?: "" }))
        return models
    }

    private fun dispatchAll(context: Context, userId: String, models: List<Model>) {
        try {
            val codes = models.map { it.javaClass.simpleName }
            val intent = Intent("com.eg.android.AlipayGphone.sesame.runChangedModules").apply {
                putExtra("userId", userId)
                putExtra("version", Config.peekApplyVersion())
                putExtra("models", codes.joinToString(","))
                putExtra("manual", true)
            }
            context.sendBroadcast(intent)
            toast(context, "已发送：全部 ${models.size} 个模块")
        } catch (t: Throwable) {
            Log.printStackTrace(t)
            toast(context, "发送运行指令失败")
        }
    }

    private fun dispatch(context: Context, userId: String, model: Model) {
        try {
            val intent = Intent("com.eg.android.AlipayGphone.sesame.runChangedModules").apply {
                putExtra("userId", userId)
                putExtra("version", Config.peekApplyVersion())
                putExtra("models", model.javaClass.simpleName)
                // 手动单次运行：hook 侧遇到正在运行的任务会跳过，不强制重启
                putExtra("manual", true)
            }
            context.sendBroadcast(intent)
            toast(context, "已发送：${model.name ?: model.javaClass.simpleName}")
        } catch (t: Throwable) {
            Log.printStackTrace(t)
            toast(context, "发送运行指令失败")
        }
    }

    private fun showDialog(
        context: Context,
        content: @Composable (dismiss: () -> Unit) -> Unit
    ): Dialog {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val composeView = ComposeView(context).apply {
            // Dialog 窗口不在 Activity 的 View 树里，必须手动补 ViewTree owner，
            // 否则 Compose 可能抛 IllegalStateException 导致设置页闪退
            (context as? LifecycleOwner)?.let { setViewTreeLifecycleOwner(it) }
            (context as? SavedStateRegistryOwner)?.let { setViewTreeSavedStateRegistryOwner(it) }
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent {
                RunDialogTheme {
                    content { dialog.dismiss() }
                }
            }
        }
        dialog.setContentView(composeView)
        dialog.setCanceledOnTouchOutside(true)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val metrics = context.resources.displayMetrics
            val maxWidth = (480 * metrics.density).toInt()
            val width = minOf((metrics.widthPixels * 0.92f).toInt(), maxWidth)
            setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.CENTER)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.5f)
        }
        dialog.show()
        return dialog
    }

    /** Compose 弹窗失败时的原生回退：未保存确认 */
    private fun showNativeConfirm(context: Context, userId: String, saveAction: Runnable) {
        val dialog = AlertDialog.Builder(context)
            .setTitle("存在未保存的修改")
            .setMessage("单次运行只使用已保存的配置，未保存的开关不会生效。是否先保存再运行？")
            .setPositiveButton("保存并运行") { _, _ ->
                saveAction.run()
                if (Config.isModify(userId) == true) {
                    toast(context, "保存失败，未运行")
                } else {
                    showPicker(context, userId)
                }
            }
            .setNeutralButton("直接运行") { _, _ ->
                toast(context, "将按已保存的配置运行")
                showPicker(context, userId)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        tintButtons(dialog)
    }

    /** Compose 弹窗失败时的原生回退：模块列表 */
    private fun showNativePicker(context: Context, userId: String, models: List<Model>) {
        val names = models.map { it.name ?: it.javaClass.simpleName }.toTypedArray()
        val dialog = AlertDialog.Builder(context)
            .setTitle("单次运行")
            .setItems(names) { _, which -> dispatch(context, userId, models[which]) }
            .setNeutralButton("全部运行") { _, _ -> dispatchAll(context, userId, models) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        tintButtons(dialog)
    }

    /** 主题 colorPrimary 接近背景色，原生弹窗按钮统一用正文色 */
    private fun tintButtons(dialog: AlertDialog) {
        val color = ContextCompat.getColor(dialog.context, R.color.active_text)
        for (which in intArrayOf(AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE,
                AlertDialog.BUTTON_NEUTRAL)) {
            dialog.getButton(which)?.setTextColor(color)
        }
    }

    private fun toast(context: Context, message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun RunDialogTheme(content: @Composable () -> Unit) {
    HolidayTheme.themeVersion.intValue
    val palette = HolidayTheme.resolvePalette(isSystemInDarkTheme())
    MaterialTheme(colorScheme = palette.toColorScheme(), content = content)
}

@Composable
private fun ModulePickerDialog(
    models: List<Model>,
    onSelect: (Model) -> Unit,
    onRunAll: () -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(query, models) {
        if (query.isBlank()) {
            models
        } else {
            models.filter { (it.name ?: "").contains(query.trim(), ignoreCase = true) }
        }
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 6.dp
    ) {
        Column(Modifier.padding(top = 24.dp, bottom = 12.dp)) {
            Text(
                text = "单次运行",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 24.dp)
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "选择一个模块立即执行，不影响其他任务",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp)
            )
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text("搜索模块") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Default.Close, contentDescription = "清空搜索")
                        }
                    }
                },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp)
            )
            if (filtered.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("没有匹配的模块", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                val listState = rememberLazyListState()
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp)
                ) {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(start = 20.dp, end = 24.dp, top = 4.dp, bottom = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(filtered, key = { it.javaClass.simpleName }) { model ->
                            ModuleCard(model = model, onClick = { onSelect(model) })
                        }
                    }
                    FastScrollbar(
                        lazyListState = listState,
                        totalItems = filtered.size,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(vertical = 4.dp)
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onRunAll) {
                    Text("全部运行")
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) {
                    Text("取消")
                }
            }
        }
    }
}

@Composable
private fun ModuleCard(model: Model, onClick: () -> Unit) {
    val name = model.name ?: model.javaClass.simpleName
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = name.take(1),
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = ModelGroup.getName(model.group?.name ?: "") ?: "其他",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(8.dp))
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .clickable(onClick = onClick)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "运行",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

@Composable
private fun UnsavedConfirmDialog(
    onSaveAndRun: () -> Unit,
    onRunDirect: () -> Unit,
    onDismiss: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 6.dp
    ) {
        Column(Modifier.padding(24.dp)) {
            Text(
                text = "存在未保存的修改",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "单次运行只使用已保存的配置，未保存的开关不会生效。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
            Button(onClick = onSaveAndRun, modifier = Modifier.fillMaxWidth()) {
                Text("保存并运行")
            }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(onClick = onRunDirect, modifier = Modifier.fillMaxWidth()) {
                Text("直接运行")
            }
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) {
                Text("取消")
            }
        }
    }
}
