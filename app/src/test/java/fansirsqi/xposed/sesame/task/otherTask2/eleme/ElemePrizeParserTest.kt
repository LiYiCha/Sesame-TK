package fansirsqi.xposed.sesame.task.otherTask2.eleme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ElemePrizeParserTest {

    @Test
    fun `null root returns empty string`() {
        assertEquals("", ElemePrizeParser.extractPrizeDesc(null))
    }

    @Test
    fun `virtual integral ignores reductionYuan and falls back to star label`() {
        val amount = ElemePrizeParser.selectPrizeAmount(
            benefitType = "VIRTUAL_INTEGRAL",
            reductionYuan = "99",
            reduction = "50"
        )
        assertNull(amount)
        assertEquals("幸运星", ElemePrizeParser.formatPrizeItem("VIRTUAL_INTEGRAL", amount, "", ""))
    }

    @Test
    fun `star formats positive prize value`() {
        val amount = ElemePrizeParser.selectPrizeAmount(
            benefitType = "STAR",
            reductionYuan = "88",
            prizeValue = "10"
        )
        assertEquals("10", amount)
        assertEquals("+10 幸运星", ElemePrizeParser.formatPrizeItem("STAR", amount, "", ""))
    }

    @Test
    fun `red packet prefers reductionYuan and avoids duplicating amount already in title`() {
        val amount = ElemePrizeParser.selectPrizeAmount(
            benefitType = "RED_PACKET",
            reductionYuan = "5",
            prizeAmount = "1"
        )
        assertEquals("5元外卖红包", ElemePrizeParser.formatPrizeItem("RED_PACKET", amount, "元", "外卖红包"))
        assertEquals("满20减5红包", ElemePrizeParser.formatPrizeItem("RED_PACKET", amount, "元", "满20减5红包"))
    }
}
