package fansirsqi.xposed.sesame.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Modifier

class StatusFlagsTest {

    @Test
    fun `all flag constants are non-blank and unique`() {
        val values = StatusFlags::class.java.declaredFields
            .filter { Modifier.isPublic(it.modifiers) && Modifier.isStatic(it.modifiers) && it.type == String::class.java }
            .map { it.get(null) as String }

        assertTrue(values.isNotEmpty())
        assertTrue(values.all { it.isNotBlank() })
        assertEquals(values.size, values.toSet().size)
    }
}
