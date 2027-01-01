package fansirsqi.xposed.sesame.task.sesameSports;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class SesameSportsHelpersTest {

    @Test
    public void parsesNumbersAndFormatsPercent() {
        assertEquals(42, SesameSportsHelpers.toInt(" 42 ", 0));
        assertEquals(7, SesameSportsHelpers.toInt("abc", 7));
        assertEquals(9, SesameSportsHelpers.toInt(null, 9));

        assertEquals(12345678901L, SesameSportsHelpers.toLong("12345678901", 0L));
        assertEquals(-1L, SesameSportsHelpers.toLong("", -1L));

        assertEquals("?", SesameSportsHelpers.percent(-0.1));
        assertEquals("0%", SesameSportsHelpers.percent(0.0));
        assertEquals("75%", SesameSportsHelpers.percent(0.75));
    }
}
