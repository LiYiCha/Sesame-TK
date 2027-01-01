package fansirsqi.xposed.sesame.task.otherTask;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public class YebExpGoldHelpersTest {

    @Test
    public void buildsNormalizedFingerprints() {
        assertEquals(
                "逛一逛  领现金".trim().replaceAll("\\s+", " ") + "|https://x|p1,p2",
                YebExpGoldHelpers.buildFingerprint("  逛一逛   领现金 ", "https://x", "p1,p2")
        );
        assertEquals(
                "每日签到",
                YebExpGoldHelpers.buildFingerprint(" 每日签到 ", "", "")
        );
    }
}
