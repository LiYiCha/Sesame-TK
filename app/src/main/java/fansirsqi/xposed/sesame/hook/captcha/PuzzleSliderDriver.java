package fansirsqi.xposed.sesame.hook.captcha;

import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.concurrent.ThreadLocalRandom;

import fansirsqi.xposed.sesame.hook.compat.AlipayVersionProfile;
import fansirsqi.xposed.sesame.util.Log;

/**
 * 滑块模式检测、模式 A/B 驱动与 MotionEvent 兜底滑动器。
 */
final class PuzzleSliderDriver {

    private static final String TAG = "PuzzleCaptchaHook";

    /** 模式 B 的滑块 Runnable 候选类。 */
    private static final String[] SLIDE_RUNNABLE_CLASSES = {
            "com.alipay.android.phone.thirdparty.mobilesecuritysdk.obfuscated.r0"
    };

    /** 模式 B 的线程池候选类。 */
    private static final String[] THREAD_POOL_FRAME_CLASSES = {
            "com.alipay.apmobilesecuritysdk.tool.thread.ThreadPoolFrame"
    };

    private PuzzleSliderDriver() {
    }

    enum SliderMode {
        /** 新版 u/t/C + k()，可直接写状态提交。 */
        NEW,
        /** 旧版滑动驱动的 n/m/v 字段，需要原生 Runnable 驱动。 */
        LEGACY,
        UNKNOWN
    }

    static SliderMode detectSliderMode(View view) {
        if (view == null) {
            return SliderMode.UNKNOWN;
        }
        Class<?> clazz = view.getClass();
        boolean newMode = PuzzleReflection.matchesType(PuzzleReflection.findField(clazz, "u"), Boolean.TYPE, Boolean.class)
                && PuzzleReflection.matchesType(PuzzleReflection.findField(clazz, "t"), Integer.TYPE, Integer.class)
                && PuzzleReflection.matchesType(PuzzleReflection.findField(clazz, "C"), Long.TYPE, Long.class)
                && PuzzleReflection.findNoArgMethod(clazz, "k") != null;
        if (newMode) {
            return SliderMode.NEW;
        }
        boolean legacyMode = PuzzleReflection.matchesType(PuzzleReflection.findField(clazz, "n"), Boolean.TYPE, Boolean.class)
                && PuzzleReflection.matchesType(PuzzleReflection.findField(clazz, "m"), Integer.TYPE, Integer.class)
                && PuzzleReflection.matchesType(PuzzleReflection.findField(clazz, "v"), Long.TYPE, Long.class);
        return legacyMode ? SliderMode.LEGACY : SliderMode.UNKNOWN;
    }

    /**
     * 能力优先（而非版本优先）选择驱动方式：
     * A. u/t/C + k()  -> 写字段后直接调用 k()；
     * B. n/m/v        -> 按旧版滑动驱动的取值写字段，并把 r0 Runnable 交给 ThreadPoolFrame；
     * C. 都不匹配     -> 复用旧版 Captcha1/2Handler 的 MotionEvent 滑动。
     * 这样 10.6.59~10.8.x 之间字段结构变化的版本不会静默失效。
     */
    static boolean driveSlider(View view) {
        if (AlipayVersionProfile.current().isAutoCaptchaMissing()) {
            return fallbackSwipe(view, "当前版本无自动验证模式");
        }
        SliderMode mode = detectSliderMode(view);
        switch (mode) {
            case NEW:
                prepareView(view);
                PuzzleReflection.invokeIfExists(view, "k");
                Log.debug(TAG, "模式A: 已写入 u=true, t=2050, C=随机时长并触发 k()");
                return true;
            case LEGACY:
                return driveLegacy(view);
            default:
                return fallbackSwipe(view, "未匹配 u/t/C 或 n/m/v");
        }
    }

