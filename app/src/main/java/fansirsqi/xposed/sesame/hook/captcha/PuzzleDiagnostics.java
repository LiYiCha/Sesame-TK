package fansirsqi.xposed.sesame.hook.captcha;

import android.app.Activity;
import android.content.Context;
import android.view.View;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import fansirsqi.xposed.sesame.hook.context.AppContext;
import fansirsqi.xposed.sesame.hook.core.FeatureFlagBridge;
import fansirsqi.xposed.sesame.util.Log;

/**
 * 拼图验证码 Hook 的 dry-run 探测与类结构日志转储工具。
 */
final class PuzzleDiagnostics {

    private static final String TAG = "PuzzleCaptchaHook";

    private PuzzleDiagnostics() {
    }

    /**
     * 只构造 CaptchaDialogUtil、读取视图字段、检查方法是否存在，
     * 不调用视图 k()，不写视图标签，也不调用 notifyPageResult。
     */
    static void dryRun(Class<?> utilClass, Class<?> dialogClass, Activity resumedActivity) {
        if (!FeatureFlagBridge.isSlideCaptchaEnabled()) {
            Log.debug(TAG, "dry-run 跳过：滑动验证开关未开启");
            return;
        }
        if (utilClass == null) {
            Log.debug(TAG, "dry-run 跳过：未找到 CaptchaDialogUtil");
            return;
        }
        Context context = AppContext.getContext();
        if (context == null) {
            Log.debug(TAG, "dry-run 跳过：context 为空");
            return;
        }
        Log.debug(TAG, "dry-run 开始: " + utilClass.getName());
        Log.debug(TAG, "dry-run 类型: interface=" + utilClass.isInterface()
                + ", abstract=" + Modifier.isAbstract(utilClass.getModifiers()));
        dumpStructure(utilClass);
        if (dialogClass != null) {
            dumpStructure(dialogClass);
        }
        if (utilClass.isInterface() || Modifier.isAbstract(utilClass.getModifiers())) {
            Log.debug(TAG, "dry-run 结束: CaptchaDialogUtil 为抽象类/接口，改用 CaptchaDialog.show 接管");
            return;
        }
        PuzzleDialogUtilFactory.logConstructors(utilClass);
        try {
            Object util = PuzzleDialogUtilFactory.createDialogUtil(utilClass, context, resumedActivity);
            View view = PuzzleReflection.readViewField(util);
            StringBuilder builder = new StringBuilder("dry-run 成功: util=")
                    .append(util.getClass().getSimpleName())
                    .append(", 视图e=")
                    .append(view == null ? "null" : view.getClass().getSimpleName())
                    .append(", util方法[u=").append(PuzzleReflection.hasMethod(utilClass, "u"))
                    .append(", t=").append(PuzzleReflection.hasMethod(utilClass, "t"))
                    .append(", w=").append(PuzzleReflection.hasMethod(utilClass, "w"))
                    .append(", o=").append(PuzzleReflection.hasMethod(utilClass, "o"))
                    .append("]");
            if (view != null) {
                Class<?> viewClass = view.getClass();
                builder.append(", view方法[k=").append(PuzzleReflection.hasMethod(viewClass, "k"))
                        .append(", w=").append(PuzzleReflection.hasMethod(viewClass, "w"))
                        .append(", o=").append(PuzzleReflection.hasMethod(viewClass, "o"))
                        .append("]");
            }
            Log.debug(TAG, builder.toString());
        } catch (Throwable t) {
            Log.printStackTrace(TAG + "#dry-run 失败", t);
        }
    }

    static void dumpStructure(Class<?> clazz) {
        try {
            StringBuilder fields = new StringBuilder();
            int fieldCount = 0;
            Class<?> current = clazz;
            while (current != null && current != Object.class) {
                for (Field field : current.getDeclaredFields()) {
                    if (field.isSynthetic() || fieldCount >= 40) {
                        continue;
                    }
                    if (fieldCount > 0) {
                        fields.append(", ");
                    }
                    fields.append(field.getName()).append(':')
                            .append(field.getType().getSimpleName());
                    fieldCount++;
                }
                current = current.getSuperclass();
            }
            Log.debug(TAG, clazz.getSimpleName() + " 字段: " + fields);

            StringBuilder methods = new StringBuilder();
            int methodCount = 0;
            for (Method method : clazz.getDeclaredMethods()) {
                if (method.isSynthetic() || methodCount >= 60) {
                    continue;
                }
                if (methodCount > 0) {
                    methods.append(", ");
                }
                methods.append(method.getName()).append('(');
                Class<?>[] types = method.getParameterTypes();
                for (int i = 0; i < types.length; i++) {
                    if (i > 0) {
                        methods.append(',');
                    }
                    methods.append(types[i].getSimpleName());
                }
                methods.append(")->").append(method.getReturnType().getSimpleName());
                methodCount++;
            }
            Log.debug(TAG, clazz.getSimpleName() + " 方法: " + methods);
        } catch (Throwable t) {
            Log.printStackTrace(TAG + "#打印类结构失败", t);
        }
    }
}
