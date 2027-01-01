package fansirsqi.xposed.sesame.task.otherTask;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class NeverLandHelpersTest {

    @Test
    public void resolvesTimePeriodsAndMultipliers() {
        assertEquals(NeverLandHelpers.FLAG_MORNING, NeverLandHelpers.resolveTimePeriod(6));
        assertEquals(NeverLandHelpers.FLAG_MORNING, NeverLandHelpers.resolveTimePeriod(11));
        assertEquals(NeverLandHelpers.FLAG_AFTERNOON, NeverLandHelpers.resolveTimePeriod(12));
        assertEquals(NeverLandHelpers.FLAG_AFTERNOON, NeverLandHelpers.resolveTimePeriod(17));
        assertEquals(NeverLandHelpers.FLAG_NIGHT, NeverLandHelpers.resolveTimePeriod(18));
        assertEquals(NeverLandHelpers.FLAG_NIGHT, NeverLandHelpers.resolveTimePeriod(5));

        assertEquals(0, NeverLandHelpers.calculateMultiNum(4));
        assertEquals(1, NeverLandHelpers.calculateMultiNum(5));
        assertEquals(2, NeverLandHelpers.calculateMultiNum(10));
        assertEquals(5, NeverLandHelpers.calculateMultiNum(50));
    }
}
