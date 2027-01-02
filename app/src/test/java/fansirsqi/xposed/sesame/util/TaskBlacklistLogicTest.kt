package fansirsqi.xposed.sesame.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskBlacklistLogicTest {

    @Test
    fun `extractReasonTime parses trailing timestamp`() {
        assertEquals(
            "2027-01-02 10:30",
            TaskBlacklist.extractReasonTime("风控拦截 [2027-01-02 10:30]")
        )
        assertEquals("", TaskBlacklist.extractReasonTime("无时间戳记录"))
    }

    @Test
    fun `pruneReasonEntries removes orphans and oldest entries when exceeding limit`() {
        val map = linkedMapOf(
            "orphan" to "reason [2027-01-02 11:00]",
            "old" to "reason [2027-01-01 08:00]",
            "mid" to "reason [2027-01-02 09:00]",
            "new" to "reason [2027-01-02 10:00]"
        )
        val active = setOf("OLD", "mid", "new")

        val changed = TaskBlacklist.pruneReasonEntries(map, active, 2)
        assertTrue(changed)
        assertEquals(2, map.size)
        assertFalse(map.containsKey("orphan"))
        assertFalse(map.containsKey("old"))
        assertTrue(map.containsKey("mid"))
        assertTrue(map.containsKey("new"))

        assertFalse(TaskBlacklist.pruneReasonEntries(map, active, 2))
    }
}
