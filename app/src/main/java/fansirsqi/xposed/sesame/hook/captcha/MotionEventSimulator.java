package fansirsqi.xposed.sesame.hook.captcha;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import fansirsqi.xposed.sesame.util.Log;
import fansirsqi.xposed.sesame.util.RandomUtil;

/**
 * 模拟 MotionEvent 的工具类，全部通过主线程 postDelayed 异步排队派发，不阻塞 UI 线程。
 */
public class MotionEventSimulator {
    private static final String TAG = "MotionEventSimulator";
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    /**
     * 异步模拟一个从起点到终点的滑动操作。
     */
    public static void simulateSwipe(View view, float startX, float startY, float endX, float endY, long duration) {
        if (view == null) {
            return;
        }
        final long safeDuration = Math.max(200L, duration);
        MAIN_HANDLER.post(() -> {
            if (!isViewAvailable(view)) {
                Log.debug(TAG, "滑动跳过: 目标视图不可见、未挂载或未启用");
                return;
            }
            Log.debug(TAG, "准备在视图 " + view.getClass().getSimpleName()
                    + " 上模拟滑动 (" + startX + "," + startY + ")->(" + endX + "," + endY + ") duration=" + safeDuration + "ms");

            final long downTime = SystemClock.uptimeMillis();
            final long initialDelay = RandomUtil.nextLong(30L, 80L);
            final int steps = 15;
            final long moveSpan = Math.max(150L, safeDuration - initialDelay - 20L);
            final long stepDuration = Math.max(10L, moveSpan / steps);
            final float xStep = (endX - startX) / steps;
            final float yStep = (endY - startY) / steps;

            try {
                dispatchTouchEvent(view, MotionEvent.ACTION_DOWN, startX, startY, downTime, downTime);
            } catch (Throwable e) {
                Log.debug(TAG, "派发 ACTION_DOWN 异常: " + e.getMessage());
                return;
            }

            for (int i = 1; i <= steps; i++) {
                final int stepIndex = i;
                final long delayMs = initialDelay + stepDuration * i;
                final float currentX = startX + xStep * stepIndex + RandomUtil.nextInt(-3, 4);
                final float currentY = startY + yStep * stepIndex + RandomUtil.nextInt(-2, 3);
                MAIN_HANDLER.postDelayed(() -> {
                    if (!isViewAvailable(view)) {
                        return;
                    }
                    try {
                        dispatchTouchEvent(view, MotionEvent.ACTION_MOVE, currentX, currentY,
                                downTime, downTime + delayMs);
                    } catch (Throwable e) {
                        Log.debug(TAG, "派发 ACTION_MOVE 异常: " + e.getMessage());
                    }
                }, delayMs);
            }

            final long upDelay = initialDelay + stepDuration * steps + 20L;
            MAIN_HANDLER.postDelayed(() -> {
                if (!isViewAvailable(view)) {
                    return;
                }
                try {
                    dispatchTouchEvent(view, MotionEvent.ACTION_UP, endX, endY,
                            downTime, downTime + upDelay);
                    Log.debug(TAG, "模拟滑动事件序列发送完毕");
                } catch (Throwable e) {
                    Log.debug(TAG, "派发 ACTION_UP 异常: " + e.getMessage());
                }
            }, upDelay);
        });
    }

    public static void simulateSwipe(View view, float startX, float startY, float endX, float endY) {
        simulateSwipe(view, startX, startY, endX, endY, 800L);
    }

    private static boolean isViewAvailable(View view) {
        return view != null && view.isAttachedToWindow() && view.isShown() && view.isEnabled();
    }

    private static void dispatchTouchEvent(View view, int action, float x, float y, long downTime, long eventTime) {
        MotionEvent.PointerProperties[] properties = new MotionEvent.PointerProperties[1];
        MotionEvent.PointerProperties pointerProps = new MotionEvent.PointerProperties();
        pointerProps.id = 0;
        pointerProps.toolType = MotionEvent.TOOL_TYPE_FINGER;
        properties[0] = pointerProps;

        MotionEvent.PointerCoords[] cords = new MotionEvent.PointerCoords[1];
        MotionEvent.PointerCoords pointerCoords = new MotionEvent.PointerCoords();
        pointerCoords.x = x;
        pointerCoords.y = y;
        pointerCoords.pressure = 1f;
        pointerCoords.size = 1f;
        cords[0] = pointerCoords;

        MotionEvent event = MotionEvent.obtain(
                downTime,
                eventTime,
                action,
                1,
                properties,
                cords,
                0,
                0,
                1f,
                1f,
                0,
                0,
                0,
                0
        );
        try {
            view.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }
}
