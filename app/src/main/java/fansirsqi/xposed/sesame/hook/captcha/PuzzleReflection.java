package fansirsqi.xposed.sesame.hook.captcha;

import android.view.View;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collection;
import java.util.Locale;
import java.util.Map;

import de.robv.android.xposed.XposedHelpers;
import fansirsqi.xposed.sesame.util.Log;

/**
 * 拼图验证码 Hook 的通用反射与验证结果解析工具。
 */
final class PuzzleReflection {

    private static final String TAG = "PuzzleCaptchaHook";

    private PuzzleReflection() {
    }

    static int lengthOf(Object value) {
        return value instanceof String ? ((String) value).length() : -1;
    }

    static Object readObjectField(Object target, String name) {
        if (target == null) {
            return null;
        }
        Field field = findField(target.getClass(), name);
        if (field == null) {
            return null;
        }
        try {
            field.setAccessible(true);
            return field.get(target);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 汇总 ValidateResult 的简单字段，用于观察真实返回结构。 */
    static String describeValidateResult(Object result) {
        if (result == null) {
            return "null";
        }
        StringBuilder builder = new StringBuilder(result.getClass().getSimpleName());
        Class<?> current = result.getClass();
        int printed = 0;
        while (current != null && current != Object.class && printed < 8) {
            for (Field field : current.getDeclaredFields()) {
                if (printed >= 8) {
                    break;
                }
                if (Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                try {
                    field.setAccessible(true);
                    Object value = field.get(result);
                    if (value == null || value instanceof Map || value instanceof Collection) {
                        continue;
                    }
                    builder.append(", ").append(field.getName()).append('=').append(value);
                    printed++;
                } catch (Throwable ignored) {
                }
            }
            current = current.getSuperclass();
        }
        return builder.toString();
    }

    /** 尽力从 ValidateResult 中取成功标志；结构未知时返回 null。 */
    static Boolean parseValidateSuccess(Object result) {
        if (result == null) {
            return null;
        }
        Class<?> current = result.getClass();
        while (current != null && current != Object.class) {
            for (Field field : current.getDeclaredFields()) {
                if (field.getType() != boolean.class && field.getType() != Boolean.class) {
                    continue;
                }
                String name = field.getName().toLowerCase();
                if (!name.contains("success") && !name.contains("valid")
                        && !"pass".equals(name)) {
                    continue;
                }
                try {
                    field.setAccessible(true);
                    Object value = field.get(result);
                    if (value instanceof Boolean) {
                        return (Boolean) value;
                    }
                } catch (Throwable ignored) {
                }
            }
            current = current.getSuperclass();
        }
        return null;
    }

    /** 2. CaptchaDialogUtil.a(Context, Map, View)：替换为后台验证。 */

    static boolean hasMethod(Class<?> clazz, String name) {
        for (Method method : clazz.getDeclaredMethods()) {
            if (name.equals(method.getName())) {
                return true;
            }
        }
        return false;
    }

    /** dry-run 用：打印类字段与方法，便于确认真实结构。 */

    static boolean matchesType(Field field, Class<?> primitive, Class<?> boxed) {
        return field != null && (field.getType() == primitive || field.getType() == boxed);
    }

    static String fieldType(Class<?> clazz, String name) {
        Field field = findField(clazz, name);
        return field == null ? "缺失" : field.getType().getSimpleName();
    }

    static Method findNoArgMethod(Class<?> clazz, String name) {
        Class<?> current = clazz;
        while (current != null && current != Object.class) {
            for (Method method : current.getDeclaredMethods()) {
                if (name.equals(method.getName()) && method.getParameterTypes().length == 0) {
                    return method;
                }
            }
            current = current.getSuperclass();
        }
        return null;
    }

    static void setObjectField(Object target, String name, Object value) {
        if (target == null) {
            return;
        }
        Field field = findField(target.getClass(), name);
        if (field == null) {
            return;
        }
        try {
            field.setAccessible(true);
            Class<?> type = field.getType();
            if (value instanceof Number) {
                Number number = (Number) value;
                if (type == Integer.TYPE || type == Integer.class) {
                    value = number.intValue();
                } else if (type == Long.TYPE || type == Long.class) {
                    value = number.longValue();
                } else if (type == Float.TYPE || type == Float.class) {
                    value = number.floatValue();
                } else if (type == Double.TYPE || type == Double.class) {
                    value = number.doubleValue();
                }
            }
            field.set(target, value);
        } catch (Throwable t) {
            Log.printStackTrace(TAG + "#写入视图字段失败: " + name, t);
        }
    }

    static Field findField(Class<?> clazz, String name) {
        Class<?> current = clazz;
        while (current != null) {
            try {
                return current.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
                current = current.getSuperclass();
            }
        }
        return null;
    }

    /** 验证结果统一日志 + Toast 提示。 */

    static void invokeIfExists(Object target, String methodName) {
        if (target == null) {
            return;
        }
        try {
            XposedHelpers.callMethod(target, methodName);
        } catch (Throwable ignored) {
            // 方法不存在或签名不符时保留原状态。
        }
    }

    static void invokeWithMap(Object target, String methodName, Map<?, ?> map) {
        try {
            XposedHelpers.callMethod(target, methodName, map);
        } catch (Throwable t) {
            Log.printStackTrace(TAG + "#调用 " + methodName + "(Map) 失败", t);
        }
    }

    static void invokeWithObject(Object target, String methodName, Object argument) {
        try {
            XposedHelpers.callMethod(target, methodName, argument);
        } catch (Throwable t) {
            Log.printStackTrace(TAG + "#调用 " + methodName + "(Object) 失败", t);
        }
    }

    static Map<?, ?> readMapField(Object target) {
        if (target == null) {
            return null;
        }
        Object value = readField(target, "k");
        if (value instanceof Map) {
            return (Map<?, ?>) value;
        }
        Class<?> current = target.getClass();
        while (current != null) {
            for (Field field : current.getDeclaredFields()) {
                if (Map.class.isAssignableFrom(field.getType())) {
                    try {
                        field.setAccessible(true);
                        Object fieldValue = field.get(target);
                        if (fieldValue instanceof Map) {
                            return (Map<?, ?>) fieldValue;
                        }
                    } catch (Throwable ignored) {
                        // 继续查找。
                    }
                }
            }
            current = current.getSuperclass();
        }
        return null;
    }

    static View readViewField(Object target) {
        if (target == null) {
            return null;
        }
        Object value = readField(target, "e");
        if (value instanceof View) {
            return (View) value;
        }
        Class<?> current = target.getClass();
        while (current != null) {
            for (Field field : current.getDeclaredFields()) {
                if (View.class.isAssignableFrom(field.getType())) {
                    try {
                        field.setAccessible(true);
                        Object fieldValue = field.get(target);
                        if (fieldValue instanceof View) {
                            return (View) fieldValue;
                        }
                    } catch (Throwable ignored) {
                        // 继续查找。
                    }
                }
            }
            current = current.getSuperclass();
        }
        return null;
    }

    static Object readField(Object target, String name) {
        Class<?> current = target.getClass();
        while (current != null) {
            try {
                Field field = current.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(target);
            } catch (NoSuchFieldException ignored) {
                current = current.getSuperclass();
            } catch (Throwable ignored) {
                return null;
            }
        }
        return null;
    }

    static String asString(Object value) {
        return value != null ? value.toString() : null;
    }

}
