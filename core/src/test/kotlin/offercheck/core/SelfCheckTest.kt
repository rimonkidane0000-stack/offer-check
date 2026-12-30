package offercheck.core

import kotlin.test.Test
import kotlin.test.assertTrue

class SelfCheckTest {
    @Test
    fun allChecksPass() {
        val failed = SelfCheck.runAll()
        assertTrue(failed.isEmpty(), failed.joinToString("\n"))
    }
}
