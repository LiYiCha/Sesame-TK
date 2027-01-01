package fansirsqi.xposed.sesame.task.otherTask;

/**
 * 乐园能量倍率与时段标识纯静态计算工具。
 */
final class NeverLandHelpers {

    static final String FLAG_MORNING = "neverLandOfflineAward_morning";
    static final String FLAG_AFTERNOON = "neverLandOfflineAward_afternoon";
    static final String FLAG_NIGHT = "neverLandOfflineAward_night";

    private NeverLandHelpers() {
    }

    static String resolveTimePeriod(int hourOfDay) {
        if (hourOfDay >= 6 && hourOfDay < 12) {
            return FLAG_MORNING;
        } else if (hourOfDay >= 12 && hourOfDay < 18) {
            return FLAG_AFTERNOON;
        } else {
            return FLAG_NIGHT;
        }
    }

    static int calculateMultiNum(int currentAmount) {
        if (currentAmount >= 50) {
            return 5;
        } else if (currentAmount >= 10) {
            return 2;
        } else if (currentAmount >= 5) {
            return 1;
        } else {
            return 0;
        }
    }
}
