package fansirsqi.xposed.sesame.task.sesameSports;

import java.util.Locale;

/**
 * 运动任务纯无状态数值与百分比格式化工具。
 */
final class SesameSportsHelpers {

    private SesameSportsHelpers() {
    }

    static int toInt(String text, int def) {
        if (text == null || text.isEmpty()) {
            return def;
        }
        try {
            return Integer.parseInt(text.trim());
        } catch (Throwable ignore) {
            return def;
        }
    }

    static long toLong(String text, long def) {
        if (text == null || text.isEmpty()) {
            return def;
        }
        try {
            return Long.parseLong(text.trim());
        } catch (Throwable ignore) {
            return def;
        }
    }

    static String percent(double ratio) {
        if (ratio < 0) {
            return "?";
        }
        return String.format(Locale.CHINA, "%.0f%%", ratio * 100);
    }
}
