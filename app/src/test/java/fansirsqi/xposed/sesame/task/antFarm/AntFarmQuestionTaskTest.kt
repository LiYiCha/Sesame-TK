package fansirsqi.xposed.sesame.task.antFarm

import org.junit.Assert.assertEquals
import org.junit.Test

class AntFarmQuestionTaskTest {

    @Test
    fun convertsDateStringsToComparableIntegers() {
        assertEquals(20261231, AntFarmQuestionTask.parseDateInt("2026-12-31"))
        assertEquals(20270101, AntFarmQuestionTask.parseDateInt("2027-01-01"))
        assertEquals(20250405, AntFarmQuestionTask.parseDateInt("2025-04-05"))
        assertEquals(-1, AntFarmQuestionTask.parseDateInt("2026-13-01"))
        assertEquals(-1, AntFarmQuestionTask.parseDateInt("invalid"))
        assertEquals(-1, AntFarmQuestionTask.parseDateInt(null))
    }
}
