package fansirsqi.xposed.sesame.hook.captcha

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PuzzleTipsStoreTest {

    @Test
    fun matchesLearnedAndFallbackVerifyTips() {
        assertFalse(PuzzleTipsStore.matchesTips(null, null))
        assertFalse(PuzzleTipsStore.matchesTips("", "请完成安全校验"))
        assertTrue(PuzzleTipsStore.matchesTips("请完成安全校验", "请完成安全校验"))
        assertTrue(PuzzleTipsStore.matchesTips("提示：请完成安全校验后重试", "请完成安全校验"))
        assertTrue(PuzzleTipsStore.matchesTips("请进行验证", null))
        assertTrue(PuzzleTipsStore.matchesTips("拖动完成安全验证", ""))
        assertFalse(PuzzleTipsStore.matchesTips("系统繁忙，请稍后再试", "请完成安全校验"))
    }
}
