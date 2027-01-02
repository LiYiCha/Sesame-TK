package fansirsqi.xposed.sesame.util

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeHooksTest {

    @After
    fun tearDown() {
        RuntimeHooks.registerTaskHooks(isStopped = { false }, touchActivity = {})
        RuntimeHooks.registerLogPolicy(
            recordLog = { true },
            testLog = { false },
            errNotify = { false }
        )
        RuntimeHooks.registerToastShower { msg -> ToastUtil.showToast(msg) }
        RuntimeHooks.registerAppContextProvider { null }
        RuntimeHooks.registerUiPolicy(
            simplifiedChinese = { true },
            toastOffsetY = { 99 },
            ongoingNotify = { false }
        )
    }

    @Test
    fun `default ui policy matches BaseModel defaults`() {
        assertTrue(RuntimeHooks.isSimplifiedChinese())
        assertEquals(99, RuntimeHooks.getToastOffsetY())
        assertEquals(false, RuntimeHooks.isOngoingNotifyEnabled())
    }

    @Test
    fun `ui and toast policy reflect registered providers`() {
        var lastToast = ""
        RuntimeHooks.registerToastShower { lastToast = it }
        RuntimeHooks.registerUiPolicy(
            simplifiedChinese = { true },
            toastOffsetY = { 120 },
            ongoingNotify = { true }
        )

        RuntimeHooks.showToast("hello")
        assertEquals("hello", lastToast)
        assertTrue(RuntimeHooks.isSimplifiedChinese())
        assertEquals(120, RuntimeHooks.getToastOffsetY())
        assertTrue(RuntimeHooks.isOngoingNotifyEnabled())
    }

    @Test
    fun `task hooks invoke registered callbacks`() {
        var stopped = true
        var touched = 0
        RuntimeHooks.registerTaskHooks(
            isStopped = { stopped },
            touchActivity = { touched++ }
        )

        assertTrue(RuntimeHooks.isTaskStopped())
        RuntimeHooks.touchTaskActivity()
        stopped = false
        assertFalse(RuntimeHooks.isTaskStopped())
        assertEquals(1, touched)
    }

    @Test
    fun `log policy reflects live providers`() {
        var record = false
        var test = true
        var notify = true
        RuntimeHooks.registerLogPolicy(
            recordLog = { record },
            testLog = { test },
            errNotify = { notify }
        )

        assertFalse(RuntimeHooks.isRecordLogEnabled())
        assertTrue(RuntimeHooks.isTestLogEnabled())
        assertTrue(RuntimeHooks.isErrNotifyEnabled())

        record = true
        test = false
        notify = false
        assertTrue(RuntimeHooks.isRecordLogEnabled())
        assertFalse(RuntimeHooks.isTestLogEnabled())
        assertFalse(RuntimeHooks.isErrNotifyEnabled())
    }
}
