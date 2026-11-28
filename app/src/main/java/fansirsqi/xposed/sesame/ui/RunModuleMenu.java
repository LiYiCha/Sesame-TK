package fansirsqi.xposed.sesame.ui;

import android.content.Context;
import android.content.Intent;
import android.text.TextUtils;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import java.util.ArrayList;
import java.util.List;

import fansirsqi.xposed.sesame.data.Config;
import fansirsqi.xposed.sesame.model.Model;
import fansirsqi.xposed.sesame.task.ModelTask;
import fansirsqi.xposed.sesame.util.Log;

/**
 * 「单次运行」入口：选择一个已启用的任务模块，立即运行一次。
 *
 * 只复用 hook 侧的 runChangedModules 广播，不改变模块启用状态，
 * 也不依赖「保存后自动运行」的开关。
 */
public final class RunModuleMenu {

    private RunModuleMenu() {
    }

    /**
     * @param saveAction 存在未保存修改时，用于“保存并运行”的保存动作（由设置页提供）
     */
    public static void show(Context context, String userId, Runnable saveAction) {
        if (context == null) {
            return;
        }
        if (TextUtils.isEmpty(userId)) {
            Toast.makeText(context, "当前用户未初始化", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!Boolean.TRUE.equals(Config.isModify(userId)) || saveAction == null) {
            showPicker(context, userId);
            return;
        }
        new AlertDialog.Builder(context)
                .setTitle("存在未保存的修改")
                .setMessage("单次运行只使用已保存的配置，未保存的开关不会生效。是否先保存再运行？")
                .setPositiveButton("保存并运行", (dialog, which) -> {
                    saveAction.run();
                    if (Boolean.TRUE.equals(Config.isModify(userId))) {
                        Toast.makeText(context, "保存失败，未运行", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    showPicker(context, userId);
                })
                .setNeutralButton("直接运行", (dialog, which) -> {
                    Toast.makeText(context, "将按已保存的配置运行", Toast.LENGTH_SHORT).show();
                    showPicker(context, userId);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static void showPicker(Context context, String userId) {
        List<Model> models = getEnabledTaskModels();
        if (models.isEmpty()) {
            Toast.makeText(context, "暂无已启用的任务模块", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] names = new String[models.size()];
        for (int i = 0; i < models.size(); i++) {
            Model model = models.get(i);
            String name = model.getName();
            names[i] = TextUtils.isEmpty(name) ? model.getClass().getSimpleName() : name;
        }
        new AlertDialog.Builder(context)
                .setTitle("单次运行")
                .setItems(names, (dialog, which) -> dispatch(context, userId, models.get(which)))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static List<Model> getEnabledTaskModels() {
        List<Model> models = new ArrayList<>();
        for (Model model : Model.getModelArray()) {
            if (model instanceof ModelTask && Boolean.TRUE.equals(model.isEnable())) {
                models.add(model);
            }
        }
        return models;
    }

    private static void dispatch(Context context, String userId, Model model) {
        try {
            Intent intent = new Intent("com.eg.android.AlipayGphone.sesame.runChangedModules");
            intent.putExtra("userId", userId);
            intent.putExtra("version", Config.peekApplyVersion());
            intent.putExtra("models", model.getClass().getSimpleName());
            // 手动单次运行：hook 侧遇到正在运行的任务会跳过，不强制重启
            intent.putExtra("manual", true);
            context.sendBroadcast(intent);
            Toast.makeText(context, "已发送：" + model.getName(), Toast.LENGTH_SHORT).show();
        } catch (Throwable th) {
            Log.printStackTrace(th);
            Toast.makeText(context, "发送运行指令失败", Toast.LENGTH_SHORT).show();
        }
    }
}
