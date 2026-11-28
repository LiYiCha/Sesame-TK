package fansirsqi.xposed.sesame.ui;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import fansirsqi.xposed.sesame.model.Model;
import fansirsqi.xposed.sesame.task.ModelTask;

/**
 * 「运行修改的模块」待运行集合（设置页进程内持久化，按用户区分）。
 *
 * 保存（关闭「保存后自动运行」）时记录本次改动且处于启用状态的任务模块；
 * 用户在设置页选择一个/多个模块运行后移除对应项，因此可以只运行其中一个。
 */
public final class PendingRunStore {
    private static final String SP_NAME = "sesame_pending_run";
    private static final String KEY_PREFIX = "u_";

    private PendingRunStore() {
    }

    /**
     * 记录本次保存中发生变动且启用的任务模块
     *
     * @param changed modelCode -> 变动字段列表
     */
    public static void recordChangedModels(Context context, String userId, Map<String, List<String>> changed) {
        if (context == null || TextUtils.isEmpty(userId) || changed == null || changed.isEmpty()) {
            return;
        }
        Set<String> codes = new LinkedHashSet<>();
        for (Model model : Model.getModelArray()) {
            if (model instanceof ModelTask && model.isEnable()
                    && changed.containsKey(model.getClass().getSimpleName())) {
                codes.add(model.getClass().getSimpleName());
            }
        }
        if (!codes.isEmpty()) {
            record(context, userId, codes);
        }
    }

    /**
     * 获取待运行且当前仍启用的任务模块（用于弹窗列表）
     */
    public static List<Model> getPendingTaskModels(Context context, String userId) {
        List<Model> result = new ArrayList<>();
        Set<String> codes = read(context, userId);
        if (codes.isEmpty()) {
            return result;
        }
        for (Model model : Model.getModelArray()) {
            if (model instanceof ModelTask && model.isEnable()
                    && codes.contains(model.getClass().getSimpleName())) {
                result.add(model);
            }
        }
        return result;
    }

    public static void record(Context context, String userId, Collection<String> codes) {
        if (context == null || TextUtils.isEmpty(userId) || codes == null || codes.isEmpty()) {
            return;
        }
        Set<String> set = new LinkedHashSet<>(read(context, userId));
        set.addAll(codes);
        write(context, userId, set);
    }

    public static void remove(Context context, String userId, Collection<String> codes) {
        if (context == null || TextUtils.isEmpty(userId) || codes == null || codes.isEmpty()) {
            return;
        }
        Set<String> set = new LinkedHashSet<>(read(context, userId));
        set.removeAll(codes);
        write(context, userId, set);
    }

    public static void clear(Context context, String userId) {
        if (context == null || TextUtils.isEmpty(userId)) {
            return;
        }
        prefs(context).edit().remove(KEY_PREFIX + userId).apply();
    }

    private static Set<String> read(Context context, String userId) {
        Set<String> set = new LinkedHashSet<>();
        if (context == null || TextUtils.isEmpty(userId)) {
            return set;
        }
        String raw = prefs(context).getString(KEY_PREFIX + userId, "");
        if (!TextUtils.isEmpty(raw)) {
            for (String item : raw.split(",")) {
                String code = item.trim();
                if (!TextUtils.isEmpty(code)) {
                    set.add(code);
                }
            }
        }
        return set;
    }

    private static void write(Context context, String userId, Set<String> set) {
        prefs(context).edit().putString(KEY_PREFIX + userId, TextUtils.join(",", set)).apply();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(SP_NAME, Context.MODE_PRIVATE);
    }
}
