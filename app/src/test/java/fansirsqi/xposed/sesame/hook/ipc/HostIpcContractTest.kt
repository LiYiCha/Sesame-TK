package fansirsqi.xposed.sesame.hook.ipc

import android.content.Intent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HostIpcContractTest {

    @Test
    fun `newNonce generates unique non-empty values`() {
        val first = HostIpcContract.newNonce()
        val second = HostIpcContract.newNonce()
        assertTrue(first.isNotBlank())
        assertTrue(second.isNotBlank())
        assertNotEquals(first, second)
    }

    @Test
    fun `matchesNonce fails closed for null or empty expected nonce`() {
        val dummyIntent = Intent()
        assertFalse(HostIpcContract.matchesNonce(null, dummyIntent))
        assertFalse(HostIpcContract.matchesNonce("", dummyIntent))
        assertFalse(HostIpcContract.matchesNonce("expected-nonce", dummyIntent))
    }
}
