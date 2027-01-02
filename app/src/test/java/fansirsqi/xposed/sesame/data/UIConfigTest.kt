package fansirsqi.xposed.sesame.data

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UIConfigTest {

    @After
    fun tearDown() {
        UIConfig.INSTANCE.uiOption = UIConfig.UI_OPTION_WEB
    }

    @Test
    fun `isWebUiOption distinguishes web and new options`() {
        UIConfig.INSTANCE.uiOption = UIConfig.UI_OPTION_WEB
        assertTrue(UIConfig.INSTANCE.isWebUiOption)

        UIConfig.INSTANCE.uiOption = UIConfig.UI_OPTION_NEW
        assertFalse(UIConfig.INSTANCE.isWebUiOption)
    }
}
