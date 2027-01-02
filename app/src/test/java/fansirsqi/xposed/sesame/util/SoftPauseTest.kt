package fansirsqi.xposed.sesame.util

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class SoftPauseTest {

    @After
    fun tearDown() {
        RuntimeHooks.registerPauseChecker { false }
        RuntimeHooks.registerTaskHooks(isStopped = { false }, touchActivity = {})
        RuntimeHooks.notifyPauseStateChanged()
    }

    @Test
    fun `awaitIfPausedBlocking parks until resumed without interrupt`() {
        val paused = AtomicBoolean(true)
        val started = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val interrupted = AtomicBoolean(false)

        RuntimeHooks.registerPauseChecker { paused.get() }
        RuntimeHooks.registerTaskHooks(isStopped = { false }, touchActivity = {})

        val worker = Thread {
            started.countDown()
            RuntimeHooks.awaitIfPausedBlocking()
            interrupted.set(Thread.currentThread().isInterrupted)
            finished.countDown()
        }
        worker.start()
        assertTrue(started.await(1, TimeUnit.SECONDS))
        assertFalse(finished.await(150, TimeUnit.MILLISECONDS))

        paused.set(false)
        RuntimeHooks.notifyPauseStateChanged()
        assertTrue(finished.await(1, TimeUnit.SECONDS))
        assertFalse(interrupted.get())
    }

    @Test
    fun `awaitIfPausedBlocking unblocks immediately when stopped`() {
        val stopped = AtomicBoolean(false)
        val finished = CountDownLatch(1)

        RuntimeHooks.registerPauseChecker { true }
        RuntimeHooks.registerTaskHooks(isStopped = { stopped.get() }, touchActivity = {})

        Thread {
            RuntimeHooks.awaitIfPausedBlocking()
            finished.countDown()
        }.start()
        assertFalse(finished.await(120, TimeUnit.MILLISECONDS))

        stopped.set(true)
        RuntimeHooks.notifyPauseStateChanged()
        assertTrue(finished.await(1, TimeUnit.SECONDS))
    }
}
