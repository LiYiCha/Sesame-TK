package fansirsqi.xposed.sesame.model

import fansirsqi.xposed.sesame.model.modelFieldExt.ChoiceModelField
import fansirsqi.xposed.sesame.model.modelFieldExt.IntegerModelField
import fansirsqi.xposed.sesame.model.modelFieldExt.StringModelField
import org.junit.Assert.assertEquals
import org.junit.Test

class ModelFieldValueTest {

    @Test
    fun `integer field clamps bounds and restores default on blank`() {
        val field = IntegerModelField("limit", "上限", 5, 1, 10)
        assertEquals("INTEGER", field.type)
        assertEquals("5", field.configValue)

        field.setConfigValue("99")
        assertEquals(10, field.value)

        field.setConfigValue("0")
        assertEquals(1, field.value)

        field.setConfigValue("  ")
        assertEquals(5, field.value)
    }

    @Test
    fun `string and choice fields work on jvm without android ui`() {
        val strField = StringModelField("name", "名称", "init")
        assertEquals("STRING", strField.type)
        strField.setConfigValue("updated")
        assertEquals("updated", strField.configValue)

        val choiceField = ChoiceModelField("mode", "模式", 0, arrayOf("A", "B"))
        assertEquals("CHOICE", choiceField.type)
        assertEquals(2, choiceField.expandKey.size)
        choiceField.reset()
        assertEquals(0, choiceField.value)
    }
}
