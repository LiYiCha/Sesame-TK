package fansirsqi.xposed.sesame.hook.captcha;

import android.content.Context;

import fansirsqi.xposed.sesame.hook.context.AppContext;
import fansirsqi.xposed.sesame.util.Log;

/**
 * 动态学习与持久化验证提示文案（兼容宿主不同版本的 tips 文案变化）。
 */
final class PuzzleTipsStore {

    private static final String TAG = "PuzzleCaptchaHook";
    private static final String TIP_VERIFY = "请进行验证";
    private static final String PREFS_NAME = "captcha_tips";
    private static final String KEY_TIPS = "verify_tips";

    private static volatile String sVerifyTips;
    private static volatile boolean sTipsLoaded;

    private PuzzleTipsStore() {
    }

    static boolean isVerifyTips(String tips) {
        if (tips == null || tips.isEmpty()) {
            return false;
        }
        String learned = getLearnedVerifyTips();
        return matchesTips(tips, learned);
    }

    static boolean matchesTips(String tips, String learned) {
        if (tips == null || tips.isEmpty()) {
            return false;
        }
        if (learned != null && !learned.isEmpty()
                && (learned.equals(tips) || tips.contains(learned))) {
            return true;
        }
        return tips.contains(TIP_VERIFY) || tips.contains("验证");
    }

    static void learnVerifyTips(String tips) {
        if (tips == null || tips.isEmpty() || !tips.contains("验证")) {
            return;
        }
        if (tips.equals(getLearnedVerifyTips())) {
            return;
        }
        sVerifyTips = tips;
        Context context = AppContext.getContext();
        if (context != null) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_TIPS, tips)
                    .apply();
        }
        Log.debug(TAG, "动态学习验证提示文案: " + tips);
    }

    static String getLearnedVerifyTips() {
        if (!sTipsLoaded) {
            synchronized (PuzzleTipsStore.class) {
                if (!sTipsLoaded) {
                    Context context = AppContext.getContext();
                    if (context != null) {
                        sVerifyTips = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                                .getString(KEY_TIPS, null);
                    }
                    sTipsLoaded = true;
                }
            }
        }
        return sVerifyTips;
    }
}