    /**
     * 模式 B：旧版滑动驱动的字段写入：
     * n=true, m=2050, v=random(1800,3000)，
     * 然后 new r0(view) 并提交到 ThreadPoolFrame.a().g(Runnable)；
     * ThreadPoolFrame 不可用时退回静态入口 a(view)。
     */
    static boolean driveLegacy(View view) {
        Runnable runnable = createSlideRunnable(view);
        Object pool = runnable == null ? null : resolveThreadPoolFrame();
        if (runnable != null && pool != null) {
            Method submit = findRunnableSink(pool.getClass());
            if (submit != null) {
                long duration = prepareLegacyFields(view);
                try {
                    submit.setAccessible(true);
                    submit.invoke(pool, runnable);
                    Log.debug(TAG, "模式B: 已写入 n=true, m=2050, v=" + duration
                            + "ms 并交由 ThreadPoolFrame 执行");
                    return true;
                } catch (Throwable t) {
                    Log.printStackTrace(TAG + "#ThreadPoolFrame 投递失败", t);
                }
            }
        }
        Method staticSlide = findLegacyStaticSlide(view);
        if (staticSlide != null) {
            long duration = prepareLegacyFields(view);
            try {
                staticSlide.setAccessible(true);
                staticSlide.invoke(null, view);
                Log.error(TAG, "模式B: ThreadPoolFrame 不可用，已调用静态滑动入口 a(view), v="
                        + duration + "ms");
                return true;
            } catch (Throwable t) {
                Log.printStackTrace(TAG + "#模式B 静态滑动入口调用失败", t);
            }
        }
        return fallbackSwipe(view, "ThreadPoolFrame/Runnable 不可用");
    }

    /** 按旧版滑动驱动的取值写入 n/m/v，返回本次随机拖动时长。 */
    static long prepareLegacyFields(View view) {
        long duration = ThreadLocalRandom.current().nextLong(1800L, 3000L);
        PuzzleReflection.setObjectField(view, "n", Boolean.TRUE);
        PuzzleReflection.setObjectField(view, "m", 2050);
        PuzzleReflection.setObjectField(view, "v", duration);
        return duration;
    }

    static Runnable createSlideRunnable(View view) {
        for (String className : SLIDE_RUNNABLE_CLASSES) {
            Class<?> clazz = PuzzleCaptchaHook.findClassQuietly(className);
            if (clazz == null || !Runnable.class.isAssignableFrom(clazz)) {
                continue;
            }
            for (Constructor<?> constructor : clazz.getDeclaredConstructors()) {
                Class<?>[] types = constructor.getParameterTypes();
                if (types.length != 1 || !types[0].isInstance(view)) {
                    continue;
                }
                try {
                    constructor.setAccessible(true);
                    return (Runnable) constructor.newInstance(view);
                } catch (Throwable t) {
                    Log.printStackTrace(TAG + "#构造模式B Runnable 失败: " + className, t);
                }
            }
        }
        return null;
    }

    static Object resolveThreadPoolFrame() {
        for (String className : THREAD_POOL_FRAME_CLASSES) {
            Class<?> clazz = PuzzleCaptchaHook.findClassQuietly(className);
            if (clazz == null) {
                continue;
            }
            Object pool = invokeStaticFactory(clazz);
            if (pool != null) {
                return pool;
            }
        }
        return null;
    }

    /** ThreadPoolFrame.a()：优先无参静态方法 a()，否则取任意返回自身类型的无参静态工厂。 */
    static Object invokeStaticFactory(Class<?> clazz) {
        Object fallback = null;
        Class<?> current = clazz;
        while (current != null && current != Object.class) {
            for (Method method : current.getDeclaredMethods()) {
                if (!Modifier.isStatic(method.getModifiers())
                        || method.getParameterTypes().length != 0
                        || !clazz.isAssignableFrom(method.getReturnType())) {
                    continue;
                }
                try {
                    method.setAccessible(true);
                    Object instance = method.invoke(null);
                    if (instance == null) {
                        continue;
                    }
                    if ("a".equals(method.getName())) {
                        return instance;
                    }
                    if (fallback == null) {
                        fallback = instance;
                    }
                } catch (Throwable ignored) {
                    // 继续尝试其它候选，全部失败后由调用方降级。
                }
            }
            current = current.getSuperclass();
        }
        return fallback;
    }

