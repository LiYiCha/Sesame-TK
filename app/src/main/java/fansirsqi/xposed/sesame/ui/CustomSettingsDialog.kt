package fansirsqi.xposed.sesame.ui

import android.content.Context
import androidx.appcompat.app.AlertDialog
import fansirsqi.xposed.sesame.R
import fansirsqi.xposed.sesame.data.Status
import fansirsqi.xposed.sesame.model.CustomSettings
import fansirsqi.xposed.sesame.ui.widget.ListDialog
import fansirsqi.xposed.sesame.util.ToastUtil
import java.lang.reflect.Field

/**
 * 单次运行账号配置的交互弹窗（从 model.CustomSettings 抽离，消除 model → ui 反向依赖）。
 */
object CustomSettingsDialog {
    @JvmStatic
    fun showSingleRunMenu(context: Context, onRefresh: () -> Unit) {
        val (displayNames, userIds) = CustomSettings.getUserDisplayNameList()
        if (userIds.isEmpty()) {
            ToastUtil.showToast(context, "未发现任何用户配置")
            return
        }
        AlertDialog.Builder(context)
            .setTitle("请选择操作目标账号")
            .setItems(displayNames.toTypedArray()) { _, which ->
                val selectedUid = userIds[which]
                val selectedShowName = displayNames[which]
                CustomSettings.load(selectedUid)
                showAccountOps(context, selectedUid, selectedShowName, onRefresh)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showAccountOps(context: Context, uid: String, showName: String, onRefresh: () -> Unit) {
        val isFinished = try {
            Status.hasFlagToday("OnceDaily::Finished")
        } catch (e: Throwable) {
            false
        }
        val statusText = when {
            !CustomSettings.onlyOnceDaily.value -> "单次运行：已关闭"
            CustomSettings.autoHandleOnceDaily.value -> "单次运行：自动模式"
            isFinished -> "单次运行：今日已完成"
            else -> "单次运行：已开启"
        }
        val ops = arrayOf(statusText, "设置黑名单模块", "设置非单次运行的时段")
        AlertDialog.Builder(context)
            .setTitle("账号：$showName")
            .setItems(ops) { _, which ->
                if (which == 0) {
                    val currentOnlyOnce = CustomSettings.onlyOnceDaily.value == true
                    val currentAuto = CustomSettings.autoHandleOnceDaily.value == true
                    if (!currentOnlyOnce) {
                        CustomSettings.onlyOnceDaily.value = true
                        CustomSettings.autoHandleOnceDaily.value = false
                    } else if (!currentAuto) {
                        CustomSettings.autoHandleOnceDaily.value = true
                    } else {
                        CustomSettings.onlyOnceDaily.value = false
                        CustomSettings.autoHandleOnceDaily.value = false
                    }
                    CustomSettings.save(uid)
                    onRefresh()
                    showAccountOps(context, uid, showName, onRefresh)
                } else if (which == 1) {
                    ListDialog.show(context, "黑名单 | $showName", CustomSettings.onlyOnceDailyList)
                    try {
                        val dialogField: Field = ListDialog::class.java.getDeclaredField("listDialog")
                        dialogField.isAccessible = true
                        val dialog = dialogField.get(null) as? AlertDialog
                        dialog?.setOnDismissListener { CustomSettings.save(uid) }
                    } catch (e: Exception) {
                    }
                } else if (which == 2) {
                    val edt = android.widget.EditText(context)
                    edt.setText(CustomSettings.autoHandleOnceDailyTimes.configValue)
                    AlertDialog.Builder(context)
                        .setTitle("设置 ${showName} 非单次运行时段")
                        .setMessage("输入开始时间点(如0600)，多个用逗号隔开。时段为该时间点加\"设置\"中的执行间隔时间")
                        .setView(edt)
                        .setPositiveButton(R.string.ok) { _, _ ->
                            CustomSettings.autoHandleOnceDailyTimes.setConfigValue(edt.text.toString())
                            CustomSettings.save(uid)
                            showAccountOps(context, uid, showName, onRefresh)
                        }
                        .setNegativeButton(R.string.cancel, null)
                        .show()
                }
            }
            .setNegativeButton("返回", null)
            .show()
    }
}
