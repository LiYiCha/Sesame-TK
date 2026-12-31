package fansirsqi.xposed.sesame.hook.captcha;

import android.app.Activity;
import android.content.Context;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import fansirsqi.xposed.sesame.util.Log;

/**
 * 动态构造 CaptchaDialogUtil（兼容不同支付宝版本的构造器与静态工厂签名）。
 */
final class PuzzleDialogUtilFactory {

    private static final String TAG = "PuzzleCaptchaHook";

    private PuzzleDialogUtilFactory() {
    }

    static Object createDialogUtil(Class<?> utilClass, Context context, Activity resumedActivity) throws Throwable {
        Throwable last = null;
        Object[] contextCandidates = {context, resumedActivity};
        for (Constructor<?> constructor : utilClass.getDeclaredConstructors()) {
            Class<?>[] types = constructor.getParameterTypes();
            if (types.length == 0) {
                continue;
            }
            Object firstArg = matchContextArg(types[0], contextCandidates);
            if (firstArg == null) {
                continue;
            }
            Object[] args = new Object[types.length];
            args[0] = firstArg;
            for (int i = 1; i < types.length; i++) {
                args[i] = defaultValue(types[i]);
            }
            try {
                constructor.setAccessible(true);
                return constructor.newInstance(args);
            } catch (Throwable t) {
                last = t;
            }
        }
        for (Constructor<?> constructor : utilClass.getDeclaredConstructors()) {
            if (constructor.getParameterTypes().length != 0) {
                continue;
            }
            try {
                constructor.setAccessible(true);
                return constructor.newInstance();
            } catch (Throwable t) {
                last = t;
            }
        }
        for (Method method : utilClass.getDeclaredMethods()) {
            if (!Modifier.isStatic(method.getModifiers())
                    || !utilClass.isAssignableFrom(method.getReturnType())) {
                continue;
            }
            Class<?>[] types = method.getParameterTypes();
            try {
                method.setAccessible(true);
                if (types.length == 0) {
                    return method.invoke(null);
                }
                if (types.length == 1) {
                    Object firstArg = matchContextArg(types[0], contextCandidates);
                    if (firstArg != null) {
                        return method.invoke(null, firstArg);
                    }
                }
            } catch (Throwable t) {
                last = t;
            }
        }
        logConstructors(utilClass);
        if (last != null) {
            throw last;
        }
        throw new NoSuchMethodException(utilClass.getName() + " 无可用的构造器或静态工厂");
    }

    /** 预判是否存在可满足的构造方式，避免先阻断页面再失败。 */
    static boolean hasUsableCreation(Class<?> utilClass, Context appContext, Activity resumedActivity) {
        if (utilClass == null) {
            return false;
        }
        for (Constructor<?> constructor : utilClass.getDeclaredConstructors()) {
            if (constructor.getParameterTypes().length == 0) {
                return true;
            }
        }
        Object[] contextCandidates = {appContext, resumedActivity};
        for (Constructor<?> constructor : utilClass.getDeclaredConstructors()) {
            Class<?>[] types = constructor.getParameterTypes();
            if (types.length >= 1 && matchContextArg(types[0], contextCandidates) != null) {
                return true;
            }
        }
        for (Method method : utilClass.getDeclaredMethods()) {
            if (!Modifier.isStatic(method.getModifiers())
                    || !utilClass.isAssignableFrom(method.getReturnType())) {
                continue;
            }
            Class<?>[] types = method.getParameterTypes();
            if (types.length == 0) {
                return true;
            }
            if (types.length == 1 && matchContextArg(types[0], contextCandidates) != null) {
                return true;
            }
        }
        return false;
    }

    private static Object matchContextArg(Class<?> type, Object[] candidates) {
        for (Object candidate : candidates) {
            if (candidate != null && type.isInstance(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    private static Object defaultValue(Class<?> type) {
        if (!type.isPrimitive()) {
            return null;
        }
        if (type == Boolean.TYPE) {
            return false;
        }
        if (type == Character.TYPE) {
            return '\0';
        }
        if (type == Byte.TYPE) {
            return (byte) 0;
        }
        if (type == Short.TYPE) {
            return (short) 0;
        }
        if (type == Integer.TYPE) {
            return 0;
        }
        if (type == Long.TYPE) {
            return 0L;
        }
        if (type == Float.TYPE) {
            return 0f;
        }
        if (type == Double.TYPE) {
            return 0d;
        }
        return null;
    }

    static void logConstructors(Class<?> clazz) {
        for (Constructor<?> constructor : clazz.getDeclaredConstructors()) {
            StringBuilder builder = new StringBuilder(clazz.getName()).append("(");
            Class<?>[] types = constructor.getParameterTypes();
            for (int i = 0; i < types.length; i++) {
                if (i > 0) {
                    builder.append(", ");
                }
                builder.append(types[i].getName());
            }
            builder.append(")");
            Log.debug(TAG, "可用构造器: " + builder);
        }
    }
}