    /** 实例方法 g(Runnable)：优先同名方法，否则取返回 void 且只接收 Runnable/Object 的实例方法。 */
    static Method findRunnableSink(Class<?> clazz) {
        Method fallback = null;
        Class<?> current = clazz;
        while (current != null && current != Object.class) {
            for (Method method : current.getDeclaredMethods()) {
                if (Modifier.isStatic(method.getModifiers())
                        || method.getParameterTypes().length != 1) {
                    continue;
                }
                Class<?> param = method.getParameterTypes()[0];
                if (param != Runnable.class && param != Object.class) {
                    continue;
                }
                if ("g".equals(method.getName())) {
                    return method;
                }
                if (fallback == null && method.getReturnType() == Void.TYPE) {
                    fallback = method;
                }
            }
            current = current.getSuperclass();
        }
        return fallback;
    }

    /** 10.6.66 之前的静态入口：视图类上的 a(视图) 方法。 */
    static Method findLegacyStaticSlide(View view) {
        Class<?> current = view.getClass();
        while (current != null && current != Object.class) {
            for (Method method : current.getDeclaredMethods()) {
                if (!"a".equals(method.getName())
                        || !Modifier.isStatic(method.getModifiers())) {
                    continue;
                }
                Class<?>[] types = method.getParameterTypes();
                if (types.length == 1 && types[0].isInstance(view)) {
                    return method;
                }
            }
            current = current.getSuperclass();
        }
        return null;
    }

    static void prepareView(View view) {
        // 新版 CaptchaProcessBar: u=boolean 完成标记, t=int eventFlag, C=long 拖动时长。
        PuzzleReflection.setObjectField(view, "u", Boolean.TRUE);
        PuzzleReflection.setObjectField(view, "t", 2050);
        PuzzleReflection.setObjectField(view, "C", ThreadLocalRandom.current().nextLong(1800L, 5000L));
    }

    static boolean fallbackSwipe(View view, String reason) {
        boolean swiped = swipeView(view);
        if (swiped) {
            Log.debug(TAG, "降级 MotionEvent 滑动: " + reason + " -> 已触发");
        } else {
            Log.error(TAG, "降级 MotionEvent 滑动: " + reason + " -> 失败");
        }
        return swiped;
    }

    /**
     * 兜底：复用旧版 Captcha1/2Handler 的 MotionEventSimulator；
     * 视图尚未 attached 时退回直接 dispatchTouchEvent 的同步实现。
     */
    static boolean swipeView(View view) {
        if (view == null || view.getWidth() <= 0 || view.getHeight() <= 0) {
            return false;
        }
        float startX = view.getWidth() * 0.05f;
        float endX = view.getWidth() * 0.95f;
        float y = view.getHeight() / 2f;
        long duration = ThreadLocalRandom.current().nextLong(300L, 600L);
        if (view.isShown() && view.isEnabled()) {
            try {
                MotionEventSimulator.simulateSwipe(view, startX, y, endX, y, duration);
                return true;
            } catch (Throwable t) {
                Log.printStackTrace(TAG + "#MotionEventSimulator 滑动失败", t);
            }
        }
        return dispatchSwipeDirect(view, startX, y, endX, y, duration);
    }

    static boolean dispatchSwipeDirect(View view, float startX, float startY,
                                               float endX, float endY, long duration) {
        try {
            long downTime = SystemClock.uptimeMillis();
            MotionEvent down = MotionEvent.obtain(downTime, downTime,
                    MotionEvent.ACTION_DOWN, startX, startY, 0);
            view.dispatchTouchEvent(down);
            down.recycle();
            int steps = 12;
            for (int i = 1; i <= steps; i++) {
                long eventTime = downTime + duration * i / steps;
                float x = startX + (endX - startX) * i / steps;
                float y = startY + (endY - startY) * i / steps;
                MotionEvent move = MotionEvent.obtain(downTime, eventTime,
                        MotionEvent.ACTION_MOVE, x, y, 0);
                view.dispatchTouchEvent(move);
                move.recycle();
            }
            MotionEvent up = MotionEvent.obtain(downTime, downTime + duration,
                    MotionEvent.ACTION_UP, endX, endY, 0);
            view.dispatchTouchEvent(up);
            up.recycle();
            return true;
        } catch (Throwable t) {
            Log.printStackTrace(TAG + "#手势滑动失败", t);
            return false;
        }
    }

    /**
     * 安排一次自动提交：先做去重与次数限制，再等待验证视图就绪后提交。
     *
     * @return true 表示本次调用已接管（等待中或已提交），false 表示保留原提示处理
     */
}
